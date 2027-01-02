import type { BaseItemDto } from "@jellyfin/sdk/lib/generated-client";
import { getLibraryApi, getUserDataApi } from "@jellyfin/sdk/lib/utils/api";
import { AxiosError } from "axios";
import { useAtomValue } from "jotai";
import { DOWNLOAD_SYNC_BATCH_SIZE } from "@/constants/Downloads";
import { useDownload } from "@/providers/DownloadProvider";
import { logAndCaptureError } from "@/utils/log";
import {
  hasOfflineProgressForItem,
  isQueuedSave,
} from "@/utils/offlineProgressQueue";
import { apiAtom, userAtom } from "../providers/JellyfinProvider";
import { useNetworkStatus } from "./useNetworkStatus";

/**
 * This hook is used to sync the playback state of a downloaded item with the server
 * when the application comes back online after being used offline.
 */
/**
 * How one item's playback state was reconciled: the local state was sent to
 * the server, the server's was taken, nothing was applied (both already
 * agreed, or the local state is not this user's to send), the item no longer
 * exists on the server, or it could not be settled (offline, the request
 * failed).
 */
export type PlaybackSyncResult =
  "pushed" | "pulled" | "unchanged" | "missing" | "failed";

export const useTwoWaySync = () => {
  const api = useAtomValue(apiAtom);
  const user = useAtomValue(userAtom);
  const { getDownloadedItemById, getDownloadedItems, updateDownloadedItem } =
    useDownload();
  const { isConnected } = useNetworkStatus();

  /**
   * Syncs the playback state of an offline item with the server.
   * It determines if the local or remote state is more recent and applies the necessary update.
   *
   * @param stamp - The LastPlayedDate this user's queued save wrote. The local
   *   progress is shared by every account on the device, so only a sync that
   *   knows this user queued it may send it (useOfflineProgressSync); without
   *   a stamp, only the server's state is taken.
   */
  const syncPlaybackStateDetailed = async (
    itemId: string,
    { stamp }: { stamp?: string } = {},
  ): Promise<PlaybackSyncResult> => {
    if (!api || !user || !isConnected) {
      // Cannot sync if offline or not logged in
      return "failed";
    }

    if (!getDownloadedItemById(itemId)) return "unchanged";

    const fetchRemoteItem = async (): Promise<
      BaseItemDto | "missing" | undefined
    > => {
      try {
        return (await getLibraryApi(api).getItem({ itemId, userId: user.Id }))
          .data;
      } catch (error) {
        // A 404 means the item was deleted server-side while still downloaded
        // locally, there is nothing to sync and no error worth surfacing.
        if (error instanceof AxiosError && error.response?.status === 404) {
          return "missing";
        }
        logAndCaptureError(
          "Fetching remote item during playback sync failed",
          error,
        );
        return undefined;
      }
    };
    const fetched = await fetchRemoteItem();
    if (fetched === "missing") return "missing";
    if (!fetched) return "failed";
    const remoteItem = fetched;
    // A progress save can land while the fetch is out; compare with, and write
    // back over, the record as it is now rather than the one read before.
    const currentItem = getDownloadedItemById(itemId);
    if (!currentItem) return "unchanged";
    const localItem = currentItem;
    // Saved again while the fetch was out, by another account switched to in
    // the meantime or by this one playing on: no longer the save this user
    // queued, so neither sent as theirs nor written over with their server
    // state. An offline save of theirs queued its own stamp for the next run;
    // an online one reached the server through its report.
    if (
      stamp !== undefined &&
      !isQueuedSave(localItem.item.UserData?.LastPlayedDate, stamp)
    ) {
      return "unchanged";
    }

    const localLastPlayed = localItem.item.UserData?.LastPlayedDate
      ? new Date(localItem.item.UserData.LastPlayedDate)
      : new Date(0);
    const remoteLastPlayed = remoteItem.UserData?.LastPlayedDate
      ? new Date(remoteItem.UserData.LastPlayedDate)
      : new Date(0);

    const remotePlayed = remoteItem.UserData?.Played;
    const playedDiffers =
      remotePlayed !== undefined &&
      Boolean(remotePlayed) !== Boolean(localItem.item.UserData?.Played);
    const shouldPull =
      remoteLastPlayed > localLastPlayed ||
      (stamp === undefined &&
        playedDiffers &&
        !hasOfflineProgressForItem(itemId));
    const shouldPush =
      stamp !== undefined &&
      !shouldPull &&
      (remoteLastPlayed < localLastPlayed || playedDiffers);

    // If the remote item has been played more recently (or watched state diverged), take the server's version.
    if (shouldPull) {
      updateDownloadedItem(itemId, {
        ...localItem,
        item: {
          ...localItem.item,
          UserData: {
            Key: "",
            ...localItem.item.UserData,
            ...(remoteItem.UserData?.Key !== undefined && {
              Key: remoteItem.UserData.Key,
            }),
            LastPlayedDate: remoteItem.UserData?.LastPlayedDate,
            PlaybackPositionTicks: remoteItem.UserData?.PlaybackPositionTicks,
            Played: remoteItem.UserData?.Played,
            PlayedPercentage: remoteItem.UserData?.PlayedPercentage,
          },
        },
      });
      return "pulled";
    } else if (shouldPush) {
      // Since we're this is the source of truth, essentially need to make sure the played status matches the local item.
      try {
        await getUserDataApi(api).updateItemUserData({
          itemId: localItem.item.Id!,
          userId: user.Id,
          updateUserItemDataDto: {
            Played: localItem.item.UserData?.Played,
            PlaybackPositionTicks:
              localItem.item.UserData?.PlaybackPositionTicks,
            PlayedPercentage: localItem.item.UserData?.PlayedPercentage,
            LastPlayedDate: localItem.item.UserData?.LastPlayedDate,
          },
        });
      } catch (error) {
        // Offline watch progress silently never reaches the server when
        // this fails, so report it.
        logAndCaptureError(
          "Pushing offline playback state to server failed",
          error,
        );
        // The write never reached the server, so the caller must not treat
        // this as a successful update.
        return "failed";
      }
      return "pushed";
    }
    return "unchanged";
  };

  /** Pushes a queued offline played/unplayed toggle for an item without a download record. */
  const syncPlayedMarkToServer = async (
    itemId: string,
    played: boolean,
  ): Promise<PlaybackSyncResult> => {
    if (!api || !user || !isConnected) return "failed";
    try {
      const userDataApi = getUserDataApi(api);
      if (played) {
        await userDataApi.markPlayedItem({ itemId, userId: user.Id });
      } else {
        await userDataApi.markUnplayedItem({ itemId, userId: user.Id });
      }
      return "pushed";
    } catch (error) {
      if (error instanceof AxiosError && error.response?.status === 404) {
        return "missing";
      }
      logAndCaptureError("Pushing offline played mark to server failed", error);
      return "failed";
    }
  };

  /** Batch-pulls watched/progress state from the server for downloaded items without queued offline edits. */
  const syncDownloadedUserDataFromServer = async ({
    excludeIds,
  }: {
    excludeIds?: ReadonlySet<string>;
  } = {}): Promise<{ pulledCount: number; failed: boolean }> => {
    if (!api || !user || !isConnected) {
      return { pulledCount: 0, failed: true };
    }
    const downloaded = getDownloadedItems?.() ?? [];
    const ids = [
      ...new Set(
        downloaded
          .map((d) => d.item.Id)
          .filter(
            (id): id is string =>
              Boolean(id) &&
              !excludeIds?.has(id!) &&
              !hasOfflineProgressForItem(id!),
          ),
      ),
    ];
    if (ids.length === 0) return { pulledCount: 0, failed: false };

    let pulledCount = 0;
    let failed = false;
    for (let i = 0; i < ids.length; i += DOWNLOAD_SYNC_BATCH_SIZE) {
      const chunk = ids.slice(i, i + DOWNLOAD_SYNC_BATCH_SIZE);
      try {
        const response = await getLibraryApi(api).getItems({
          userId: user.Id,
          ids: chunk,
          enableUserData: true,
        });
        for (const remoteItem of response.data.Items ?? []) {
          const itemId = remoteItem.Id;
          if (!itemId || hasOfflineProgressForItem(itemId)) continue;
          const localItem = getDownloadedItemById(itemId);
          if (!localItem) continue;
          const localLastPlayed = localItem.item.UserData?.LastPlayedDate
            ? new Date(localItem.item.UserData.LastPlayedDate)
            : new Date(0);
          const remoteLastPlayed = remoteItem.UserData?.LastPlayedDate
            ? new Date(remoteItem.UserData.LastPlayedDate)
            : new Date(0);
          const remotePlayed = remoteItem.UserData?.Played;
          const playedDiffers =
            remotePlayed !== undefined &&
            Boolean(remotePlayed) !== Boolean(localItem.item.UserData?.Played);
          if (remoteLastPlayed > localLastPlayed || playedDiffers) {
            updateDownloadedItem(itemId, {
              ...localItem,
              item: {
                ...localItem.item,
                UserData: {
                  Key: "",
                  ...localItem.item.UserData,
                  ...(remoteItem.UserData?.Key !== undefined && {
                    Key: remoteItem.UserData.Key,
                  }),
                  LastPlayedDate: remoteItem.UserData?.LastPlayedDate,
                  PlaybackPositionTicks:
                    remoteItem.UserData?.PlaybackPositionTicks,
                  Played: remoteItem.UserData?.Played,
                  PlayedPercentage: remoteItem.UserData?.PlayedPercentage,
                },
              },
            });
            pulledCount += 1;
          }
        }
      } catch (error) {
        failed = true;
        logAndCaptureError(
          "Batch syncing downloaded item watched state failed",
          error,
        );
      }
    }
    return { pulledCount, failed };
  };

  return {
    syncPlaybackStateDetailed,
    syncPlayedMarkToServer,
    syncDownloadedUserDataFromServer,
  };
};

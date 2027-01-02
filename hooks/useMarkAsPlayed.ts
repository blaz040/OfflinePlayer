import type { BaseItemDto } from "@jellyfin/sdk/lib/generated-client/models";
import { useQueryClient } from "@tanstack/react-query";
import { useCallback } from "react";
import { logAndCaptureError } from "@/utils/log";
import { useHaptic } from "./useHaptic";
import { usePlaybackManager } from "./usePlaybackManager";
import { useInvalidatePlaybackProgressCache } from "./useRevalidatePlaybackProgressCache";

export const useMarkAsPlayed = (items: BaseItemDto[]) => {
  const queryClient = useQueryClient();
  const lightHapticFeedback = useHaptic("light");
  const { markItemPlayed, markItemUnplayed } = usePlaybackManager();
  const invalidatePlaybackProgressCache = useInvalidatePlaybackProgressCache();

  const toggle = useCallback(
    async (played: boolean) => {
      lightHapticFeedback();

      const itemIds = items.map((item) => item.Id).filter(Boolean) as string[];
      const itemIdSet = new Set(itemIds);

      const previousQueriesByItemId = itemIds.map((itemId) => ({
        itemId,
        queries: queryClient.getQueriesData<BaseItemDto | null>({
          queryKey: ["item", itemId],
        }),
      }));

      const listQueryPrefixes = [["episodes"], ["seasonEpisodes"]] as const;
      const previousListQueries = listQueryPrefixes.flatMap((queryKey) =>
        queryClient.getQueriesData<BaseItemDto[] | null>({ queryKey }),
      );

      for (const itemId of itemIds) {
        queryClient.setQueriesData<BaseItemDto | null | undefined>(
          { queryKey: ["item", itemId] },
          (old) => {
            if (!old) return old;
            return {
              ...old,
              UserData: {
                Key: "",
                ...old.UserData,
                Played: played,
                PlaybackPositionTicks: 0,
                PlayedPercentage: 0,
              },
            };
          },
        );
      }

      for (const queryKey of listQueryPrefixes) {
        queryClient.setQueriesData<BaseItemDto[] | null | undefined>(
          { queryKey },
          (old) => {
            if (!Array.isArray(old)) return old;
            let changed = false;
            const next = old.map((entry) => {
              if (!entry?.Id || !itemIdSet.has(entry.Id)) return entry;
              changed = true;
              return {
                ...entry,
                UserData: {
                  Key: "",
                  ...entry.UserData,
                  Played: played,
                  PlaybackPositionTicks: 0,
                  PlayedPercentage: 0,
                },
              };
            });
            return changed ? next : old;
          },
        );
      }

      // Process all items
      try {
        await Promise.all(
          items.map((item) => {
            if (!item.Id) return Promise.resolve();
            return played ? markItemPlayed(item.Id) : markItemUnplayed(item.Id);
          }),
        );
      } catch (error) {
        // The optimistic update is rolled back, so without a report this
        // user action fails with zero trace anywhere.
        logAndCaptureError("Marking item played/unplayed failed", error, {
          played,
          itemCount: itemIds.length,
        });
        for (const { queries } of previousQueriesByItemId) {
          for (const [queryKey, data] of queries) {
            queryClient.setQueryData(queryKey, data);
          }
        }
        for (const [queryKey, data] of previousListQueries) {
          queryClient.setQueryData(queryKey, data);
        }
      } finally {
        await invalidatePlaybackProgressCache();
        for (const itemId of itemIds) {
          queryClient.invalidateQueries({ queryKey: ["item", itemId] });
        }
      }
    },
    [
      invalidatePlaybackProgressCache,
      items,
      lightHapticFeedback,
      markItemPlayed,
      markItemUnplayed,
      queryClient,
    ],
  );

  return toggle;
};

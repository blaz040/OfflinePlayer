import { renderHook } from "@testing-library/react-native";
import { AxiosError, type AxiosResponse } from "axios";
import { clearMmkv } from "@/test-utils/mmkv";
import { markOfflineProgress } from "@/utils/offlineProgressQueue";
import { useTwoWaySync } from "./useTwoWaySync";

const mockGetItem = jest.fn();
const mockGetItems = jest.fn();
const mockUpdateUserData = jest.fn(async () => ({}));
const mockMarkPlayed = jest.fn(async () => ({}));
const mockMarkUnplayed = jest.fn(async () => ({}));
type Record = {
  item: {
    Id: string;
    UserData: {
      LastPlayedDate?: string;
      Played?: boolean;
      PlaybackPositionTicks?: number;
      PlayedPercentage?: number;
      Key?: string;
    };
  };
};
// The download record as the downloads database holds it now.
let mockRecord: Record = { item: { Id: "episode-1", UserData: {} } };
let mockRecords: Record[] = [];
const mockUpdateDownloaded = jest.fn((id: string, next: Record) => {
  if (id === "episode-1") mockRecord = next;
  mockRecords = mockRecords.map((r) => (r.item.Id === id ? next : r));
});

jest.mock("@jellyfin/sdk/lib/utils/api", () => ({
  getLibraryApi: () => ({ getItem: mockGetItem, getItems: mockGetItems }),
  getUserDataApi: () => ({
    updateItemUserData: mockUpdateUserData,
    markPlayedItem: mockMarkPlayed,
    markUnplayedItem: mockMarkUnplayed,
  }),
}));
jest.mock("@/providers/DownloadProvider", () => ({
  useDownload: () => ({
    getDownloadedItemById: (id: string) =>
      mockRecords.length > 0
        ? mockRecords.find((r) => r.item.Id === id)
        : mockRecord,
    getDownloadedItems: () =>
      mockRecords.length > 0 ? mockRecords : [mockRecord],
    updateDownloadedItem: mockUpdateDownloaded,
  }),
}));
jest.mock("./useNetworkStatus", () => ({
  useNetworkStatus: () => ({ isConnected: true }),
}));
// The atoms stand in as tags; useAtomValue answers by tag.
jest.mock("../providers/JellyfinProvider", () => ({
  apiAtom: "api",
  userAtom: "user",
}));
jest.mock("jotai", () => ({
  ...jest.requireActual("jotai"),
  useAtomValue: (atom: unknown) => (atom === "user" ? { Id: "alice" } : {}),
}));

const failWith = (status: number) =>
  new AxiosError("request failed", undefined, undefined, undefined, {
    status,
  } as AxiosResponse);

const sync = async (options?: { stamp?: string }) => {
  const { result } = await renderHook(() => useTwoWaySync());
  return result.current.syncPlaybackStateDetailed("episode-1", options);
};

const T1 = "2026-11-05T10:00:00.000Z";
const T2 = "2026-11-05T11:00:00.000Z";
const T3 = "2026-11-05T12:00:00.000Z";
const withLastPlayed = (stamp: string): Record => ({
  item: { Id: "episode-1", UserData: { LastPlayedDate: stamp } },
});

beforeEach(() => {
  clearMmkv();
  mockRecord = { item: { Id: "episode-1", UserData: {} } };
  mockRecords = [];
  mockGetItem.mockReset();
  mockGetItems.mockReset();
  mockUpdateUserData.mockClear();
  mockMarkPlayed.mockReset();
  mockMarkPlayed.mockImplementation(async () => ({}));
  mockMarkUnplayed.mockReset();
  mockMarkUnplayed.mockImplementation(async () => ({}));
  mockUpdateDownloaded.mockClear();
});

describe("useTwoWaySync", () => {
  // Kept as failed, a server-deleted item would be fetched on every sync.
  test("reports an item deleted on the server as missing", async () => {
    mockGetItem.mockRejectedValueOnce(failWith(404));
    expect(await sync()).toBe("missing");
  });

  test("reports any other fetch error as failed", async () => {
    mockGetItem.mockRejectedValueOnce(failWith(500));
    expect(await sync()).toBe("failed");
  });

  // The local progress is shared by every account on the device: a caller that
  // does not know who queued it only takes the server's state.
  test("without a stamp, a newer local state stays on the device", async () => {
    mockRecord = withLastPlayed(T2);
    mockGetItem.mockResolvedValueOnce({
      data: { Id: "episode-1", UserData: { LastPlayedDate: T1 } },
    });

    expect(await sync()).toBe("unchanged");
    expect(mockUpdateUserData).not.toHaveBeenCalled();
    expect(mockUpdateDownloaded).not.toHaveBeenCalled();
  });

  test("without a stamp, takes a newer server state", async () => {
    mockRecord = withLastPlayed(T1);
    mockGetItem.mockResolvedValueOnce({
      data: { Id: "episode-1", UserData: { LastPlayedDate: T2 } },
    });

    expect(await sync()).toBe("pulled");
    expect(mockRecord.item.UserData.LastPlayedDate).toBe(T2);
  });

  // The record is read again once the server answers: a save that landed
  // during the fetch is no longer the one this user queued, whether another
  // account switched in or this one played on, and is neither sent nor
  // written over.
  test("does not push a record saved since the queued stamp", async () => {
    mockRecord = withLastPlayed(T1);
    mockGetItem.mockImplementationOnce(async () => {
      mockRecord = withLastPlayed(T3);
      return { data: { Id: "episode-1", UserData: { LastPlayedDate: T2 } } };
    });

    expect(await sync({ stamp: T1 })).toBe("unchanged");
    expect(mockUpdateUserData).not.toHaveBeenCalled();
    expect(mockUpdateDownloaded).not.toHaveBeenCalled();
  });

  test("does not pull over a record saved since the queued stamp", async () => {
    mockRecord = withLastPlayed(T1);
    mockGetItem.mockImplementationOnce(async () => {
      mockRecord = withLastPlayed(T2);
      return { data: { Id: "episode-1", UserData: { LastPlayedDate: T3 } } };
    });

    expect(await sync({ stamp: T1 })).toBe("unchanged");
    expect(mockRecord.item.UserData.LastPlayedDate).toBe(T2);
    expect(mockUpdateDownloaded).not.toHaveBeenCalled();
  });

  test("pushes the record while it is still the queued save", async () => {
    mockRecord = withLastPlayed(T3);
    mockGetItem.mockResolvedValueOnce({
      data: { Id: "episode-1", UserData: { LastPlayedDate: T2 } },
    });

    expect(await sync({ stamp: T3 })).toBe("pushed");
    expect(mockUpdateUserData).toHaveBeenCalledWith(
      expect.objectContaining({
        updateUserItemDataDto: expect.objectContaining({ LastPlayedDate: T3 }),
      }),
    );
  });

  test("takes a newer server state over the queued save", async () => {
    mockRecord = withLastPlayed(T1);
    mockGetItem.mockResolvedValueOnce({
      data: { Id: "episode-1", UserData: { LastPlayedDate: T2 } },
    });

    expect(await sync({ stamp: T1 })).toBe("pulled");
  });

  test("pulls server-marked watched state even without LastPlayedDate", async () => {
    mockRecord = { item: { Id: "episode-1", UserData: { Played: false } } };
    mockGetItem.mockResolvedValueOnce({
      data: { Id: "episode-1", UserData: { Played: true } },
    });

    expect(await sync()).toBe("pulled");
    expect(mockRecord.item.UserData.Played).toBe(true);
  });

  test("pulls server-marked unwatched state when server cleared LastPlayedDate", async () => {
    mockRecord = {
      item: {
        Id: "episode-1",
        UserData: { Played: true, LastPlayedDate: T2 },
      },
    };
    mockGetItem.mockResolvedValueOnce({
      data: { Id: "episode-1", UserData: { Played: false } },
    });

    expect(await sync()).toBe("pulled");
    expect(mockRecord.item.UserData.Played).toBe(false);
    expect(mockRecord.item.UserData.LastPlayedDate).toBeUndefined();
  });

  test("does not clobber another user's queued offline progress when pulling", async () => {
    markOfflineProgress("bob", "episode-1", T2);
    mockRecord = {
      item: {
        Id: "episode-1",
        UserData: { Played: true, LastPlayedDate: T2 },
      },
    };
    mockGetItem.mockResolvedValueOnce({
      data: { Id: "episode-1", UserData: { Played: false } },
    });

    expect(await sync()).toBe("unchanged");
    expect(mockUpdateDownloaded).not.toHaveBeenCalled();
  });

  test("pushes queued local mark when timestamps match and Played differs", async () => {
    mockRecord = {
      item: {
        Id: "episode-1",
        UserData: { Played: true, LastPlayedDate: T2 },
      },
    };
    mockGetItem.mockResolvedValueOnce({
      data: {
        Id: "episode-1",
        UserData: { Played: false, LastPlayedDate: T2 },
      },
    });

    expect(await sync({ stamp: T2 })).toBe("pushed");
    expect(mockUpdateUserData).toHaveBeenCalledWith(
      expect.objectContaining({
        updateUserItemDataDto: expect.objectContaining({
          Played: true,
          LastPlayedDate: T2,
        }),
      }),
    );
  });

  test("syncPlayedMarkToServer calls markPlayedItem, markUnplayedItem, and handles 404", async () => {
    const { result } = await renderHook(() => useTwoWaySync());

    expect(await result.current.syncPlayedMarkToServer("ep-1", true)).toBe(
      "pushed",
    );
    expect(mockMarkPlayed).toHaveBeenCalledWith({
      itemId: "ep-1",
      userId: "alice",
    });

    expect(await result.current.syncPlayedMarkToServer("ep-2", false)).toBe(
      "pushed",
    );
    expect(mockMarkUnplayed).toHaveBeenCalledWith({
      itemId: "ep-2",
      userId: "alice",
    });

    mockMarkPlayed.mockRejectedValueOnce(failWith(404));
    expect(await result.current.syncPlayedMarkToServer("ep-3", true)).toBe(
      "missing",
    );
  });

  test("syncDownloadedUserDataFromServer batches items and skips queued items", async () => {
    mockRecords = [
      { item: { Id: "ep-1", UserData: { Played: false } } },
      { item: { Id: "ep-2", UserData: { Played: false } } },
      { item: { Id: "ep-3", UserData: { Played: true, LastPlayedDate: T1 } } },
    ];
    markOfflineProgress("bob", "ep-2", T2);
    mockGetItems.mockResolvedValueOnce({
      data: {
        Items: [
          { Id: "ep-1", UserData: { Played: true } },
          { Id: "ep-3", UserData: { Played: true, LastPlayedDate: T1 } },
        ],
      },
    });

    const { result } = await renderHook(() => useTwoWaySync());
    const outcome = await result.current.syncDownloadedUserDataFromServer();

    expect(outcome).toEqual({ pulledCount: 1, failed: false });
    expect(mockGetItems).toHaveBeenCalledWith({
      userId: "alice",
      ids: ["ep-1", "ep-3"],
      enableUserData: true,
    });
    expect(mockRecords[0].item.UserData.Played).toBe(true);
    expect(mockRecords[1].item.UserData.Played).toBe(false);
  });
});

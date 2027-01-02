import {
  OFFLINE_PLAYED_MARKS_PENDING_KEY,
  OFFLINE_PROGRESS_PENDING_KEY,
} from "@/constants/Downloads";
import { clearMmkv } from "@/test-utils/mmkv";
import { storage } from "@/utils/mmkv";
import {
  clearOfflinePlayedMarkForItem,
  clearOfflinePlayedMarks,
  clearOfflineProgress,
  getOfflinePlayedMarks,
  getOfflineProgress,
  hasOfflineProgressForItem,
  markOfflinePlayedMark,
  markOfflineProgress,
} from "./offlineProgressQueue";

const T1 = "2026-11-05T10:00:00.000Z";
const T2 = "2026-11-05T11:00:00.000Z";

beforeEach(() => clearMmkv());

describe("offlineProgressQueue", () => {
  test("queues an item once per user, with its latest save", () => {
    markOfflineProgress("alice", "episode-1", T1);
    markOfflineProgress("alice", "episode-1", T2);
    expect(getOfflineProgress("alice")).toEqual({ "episode-1": T2 });
  });

  // Downloads have no owner: what one account watched offline must not be
  // handed to another account signed in on the same device.
  test("keeps each user's queue apart", () => {
    markOfflineProgress("alice", "episode-1", T1);
    markOfflineProgress("bob", "episode-2", T1);
    expect(getOfflineProgress("alice")).toEqual({ "episode-1": T1 });
    expect(getOfflineProgress("bob")).toEqual({ "episode-2": T1 });
  });

  test("clears only the items it is given", () => {
    markOfflineProgress("alice", "episode-1", T1);
    markOfflineProgress("alice", "episode-2", T1);
    markOfflineProgress("bob", "episode-1", T1);
    clearOfflineProgress("alice", { "episode-1": T1 });
    expect(getOfflineProgress("alice")).toEqual({ "episode-2": T1 });
    expect(getOfflineProgress("bob")).toEqual({ "episode-1": T1 });
  });

  // Progress saved again while a sync was out has not reached the server.
  test("keeps an item saved again since it was read", () => {
    markOfflineProgress("alice", "episode-1", T1);
    const read = getOfflineProgress("alice");
    markOfflineProgress("alice", "episode-1", T2);
    clearOfflineProgress("alice", read);
    expect(getOfflineProgress("alice")).toEqual({ "episode-1": T2 });
  });

  test("reads a corrupt record as empty", () => {
    storage.set(OFFLINE_PROGRESS_PENDING_KEY, "{not json");
    expect(getOfflineProgress("alice")).toEqual({});
    markOfflineProgress("alice", "episode-1", T1);
    expect(getOfflineProgress("alice")).toEqual({ "episode-1": T1 });
  });

  test("drops a user whose entry has the wrong shape", () => {
    storage.set(
      OFFLINE_PROGRESS_PENDING_KEY,
      JSON.stringify({ alice: 42, bob: null, carol: { "episode-1": T1 } }),
    );
    expect(getOfflineProgress("alice")).toEqual({});
    markOfflineProgress("bob", "episode-2", T1);
    expect(getOfflineProgress("bob")).toEqual({ "episode-2": T1 });
    expect(getOfflineProgress("carol")).toEqual({ "episode-1": T1 });
  });

  test("reports whether any user has offline progress queued for an item", () => {
    expect(hasOfflineProgressForItem("episode-1")).toBe(false);
    markOfflineProgress("bob", "episode-1", T1);
    expect(hasOfflineProgressForItem("episode-1")).toBe(true);
    expect(hasOfflineProgressForItem("episode-2")).toBe(false);
    clearOfflineProgress("bob", { "episode-1": T1 });
    expect(hasOfflineProgressForItem("episode-1")).toBe(false);
  });

  test("queues offline played marks per user and keeps latest toggle", () => {
    markOfflinePlayedMark("alice", "ep-1", true, T1);
    markOfflinePlayedMark("alice", "ep-1", false, T2);
    markOfflinePlayedMark("bob", "ep-2", true, T1);
    expect(getOfflinePlayedMarks("alice")).toEqual({
      "ep-1": { played: false, updatedAt: T2 },
    });
    expect(getOfflinePlayedMarks("bob")).toEqual({
      "ep-2": { played: true, updatedAt: T1 },
    });
  });

  test("clears offline played marks only when timestamp matches", () => {
    markOfflinePlayedMark("alice", "ep-1", true, T1);
    const snapshot = getOfflinePlayedMarks("alice");
    markOfflinePlayedMark("alice", "ep-1", false, T2);
    clearOfflinePlayedMarks("alice", snapshot);
    expect(getOfflinePlayedMarks("alice")).toEqual({
      "ep-1": { played: false, updatedAt: T2 },
    });
    clearOfflinePlayedMarks("alice", {
      "ep-1": { played: false, updatedAt: T2 },
    });
    expect(getOfflinePlayedMarks("alice")).toEqual({});
  });

  test("clears a single item played mark for a user", () => {
    markOfflinePlayedMark("alice", "ep-1", true, T1);
    markOfflinePlayedMark("alice", "ep-2", false, T1);
    markOfflinePlayedMark("bob", "ep-1", true, T1);
    clearOfflinePlayedMarkForItem("alice", "ep-1");
    expect(getOfflinePlayedMarks("alice")).toEqual({
      "ep-2": { played: false, updatedAt: T1 },
    });
    expect(getOfflinePlayedMarks("bob")).toEqual({
      "ep-1": { played: true, updatedAt: T1 },
    });
  });

  test("reads corrupt offline played marks as empty and drops invalid entries", () => {
    storage.set(OFFLINE_PLAYED_MARKS_PENDING_KEY, "{bad json");
    expect(getOfflinePlayedMarks("alice")).toEqual({});

    storage.set(
      OFFLINE_PLAYED_MARKS_PENDING_KEY,
      JSON.stringify({
        alice: { "ep-1": { played: "yes", updatedAt: T1 } },
        bob: { "ep-2": { played: true, updatedAt: T1 } },
        carol: 42,
      }),
    );
    expect(getOfflinePlayedMarks("alice")).toEqual({});
    expect(getOfflinePlayedMarks("carol")).toEqual({});
    expect(getOfflinePlayedMarks("bob")).toEqual({
      "ep-2": { played: true, updatedAt: T1 },
    });
  });
});

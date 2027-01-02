import type { BaseItemDto } from "@jellyfin/sdk/lib/generated-client/models";
import { clearMmkv } from "@/test-utils/mmkv";
import { buildDownloadedCards, buildSeriesGroupCards } from "./downloads";

beforeEach(() => clearMmkv());

describe("buildDownloadedCards", () => {
  test("marks watched and unwatched movies and episodes", () => {
    const items: BaseItemDto[] = [
      {
        Id: "m-1",
        Type: "Movie",
        Name: "Watched Movie",
        UserData: { Key: "", Played: true },
      },
      {
        Id: "e-1",
        Type: "Episode",
        Name: "Unwatched Ep",
        UserData: { Key: "", Played: false },
      },
      {
        Id: "e-2",
        Type: "Episode",
        Name: "Unknown Ep",
      },
    ];

    const cards = buildDownloadedCards(items);

    expect(cards[0]).toMatchObject({ played: true, unwatched: false });
    expect(cards[1]).toMatchObject({ played: false, unwatched: true });
    expect(cards[2]).toMatchObject({ played: false, unwatched: false });
  });
});

describe("buildSeriesGroupCards", () => {
  const episode = (id: string, played?: boolean): BaseItemDto => ({
    Id: id,
    Type: "Episode",
    SeriesId: "series-1",
    SeriesName: "Show",
    ProductionYear: 2025,
    UserData: played === undefined ? undefined : { Key: "", Played: played },
  });

  test("shows total episode count when none are watched", () => {
    const [card] = buildSeriesGroupCards([
      [episode("e-1", false), episode("e-2", false)],
    ]);
    expect(card).toMatchObject({
      played: false,
      badgeLabel: "2",
      progress: 0,
    });
  });

  test("shows watched ratio and progress when partially watched", () => {
    const [card] = buildSeriesGroupCards([
      [episode("e-1", true), episode("e-2", false), episode("e-3", true)],
    ]);
    expect(card).toMatchObject({
      played: false,
      badgeLabel: "2/3",
    });
    expect(card.progress).toBeCloseTo(2 / 3);
  });

  test("marks fully watched series as played without count badge", () => {
    const [card] = buildSeriesGroupCards([
      [episode("e-1", true), episode("e-2", true)],
    ]);
    expect(card).toMatchObject({
      played: true,
      badgeLabel: null,
      progress: 0,
    });
  });
});

import { clearMmkv } from "@/test-utils/mmkv";
import { storage } from "@/utils/mmkv";
import { SETTINGS_KEY } from "@/utils/storedSettings";
import { powerSavingRetryPolicy, readDownloadPowerPolicy } from "./powerPolicy";

beforeEach(() => {
  clearMmkv();
});

describe("download power policy", () => {
  it("uses battery-first defaults when settings are unset", () => {
    expect(readDownloadPowerPolicy()).toEqual({
      allowMetered: false,
      requireCharging: false,
      requireBatteryNotLow: true,
      pauseOnPowerSave: true,
      powerSavingMode: true,
    });
  });

  it("reads stored overrides and inverts downloadWifiOnly into allowMetered", () => {
    storage.set(
      SETTINGS_KEY,
      JSON.stringify({
        downloadWifiOnly: false,
        downloadOnlyWhileCharging: true,
        downloadPauseOnLowBattery: false,
        downloadPauseInPowerSaveMode: false,
        downloadPowerSavingMode: false,
      }),
    );

    expect(readDownloadPowerPolicy()).toEqual({
      allowMetered: true,
      requireCharging: true,
      requireBatteryNotLow: false,
      pauseOnPowerSave: false,
      powerSavingMode: false,
    });
  });

  it("accepts an explicit settings object without touching storage", () => {
    expect(
      readDownloadPowerPolicy({
        downloadWifiOnly: true,
        downloadOnlyWhileCharging: true,
        downloadPauseOnLowBattery: true,
        downloadPauseInPowerSaveMode: false,
        downloadPowerSavingMode: true,
      }),
    ).toEqual({
      allowMetered: false,
      requireCharging: true,
      requireBatteryNotLow: true,
      pauseOnPowerSave: false,
      powerSavingMode: true,
    });
  });

  it("lengthens retry backoff when power-saving mode is enabled", () => {
    const base = {
      limit: 5,
      delaysMs: [1_000, 2_000, 4_000],
      intervalMs: 60_000,
      networkLossGraceMs: 10_000,
    };

    expect(powerSavingRetryPolicy(base, false)).toBe(base);
    expect(powerSavingRetryPolicy(base, true)).toEqual({
      limit: 5,
      delaysMs: [10_000, 30_000, 90_000],
      intervalMs: 180_000,
      networkLossGraceMs: 10_000,
    });
  });
});

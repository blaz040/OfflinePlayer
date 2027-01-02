import {
  DOWNLOAD_POWER_SAVING_RETRY_DELAYS_MS,
  DOWNLOAD_POWER_SAVING_RETRY_INTERVAL_MS,
} from "@/constants/Downloads";
import type {
  DownloadPowerPolicy,
  DownloadRetryPolicy,
} from "@/modules/background-downloader/src/BackgroundDownloader.types";
import type { Settings } from "@/utils/atoms/settings";
import { readStoredSettings } from "@/utils/storedSettings";

export type { DownloadPowerPolicy };

export interface EffectiveDownloadPowerConfig extends DownloadPowerPolicy {
  allowMetered: boolean;
}

export const readDownloadPowerPolicy = (
  settings?: Partial<Settings>,
): EffectiveDownloadPowerConfig => {
  const source = (settings ?? readStoredSettings()) as Partial<Settings>;
  const wifiOnly =
    typeof source.downloadWifiOnly === "boolean"
      ? source.downloadWifiOnly
      : true;
  const requireCharging =
    typeof source.downloadOnlyWhileCharging === "boolean"
      ? source.downloadOnlyWhileCharging
      : false;
  const requireBatteryNotLow =
    typeof source.downloadPauseOnLowBattery === "boolean"
      ? source.downloadPauseOnLowBattery
      : true;
  const pauseOnPowerSave =
    typeof source.downloadPauseInPowerSaveMode === "boolean"
      ? source.downloadPauseInPowerSaveMode
      : true;
  const powerSavingMode =
    typeof source.downloadPowerSavingMode === "boolean"
      ? source.downloadPowerSavingMode
      : true;

  return {
    allowMetered: !wifiOnly,
    requireCharging,
    requireBatteryNotLow,
    pauseOnPowerSave,
    powerSavingMode,
  };
};

export const powerSavingRetryPolicy = (
  base: DownloadRetryPolicy,
  powerSavingMode: boolean,
): DownloadRetryPolicy => {
  if (!powerSavingMode) return base;
  return {
    ...base,
    delaysMs: [...DOWNLOAD_POWER_SAVING_RETRY_DELAYS_MS],
    intervalMs: Math.max(
      base.intervalMs,
      DOWNLOAD_POWER_SAVING_RETRY_INTERVAL_MS,
    ),
  };
};

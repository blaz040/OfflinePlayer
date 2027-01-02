package expo.modules.backgrounddownloader

import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import androidx.core.app.ServiceCompat

/**
 * Keeps the process alive for the downloads, and shows them, before Android 14: from there on
 * [DownloadJobService] does. What runs is up to [DownloadRuntime].
 */
class DownloadService : Service() {
  private val runtime by lazy { DownloadRuntime.of(this) }
  private val notification by lazy { DownloadNotification(this) }
  private val foreground = ForegroundPromotion(
    promote = ::startForegroundSafely,
    demote = { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE) }
  )
  private var wakeLock: PowerManager.WakeLock? = null

  private val kept = object : ServiceKeeper.Service {
    override fun show(need: ServiceNeed) {
      keepAwake(need.needsAwake)
      notification.update(need.shown)?.let {
        getSystemService(NotificationManager::class.java).notify(DownloadNotification.ID, it)
      }
    }

    override fun stop() {
      keepAwake(false)
      foreground.leave()
      stopSelf()
    }
  }

  override fun onCreate() {
    super.onCreate()
    wakeLock = getSystemService(PowerManager::class.java)
      ?.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, WAKE_LOCK_TAG)
      ?.apply { setReferenceCounted(false) }
  }

  override fun onBind(intent: Intent?): IBinder? = null

  override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
    // Nothing may come before this, see ForegroundPromotion. Where the promotion is not
    // allowed (from the background, on Android 12 and later) startForeground() throws, and the
    // system counts the start as answered before it does.
    val promoted = foreground.onStartCommand()
    runtime.onServiceStarted(kept, promoted)
    // Killed for its memory, the process comes back and goes on with the queue on disk.
    return START_STICKY
  }

  override fun onDestroy() {
    runtime.onServiceDestroyed(kept)
    keepAwake(false)
    super.onDestroy()
  }

  /** @return false when the system refused */
  private fun startForegroundSafely(): Boolean = try {
    startForeground(DownloadNotification.ID, notification.current())
    true
  } catch (e: Exception) {
    Log.e(TAG, "Failed to start foreground service", e)
    false
  }

  /** Finite safety timeout refreshed while downloads need the CPU awake. */
  @Synchronized
  private fun keepAwake(needed: Boolean) {
    val lock = wakeLock ?: return
    if (needed) {
      lock.acquire(WAKE_LOCK_TIMEOUT_MS)
    } else if (lock.isHeld) {
      lock.release()
    }
  }

  private companion object {
    const val TAG = "DownloadService"
    const val WAKE_LOCK_TAG = "Streamyfin::DownloadWakeLock"
    const val WAKE_LOCK_TIMEOUT_MS = 30L * 60L * 1000L
  }
}

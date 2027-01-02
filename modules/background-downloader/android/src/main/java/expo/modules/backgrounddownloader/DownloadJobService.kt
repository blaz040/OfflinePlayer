package expo.modules.backgrounddownloader

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import android.os.PersistableBundle
import android.util.Log
import androidx.annotation.RequiresApi

/**
 * What [DownloadService] is before Android 14: keeps the process alive for the downloads and shows
 * them. A user-initiated data transfer job is not held to the 6 hours a day of a dataSync service.
 *
 * The system keeps the device awake while it runs, so a queue in a long wait gives it back, see
 * [ServiceKeeper.Service.handBack]. The system stops it when its network goes, and starts it
 * again once the network is back, in a new process if need be, also after a reboot.
 */
@RequiresApi(Build.VERSION_CODES.UPSIDE_DOWN_CAKE)
class DownloadJobService : JobService() {
  private val runtime by lazy { DownloadRuntime.of(this) }
  private val notification by lazy { DownloadNotification(this) }
  private var run: Run? = null

  /**
   * One run of the job. It holds on to its parameters: Android 16 stops a job whose parameters
   * were garbage collected.
   */
  private inner class Run(private val params: JobParameters) : ServiceKeeper.Service {
    override val constraints = JobConstraints(
      allowsMetered = params.extras.getBoolean(ALLOWS_METERED, true),
      requiresCharging = params.extras.getBoolean(REQUIRES_CHARGING, false),
      requiresBatteryNotLow = params.extras.getBoolean(REQUIRES_BATTERY_NOT_LOW, false)
    )
    override val allowsMetered get() = constraints.allowsMetered

    /** The system holds the wake lock, whatever is needed. */
    override fun show(need: ServiceNeed) {
      notification.update(need.shown)?.let {
        setNotification(params, DownloadNotification.ID, it, JOB_END_NOTIFICATION_POLICY_REMOVE)
      }
    }

    override fun stop() = jobFinished(params, false)

    /**
     * The system starts it again after [BACKOFF_MS], then twice, three times that, and so on. At
     * the earliest: it does not wake the device up for it.
     */
    override fun handBack(): Boolean {
      Log.i(TAG, "Given back to the system until the downloads can go on")
      jobFinished(params, true)
      return true
    }
  }

  override fun onStartJob(params: JobParameters): Boolean {
    // Owed within seconds of each start, so before anything that reads the disk.
    setNotification(
      params, DownloadNotification.ID, notification.current(), JOB_END_NOTIFICATION_POLICY_REMOVE
    )
    val started = Run(params)
    run = started
    runtime.onServiceStarted(started, promoted = true)
    return true
  }

  /** @return whether the system has to start the job again. */
  override fun onStopJob(params: JobParameters): Boolean {
    Log.i(TAG, "Stopped by the system, reason ${params.stopReason}")
    val stopped = run ?: return false
    run = null
    val cause = when (params.stopReason) {
      JobParameters.STOP_REASON_CANCELLED_BY_APP -> StopCause.REPLACED
      JobParameters.STOP_REASON_CONSTRAINT_CONNECTIVITY -> StopCause.LOST_NETWORK
      JobParameters.STOP_REASON_CONSTRAINT_CHARGING,
      JobParameters.STOP_REASON_CONSTRAINT_BATTERY_NOT_LOW -> StopCause.OTHER
      else -> StopCause.OTHER
    }
    return runtime.onJobStopped(stopped, cause)
  }

  internal companion object {
    private const val TAG = "DownloadJobService"

    /** Apart from the jobs of the libraries, which number theirs as they like. */
    private const val NAMESPACE = "downloads"
    private const val JOB_ID = 1
    private const val ALLOWS_METERED = "allowsMetered"
    private const val REQUIRES_CHARGING = "requiresCharging"
    private const val REQUIRES_BATTERY_NOT_LOW = "requiresBatteryNotLow"

    /** The interval of the queue: the first tries of the system are no closer than its own. */
    private const val BACKOFF_MS = 60_000L
    private const val POWER_BACKOFF_MS = 300_000L

    /**
     * Replaces the job that is there: the system then stops it and starts this one after it.
     *
     * @return false when the system refused, as it may while the app is in the background. The job
     * that was there is then left as it was.
     */
    fun schedule(context: Context, allowsMetered: Boolean): Boolean =
      schedule(context, JobConstraints(allowsMetered = allowsMetered))

    fun schedule(context: Context, constraints: JobConstraints): Boolean {
      val hasPowerConstraint = constraints.requiresCharging || constraints.requiresBatteryNotLow
      val builder = JobInfo.Builder(JOB_ID, ComponentName(context, DownloadJobService::class.java))
        .setRequiredNetwork(network(constraints.allowsMetered))
        .setPersisted(true)
        // For the process that the system starts by itself.
        .setExtras(PersistableBundle().apply {
          putBoolean(ALLOWS_METERED, constraints.allowsMetered)
          putBoolean(REQUIRES_CHARGING, constraints.requiresCharging)
          putBoolean(REQUIRES_BATTERY_NOT_LOW, constraints.requiresBatteryNotLow)
        })
      // Android 14+ forbids combining setUserInitiated(true) with charging or battery constraints.
      if (hasPowerConstraint) {
        builder
          .setRequiresCharging(constraints.requiresCharging)
          .setRequiresBatteryNotLow(constraints.requiresBatteryNotLow)
          .setBackoffCriteria(POWER_BACKOFF_MS, JobInfo.BACKOFF_POLICY_EXPONENTIAL)
      } else {
        builder
          .setUserInitiated(true)
          // A job given back counts as a failure, and so does every third stop by the system. The
          // default doubles the wait each time: after a night without its server, or a long queue
          // on a poor Wi-Fi, it would be hours.
          .setBackoffCriteria(BACKOFF_MS, JobInfo.BACKOFF_POLICY_LINEAR)
      }
      val job = builder.build()
      return try {
        (scheduler(context).schedule(job) == JobScheduler.RESULT_SUCCESS).also {
          if (!it) Log.w(TAG, "The system does not take the downloads now")
        }
      } catch (e: RuntimeException) {
        Log.e(TAG, "Cannot schedule the downloads", e)
        false
      }
    }

    /** For a job that does not run yet. One that runs ends by itself, see [Run.stop]. */
    fun cancel(context: Context) = scheduler(context).cancel(JOB_ID)

    /** A job that runs counts as well. */
    fun isPending(context: Context): Boolean = scheduler(context).getPendingJob(JOB_ID) != null

    /** Whether the system takes no such job from the app at all, rather than not right now. */
    fun isBarred(context: Context): Boolean =
      !context.getSystemService(JobScheduler::class.java).canRunUserInitiatedJobs()

    private fun scheduler(context: Context): JobScheduler =
      context.getSystemService(JobScheduler::class.java).forNamespace(NAMESPACE)

    /**
     * Not setRequiredNetworkType(), which asks for a VALIDATED network: a home server is reached
     * on one without internet. A VPN is refused unless told otherwise, and may be the way to that
     * server.
     */
    private fun network(allowsMetered: Boolean): NetworkRequest = NetworkRequest.Builder()
      .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
      .removeCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
      .apply {
        if (!allowsMetered) addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
      }
      .build()
  }
}

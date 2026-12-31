package app.harbor.android.data

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.os.Build
import android.os.SystemClock
import app.harbor.android.HarborApp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** One persisted job keeps the queue running across process exit and device restart. */
class DownloadJobService : JobService() {
    internal class Session(val params: JobParameters) {
        lateinit var job: Job
        private val startedAt = SystemClock.elapsedRealtime()
        @Volatile var timedOut = false
            private set
        private var transfer: DownloadTransfer? = null
        private var stopped = false

        @Synchronized
        fun attach(run: DownloadTransfer) {
            if (stopped) run.cancel() else transfer = run
        }

        @Synchronized
        fun detach(run: DownloadTransfer) {
            if (transfer === run) transfer = null
        }

        @Synchronized
        fun stop(parameters: JobParameters) {
            timedOut = if (Build.VERSION.SDK_INT >= 31) parameters.stopReason == JobParameters.STOP_REASON_TIMEOUT
            else SystemClock.elapsedRealtime() - startedAt >= 9 * 60_000
            stopped = true
            transfer?.cancel()
            job.cancel()
        }
    }

    override fun onStartJob(params: JobParameters): Boolean {
        val session = Session(params)
        synchronized(schedulerLock) { running = session }
        session.job = CoroutineScope(Dispatchers.IO).launch {
            val context = applicationContext
            try {
                val repository = (application as HarborApp).repository
                writer.withLock { Downloads.runQueue(context, repository, session) }
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                // Leave the persisted queue intact if a disk or framework operation failed.
            } finally {
                synchronized(Downloads) {
                    val retry = try {
                        Downloads.hasWork(context)
                    } catch (_: Exception) {
                        true
                    }
                    synchronized(schedulerLock) {
                        if (running === session) {
                            jobFinished(params, retry)
                            running = null
                        }
                    }
                }
            }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        val session = synchronized(schedulerLock) {
            running?.takeIf { it.params.jobId == params.jobId }?.also { running = null }
        }
        session?.stop(params)
        return true
    }

    companion object {
        private const val JOB_ID = 0x48415242
        private val schedulerLock = Any()
        private val writer = Mutex()
        private var running: Session? = null

        internal fun schedule(context: Context, keepPending: Boolean = false): Boolean = synchronized(schedulerLock) {
            if (running != null) return true
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (keepPending && scheduler.getPendingJob(JOB_ID) != null) return true
            val info = JobInfo.Builder(JOB_ID, ComponentName(context, DownloadJobService::class.java))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setPersisted(true)
                .setBackoffCriteria(10_000, JobInfo.BACKOFF_POLICY_LINEAR)
                .build()
            scheduler.schedule(info) == JobScheduler.RESULT_SUCCESS
        }
    }
}

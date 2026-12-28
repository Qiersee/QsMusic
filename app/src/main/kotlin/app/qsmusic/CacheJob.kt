package app.qsmusic

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import app.qsmusic.core.data.di.AppScope
import app.qsmusic.core.data.offline.CacheCare
import dagger.hilt.android.AndroidEntryPoint
import javax.inject.Inject
import kotlinx.coroutines.*

@AndroidEntryPoint
class CacheJob : JobService() {
    @Inject lateinit var care: CacheCare
    @Inject @AppScope lateinit var scope: CoroutineScope
    private var work: Job? = null

    override fun onStartJob(params: JobParameters): Boolean {
        work = scope.launch {
            try { care.automatic() }
            finally { if (isActive) jobFinished(params, false) }
        }
        return true
    }

    override fun onStopJob(params: JobParameters): Boolean {
        work?.cancel()
        return true
    }

    companion object {
        private const val ID = 3902
        fun schedule(context: Context) {
            // Foreground maintenance is also available on devices that reject periodic jobs.
            runCatching {
                val scheduler = context.getSystemService(JobScheduler::class.java)
                if (scheduler.getPendingJob(ID) == null) {
                    scheduler.schedule(JobInfo.Builder(ID, ComponentName(context, CacheJob::class.java))
                        .setPeriodic(86_400_000L, 14_400_000L)
                        .setRequiresBatteryNotLow(true)
                        .setPersisted(true)
                        .build())
                }
            }
        }
    }
}

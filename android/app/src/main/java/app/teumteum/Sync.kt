package app.teumteum

import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.ComponentName
import android.content.Context
import android.util.Log
import java.net.HttpURLConnection
import java.net.URL
import kotlin.concurrent.thread

/** 저장소에서 새 팁 목록을 내려받는다. 바뀐 것이 없으면 서버가 304로 답해 데이터를 거의 쓰지 않는다. */
object Sync {
    enum class Result { UPDATED, SAME, FAILED }

    private const val MAX_BYTES = 1_000_000

    @Synchronized
    fun run(context: Context, address: String = BuildConfig.TIPS_URL): Result {
        val prefs = Prefs(context)
        val connection = try {
            URL(address).openConnection() as HttpURLConnection
        } catch (e: Exception) {
            return Result.FAILED
        }
        return try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            prefs.etag?.let { connection.setRequestProperty("If-None-Match", it) }
            when (connection.responseCode) {
                304 -> Result.SAME
                200 -> {
                    val bytes = connection.inputStream.use { it.readNBytesCompat(MAX_BYTES + 1) }
                    require(bytes.size <= MAX_BYTES) { "파일이 너무 큼" }
                    val before = Tips.load(context).updatedAt
                    Tips.save(context, String(bytes))
                    prefs.etag = connection.getHeaderField("ETag")
                    if (Tips.load(context).updatedAt == before) Result.SAME else Result.UPDATED
                }
                else -> Result.FAILED
            }.also { if (it != Result.FAILED) prefs.lastSyncAt = System.currentTimeMillis() }
        } catch (e: Exception) {
            Log.w("teumteum", "팁을 받지 못함", e)
            Result.FAILED
        } finally {
            connection.disconnect()
        }
    }

    private fun java.io.InputStream.readNBytesCompat(limit: Int): ByteArray {
        val out = java.io.ByteArrayOutputStream()
        val buffer = ByteArray(16 * 1024)
        while (out.size() < limit) {
            val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
            if (n < 0) break
            out.write(buffer, 0, n)
        }
        return out.toByteArray()
    }
}

/** 12시간마다 한 번, 인터넷이 될 때 실행된다. */
class SyncJob : JobService() {
    override fun onStartJob(params: JobParameters): Boolean {
        ScreenService.refresh(this) // 서비스가 꺼져 있었다면 다시 켠다
        thread {
            val result = Sync.run(applicationContext)
            jobFinished(params, result == Sync.Result.FAILED)
        }
        return true
    }

    override fun onStopJob(params: JobParameters) = true

    companion object {
        private const val ID = 1

        fun schedule(context: Context) {
            val scheduler = context.getSystemService(JobScheduler::class.java)
            if (scheduler.getPendingJob(ID) != null) return
            scheduler.schedule(
                JobInfo.Builder(ID, ComponentName(context, SyncJob::class.java))
                    .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                    .setPeriodic(12 * 60 * 60 * 1000L)
                    .setPersisted(true)
                    .build())
        }
    }
}

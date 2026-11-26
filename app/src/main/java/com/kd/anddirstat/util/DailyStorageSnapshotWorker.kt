package com.kd.anddirstat.util

import android.content.Context
import android.os.Environment
import android.os.StatFs
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Daily snapshot without a full phone scan: device used/total comes from StatFs.
 * Scheduled by [scheduleDailySnapshot].
 */
class DailyStorageSnapshotWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        try {
            val totalBytes: Long
            val usedBytes: Long
            try {
                val path = Environment.getExternalStorageDirectory()
                val stat = StatFs(path.path)
                totalBytes = stat.blockCountLong * stat.blockSizeLong
                val available = stat.availableBlocksLong * stat.blockSizeLong
                usedBytes = (totalBytes - available).coerceAtLeast(0L)
            } catch (_: Exception) {
                return@withContext Result.retry()
            }

            StorageTrendManager.recordSnapshot(applicationContext, usedBytes, totalBytes)
            Result.success()
        } catch (_: Exception) {
            Result.retry()
        }
    }
}

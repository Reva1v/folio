package app.folio.exact

import android.app.ActivityManager
import android.app.ApplicationExitInfo
import android.content.Context
import android.system.OsConstants
import android.util.Log
import kotlinx.coroutines.delay

/** Whether Android ended the engine process [pid] because memory ran out. */
internal suspend fun endedForMemory(context: Context, pid: Int): Boolean {
    val activities = context.getSystemService(ActivityManager::class.java)
    // The record appears a moment after the process is gone.
    repeat(20) {
        val exit = activities.getHistoricalProcessExitReasons(context.packageName, pid, 1).firstOrNull()
        if (exit != null) {
            Log.w("Exact", "engine process ended: $exit")
            return exit.reason == ApplicationExitInfo.REASON_LOW_MEMORY ||
                exit.reason == ApplicationExitInfo.REASON_EXCESSIVE_RESOURCE_USAGE ||
                // Phones whose low memory killer does not report itself.
                exit.reason == ApplicationExitInfo.REASON_SIGNALED && exit.status == OsConstants.SIGKILL ||
                exit.description?.contains("OutOfMemory") == true
        }
        delay(100)
    }
    return false
}

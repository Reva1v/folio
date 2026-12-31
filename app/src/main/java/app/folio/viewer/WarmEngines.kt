package app.folio.viewer

import android.app.ActivityManager
import android.content.ComponentCallbacks2
import android.content.Context
import android.content.res.Configuration
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.lifecycleScope
import androidx.pdf.PdfSandboxHandle
import androidx.pdf.SandboxedPdfLoader
import app.folio.viewer.web.SpareWeb
import kotlinx.coroutines.Job
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Has the engines of both kinds of viewer running while the library is on the screen, so that a tap only opens a file.
 * They wait without using the processor, and are let go as soon as the app is out of sight.
 */
class WarmEngines(private val activity: ComponentActivity) : DefaultLifecycleObserver {
    private var waking: Job? = null
    private var pdf: PdfSandboxHandle? = null

    init {
        if (!activity.getSystemService(ActivityManager::class.java).isLowRamDevice) {
            activity.lifecycle.addObserver(this)
            LetGo.watch(activity.applicationContext)
        }
    }

    override fun onStart(owner: LifecycleOwner) {
        waking = owner.lifecycleScope.launch {
            // The library itself comes first
            delay(1_000)
            pdf = SandboxedPdfLoader.startInitialization(activity.applicationContext)
            delay(500)
            SpareWeb.wake(activity.applicationContext) { ready ->
                // Its last part needs the main thread: between two touches, not during one
                Looper.myQueue().addIdleHandler {
                    if (waking?.isActive == true) ready()
                    false
                }
            }
            // Holds the job, by which the idle handler sees that the library is still there
            awaitCancellation()
        }
    }

    override fun onStop(owner: LifecycleOwner) {
        waking?.cancel()
        pdf?.close()
        pdf = null
    }

    /** The spare web view outlives the library while a file is open, but not the app's time on the screen. */
    private object LetGo : ComponentCallbacks2 {
        private var watching = false

        fun watch(context: Context) {
            if (!watching) context.registerComponentCallbacks(this)
            watching = true
        }

        override fun onTrimMemory(level: Int) {
            if (level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN) SpareWeb.drop()
        }

        override fun onConfigurationChanged(newConfig: Configuration) = Unit

        @Deprecated("Deprecated in Java")
        override fun onLowMemory() = SpareWeb.drop()
    }
}

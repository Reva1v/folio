package app.folio

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.folio.exact.preview.Previewer
import app.folio.library.LibraryModel
import app.folio.library.LibraryScreen
import app.folio.ui.FolioTheme
import app.folio.viewer.ViewerActivity
import app.folio.viewer.WarmEngines
import app.folio.viewer.printPdf
import app.folio.viewer.shareFile

class MainActivity : ComponentActivity() {
    private val model by viewModels<LibraryModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        if (savedInstanceState == null) follow(intent)
        WarmEngines(this)
        setContent {
            val state by model.state.collectAsStateWithLifecycle()
            val settings = state.settings ?: return@setContent
            FolioTheme(settings.look, settings.accent) {
                LibraryScreen(
                    state, settings, model, onAccess = ::askForAccess,
                    onOpen = { startActivity(Intent(this, ViewerActivity::class.java).setData(it.uri)) },
                    onShare = { shareFile(it.uri, it.name) }, onPrint = { printPdf(it.uri, it.name) },
                )
            }
        }
    }

    // Previews of Office files are drawn only while the library is in front.
    override fun onStart() {
        super.onStart()
        Previewer.allow()
    }

    override fun onStop() {
        super.onStop()
        Previewer.pause()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        follow(intent)
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
    }

    private fun follow(intent: Intent) {
        intent.getStringExtra(FOLDER)?.let(model::showFolder)
    }

    private fun askForAccess() {
        val ours = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
        runCatching { startActivity(ours) }
            .onFailure { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }

    companion object {
        private const val FOLDER = "folder"

        /** Opens the library at a folder. */
        fun folder(context: Context, path: String): Intent = Intent(context, MainActivity::class.java).putExtra(FOLDER, path)
    }
}

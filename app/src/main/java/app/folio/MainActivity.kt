package app.folio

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
import app.folio.library.LibraryModel
import app.folio.library.LibraryScreen
import app.folio.ui.FolioTheme
import app.folio.viewer.ViewerActivity
import app.folio.viewer.shareFile

class MainActivity : ComponentActivity() {
    private val model by viewModels<LibraryModel>()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(SystemBarStyle.dark(0), SystemBarStyle.dark(0))
        super.onCreate(savedInstanceState)
        setContent {
            FolioTheme {
                val state by model.state.collectAsStateWithLifecycle()
                LibraryScreen(
                    state, model, onAccess = ::askForAccess,
                    onOpen = { startActivity(Intent(this, ViewerActivity::class.java).setData(it.uri)) },
                    onShare = { shareFile(it.uri, it.name) },
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        model.refresh()
    }

    private fun askForAccess() {
        val ours = Intent(Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION, Uri.parse("package:$packageName"))
        runCatching { startActivity(ours) }
            .onFailure { startActivity(Intent(Settings.ACTION_MANAGE_ALL_FILES_ACCESS_PERMISSION)) }
    }
}

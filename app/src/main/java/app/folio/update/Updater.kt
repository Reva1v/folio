package app.folio.update

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.ServiceConnection
import android.content.pm.ApplicationInfo
import android.content.pm.PackageInstaller
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import androidx.core.content.IntentCompat
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.folio.R
import app.folio.edit.EditSession
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import java.io.File
import kotlin.coroutines.resume
import kotlin.math.abs

private val Context.updates by preferencesDataStore("updates")

/** The debug build is another app to the system, and a release could not replace it. */
fun updatesOffered(context: Context) = context.applicationInfo.flags and ApplicationInfo.FLAG_DEBUGGABLE == 0

enum class Phase { IDLE, LOADING, INSTALLING, CONFIRMING }

/** Something to say in words; [argument] fills the text's place for one. */
data class Note(val text: Int, val argument: String? = null)

/** What the library and the settings show. */
data class UpdateState(
    val auto: Boolean = true,
    /** A release newer than the installed app, if one is known. */
    val release: Release? = null,
    /** «Позже» was pressed for this very version. */
    val postponed: Boolean = false,
    /** Its APK is downloaded. */
    val ready: Boolean = false,
    val phase: Phase = Phase.IDLE,
    val done: Long = 0,
    val checking: Boolean = false,
    val note: Note? = null,
    /** The system's window that waits to be shown. */
    val confirm: Intent? = null,
    val askPermission: Boolean = false,
)

/**
 * Updates as the app's process sees them: settings, what is known of the latest release, the talk with the :update
 * process and the installing. One for the process, so that a download goes on whatever screen is shown. No network here.
 */
class Updater private constructor(private val app: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    val installed: String = app.packageManager.getPackageInfo(app.packageName, 0).versionName.orEmpty()
    private val version = Version.of(installed) ?: Version(0, 0, 0)

    private val live = MutableStateFlow(UpdateState())

    val state = combine(app.updates.data, live) { stored, now ->
        val release = newer(stored)
        now.copy(
            auto = stored[AUTO] ?: true,
            release = release,
            postponed = release != null && stored[POSTPONED] == release.version.toString(),
            ready = release != null && apk(release).length() == release.size,
        )
    }.stateIn(scope, SharingStarted.Eagerly, UpdateState())

    /** «Обновить» was pressed: install as soon as the file is here, if the user is still looking. */
    private var wanted = false
    private var cancelled = false
    private var visible = false
    private var session = -1
    private var installing: Job? = null
    private var connection: ServiceConnection? = null

    private fun newer(stored: Preferences) = stored[RELEASE]?.let(::parseRelease)?.takeIf { it.version > version }
    private suspend fun release() = newer(app.updates.data.first())
    private fun folder() = File(app.cacheDir, FOLDER)
    private fun apk(release: Release) = File(folder(), release.file)

    private fun say(text: Int?, argument: String? = null) = live.update { it.copy(note = text?.let { t -> Note(t, argument) }) }
    private fun idle(text: Int? = null) {
        wanted = false
        live.update { it.copy(phase = Phase.IDLE, done = 0, confirm = null, note = text?.let(::Note)) }
    }

    // The screen

    fun resumed() {
        visible = true
        // A download may be running that an earlier process of the app has started
        if (connection == null) attach()
        scope.launch {
            val stored = app.updates.data.first()
            tidy(stored)
            val auto = stored[AUTO] ?: true
            if (auto && abs(System.currentTimeMillis() - (stored[CHECKED] ?: 0)) >= DAY) check(manual = false)
        }
    }

    fun paused() {
        visible = false
        if (live.value.phase != Phase.LOADING) detach()
    }

    /** The version of an update this app has installed, once. */
    suspend fun justUpdated(): String? {
        val to = app.updates.data.first()[INSTALLING] ?: return null
        if (to != installed) return null
        app.updates.edit { it.remove(INSTALLING) }
        return to
    }

    /** Lets go of a release that is installed by now, and of its files. */
    private suspend fun tidy(stored: Preferences) {
        if (stored[RELEASE] != null && newer(stored) != null || live.value.phase != Phase.IDLE) return
        if (stored[RELEASE] != null) app.updates.edit { it.remove(RELEASE) }
        withContext(Dispatchers.IO) { folder().listFiles()?.forEach { it.delete() } }
    }

    fun setAuto(on: Boolean) {
        scope.launch { app.updates.edit { it[AUTO] = on } }
    }

    fun later() {
        scope.launch {
            val release = release() ?: return@launch
            say(null)
            app.updates.edit { it[POSTPONED] = release.version.toString() }
        }
    }

    // Checking

    /** Silent unless [manual]. */
    fun check(manual: Boolean) {
        if (live.value.checking) return
        live.update { it.copy(checking = true, note = if (manual) null else it.note) }
        scope.launch {
            val answer = withTimeoutOrNull(70_000) { ask() }
            val problem = if (answer == null) Problem.NETWORK.name else answer.getString(KEY_PROBLEM)
            val raw = answer?.getString(KEY_ANSWER)
            val release = raw?.let(::parseRelease)
            app.updates.edit {
                it[CHECKED] = System.currentTimeMillis()
                if (problem == null) {
                    if (release != null) it[RELEASE] = raw else it.remove(RELEASE)
                }
            }
            live.update { it.copy(checking = false) }
            if (!manual) return@launch
            when {
                problem != null -> say(textOf(problem))
                release == null || release.version <= version -> say(R.string.update_latest)
                release.url == null -> say(R.string.update_no_apk, release.version.toString())
            }
        }
    }

    /** One question to the service; null when its process is gone before it answers. */
    private suspend fun ask(): Bundle? = suspendCancellableCoroutine { waiting ->
        var bound: ServiceConnection? = null
        fun release() {
            bound?.let { runCatching { app.unbindService(it) } }
            bound = null
        }
        fun end(answer: Bundle?) {
            if (!waiting.isActive) return
            release()
            waiting.resume(answer)
        }
        val reply = Messenger(Handler(Looper.getMainLooper()) { message ->
            if (message.what == MSG_CHECKED) end(message.data)
            true
        })
        val connection = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                val sent = runCatching { Messenger(binder).send(Message.obtain(null, MSG_CHECK).also { it.replyTo = reply }) }
                if (sent.isFailure) end(null)
            }

            override fun onServiceDisconnected(name: ComponentName) = end(null)
        }
        bound = connection
        waiting.invokeOnCancellation { release() }
        if (!app.bindService(service(), connection, Context.BIND_AUTO_CREATE)) end(null)
    }

    // Downloading

    private fun service() = Intent(app, UpdateService::class.java)

    private val progress = Messenger(Handler(Looper.getMainLooper()) { message ->
        if (message.what == MSG_STATE) heard(message.data)
        true
    })

    private fun heard(data: Bundle) {
        when (data.getInt(KEY_STATE)) {
            STATE_LOADING -> if (!cancelled) live.update { it.copy(phase = Phase.LOADING, done = data.getLong(KEY_DONE)) }
            STATE_DONE -> {
                val go = wanted && visible
                if (live.value.phase == Phase.LOADING) idle()
                detach()
                if (go) install()
            }
            STATE_FAILED -> {
                idle(data.getString(KEY_PROBLEM)?.let(::textOf))
                detach()
            }
        }
    }

    /** Listens to a download that is running; binds to nothing when none is. */
    private fun attach() {
        detach()
        val listening = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName, binder: IBinder) {
                runCatching { Messenger(binder).send(Message.obtain(null, MSG_WATCH).also { it.replyTo = progress }) }
            }

            override fun onServiceDisconnected(name: ComponentName) {
                if (live.value.phase == Phase.LOADING) idle(R.string.update_problem_interrupted)
            }
        }
        connection = listening
        app.bindService(service(), listening, 0)
    }

    private fun detach() {
        connection?.let { runCatching { app.unbindService(it) } }
        connection = null
    }

    /** «Обновить» and «Установить». */
    fun update() {
        wanted = true
        install()
    }

    private fun download(raw: String) {
        cancelled = false
        live.update { it.copy(phase = Phase.LOADING, done = 0, note = null) }
        val start = service().setAction(ACTION_DOWNLOAD).putExtra(KEY_ANSWER, raw).putExtra(KEY_WATCHER, progress)
        if (runCatching { app.startForegroundService(start) }.isFailure) return idle(R.string.update_problem_interrupted)
        attach()
    }

    fun cancel() {
        cancelled = true
        runCatching { app.startService(service().setAction(ACTION_CANCEL)) }
        idle()
        detach()
    }

    // Installing

    /** Downloads first when the file is not here yet. */
    private fun install() {
        if (live.value.phase == Phase.LOADING || installing?.isActive == true) return
        installing = scope.launch {
            val stored = app.updates.data.first()
            val release = newer(stored) ?: return@launch
            when {
                release.url == null -> return@launch idle(R.string.update_no_apk_here)
                release.sha256 == null -> return@launch idle(R.string.update_no_digest)
                apk(release).length() != release.size -> return@launch download(stored[RELEASE]!!)
            }
            // The system ends the app while it is replaced
            if (EditSession.unsaved) return@launch idle(R.string.update_finish_editing)
            if (!app.packageManager.canRequestPackageInstalls()) {
                live.update { it.copy(askPermission = true, note = null) }
                return@launch
            }
            live.update { it.copy(phase = Phase.INSTALLING, note = null, confirm = null) }
            // No session is ours until the new one is committed: the old ones report their end meanwhile
            session = NONE
            val written = withContext(Dispatchers.IO) { runCatching { Installation.write(app, apk(release), release) } }
            val id = written.getOrElse { problem ->
                val refused = problem as? Refused
                if (refused != null) apk(release).delete()
                return@launch idle(refused?.text ?: R.string.update_failed)
            }
            if (EditSession.unsaved) {
                Installation.abandon(app, id)
                return@launch idle(R.string.update_finish_editing)
            }
            app.updates.edit { it[INSTALLING] = release.version.toString() }
            session = id
            wanted = false
            runCatching { Installation.commit(app, id) }.onFailure { idle(R.string.update_failed) }
        }
    }

    /** The screen has sent the user to «install unknown apps». */
    fun permissionAsked() = live.update { it.copy(askPermission = false) }

    fun permissionAnswered() {
        if (app.packageManager.canRequestPackageInstalls()) install() else idle(R.string.update_need_permission)
    }

    /** The window to show the user, or null when now is no time for it. */
    fun takeConfirm(): Intent? {
        val window = live.value.confirm ?: return null
        if (EditSession.unsaved) {
            idle(R.string.update_finish_editing)
            return null
        }
        live.update { it.copy(confirm = null) }
        return window
    }

    /** What the installer says about our session. */
    fun installStatus(intent: Intent) {
        val id = intent.getIntExtra(PackageInstaller.EXTRA_SESSION_ID, -1)
        // Sessions abandoned before this one report too
        if (session != -1 && id != session) return
        when (val status = intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                val window = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_INTENT, Intent::class.java)
                live.update { it.copy(phase = Phase.CONFIRMING, confirm = window) }
            }
            PackageInstaller.STATUS_SUCCESS -> idle()
            else -> {
                idle(Installation.textOf(status))
                scope.launch {
                    app.updates.edit { it.remove(INSTALLING) }
                    // A profile the system does not accept is no reason to stay on the old version
                    if (status == PackageInstaller.STATUS_FAILURE_INVALID && dropProfile()) update()
                }
            }
        }
    }

    /** True when there was one to drop, so the install is tried again only once. */
    private suspend fun dropProfile(): Boolean {
        val release = release() ?: return false
        return Installation.profileOf(apk(release), release).delete()
    }

    private fun textOf(problem: String) = when (Problem.entries.find { it.name == problem }) {
        Problem.NETWORK -> R.string.update_problem_network
        Problem.RATE_LIMIT -> R.string.update_problem_limit
        Problem.SERVER -> R.string.update_problem_server
        Problem.ADDRESS -> R.string.update_problem_address
        Problem.SPACE -> R.string.update_problem_space
        Problem.BROKEN -> R.string.update_problem_broken
        Problem.INTERRUPTED -> R.string.update_problem_interrupted
        Problem.ANSWER, null -> R.string.update_problem_answer
    }

    companion object {
        private val AUTO = booleanPreferencesKey("auto")
        private val CHECKED = longPreferencesKey("checked")
        private val RELEASE = stringPreferencesKey("release")
        private val POSTPONED = stringPreferencesKey("postponed")
        private val INSTALLING = stringPreferencesKey("installing")
        private const val DAY = 24L * 60 * 60 * 1000
        private const val NONE = -2

        @Volatile private var instance: Updater? = null

        fun of(context: Context): Updater =
            instance ?: synchronized(this) { instance ?: Updater(context.applicationContext).also { instance = it } }
    }
}

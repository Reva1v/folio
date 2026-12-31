package app.folio.update

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Message
import android.os.Messenger
import android.os.RemoteException
import android.os.SystemClock
import app.folio.MainActivity
import app.folio.R
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

/**
 * The network side of updates, in the process :update, which opens no documents. It asks GitHub for the latest release
 * and downloads its APK; installing is the app's business. It keeps no settings: the app's process owns them.
 */
class UpdateService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private val watchers = mutableSetOf<Messenger>()
    private var state = state(STATE_IDLE)
    private var cancel: AtomicBoolean? = null
    private var loading: String? = null
    private var newest = 0

    private val inbox = Messenger(Handler(Looper.getMainLooper()) { message ->
        val from = message.replyTo
        when (message.what) {
            MSG_CHECK -> if (from != null) checks.execute { send(from, MSG_CHECKED, check()) }
            MSG_WATCH -> if (from != null) {
                watchers += from
                send(from, MSG_STATE, state)
            }
        }
        true
    })

    override fun onBind(intent: Intent): IBinder = inbox.binder

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        newest = startId
        @Suppress("DEPRECATION")
        intent?.getParcelableExtra<Messenger>(KEY_WATCHER)?.let { watchers += it }
        when (intent?.action) {
            ACTION_DOWNLOAD -> download(intent.getStringExtra(KEY_ANSWER)?.let(::parseRelease))
            ACTION_CANCEL -> {
                cancel?.set(true)
                if (loading == null) stopSelf(startId)
            }
            else -> stopSelf(startId)
        }
        return START_NOT_STICKY
    }

    /** Android 15 ends a data transfer that runs for hours; what is on disk is continued next time. */
    override fun onTimeout(startId: Int, fgsType: Int) {
        cancel?.set(true)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun send(to: Messenger, what: Int, data: Bundle) {
        try {
            to.send(Message.obtain(null, what).also { it.data = data })
        } catch (_: RemoteException) {
            main.post { watchers -= to }
        }
    }

    private fun tell(now: Bundle) {
        state = now
        watchers.toList().forEach { send(it, MSG_STATE, now) }
    }

    private fun state(state: Int, version: String? = null, done: Long = 0, total: Long = 0, problem: Problem? = null) = Bundle().apply {
        putInt(KEY_STATE, state)
        putString(KEY_VERSION, version)
        putLong(KEY_DONE, done)
        putLong(KEY_TOTAL, total)
        putString(KEY_PROBLEM, problem?.name)
    }

    // Checking

    private fun check(): Bundle = Bundle().apply {
        try {
            val connection = get(LATEST, mapOf("Accept" to "application/vnd.github+json", "X-GitHub-Api-Version" to "2022-11-28"))
            try {
                val code = connection.responseCode
                when {
                    code == 200 -> {
                        val answer = connection.inputStream.use(::readAnswer)
                        // A draft or a prerelease is read later and is as good as no release
                        if (answer == null || !answer.trimStart().startsWith("{")) putString(KEY_PROBLEM, Problem.ANSWER.name)
                        else putString(KEY_ANSWER, answer)
                    }
                    code == 404 -> Unit
                    code == 429 || code == 403 && (connection.getHeaderField("X-RateLimit-Remaining") == "0" || connection.getHeaderField("Retry-After") != null) ->
                        putString(KEY_PROBLEM, Problem.RATE_LIMIT.name)
                    else -> putString(KEY_PROBLEM, Problem.SERVER.name)
                }
            } finally {
                connection.disconnect()
            }
        } catch (_: ForeignAddress) {
            putString(KEY_PROBLEM, Problem.ADDRESS.name)
        } catch (_: IOException) {
            putString(KEY_PROBLEM, Problem.NETWORK.name)
        } catch (_: RuntimeException) {
            putString(KEY_PROBLEM, Problem.NETWORK.name)
        }
    }

    /** Null for an answer too long to pass between the processes. */
    private fun readAnswer(from: InputStream): String? {
        val all = ByteArrayOutputStream()
        val buffer = ByteArray(8 * 1024)
        while (true) {
            val read = from.read(buffer)
            if (read < 0) return all.toString(Charsets.UTF_8.name())
            if (all.size() + read > MOST_ANSWER) return null
            all.write(buffer, 0, read)
        }
    }

    // Downloading

    private fun download(release: Release?) {
        // A service started with startForegroundService has to show itself whatever it then decides
        startForeground(NOTIFICATION, notification(0), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        val url = release?.url
        val sha = release?.sha256
        if (release == null || url == null || sha == null) {
            tell(state(STATE_FAILED, release?.version?.toString(), problem = Problem.ANSWER))
            return rest()
        }
        val version = release.version.toString()
        if (loading == version && cancel?.get() == false) return
        cancel?.set(true)
        val stop = AtomicBoolean()
        cancel = stop
        loading = version
        tell(state(STATE_LOADING, version, 0, release.size))
        downloads.execute {
            val problem = try {
                fetch(release, url, sha, stop).also { if (it == null && !stop.get()) fetchProfile(release) }
            } catch (_: ForeignAddress) {
                Problem.ADDRESS
            } catch (_: IOException) {
                if (folder().usableSpace < SPARE) Problem.SPACE else Problem.INTERRUPTED
            } catch (_: RuntimeException) {
                Problem.INTERRUPTED
            }
            main.post {
                // A newer download has taken over: it reports and ends on its own
                if (cancel !== stop) return@post
                loading = null
                tell(
                    when {
                        stop.get() -> state(STATE_IDLE)
                        problem != null -> state(STATE_FAILED, version, problem = problem)
                        else -> state(STATE_DONE, version, release.size, release.size)
                    },
                )
                rest()
            }
        }
    }

    private fun rest() {
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf(newest)
    }

    private fun folder() = File(cacheDir, FOLDER).apply { mkdirs() }

    /** Leaves the whole APK, checked, as [Release.file]; a part of it stays for the next try, a wrong one goes. */
    private fun fetch(release: Release, url: String, sha: String, stop: AtomicBoolean): Problem? {
        val folder = folder()
        val target = File(folder, release.file)
        // The digest is in the name: a release published anew never goes on from the old bytes
        val part = File(folder, "${release.file}-${sha.take(12)}.part")
        val profile = File(folder, release.profileFile)
        folder.listFiles().orEmpty().filter { it != target && it != part && it != profile }.forEach { it.delete() }
        if (target.length() == release.size && hash(target) == sha) return null
        target.delete()
        if (part.length() > release.size) part.delete()
        // The rest of the file and the installer's own copy of it
        if (folder.usableSpace < release.size - part.length() + release.size + SPARE) return Problem.SPACE

        var failures = 0
        while (part.length() < release.size) {
            if (stop.get()) return discard(part)
            val had = part.length()
            try {
                val headers = mutableMapOf("Accept-Encoding" to "identity", "Accept" to "application/octet-stream")
                if (had > 0) headers["Range"] = "bytes=$had-"
                val connection = get(url, headers)
                try {
                    val code = connection.responseCode
                    val more = code == 206 && connection.getHeaderField("Content-Range")?.startsWith("bytes $had-") == true
                    if (code == 416) {
                        part.delete()
                        if (++failures > TRIES) return Problem.INTERRUPTED
                        continue
                    }
                    if (code != 200 && !more) return Problem.SERVER
                    connection.inputStream.use { from ->
                        FileOutputStream(part, more).use { to -> copy(from, to, if (more) had else 0, release, stop) }
                    }
                } finally {
                    connection.disconnect()
                }
                if (stop.get()) return discard(part)
                if (part.length() < release.size) throw IOException("cut short")
            } catch (e: ForeignAddress) {
                throw e
            } catch (e: IOException) {
                // Only tries that bring nothing count against the download
                failures = if (part.length() > had) 1 else failures + 1
                if (failures > TRIES || folder.usableSpace < SPARE) throw e
                repeat(failures * 10) { if (!stop.get()) SystemClock.sleep(200) }
            }
        }
        if (part.length() != release.size || hash(part) != sha) {
            part.delete()
            return Problem.BROKEN
        }
        return if (part.renameTo(target)) null else Problem.INTERRUPTED
    }

    /** The profile beside the APK, whole and checked, or none: it is small, one try, and its failure is nobody's. */
    private fun fetchProfile(release: Release) {
        val profile = release.profile ?: return
        val target = File(folder(), release.profileFile)
        if (target.length() == profile.size && hash(target) == profile.sha256) return
        target.delete()
        runCatching {
            val connection = get(profile.url, mapOf("Accept-Encoding" to "identity", "Accept" to "application/octet-stream"))
            try {
                if (connection.responseCode != 200) return
                // Exactly as many bytes as the release says, more are never read; a shorter answer throws
                val bytes = ByteArray(profile.size.toInt())
                DataInputStream(connection.inputStream).use { it.readFully(bytes) }
                target.writeBytes(bytes)
                if (hash(target) != profile.sha256) target.delete()
            } finally {
                connection.disconnect()
            }
        }.onFailure { target.delete() }
    }

    private fun discard(part: File): Problem? {
        part.delete()
        return null
    }

    private fun copy(from: InputStream, to: FileOutputStream, start: Long, release: Release, stop: AtomicBoolean) {
        val buffer = ByteArray(64 * 1024)
        var done = start
        var told = 0L
        while (!stop.get()) {
            val read = from.read(buffer)
            if (read < 0) return
            done += read
            if (done > release.size) throw IOException("longer than the release says")
            to.write(buffer, 0, read)
            val now = SystemClock.elapsedRealtime()
            if (now - told >= 250) {
                told = now
                val at = done
                main.post {
                    if (stop.get()) return@post
                    tell(state(STATE_LOADING, release.version.toString(), at, release.size))
                    getSystemService(NotificationManager::class.java).notify(NOTIFICATION, notification((at * 100 / release.size).toInt()))
                }
            }
        }
    }

    private fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { from ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = from.read(buffer)
                if (read < 0) break
                digest.update(buffer, 0, read)
            }
        }
        return digest.digest().toHexString()
    }

    private fun notification(percent: Int): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.update_channel), NotificationManager.IMPORTANCE_LOW),
        )
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(getString(R.string.update_downloading))
            .setProgress(100, percent, false)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .build()
    }

    private companion object {
        const val CHANNEL = "updates"
        const val NOTIFICATION = 1
        const val TRIES = 5
        const val SPARE = 50L * 1024 * 1024
        const val MOST_ANSWER = 256 * 1024

        /** One download at a time: a new one waits until the cancelled one has let go of the files. */
        val downloads = Executors.newSingleThreadExecutor()
        val checks = Executors.newSingleThreadExecutor()
    }
}

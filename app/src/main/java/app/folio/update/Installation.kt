package app.folio.update

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageInstaller
import android.content.pm.PackageInstaller.SessionParams
import android.content.pm.PackageManager
import app.folio.R
import java.io.File
import java.security.MessageDigest

/** The downloaded file is not what may be installed; [text] says why. */
internal class Refused(val text: Int) : Exception()

/** Checking the APK and handing it to the system's installer. */
internal object Installation {
    /**
     * Writes [apk] into a new session and returns its id. The digest is taken of the very bytes the installer gets.
     * Throws [Refused] for a file that is not our newer version. The profile of the release, where it lies beside the
     * APK and is what the release says, goes in too; a session that does not take it is made again without.
     */
    fun write(context: Context, apk: File, release: Release): Int {
        check(context, apk)
        val profile = profile(apk, release) ?: return session(context, apk, release, null)
        return runCatching { session(context, apk, release, profile) }.getOrElse {
            if (it is Refused) throw it
            profileOf(apk, release).delete()
            session(context, apk, release, null)
        }
    }

    fun profileOf(apk: File, release: Release) = File(apk.parentFile, release.profileFile)

    /** The bytes to hand over, read whole so that exactly what was checked is written. */
    private fun profile(apk: File, release: Release): ByteArray? {
        val expected = release.profile ?: return null
        return runCatching {
            val file = profileOf(apk, release)
            if (file.length() != expected.size) return null
            file.readBytes().takeIf { MessageDigest.getInstance("SHA-256").digest(it).toHexString() == expected.sha256 }
        }.getOrNull()
    }

    private fun session(context: Context, apk: File, release: Release, profile: ByteArray?): Int {
        val installer = context.packageManager.packageInstaller
        installer.mySessions.forEach { abandon(context, it.sessionId) }
        val params = SessionParams(SessionParams.MODE_FULL_INSTALL).apply {
            setAppPackageName(context.packageName)
            setSize(release.size + (profile?.size ?: 0))
            setInstallReason(PackageManager.INSTALL_REASON_USER)
            // Honoured once this app has installed itself before; until then the system asks
            setRequireUserAction(SessionParams.USER_ACTION_NOT_REQUIRED)
        }
        val id = installer.createSession(params)
        try {
            installer.openSession(id).use { session ->
                val digest = MessageDigest.getInstance("SHA-256")
                var written = 0L
                session.openWrite("Folio.apk", 0, release.size).use { to ->
                    apk.inputStream().use { from ->
                        val buffer = ByteArray(64 * 1024)
                        while (true) {
                            val read = from.read(buffer)
                            if (read < 0) break
                            digest.update(buffer, 0, read)
                            to.write(buffer, 0, read)
                            written += read
                        }
                    }
                    session.fsync(to)
                }
                if (written != release.size || digest.digest().toHexString() != release.sha256) throw Refused(R.string.update_problem_broken)
                // Named as the APK is: the system takes a .dm for the APK of the same name
                if (profile != null) session.openWrite("Folio.dm", 0, profile.size.toLong()).use { to ->
                    to.write(profile)
                    session.fsync(to)
                }
            }
        } catch (e: Exception) {
            abandon(context, id)
            throw e
        }
        return id
    }

    fun commit(context: Context, id: Int) {
        // Explicit, and mutable because the installer puts its answer into it
        val answer = PendingIntent.getBroadcast(
            context, id, Intent(context, InstallReceiver::class.java),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE,
        )
        context.packageManager.packageInstaller.openSession(id).use { it.commit(answer.intentSender) }
    }

    fun abandon(context: Context, id: Int) {
        runCatching { context.packageManager.packageInstaller.abandonSession(id) }
    }

    /** Our package, a higher versionCode and the certificate of the installed app. */
    @Suppress("DEPRECATION")
    private fun check(context: Context, apk: File) {
        val packages = context.packageManager
        val new = packages.getPackageArchiveInfo(apk.path, PackageManager.GET_SIGNING_CERTIFICATES)
            ?: throw Refused(R.string.update_problem_broken)
        val old = packages.getPackageInfo(context.packageName, PackageManager.GET_SIGNING_CERTIFICATES)
        if (new.packageName != context.packageName) throw Refused(R.string.update_other_app)
        if (new.longVersionCode <= old.longVersionCode) throw Refused(R.string.update_not_newer)
        val signers = signers(new)
        if (signers.isEmpty() || signers != signers(old)) throw Refused(R.string.update_other_signature)
    }

    private fun signers(info: PackageInfo) = info.signingInfo?.apkContentsSigners.orEmpty().toSet()

    fun textOf(status: Int): Int = when (status) {
        PackageInstaller.STATUS_FAILURE_ABORTED -> R.string.update_cancelled
        PackageInstaller.STATUS_FAILURE_BLOCKED -> R.string.update_blocked
        PackageInstaller.STATUS_FAILURE_CONFLICT -> R.string.update_conflict
        PackageInstaller.STATUS_FAILURE_INCOMPATIBLE -> R.string.update_incompatible
        PackageInstaller.STATUS_FAILURE_INVALID -> R.string.update_problem_broken
        PackageInstaller.STATUS_FAILURE_STORAGE -> R.string.update_problem_space
        else -> R.string.update_failed
    }
}

/** The installer's answers. Not exported: only the pending intent of our session reaches it. */
class InstallReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) = Updater.of(context).installStatus(intent)
}

package app.folio.exact

import android.content.Context
import android.net.Uri
import android.system.Os
import android.util.Log
import app.folio.exact.ExactViewException.Reason
import org.libreoffice.kit.LibreOfficeKit
import org.libreoffice.kit.Office
import java.io.File
import java.nio.file.Files

/** LibreOfficeKit inside the `:exact` and `:edit` processes. It can start once per process; all calls come from one thread. */
internal object Engine {
    private const val TAG = "Exact"

    // Values of LibreOfficeKitEnums.h.
    private const val CALLBACK_DOCUMENT_PASSWORD = 20
    private const val CALLBACK_DOCUMENT_PASSWORD_TO_MODIFY = 21
    private const val PASSWORD_FEATURES = 0b11L

    /** In the order LibreOffice's own app loads them; the last one is the engine. */
    private val LIBRARIES = listOf(
        "nspr4", "plds4", "plc4", "nssutil3", "freebl3", "sqlite3", "softokn3", "nss3", "nssckbi", "nssdbm3",
        "smime3", "ssl3", "c++_shared", "lo-native-code",
    )

    private var office: Office? = null
    private var passwordAsked = false

    /**
     * [folder] in noBackupFilesDir is the engine's data directory and user profile, [scratch] in cacheDir its temporary
     * files. Two processes must not share them.
     */
    fun start(
        context: Context, folder: String = "exact-engine", scratch: String = "exact/engine-tmp",
        settings: Map<Pair<String, String>, String> = emptyMap(),
    ) {
        if (office != null) return
        val payload = Payload.read(context) ?: throw ExactViewException(Reason.UNAVAILABLE, "no engine in this build")
        val home = File(context.noBackupFilesDir, folder)
        val starting = File(context.noBackupFilesDir, "$folder.starting")
        // A start that died half way may have left a broken profile behind: begin from nothing.
        if (starting.exists()) home.deleteRecursively()
        starting.createNewFile()
        install(context, payload, home)
        writeSettings(home, settings)

        val temporary = File(context.cacheDir, scratch)
        temporary.deleteRecursively()
        temporary.mkdirs()
        Os.setenv("HOME", File(home, "cache").path, true)

        val libraryDirectory = context.applicationInfo.nativeLibraryDir
        LIBRARIES.filter { File(libraryDirectory, "lib$it.so").exists() }.forEach(System::loadLibrary)
        if (!LibreOfficeKit.initializeNative(home.path, temporary.path, context.applicationInfo.sourceDir, context.assets)) {
            File(home, READY).delete()
            throw ExactViewException(Reason.UNAVAILABLE, "LibreOffice did not start")
        }
        val handle = LibreOfficeKit.getLibreOfficeKitHandle()
            ?: throw ExactViewException(Reason.UNAVAILABLE, "LibreOffice gave no handle")
        office = Office(handle).apply { setOptionalFeatures(PASSWORD_FEATURES) }
        starting.delete()
    }

    fun convert(input: File, output: File) {
        val office = checkNotNull(office)
        passwordAsked = false
        office.setMessageCallback { signal, payload ->
            if (signal == CALLBACK_DOCUMENT_PASSWORD || signal == CALLBACK_DOCUMENT_PASSWORD_TO_MODIFY) {
                passwordAsked = true
                // There is nobody to type it here; a document locked only against changes still opens.
                office.setDocumentPassword(payload, null)
            }
        }
        val document = office.documentLoad(Uri.fromFile(input).toString())
            ?: if (passwordAsked) throw ExactViewException(Reason.PASSWORD) else throw failure(office, "not loaded")
        try {
            if (document.saveAs(Uri.fromFile(output).toString(), "pdf", "") == 0) throw failure(office, "not exported")
        } finally {
            document.destroy()
        }
        val header = ByteArray(4)
        val isPdf = output.isFile && output.inputStream().use { it.read(header) } == 4 &&
            header.contentEquals("%PDF".toByteArray())
        if (!isPdf) throw ExactViewException(Reason.DAMAGED, "no PDF came out")
    }

    private fun failure(office: Office, what: String): ExactViewException {
        val message = office.error.orEmpty()
        Log.w(TAG, "$what: $message")
        val memory = "bad_alloc" in message || "out of memory" in message.lowercase()
        return ExactViewException(if (memory) Reason.MEMORY else Reason.DAMAGED, "$what: $message")
    }

    private const val READY = ".ready"

    /** Copies `assets/unpack` out of the APK, once per installation of the app. */
    private fun install(context: Context, payload: Payload, home: File) {
        val updated = context.packageManager.getPackageInfo(context.packageName, 0).lastUpdateTime
        val stamp = "${payload.version} $updated"
        val ready = File(home, READY)
        if (ready.isFile && ready.readText() == stamp) return

        home.deleteRecursively()
        for (path in payload.files) {
            val target = File(home, path)
            target.parentFile?.mkdirs()
            context.assets.open("unpack/$path").use { source -> target.outputStream().use(source::copyTo) }
        }
        // LibreOffice looks for its libraries in <data directory>/lib.
        val links = File(home, "lib").apply { mkdirs() }
        File(context.applicationInfo.nativeLibraryDir).listFiles()?.forEach {
            Files.createSymbolicLink(File(links, it.name).toPath(), it.toPath())
        }
        File(home, "cache").mkdirs()
        writeFontConfig(home)
        ready.writeText(stamp)
    }

    /**
     * Puts [settings], values by node path and property name, into the profile before LibreOffice reads it. What the
     * profile has already stays.
     */
    private fun writeSettings(home: File, settings: Map<Pair<String, String>, String>) {
        if (settings.isEmpty()) return
        val file = File(home, "user/registrymodifications.xcu")
        val old = if (file.isFile) file.readText() else ""
        val missing = settings.entries.filterNot { "oor:name=\"${it.key.second}\"" in old }
        if (missing.isEmpty()) return
        val items = missing.joinToString("") { (key, value) ->
            "<item oor:path=\"${key.first}\"><prop oor:name=\"${key.second}\" oor:op=\"fuse\"><value>$value</value></prop></item>\n"
        }
        val end = "</oor:items>"
        file.parentFile?.mkdirs()
        file.writeText(
            if (end in old) old.replace(end, items + end)
            else "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<oor:items xmlns:oor=\"http://openoffice.org/2001/registry\" " +
                "xmlns:xs=\"http://www.w3.org/2001/XMLSchema\" xmlns:xsi=\"http://www.w3.org/2001/XMLSchema-instance\">\n$items$end\n",
        )
    }

    /**
     * The phone's fonts plus the ones LibreOffice brings, which have the same letter widths as Microsoft's, so lines
     * and pages break where the author's did. Replaces the file of the APK, which names another app's directories.
     */
    private fun writeFontConfig(home: File) {
        val aliases = listOf(
            "Calibri" to "Carlito",
            "Cambria" to "Caladea",
            "Arial" to "Liberation Sans",
            "Helvetica" to "Liberation Sans",
            "Arial Narrow" to "Liberation Sans Narrow",
            "Times New Roman" to "Liberation Serif",
            "Courier New" to "Liberation Mono",
            "serif" to "Noto Serif",
            "sans-serif" to "Roboto",
            "monospace" to "Droid Sans Mono",
        ).joinToString("\n") { (family, substitute) ->
            "  <alias binding=\"same\"><family>$family</family><accept><family>$substitute</family></accept></alias>"
        }
        File(home, "etc/fonts").mkdirs()
        File(home, "etc/fonts/fonts.conf").writeText(
            """
            |<?xml version="1.0"?>
            |<!DOCTYPE fontconfig SYSTEM "fonts.dtd">
            |<fontconfig>
            |  <dir>/system/fonts</dir>
            |  <dir>${File(home, "user/fonts").path}</dir>
            |  <cachedir>${File(home, "fc-cache").path}</cachedir>
            |$aliases
            |</fontconfig>
            |""".trimMargin(),
        )
    }
}

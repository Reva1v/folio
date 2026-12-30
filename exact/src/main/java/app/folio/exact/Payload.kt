package app.folio.exact

import android.content.Context
import java.io.File
import java.io.IOException

/** The LibreOffice engine as fetch-payload.ps1 put it into this APK. */
internal class Payload(val version: String, val files: List<String>) {

    companion object {
        /** Null when the APK was built without the engine, or without it for this phone's processor. */
        fun read(context: Context): Payload? {
            val library = File(context.applicationInfo.nativeLibraryDir, "liblo-native-code.so")
            if (!library.exists()) return null
            val lines = try {
                context.assets.open("exact-engine.txt").bufferedReader().use { it.readLines() }
            } catch (_: IOException) {
                return null
            }
            val values = lines.filter { '=' in it }.map { it.substringBefore('=') to it.substringAfter('=') }
            val version = values.firstOrNull { it.first == "version" }?.second ?: return null
            return Payload(version, values.filter { it.first == "file" }.map { it.second })
        }
    }
}

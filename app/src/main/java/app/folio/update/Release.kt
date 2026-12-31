package app.folio.update

import org.json.JSONObject
import java.net.URI

// What an answer of GitHub means. Nothing here touches the network or Android.

const val REPOSITORY = "Reva1v/folio"
const val LATEST = "https://api.github.com/repos/$REPOSITORY/releases/latest"

/** X.Y.Z, compared as numbers. */
data class Version(val major: Int, val minor: Int, val patch: Int) : Comparable<Version> {
    override fun compareTo(other: Version) = compareValuesBy(this, other, Version::major, Version::minor, Version::patch)
    override fun toString() = "$major.$minor.$patch"

    companion object {
        private val FORM = Regex("""v?(\d{1,6})\.(\d{1,6})\.(\d{1,6})""")

        /** Null for anything else, so that an unexpected tag is never taken for a newer version. */
        fun of(text: String): Version? =
            FORM.matchEntire(text)?.destructured?.let { (a, b, c) -> Version(a.toInt(), b.toInt(), c.toInt()) }
    }
}

/**
 * What the installer compiles the app by while installing it (a .dm file of the build). A release does without it, and
 * so does an install when anything about it is wrong.
 */
data class Profile(val url: String, val size: Long, val sha256: String)

/** A published release. [url] is null when it has no APK of ours, [sha256] when GitHub gave no usable digest. */
data class Release(val version: Version, val notes: String, val url: String?, val size: Long, val sha256: String?, val profile: Profile? = null) {
    /** What the notes say before their first heading: the few lines for people, as plain text. */
    val summary: String
        get() = notes.lineSequence().takeWhile { !it.startsWith("#") }
            .joinToString("\n") { it.trimEnd().replace(Regex("^[-*] "), "• ").replace("`", "").replace("**", "") }
            .replace(Regex("\n{3,}"), "\n\n").trim()

    val file: String get() = assetName(version)
    val profileFile: String get() = profileName(version)
}

fun assetName(version: Version) = "Folio-$version.apk"
fun profileName(version: Version) = "Folio-$version.dm"

/** Kilobytes in truth; anything longer is not one. */
private const val MOST_PROFILE = 4L * 1024 * 1024

private val DIGEST = Regex("sha256:([0-9a-fA-F]{64})")

/** Null for a draft, a prerelease, a tag that is no version and an answer that is no release. */
fun parseRelease(answer: String): Release? = runCatching {
    val json = JSONObject(answer)
    if (json.optBoolean("draft") || json.optBoolean("prerelease")) return null
    val version = Version.of(json.getString("tag_name")) ?: return null
    val notes = if (json.isNull("body")) "" else json.optString("body").replace("\r\n", "\n").trim()
    val assets = json.optJSONArray("assets")
    val all = (0 until (assets?.length() ?: 0)).map { assets!!.getJSONObject(it) }
    fun named(name: String) = all.firstOrNull { it.optString("name") == name }
    fun address(asset: JSONObject) = asset.optString("browser_download_url").takeIf { asset.optLong("size") > 0 && allowedAddress(it) }
    fun digest(asset: JSONObject) = DIGEST.matchEntire(asset.optString("digest"))?.groupValues?.get(1)?.lowercase()
    val asset = named(assetName(version))
    val profile = named(profileName(version))?.let { dm ->
        val url = address(dm)
        val sha = digest(dm)
        val size = dm.optLong("size")
        if (url == null || sha == null || size > MOST_PROFILE) null else Profile(url, size, sha)
    }
    Release(version, notes, asset?.let(::address), asset?.optLong("size") ?: 0, asset?.let(::digest), profile)
}.getOrNull()

/** Only https and only GitHub: what every request and every redirect is held to. */
fun allowedAddress(address: String): Boolean = runCatching {
    val uri = URI(address)
    val host = uri.host?.lowercase() ?: return false
    uri.scheme == "https" && uri.userInfo == null && (uri.port == -1 || uri.port == 443) &&
        (host == "github.com" || host == "api.github.com" || host.endsWith(".githubusercontent.com"))
}.getOrDefault(false)

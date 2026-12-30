package app.folio.update

import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

// The only HTTP of the app. Called from UpdateService alone, which lives in the one process that has the network.

internal class ForeignAddress : IOException("not an address of GitHub")

private const val AGENT = "Folio-Android"

/** A GET with no token and nothing about the user or the device; redirects are followed by hand and checked. */
internal fun get(address: String, headers: Map<String, String>): HttpURLConnection {
    var next = address
    repeat(6) {
        if (!allowedAddress(next)) throw ForeignAddress()
        val connection = URL(next).openConnection() as HttpURLConnection
        connection.instanceFollowRedirects = false
        connection.connectTimeout = 15_000
        connection.readTimeout = 30_000
        connection.useCaches = false
        connection.setRequestProperty("User-Agent", AGENT)
        headers.forEach { (name, value) -> connection.setRequestProperty(name, value) }
        val code = connection.responseCode
        if (code !in 301..303 && code != 307 && code != 308) return connection
        val location = connection.getHeaderField("Location")
        connection.disconnect()
        next = URL(URL(next), location ?: throw IOException("redirect to nowhere")).toString()
    }
    throw IOException("too many redirects")
}

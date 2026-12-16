package be.morraye.swampface.relay.stats

import java.io.IOException
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL

/** [HttpGet] over the platform's HttpURLConnection, so the relay needs no HTTP library. */
class UrlConnectionHttpGet(
  private val timeoutMillis: Int = 15_000,
  private val maxBodyBytes: Int = 1 shl 20,
) : HttpGet {
  override fun get(url: String): HttpResponse {
    val connection = URL(url).openConnection() as HttpURLConnection
    try {
      connection.connectTimeout = timeoutMillis
      connection.readTimeout = timeoutMillis
      connection.setRequestProperty("Accept", "application/json")
      val status = connection.responseCode
      val stream = if (status >= 400) connection.errorStream else connection.inputStream
      return HttpResponse(status, stream?.use { readCapped(it) } ?: "")
    } finally {
      connection.disconnect()
    }
  }

  /** Reads the body, or returns "" for a body over the cap, which the mapping reports as a shape change. */
  @Throws(IOException::class)
  private fun readCapped(input: InputStream): String {
    val bytes = input.readNBytesCompat(maxBodyBytes + 1)
    return if (bytes.size > maxBodyBytes) "" else bytes.toString(Charsets.UTF_8)
  }

  private fun InputStream.readNBytesCompat(limit: Int): ByteArray {
    val out = java.io.ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    while (out.size() < limit) {
      val n = read(buffer, 0, minOf(buffer.size, limit - out.size()))
      if (n < 0) break
      out.write(buffer, 0, n)
    }
    return out.toByteArray()
  }
}

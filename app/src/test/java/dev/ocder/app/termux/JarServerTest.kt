package dev.ocder.app.termux

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.net.HttpURLConnection
import java.net.URL

class JarServerTest {
    private fun get(url: String): Pair<Int, ByteArray> {
        val c = URL(url).openConnection() as HttpURLConnection
        return try {
            val code = c.responseCode
            code to (if (code == 200) c.inputStream.use { it.readBytes() } else ByteArray(0))
        } finally { c.disconnect() }
    }

    @Test fun servesJarOnceOnlyWithToken() {
        val data = ByteArray(200_000) { (it % 251).toByte() }
        JarServer({ ByteArrayInputStream(data) }, data.size.toLong()).use { srv ->
            assertTrue(srv.url.startsWith("http://127.0.0.1:"))
            val wrong = srv.url.replace(Regex("/[0-9a-f]{32}/"), "/" + "0".repeat(32) + "/")
            assertEquals(404, get(wrong).first)
            val (code, body) = get(srv.url)
            assertEquals(200, code)
            assertArrayEquals(data, body)
            // Tam gönderimden sonra kapanır.
            Thread.sleep(200)
            assertTrue(runCatching { get(srv.url) }.isFailure)
        }
    }
}

package dev.ocder.app.termux

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.security.SecureRandom

/**
 * APK'nın içindeki daemon JAR'ını Termux'a vermek için kısa ömürlü, yalnızca 127.0.0.1'de dinleyen sunucu.
 * Termux uygulamanın kendi dosyalarını okuyamadığı için kurulum betiği JAR'ı buradan curl ile alır ve
 * SHA-256'sını doğrular. Adreste tahmin edilemeyen bir anahtar vardır; bir kez tam gönderilince kapanır.
 */
internal class JarServer(private val open: () -> InputStream, private val size: Long) : Closeable {
    private val socket = ServerSocket(0, 4, InetAddress.getByName("127.0.0.1"))
    private val token = ByteArray(16).also { SecureRandom().nextBytes(it) }.joinToString("") { "%02x".format(it) }
    val url: String get() = "http://127.0.0.1:${socket.localPort}/$token/ocder-daemon.jar"

    init {
        Thread({ loop() }, "ocder-jar-server").apply { isDaemon = true; start() }
    }

    private fun loop() {
        while (!socket.isClosed) {
            val c = try { socket.accept() } catch (_: IOException) { return }
            val done = runCatching { c.use { serve(it) } }.getOrDefault(false)
            if (done) close()
        }
    }

    /** İsteği yanıtlar; JAR'ın tamamı gönderildiyse true döner. */
    private fun serve(c: Socket): Boolean {
        c.soTimeout = 15_000
        val reader = c.getInputStream().bufferedReader()
        val line = reader.readLine() ?: return false
        // Başlıkları sonuna kadar oku: okunmamış veriyle kapanan soket bağlantıyı sıfırlayabilir.
        while (true) { val h = reader.readLine() ?: break; if (h.isEmpty()) break }
        val out = c.getOutputStream().buffered()
        if (!line.startsWith("GET /$token/ocder-daemon.jar ")) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            out.flush()
            return false
        }
        out.write("HTTP/1.1 200 OK\r\nContent-Type: application/java-archive\r\nContent-Length: $size\r\nConnection: close\r\n\r\n".toByteArray())
        open().use { it.copyTo(out, 64 * 1024) }
        out.flush()
        return true
    }

    override fun close() { runCatching { socket.close() } }
}

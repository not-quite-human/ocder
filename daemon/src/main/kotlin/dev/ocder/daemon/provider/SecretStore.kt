package dev.ocder.daemon.provider

import dev.ocder.daemon.secureDir
import dev.ocder.daemon.writeSecret
import java.io.File
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.Cipher
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * 2.5 Anahtar saklama: `~/.ocder/secrets/` (700), dosyalar 600, AES-GCM ile şifreli.
 * Ana anahtar ilk kullanımda üretilir ve ayrı dosyada (600) durur.
 * Değer bir kez yazılır; API'ye yalnızca [hint] (son 4 hane) çıkar.
 */
class SecretStore(private val dir: File) {
    private val rnd = SecureRandom()
    private val masterFile = File(dir, MASTER)

    init { secureDir(dir) }

    private val key: SecretKeySpec by lazy {
        val raw = if (masterFile.exists()) {
            Base64.getDecoder().decode(masterFile.readText().trim())
        } else {
            ByteArray(32).also { rnd.nextBytes(it); writeSecret(masterFile, Base64.getEncoder().encodeToString(it)) }
        }
        require(raw.size == 32) { "ana anahtar bozuk" }
        SecretKeySpec(raw, "AES")
    }

    fun put(name: String, value: String) {
        val n = requireName(name)
        require(value.isNotEmpty()) { "boş değer" }
        val iv = ByteArray(IV).also { rnd.nextBytes(it) }
        val c = Cipher.getInstance(ALG)
        c.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
        c.updateAAD(n.toByteArray())
        val ct = c.doFinal(value.toByteArray())
        writeSecret(file(n), Base64.getEncoder().encodeToString(iv + ct))
    }

    fun get(name: String): String? {
        val f = file(requireName(name))
        if (!f.exists()) return null
        val blob = Base64.getDecoder().decode(f.readText().trim())
        require(blob.size > IV) { "sır dosyası bozuk" }
        val c = Cipher.getInstance(ALG)
        c.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, blob, 0, IV))
        c.updateAAD(name.toByteArray())
        return String(c.doFinal(blob, IV, blob.size - IV))
    }

    fun delete(name: String): Boolean = file(requireName(name)).delete()

    fun names(): List<String> =
        dir.listFiles().orEmpty().map { it.name }.filter { it.endsWith(EXT) }.map { it.removeSuffix(EXT) }.sorted()

    /** Panelde gösterilecek ipucu: yalnızca son 4 karakter. */
    fun hint(name: String): String? = get(name)?.let { if (it.length <= 4) "••••" else "••••" + it.takeLast(4) }

    private fun file(name: String) = File(dir, name + EXT)

    companion object {
        private const val ALG = "AES/GCM/NoPadding"
        private const val IV = 12
        private const val TAG_BITS = 128
        private const val EXT = ".enc"
        private const val MASTER = "master.key"
        private val NAME_RX = Regex("^[a-z0-9][a-z0-9_-]{0,63}$")

        fun requireName(name: String): String {
            require(NAME_RX.matches(name)) { "geçersiz sır adı" }
            return name
        }
    }
}

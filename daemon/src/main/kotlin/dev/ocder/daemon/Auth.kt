package dev.ocder.daemon

import java.io.File
import java.security.MessageDigest

/** Panel ile daemon arasındaki Bearer token. İlk çalıştırmada üretilir, dosya modu 600. */
class TokenStore(private val file: File) {
    val token: String by lazy {
        if (file.exists()) file.readText().trim() else randomSecret().also { writeSecret(file, it) }
    }

    fun check(authorization: String?): Boolean {
        if (authorization == null || !authorization.startsWith("Bearer ")) return false
        val given = authorization.removePrefix("Bearer ").trim().toByteArray()
        return MessageDigest.isEqual(given, token.toByteArray())
    }
}

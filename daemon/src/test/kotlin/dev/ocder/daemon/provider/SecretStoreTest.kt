package dev.ocder.daemon.provider

import dev.ocder.daemon.tempDir
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SecretStoreTest {
    private val dir = File(tempDir("sec"), "secrets")

    @Test fun roundTripAcrossInstancesWithoutPlaintextOnDisk() {
        SecretStore(dir).put("gemini-1", "test-ornek-anahtar-1234")
        val s = SecretStore(dir)
        assertEquals("test-ornek-anahtar-1234", s.get("gemini-1"))
        assertEquals("••••1234", s.hint("gemini-1"))
        assertEquals(listOf("gemini-1"), s.names())
        assertFalse(File(dir, "gemini-1.enc").readText().contains("ornek"))
    }

    @Test fun tamperedOrRenamedFileFailsAuthentication() {
        val s = SecretStore(dir)
        s.put("a", "deger-a")
        File(dir, "a.enc").copyTo(File(dir, "b.enc"))
        assertFailsWith<Exception> { s.get("b") }
    }

    @Test fun rejectsBadNamesAndMissingIsNull() {
        val s = SecretStore(dir)
        assertFailsWith<IllegalArgumentException> { s.put("../x", "v") }
        assertFailsWith<IllegalArgumentException> { s.put("master.key", "v") }
        assertNull(s.get("yok"))
        s.put("k", "v"); assertTrue(s.delete("k")); assertNull(s.get("k"))
    }
}

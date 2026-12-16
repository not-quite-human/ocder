package dev.ocder.daemon.provider

import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.tempDir
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.JsonObject
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ToolKitTest {
    private val root = tempDir("tk")
    private val asked = mutableListOf<String>()
    private var answer = false
    private fun kit(readOnly: Boolean = false) = ToolKit(root, PermissionPolicy(), readOnly, ask = { _, d -> asked += d; answer })
    private fun c(name: String, vararg a: Pair<String, Any>) = ToolCall("1", name, JsonObject(a.associate { (k, v) -> k to (if (v is Int) JsonPrimitive(v) else JsonPrimitive(v.toString())) }))

    @Test fun readWriteEditInsideRoot() = runTest {
        val k = kit()
        assertFalse(k.call(c("write_file", "path" to "src/a.txt", "content" to "bir\niki\nüç")).isError)
        assertEquals("bir\niki\nüç", File(root, "src/a.txt").readText())
        assertEquals("iki", k.call(c("read_file", "path" to "src/a.txt", "offset" to 2, "limit" to 1)).content.lines().first())
        assertFalse(k.call(c("edit_file", "path" to "src/a.txt", "old_text" to "iki", "new_text" to "2")).isError)
        assertTrue(k.call(c("edit_file", "path" to "src/a.txt", "old_text" to "yok", "new_text" to "x")).isError)
        assertTrue(k.call(c("search", "pattern" to "ü.")).content.contains("src/a.txt:3"))
        assertTrue(k.call(c("list_files")).content.contains("src/"))
    }

    @Test fun deniesOutsideRootAndInReadOnly() = runTest {
        val outside = File(root.parentFile, "dis-${root.name}.txt").apply { writeText("gizli") }
        val k = kit()
        assertTrue(k.call(c("read_file", "path" to outside.path)).isError)
        assertTrue(k.call(c("read_file", "path" to "../${outside.name}")).isError)
        assertTrue(k.call(c("write_file", "path" to "../x.txt", "content" to "x")).isError)
        assertFalse(File(root.parentFile, "x.txt").exists())
        val ro = kit(readOnly = true)
        assertFalse(ro.specs.any { it.name == "write_file" })
        assertTrue(ro.call(c("write_file", "path" to "y.txt", "content" to "x")).isError)
        assertTrue(ro.call(c("run_command", "command" to "touch y.txt")).isError)
        assertFalse(File(root, "y.txt").exists())
    }

    @Test fun commandsFollowPolicy() = runTest {
        val k = kit()
        val ok = k.call(c("run_command", "command" to "echo merhaba"))
        assertFalse(ok.isError); assertTrue(ok.content.contains("merhaba"))
        File(root, "sil.txt").writeText("x")
        val r = k.call(c("run_command", "command" to "rm sil.txt"))
        assertTrue(r.isError); assertEquals(listOf("rm sil.txt"), asked)
        assertTrue(File(root, "sil.txt").exists())
        answer = true
        assertFalse(k.call(c("run_command", "command" to "rm sil.txt")).isError)
        assertFalse(File(root, "sil.txt").exists())
    }
}

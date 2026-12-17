package dev.ocder.daemon.chat

import dev.ocder.daemon.AgentRuntimes
import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.opencode.AgentRuntime
import dev.ocder.daemon.opencode.PromptResult
import dev.ocder.daemon.tempDir
import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentKind
import dev.ocder.shared.ChatKind
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class TranscriptTest {
    private val db = Db(File(tempDir("chat"), "d"))
    private val events = EventBus(db)
    private val t = Transcript(db, events, keep = 5).also { events.listen(it::onEvent) }

    @Test fun keepsOrderMasksAndPagesBackwards() {
        t.add("a", ChatKind.USER, "merhaba")
        val secret = "sk-" + "a1b2".repeat(6) // depoda sır gibi görünen düz metin olmasın
        t.add("a", ChatKind.AGENT, "anahtar: $secret")
        t.add("b", ChatKind.USER, "başka hesap")
        val all = t.list("a")
        assertEquals(listOf(ChatKind.USER, ChatKind.AGENT), all.map { it.kind })
        assertFalse(all[1].text.contains(secret), all[1].text)
        assertEquals(listOf("merhaba"), t.list("a", before = all[1].seq).map { it.text })
        assertEquals(1, t.list("b").size)
        assertTrue(events.since(0).any { it.type == "chat.entry" })
    }

    @Test fun toolStepsComeFromActivityEventsOnce() {
        events.emit("agent.activity", "id" to "a", "tool" to "bash", "status" to "pending")
        events.emit("agent.activity", "id" to "a", "tool" to "bash", "status" to "running")
        events.emit("agent.activity", "id" to "a", "tool" to "bash", "status" to "completed")
        events.emit("agent.activity", "id" to "a", "tool" to "edit", "status" to "error")
        val tools = t.list("a")
        assertEquals(listOf("bash" to false, "edit" to true), tools.map { it.text to it.error })
        assertTrue(tools.all { it.kind == ChatKind.TOOL })
    }

    @Test fun keepsOnlyTheLastEntriesPerAgent() {
        repeat(120) { t.add("a", ChatKind.USER, "m$it") }
        val left = t.list("a", limit = 500)
        assertTrue(left.size <= 5 + 100, "${left.size}")
        assertEquals("m119", left.last().text)
        t.clear("a"); assertTrue(t.list("a").isEmpty())
    }

    @Test fun boardWorkIsWrittenToTheAgentsTranscript() = runBlocking {
        val inner = object : AgentRuntime {
            override suspend fun run(agentId: String, root: File, title: String, prompt: String, taskId: String?, timeoutMs: Long, readOnly: Boolean) =
                PromptResult("yaptım", error = if (title == "kötü") "zaman aşımı" else null)
            override suspend fun abort(taskId: String) {}
        }
        val rt = AgentRuntimes({ AgentDto(it, "x", kind = AgentKind.OPENCODE) }, inner, inner, transcript = t, headOf = { "h" })
        rt.run("a", File("."), "Testleri yaz", "görev metni", "t1", 1_000, false)
        rt.run("a", File("."), "kötü", "p", "t2", 1_000, false)
        val e = t.list("a")
        assertEquals(listOf(ChatKind.TASK, ChatKind.AGENT, ChatKind.TASK, ChatKind.AGENT), e.map { it.kind })
        assertEquals("Testleri yaz", e[0].title); assertEquals("t1", e[0].taskId); assertEquals("görev metni", e[0].text)
        assertTrue(e[3].error); assertTrue(e[3].text.contains("zaman aşımı"))
    }
}

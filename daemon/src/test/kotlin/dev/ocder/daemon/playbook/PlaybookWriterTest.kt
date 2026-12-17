package dev.ocder.daemon.playbook

import dev.ocder.daemon.board.FakeRuntime
import dev.ocder.shared.NewPlaybook
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

class PlaybookWriterTest {
    private val good = """
        Tamam, şöyle:
        ```json
        {"name":"Sabah özeti","steps":[{"prompt":"Dünkü işleri özetle","target":"AGENT","agentId":"a1"}],
         "triggers":[{"kind":"CRON","cron":"0 9 * * *"}]}
        ```
        Her sabah 9'da çalışır.
    """.trimIndent()

    private fun writer(rt: FakeRuntime) = PlaybookWriter(
        rt,
        validate = { p: NewPlaybook ->
            require(p.steps.isNotEmpty()) { "en az bir adım gerekli" }
            p.steps.forEach { require(it.agentId == "a1") { "bilinmeyen hesap: ${it.agentId}" } }
        },
        agents = { emptyList() }, roles = { emptyList() }, workspaces = { emptyList() },
    )

    @Test
    fun parsesFencedJsonAndNote() {
        val p = PlaybookWriter.parse(good)
        assertEquals("Sabah özeti", p.name)
        assertEquals(1, p.steps.size)
        assertEquals("Her sabah 9'da çalışır.", PlaybookWriter.note(good))
        // Blok yoksa ilk { ile son } arası okunur.
        assertEquals("x", PlaybookWriter.parse("şu: {\"name\":\"x\"} bitti").name)
        assertFailsWith<IllegalArgumentException> { PlaybookWriter.parse("JSON yok") }
    }

    @Test
    fun draftRunsReadOnlyAndFillsWorkspace() = runBlocking {
        val rt = FakeRuntime { good }
        val d = writer(rt).draft("her sabah özet", "a1", File("."), "ws1", null)
        assertEquals("ws1", d.playbook.workspaceId)
        assertEquals("Her sabah 9'da çalışır.", d.note)
        assertEquals(1, rt.calls.size)
        assertTrue(rt.calls[0].readOnly)
        assertTrue(rt.calls[0].prompt.contains("her sabah özet"))
    }

    @Test
    fun invalidDraftIsRetriedOnceWithTheError() = runBlocking {
        val rt = FakeRuntime()
        rt.script += { _ -> "```json\n{\"name\":\"x\",\"steps\":[{\"prompt\":\"p\",\"target\":\"AGENT\",\"agentId\":\"yok\"}]}\n```" }
        rt.script += { _ -> good }
        val d = writer(rt).draft("özet", "a1", File("."), null, null)
        assertEquals("Sabah özeti", d.playbook.name)
        assertEquals(2, rt.calls.size)
        assertTrue(rt.calls[1].prompt.contains("bilinmeyen hesap: yok"))
    }

    @Test
    fun givesUpAfterSecondInvalidDraft() {
        val rt = FakeRuntime { "anlamadım" }
        val e = assertFailsWith<IllegalStateException> { runBlocking { writer(rt).draft("özet", "a1", File("."), null, null) } }
        assertTrue(e.message!!.contains("geçerli bir playbook yazamadı"))
        assertEquals(2, rt.calls.size)
    }
}

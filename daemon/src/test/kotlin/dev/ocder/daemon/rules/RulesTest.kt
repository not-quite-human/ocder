package dev.ocder.daemon.rules

import dev.ocder.daemon.AgentRuntimes
import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.opencode.AgentRuntime
import dev.ocder.daemon.opencode.PromptResult
import dev.ocder.daemon.tempDir
import dev.ocder.shared.AgentDto
import dev.ocder.shared.RuleInput
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class RulesTest {
    private val home = tempDir("rules")
    private val db = Db(File(home, "d"))
    private val dir = File(home, "kurallar")
    private val rules = Rules(db, EventBus(db), dir)

    @Test fun noRulesLeavesPromptUntouched() {
        assertNull(rules.block("bir iş"))
        assertEquals("iş", rules.apply("iş"))
    }

    @Test fun alwaysAndKeywordRulesAreIncludedOthersOnlyMapped() {
        rules.create(RuleInput("Dil", "Yanıtlar Türkçe olsun.", always = true))
        val git = rules.create(RuleInput("Git", "Commit mesajı `Alan: ne değişti` biçiminde.", "commit ya da PR açarken", listOf("Commit", " PR ")))
        val ui = rules.create(RuleInput("Arayüz", "Renkler Theme.kt'den.", "ekran değiştirirken", listOf("ekran")))

        val b = rules.block("Testleri düzelt ve COMMİT at")!!
        assertTrue(b.contains("Yanıtlar Türkçe olsun."))
        assertTrue(b.contains("Commit mesajı"), b)
        assertFalse(b.contains("Renkler Theme.kt'den."), "eşleşmeyen kuralın metni eklenmez")
        assertTrue(b.contains("- Arayüz (${ui.id}): ekran değiştirirken"), b)
        assertEquals(listOf("commit", "pr"), git.keywords)

        assertFalse(rules.block("autocommit açık")!!.contains("Commit mesajı"), "anahtar kelime yalnızca kelime başında eşleşir")
        assertTrue(rules.block("ekranlarda düzeltme")!!.contains("Renkler Theme.kt'den."), "Türkçe ekler eşleşmeyi bozmaz")
        // Yalnızca "her zaman" kuralı eşleşirse harita yine diğerlerini gösterir.
        val plain = rules.block("selam")!!
        assertTrue(plain.contains("### Kural haritası") && plain.contains("Git (${git.id})"))
    }

    @Test fun filesAndMapFollowChanges() {
        val r = rules.create(RuleInput("Test", "Her değişiklikte test yaz.", always = true))
        assertTrue(File(dir, "${r.id}.md").readText().contains("Her değişiklikte test yaz."))
        assertTrue(File(dir, "HARITA.md").readText().contains("Test (${r.id}.md) · her zaman"))
        rules.update(r.id, RuleInput("Test", "Değişti.", always = false, keywords = listOf("test")))
        assertTrue(File(dir, "${r.id}.md").readText().contains("Değişti."))
        rules.delete(r.id)
        assertFalse(File(dir, "${r.id}.md").exists())
        assertFailsWith<IllegalArgumentException> { rules.create(RuleInput(" ", "x")) }
        assertFailsWith<NoSuchElementException> { rules.delete("yokyokyo") }
    }

    @Test fun chatGetsRulesOncePerSessionUntilTheyChange() {
        rules.create(RuleInput("Dil", "Türkçe.", always = true))
        assertTrue(rules.forChat("a", "merhaba", false).contains("Türkçe."))
        assertEquals("nasılsın", rules.forChat("a", "nasılsın", false))
        assertTrue(rules.forChat("a", "yeni", true).contains("Türkçe."))
        rules.create(RuleInput("Kısa", "Kısa yaz.", always = true))
        assertTrue(rules.forChat("a", "tekrar", false).contains("Kısa yaz."))
        assertTrue(rules.forChat("b", "başka hesap", false).contains("Türkçe."))
    }

    @Test fun boardWorkGetsRulesButTranscriptKeepsTheTask() = runBlocking {
        rules.create(RuleInput("Dil", "Türkçe.", always = true))
        var got = ""
        val inner = object : AgentRuntime {
            override suspend fun run(agentId: String, root: File, title: String, prompt: String, taskId: String?, timeoutMs: Long, readOnly: Boolean): PromptResult {
                got = prompt; return PromptResult("tamam")
            }
            override suspend fun abort(taskId: String) {}
        }
        AgentRuntimes({ AgentDto(it, "x") }, inner, inner, rules = rules, headOf = { "h" }).run("a", File("."), "Görev", "işi yap", "t1", 1_000, false)
        assertTrue(got.startsWith("## Kullanıcının ortak kuralları") && got.endsWith("işi yap"), got)
    }
}

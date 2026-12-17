package dev.ocder.app.ui

import dev.ocder.shared.AgentKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class InstallGuidesTest {
    @Test fun idsAreUnique() {
        assertEquals(installGuides.size, installGuides.map { it.id }.toSet().size)
    }

    @Test fun everyProviderOpensAGuide() {
        AgentKind.entries.forEach { assertTrue("rehber yok: $it", guidesFor(it).isNotEmpty()) }
        assertEquals("opencode", guidesFor(AgentKind.OPENCODE).first().id)
        assertEquals("claude-code", guidesFor(AgentKind.CLAUDE_CODE).first().id)
        assertEquals("gemini-cli", guidesFor(AgentKind.GEMINI).first().id)
        assertEquals("codex", guidesFor(AgentKind.OPENAI).first().id)
    }

    @Test fun everyGuideIsComplete() {
        installGuides.forEach { g ->
            assertTrue("özet boş: ${g.id}", g.summary.isNotBlank())
            assertTrue("kopyalanacak komut yok: ${g.id}", g.steps.any { it.command != null })
            assertTrue("kaynak https değil: ${g.id}", g.source.startsWith("https://"))
        }
    }

    @Test fun commandsAreSafeToPaste() {
        installGuides.flatMap { it.steps }.mapNotNull { it.command }.forEach { c ->
            assertEquals("baştaki ya da sondaki boşluk: $c", c.trim(), c)
            assertFalse("çok satırlı: $c", '\n' in c)
            assertFalse("sudo Termux'ta yok: $c", c.startsWith("sudo"))
        }
    }

    @Test fun claudeCodeKeepsTheDoctorHint() {
        // Sistem kontrolü (daemon Doctor.kt) aynı npm komutunu önerir; ikisi ayrışmasın.
        assertTrue(guidesFor(AgentKind.CLAUDE_CODE).first().steps.any { it.command == "npm install -g @anthropic-ai/claude-code" })
    }

    @Test fun apiAccountsSayNothingToInstall() {
        listOf(AgentKind.GEMINI, AgentKind.OPENAI, AgentKind.ANTHROPIC).forEach { assertNotNull(guideIntro(it)) }
        assertNull(guideIntro(AgentKind.OPENCODE))
        assertNull(guideIntro(AgentKind.CLAUDE_CODE))
    }
}

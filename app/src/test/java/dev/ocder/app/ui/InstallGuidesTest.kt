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


    @Test fun claudeCodeUsesTheOfficialInstallerInUbuntu() {
        // Termux'ta npm ile kurulan güncel Claude Code çalışmaz; rehber resmî Linux komutunu Ubuntu'da gösterir.
        val cmds = guidesFor(AgentKind.CLAUDE_CODE).first().steps.mapNotNull { it.command }
        assertTrue(cmds.contains("curl -fsSL https://claude.ai/install.sh | bash"))
        assertFalse(cmds.any { it.startsWith("npm ") })
    }

    @Test fun codexUsesTheOfficialInstallerInUbuntu() {
        val g = guidesFor(AgentKind.OPENAI).first()
        assertEquals(GuideSupport.OCDER, g.support)
        assertTrue(g.steps.mapNotNull { it.command }.contains("curl -fsSL https://chatgpt.com/codex/install.sh | sh"))
    }

    @Test fun openCodeGuideCoversLoginAndWorkspace() {
        // OpenCode'u Ocder kurar; rehber hesabı bağlamayı ve projeyi çalışma alanı yapmayı anlatmalı.
        val texts = guidesFor(AgentKind.OPENCODE).first().steps.joinToString(" ") { it.text }
        assertTrue(texts.contains("Termux'ta giriş yap"))
        assertTrue(texts.contains("Çalışma alanı yap"))
    }

    @Test fun apiAccountsSayNothingToInstall() {
        listOf(AgentKind.GEMINI, AgentKind.OPENAI, AgentKind.ANTHROPIC).forEach { assertNotNull(guideIntro(it)) }
        assertNull(guideIntro(AgentKind.OPENCODE))
        assertNull(guideIntro(AgentKind.CLAUDE_CODE))
    }
}

package dev.ocder.shared

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class MaskTest {
    private fun hidden(secret: String, text: String = "anahtar: $secret bitti") {
        val m = mask(text)
        assertFalse(m.contains(secret), "sızdı: $m")
        assertTrue(m.contains("***"), m)
    }

    @Test fun openai() = hidden("sk-proj-abcdefghijklmnopqrstuvwx1234")
    @Test fun anthropic() = hidden("sk-ant-api03-abcdefghijklmnopqrstuvwxyz0123")
    @Test fun google() = hidden("AIzaSyA1234567890abcdefghijklmnopqrstu")
    @Test fun githubClassic() = hidden("ghp_abcdefghijklmnopqrstuvwxyz0123456789")
    @Test fun githubOauth() = hidden("gho_abcdefghijklmnopqrstuvwxyz0123456789")
    @Test fun githubFineGrained() = hidden("github_pat_11ABCDEFG0123456789_abcdefghijklmnopqrstuvwxyz")
    @Test fun bearer() = hidden("Bearer abc.def-ghi_jkl", "Authorization: Bearer abc.def-ghi_jkl")
    @Test fun basic() = hidden("Basic b3BlbmNvZGU6c2VjcmV0", "Authorization: Basic b3BlbmNvZGU6c2VjcmV0")
    @Test fun longHex() = hidden("0123456789abcdef0123456789abcdef01234567")
    @Test fun keepsLastFour() = assertTrue(mask("ghp_abcdefghijklmnopqrstuvwxyz0123456789").endsWith("6789"))
    @Test fun leavesNormalText() = assertEquals("git commit -m 'düzelt'", mask("git commit -m 'düzelt'"))
    @Test fun leavesShortWords() = assertEquals("sk-1 ve ghp kısa", mask("sk-1 ve ghp kısa"))
    @Test fun leavesGitShas() = assertEquals("commit 1a2b3c4d", mask("commit 1a2b3c4d"))
}

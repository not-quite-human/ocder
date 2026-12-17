package dev.ocder.daemon

import dev.ocder.shared.DoctorCheckDto
import dev.ocder.shared.DoctorDto
import kotlinx.coroutines.runBlocking
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

class DoctorTest {
    @Test fun missingOptionalToolIsOnlyAWarning() = runBlocking {
        val paths = OcderPaths(tempDir("doc")).ensure()
        val r = Doctor.run(paths, listOf("/yok/boyle/opencode"), listOf("/yok/boyle/claude"))
        val oc = r.checks.first { it.name == "opencode" }
        assertFalse(oc.ok); assertFalse(oc.required); assertNotNull(oc.hint)
        assertTrue(r.checks.first { it.name == "java" }.ok)
        assertTrue(r.checks.first { it.name == "~/.ocder izinleri" }.ok)
        // Ubuntu (proot-distro) bu makinede yok: yalnızca uyarı, ipucu kurulumu gösterir.
        val ub = r.checks.first { it.name == "ubuntu" }
        assertFalse(ub.required)
        if (!ub.ok) assertEquals(Doctor.UBUNTU_HINT, ub.hint)
        assertEquals(Doctor.CLAUDE_HINT, r.checks.first { it.name == "claude" }.hint)
        r.checks.first { it.name == "codex" }.let { cx -> assertFalse(cx.required); if (!cx.ok) assertEquals(Doctor.CODEX_HINT, cx.hint) }
    }

    @Test fun blankCommandDoesNotCrash() = runBlocking {
        val paths = OcderPaths(tempDir("doc2")).ensure()
        val r = Doctor.run(paths, emptyList(), emptyList())
        assertFalse(r.checks.first { it.name == "opencode" }.ok)
    }

    @Test fun overallOkIgnoresOptional() {
        val d = DoctorDto(listOf(DoctorCheckDto("a", true, true, ""), DoctorCheckDto("b", false, false, "")))
        assertTrue(d.ok)
        assertFalse(DoctorDto(listOf(DoctorCheckDto("a", false, true, ""))).ok)
    }

    @Test fun storageAndFormat() {
        val dir = tempDir("st")
        assertTrue(Doctor.storage(dir).ok)
        assertFalse(Doctor.storage(File(dir, "yok")).ok)
        val text = Doctor.format(DoctorDto(listOf(DoctorCheckDto("git", false, true, "bulunamadı", "pkg install git"))))
        assertEquals("✗ git: bulunamadı  → pkg install git", text)
    }
}

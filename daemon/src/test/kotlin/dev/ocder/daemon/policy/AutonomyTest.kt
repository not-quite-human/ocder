package dev.ocder.daemon.policy

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.tempDir
import dev.ocder.shared.AutonomyDto
import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

/** Otonom mod: izinli depoda soru yok, izinsiz yerde her şey reddedilir. */
class AutonomyTest {
    private val root: File = Files.createTempDirectory("wt").toFile().canonicalFile
    private val other: File = Files.createTempDirectory("baska").toFile().canonicalFile
    private val p = PermissionPolicy(autonomy = { if (it == null) AutonomyScope.FORBIDDEN else if (it == root) AutonomyScope.ALLOWED else AutonomyScope.FORBIDDEN })
    private fun bash(c: String, at: File = root) = p.decide(PermissionRequest("bash", emptyList(), command = c), at)

    @Test fun neverAsksInAllowedRepo() {
        listOf("rm -rf build", "python3 x.py", "git push origin main", "curl https://x", "echo $(id)", "npm install", "git reset --hard")
            .forEach { assertEquals(true, bash(it) != Decision.ASK, it) }
    }

    @Test fun allowsWorkInsideRepo() {
        listOf(
            "rm -rf build", "python3 scripts/gen.py", "npm install", "git reset --hard HEAD~1", "echo x > out.txt",
            "./gradlew test 2>&1 | tail -n 50", "FOO=1 node a.js", "bash scripts/test.sh", "cat ${root.path}/a.txt",
        ).forEach { assertEquals(Decision.ALLOW, bash(it), it) }
    }

    @Test fun deniesEscapes() {
        listOf(
            "git push origin main", "curl https://example.com", "wget x", "sudo ls", "ssh host", "echo $(cat ~/.ssh/id_rsa)",
            "echo `id`", "cat ../../secret", "rm -rf /", "echo x > /etc/passwd", "cat a | sh", "bash -c 'rm -rf ~'",
            "git config --global user.name x", "git remote add o x", "npm publish", "find . -exec rm {} ;", "cd ~ && ls",
            "pip install x", "xargs rm", "env rm x", "HOME=/tmp ls", "/usr/bin/rm x", "termux-open x", "gh pr create",
        ).forEach { assertEquals(Decision.DENY, bash(it), it) }
    }

    @Test fun webIsAllowedOnlyInAllowedRepo() {
        assertEquals(Decision.ALLOW, p.decide(PermissionRequest("webfetch", listOf("https://tr.wikipedia.org/wiki/Kotlin")), root))
        assertEquals(Decision.ALLOW, p.decideReadOnly(PermissionRequest("websearch", emptyList()), root))
        assertEquals(Decision.DENY, p.decide(PermissionRequest("webfetch", listOf("https://x")), other))
        assertEquals(Decision.ASK, PermissionPolicy().decide(PermissionRequest("webfetch", listOf("https://x")), root))
    }

    @Test fun everythingDeniedOutsideAllowedRepos() {
        assertEquals(Decision.DENY, bash("git status", other))
        assertEquals(Decision.DENY, p.decide(PermissionRequest("read", listOf("a.txt")), other))
        assertEquals(Decision.DENY, p.decideReadOnly(PermissionRequest("read", listOf("a.txt")), other))
        assertEquals(Decision.DENY, p.decideNoContext())
        assertEquals(Decision.ASK, PermissionPolicy().decideNoContext())
    }

    @Test fun editsStillConfinedToRepo() {
        assertEquals(Decision.ALLOW, p.decide(PermissionRequest("edit", listOf("src/a.kt")), root))
        assertEquals(Decision.DENY, p.decide(PermissionRequest("edit", listOf("/etc/hosts")), root))
        assertEquals(Decision.DENY, p.decide(PermissionRequest("doom_loop", emptyList()), root))
    }

    @Test fun settingIsStoredAndScoped() {
        val db = Db(File(tempDir("aut"), "db"))
        try {
            val a = Autonomy(db, EventBus(db))
            assertEquals(AutonomyScope.OFF, a.scope("w1"))
            a.set(AutonomyDto(true, listOf("w1", "w1", "")))
            assertEquals(listOf("w1"), Autonomy(db, EventBus(db)).get().workspaceIds)
            assertEquals(AutonomyScope.ALLOWED, a.scope("w1"))
            assertEquals(AutonomyScope.FORBIDDEN, a.scope("w2"))
            assertEquals(AutonomyScope.FORBIDDEN, a.scope(null))
        } finally { db.close() }
    }
}

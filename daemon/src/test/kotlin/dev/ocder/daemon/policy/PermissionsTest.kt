package dev.ocder.daemon.policy

import java.io.File
import java.nio.file.Files
import kotlin.test.Test
import kotlin.test.assertEquals

class PermissionsTest {
    private val root: File = Files.createTempDirectory("wt").toFile().canonicalFile
    private val p = PermissionPolicy()
    private fun cmd(c: String) = p.decideCommand(c, root)

    @Test fun allowsListedGit() = assertEquals(Decision.ALLOW, cmd("git status"))
    @Test fun allowsGradle() = assertEquals(Decision.ALLOW, cmd("./gradlew test --info"))
    @Test fun asksPush() = assertEquals(Decision.ASK, cmd("git push origin main"))
    @Test fun asksRm() = assertEquals(Decision.ASK, cmd("rm -rf build"))
    @Test fun asksCurl() = assertEquals(Decision.ASK, cmd("curl https://example.com"))
    @Test fun asksUnknown() = assertEquals(Decision.ASK, cmd("python3 evil.py"))
    @Test fun chainWithDangerIsAsk() = assertEquals(Decision.ASK, cmd("git status && rm -rf /"))
    @Test fun chainAllAllowed() = assertEquals(Decision.ALLOW, cmd("git add -A && git commit -m 'x; y'"))
    @Test fun pipeIsEvaluated() = assertEquals(Decision.ASK, cmd("cat a.txt | sh"))
    @Test fun substitutionIsAsk() = assertEquals(Decision.ASK, cmd("echo $(cat ~/.ssh/id_rsa)"))
    @Test fun backtickIsAsk() = assertEquals(Decision.ASK, cmd("echo `id`"))
    @Test fun redirectIsAsk() = assertEquals(Decision.ASK, cmd("echo x > /etc/passwd"))
    @Test fun quotedGtIsFine() = assertEquals(Decision.ALLOW, cmd("git commit -m 'a > b'"))
    @Test fun envPrefixIsAsk() = assertEquals(Decision.ASK, cmd("LD_PRELOAD=x ls"))
    @Test fun parentEscapeIsAsk() = assertEquals(Decision.ASK, cmd("cat ../../secret"))
    @Test fun absoluteOutsideIsAsk() = assertEquals(Decision.ASK, cmd("cat /data/data/com.termux/files/home/.ocder/daemon.token"))
    @Test fun absoluteInsideIsAllowed() = assertEquals(Decision.ALLOW, cmd("cat ${root.path}/a.txt"))
    @Test fun unclosedQuoteIsAsk() = assertEquals(Decision.ASK, cmd("echo 'oops"))
    @Test fun findDeleteIsAsk() = assertEquals(Decision.ASK, cmd("find . -name x -delete"))

    @Test fun editInside() = assertEquals(Decision.ALLOW, p.decide(PermissionRequest("edit", listOf("src/a.kt")), root))
    @Test fun editOutside() = assertEquals(Decision.DENY, p.decide(PermissionRequest("edit", listOf("/etc/hosts")), root))
    @Test fun editEscape() = assertEquals(Decision.DENY, p.decide(PermissionRequest("edit", listOf("../x.kt")), root))
    @Test fun editViaSymlinkEscape() {
        val outside = Files.createTempDirectory("out").toFile()
        Files.createSymbolicLink(File(root, "link").toPath(), outside.toPath())
        assertEquals(Decision.DENY, p.decide(PermissionRequest("edit", listOf("link/evil.kt")), root))
    }
    @Test fun externalDirDenied() = assertEquals(Decision.DENY, p.decide(PermissionRequest("external_directory", listOf("/sdcard/*")), root))
    @Test fun webfetchAsks() = assertEquals(Decision.ASK, p.decide(PermissionRequest("webfetch", listOf("https://x")), root))
    @Test fun bashViaRequest() = assertEquals(Decision.ASK, p.decide(PermissionRequest("bash", listOf("rm -rf secret")), root))
    @Test fun unknownAsks() = assertEquals(Decision.ASK, p.decide(PermissionRequest("something_new", emptyList()), root))
}

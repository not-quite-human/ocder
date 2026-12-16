package dev.ocder.daemon

import java.io.File
import java.nio.file.Files

fun tempDir(prefix: String = "ocder"): File = Files.createTempDirectory(prefix).toFile().canonicalFile

fun sh(dir: File, vararg cmd: String): String {
    val p = ProcessBuilder(*cmd).directory(dir).redirectErrorStream(true).start()
    val out = p.inputStream.bufferedReader().readText()
    check(p.waitFor() == 0) { "${cmd.joinToString(" ")}: $out" }
    return out.trim()
}

fun gitRepo(): File {
    val d = tempDir("repo")
    sh(d, "git", "init", "-q", "-b", "main")
    sh(d, "git", "config", "user.name", "t"); sh(d, "git", "config", "user.email", "t@t")
    File(d, "README.md").writeText("merhaba\n")
    sh(d, "git", "add", "-A"); sh(d, "git", "commit", "-q", "-m", "ilk")
    return d
}

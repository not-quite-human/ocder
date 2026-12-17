package dev.ocder.daemon

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermissions
import java.security.SecureRandom

/** `~/.ocder` dizin düzeni. Kök ve alt dizinler 700, sır dosyaları 600. */
class OcderPaths(val root: File) {
    /** H2 dosya öneki (H2 `.mv.db` uzantısını kendisi ekler). */
    val db = File(root, "daemon")
    val token = File(root, "daemon.token")
    /** 3.1 MCP sunucusunun kalıcı token'ı (panel token'ından ayrı). */
    val mcpToken = File(root, "mcp.token")
    val accounts = File(root, "accounts")
    val github = File(root, "github")
    val repos = File(root, "repos")
    val worktrees = File(root, "worktrees")
    val logs = File(root, "logs")
    /** 2.5 Sağlayıcı anahtarları (AES-GCM ile şifreli). */
    val secrets = File(root, "secrets")
    /** Ortak kurallar: HARITA.md ve her kural için bir dosya (yapay zekâların ve kullanıcının okuması için). */
    val rules = File(root, "kurallar")

    fun ensure(): OcderPaths {
        listOf(root, accounts, github, repos, worktrees, logs, secrets, rules).forEach { secureDir(it) }
        return this
    }

    fun account(id: String) = File(accounts, requireId(id))
    fun githubConfig(id: String) = File(github, requireId(id))
    fun worktree(taskId: String) = File(worktrees, requireId(taskId))
    fun repo(fullName: String): File {
        require(REPO_RX.matches(fullName)) { "geçersiz depo adı" }
        return File(repos, fullName)
    }

    companion object {
        fun default(): OcderPaths {
            val override = System.getenv("OCDER_HOME")
            return OcderPaths(File(override ?: (System.getProperty("user.home") + "/.ocder")))
        }
    }
}

val ID_RX = Regex("^[a-z0-9]{8}$")
val REPO_RX = Regex("^[A-Za-z0-9_.-]{1,100}/[A-Za-z0-9_.-]{1,100}$")

private val rnd = SecureRandom()
private const val ALPHABET = "abcdefghijklmnopqrstuvwxyz0123456789"

fun newId(): String = (1..8).map { ALPHABET[rnd.nextInt(ALPHABET.length)] }.joinToString("")

fun requireId(id: String): String {
    require(ID_RX.matches(id)) { "geçersiz kimlik" }
    return id
}

fun randomSecret(bytes: Int = 32): String {
    val b = ByteArray(bytes); rnd.nextBytes(b)
    return java.util.Base64.getUrlEncoder().withoutPadding().encodeToString(b)
}

private fun posix(): Boolean = runCatching {
    Files.getFileAttributeView(File("/").toPath(), java.nio.file.attribute.PosixFileAttributeView::class.java) != null
}.getOrDefault(false)

fun secureDir(f: File) {
    f.mkdirs()
    if (posix()) Files.setPosixFilePermissions(f.toPath(), PosixFilePermissions.fromString("rwx------"))
}

fun writeSecret(f: File, content: String) {
    f.parentFile?.let { secureDir(it) }
    val tmp = File(f.parentFile, ".${f.name}.tmp")
    tmp.delete()
    tmp.createNewFile()
    if (posix()) Files.setPosixFilePermissions(tmp.toPath(), PosixFilePermissions.fromString("rw-------"))
    tmp.writeText(content)
    Files.move(tmp.toPath(), f.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE)
}

/** `child`, `parent`'ın içinde mi (sembolik bağlar çözülerek)? */
fun isInside(parent: File, child: File): Boolean {
    val p = runCatching { parent.toPath().toRealPath() }.getOrElse { parent.toPath().toAbsolutePath().normalize() }
    var c = child.toPath().toAbsolutePath().normalize()
    // Henüz var olmayan dosyalar için var olan en yakın atayı çöz.
    var suffix = java.nio.file.Paths.get("")
    while (!Files.exists(c) && c.parent != null) { suffix = c.fileName.resolve(suffix); c = c.parent }
    val real = runCatching { c.toRealPath().resolve(suffix).normalize() }.getOrElse { c.resolve(suffix).normalize() }
    return real.startsWith(p)
}

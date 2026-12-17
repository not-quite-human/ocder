package dev.ocder.daemon

import dev.ocder.shared.DoctorCheckDto
import dev.ocder.shared.DoctorDto
import java.io.File
import kotlin.time.Duration.Companion.seconds

/**
 * Sistem kontrolü: Termux'taki araçların varlığı ve sürümleri, Ubuntu (proot-distro), `~/.ocder` izinleri, depolama erişimi.
 * OpenCode ve Claude Code Ubuntu'da çalışır; `~/.ocder/bin/opencode` ve `claude` oraya giden başlatıcılardır (install.sh yazar).
 * Hem `ocder-daemon doctor` komutu hem panelin `GET /doctor` ucu bunu kullanır.
 */
object Doctor {
    /** Araçlar Ubuntu'da çalışır; Ubuntu'yu ve Claude Code'u Ocder kurulumu kurar. */
    const val UBUNTU_HINT = "Kurulumu yeniden çalıştır; Ocder Ubuntu'yu proot-distro ile kurar."
    const val CODEX_HINT = "Sadece OpenAI Codex CLI kullanacaksan gerekir. Kurulumu yeniden çalıştır; Ocder Codex'i Ubuntu'ya resmî komutla kurar."
    const val CLAUDE_HINT = "Sadece Claude Code hesabı kullanacaksan gerekir. Kurulumu yeniden çalıştır; Ocder Claude Code'u Ubuntu'ya resmî komutla kurar."

    private data class Tool(val name: String, val argv: List<String>, val required: Boolean, val hint: String)

    suspend fun run(paths: OcderPaths, opencode: List<String>, claude: List<String>, gh: String = "gh"): DoctorDto {
        val tools = listOf(
            Tool("java", listOf("java", "-version"), true, "Termux'ta: pkg install openjdk-21"),
            Tool("git", listOf("git", "--version"), true, "Termux'ta: pkg install git"),
            Tool("gh", listOf(gh, "--version"), true, "Termux'ta: pkg install gh"),
            Tool("ubuntu", listOf("proot-distro", "login", "ubuntu", "--", "true"), false, UBUNTU_HINT),
            Tool("opencode", opencode + "--version", false, "Kurulumu yeniden çalıştır; Ocder OpenCode'u Ubuntu'da çalıştırır."),
            Tool("claude", claude + "--version", false, CLAUDE_HINT),
            Tool("codex", listOf(File(paths.root, "bin/codex").takeIf { it.canExecute() }?.path ?: "codex", "--version"), false, CODEX_HINT),
        )
        val checks = tools.map { t ->
            val r = if (t.argv.firstOrNull().isNullOrBlank()) ProcResult(127, "", "komut boş")
            else Proc.run(t.argv, timeout = 20.seconds)
            DoctorCheckDto(
                name = t.name,
                ok = r.ok,
                required = t.required,
                detail = if (r.ok) r.output.lineSequence().firstOrNull { it.isNotBlank() }?.trim()?.take(160) ?: "var"
                else "bulunamadı",
                hint = if (r.ok) null else t.hint,
            )
        }.toMutableList()
        checks += permissions(paths.root)
        checks += storage(File(System.getProperty("user.home") ?: "/", "storage/downloads"))
        return DoctorDto(checks)
    }

    internal fun permissions(root: File): DoctorCheckDto {
        val mode = runCatching {
            java.nio.file.Files.getPosixFilePermissions(root.toPath()).let { java.nio.file.attribute.PosixFilePermissions.toString(it) }
        }.getOrNull()
        val ok = mode == null || mode == "rwx------"
        return DoctorCheckDto(
            name = "~/.ocder izinleri", ok = ok, required = true,
            detail = mode ?: "denetlenemedi",
            hint = if (ok) null else "Termux'ta: chmod 700 ~/.ocder",
        )
    }

    internal fun storage(downloads: File): DoctorCheckDto {
        val ok = downloads.isDirectory
        return DoctorCheckDto(
            name = "İndirilenler erişimi", ok = ok, required = false,
            detail = if (ok) downloads.path else "yok",
            hint = if (ok) null else "Yerel klasör kullanacaksan Termux'ta bir kez: termux-setup-storage",
        )
    }

    fun format(d: DoctorDto): String = d.checks.joinToString("\n") { c ->
        val mark = when { c.ok -> "✓"; c.required -> "✗"; else -> "!" }
        "$mark ${c.name}: ${c.detail}" + (c.hint?.let { "  → $it" } ?: "")
    }
}

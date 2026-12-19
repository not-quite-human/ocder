package dev.ocder.daemon.policy

import dev.ocder.daemon.isInside
import java.io.File

enum class Decision { ALLOW, DENY, ASK }

data class PermissionRequest(
    /** OpenCode izin türü: bash, edit, read, webfetch, external_directory, doom_loop, ... */
    val permission: String,
    val patterns: List<String>,
    val command: String? = null,
    val path: String? = null,
)

/**
 * Ajanların komut ve dosya isteklerini kurallarla karara bağlar.
 * Belirsiz her durum ASK'tır; çalışma dizini dışı her yazma DENY'dır.
 */
class PermissionPolicy(
    val allow: List<String> = DEFAULT_ALLOW,
    val alwaysAsk: List<String> = DEFAULT_ASK,
    /** Otonom mod: dizinin yeri. null dizin, bağlamı bilinmeyen oturumdur. */
    private val autonomy: (File?) -> AutonomyScope = { AutonomyScope.OFF },
) {
    /**
     * Otonom mod kapalıyken kurallar (ASK kullanıcıya gider). İzinli depoda ASK yerine [decideAutonomous]
     * karar verir; izinsiz yerde her şey DENY'dır.
     */
    fun decide(req: PermissionRequest, root: File): Decision = when (autonomy(root)) {
        AutonomyScope.OFF -> decideRules(req, root)
        AutonomyScope.FORBIDDEN -> Decision.DENY
        AutonomyScope.ALLOWED -> decideRules(req, root).let { if (it == Decision.ASK) decideAutonomous(req, root) else it }
    }

    /** Oturumu bilinmeyen istek (ör. panel dışından açılan OpenCode oturumu): otonom modda sorulmaz, reddedilir. */
    fun decideNoContext(): Decision = if (autonomy(null) == AutonomyScope.OFF) Decision.ASK else Decision.DENY

    private fun decideRules(req: PermissionRequest, root: File): Decision = when (req.permission) {
        "bash" -> {
            val cmds = (listOfNotNull(req.command) + req.patterns).distinct().ifEmpty { return Decision.ASK }
            cmds.map { decideCommand(it, root) }.worst()
        }
        "edit", "write", "patch", "multiedit" -> paths(req).map { if (isInside(root, resolve(root, it))) Decision.ALLOW else Decision.DENY }.worstOr(Decision.DENY)
        "read", "list", "glob", "grep", "codesearch", "lsp" -> paths(req).map { if (isInside(root, resolve(root, it))) Decision.ALLOW else Decision.DENY }.worstOr(Decision.ALLOW)
        "external_directory" -> Decision.DENY
        "todowrite", "todoread", "task", "skill" -> Decision.ALLOW
        else -> Decision.ASK // webfetch, websearch, doom_loop ve bilinmeyenler
    }

    private fun paths(req: PermissionRequest) = (listOfNotNull(req.path) + req.patterns).filter { it.isNotBlank() && it != "*" }

    private fun resolve(root: File, p: String): File = File(p).let { if (it.isAbsolute) it else File(root, p) }

    /** Salt okunur oturumlar (planlama): düzenleme yok, sadece okuma komutları. */
    fun decideReadOnly(req: PermissionRequest, root: File): Decision = when (autonomy(root)) {
        AutonomyScope.FORBIDDEN -> Decision.DENY
        // Otonom modda soru soran ajan (ör. yönetici) web'den bilgi çekebilir.
        AutonomyScope.ALLOWED -> if (req.permission in WEB) Decision.ALLOW else decideReadOnlyRules(req, root)
        AutonomyScope.OFF -> decideReadOnlyRules(req, root)
    }

    private fun decideReadOnlyRules(req: PermissionRequest, root: File): Decision = when (req.permission) {
        "bash" -> {
            val cmds = (listOfNotNull(req.command) + req.patterns).distinct()
            val ok = cmds.isNotEmpty() && cmds.all { c ->
                decideCommand(c, root) == Decision.ALLOW &&
                    (splitChain(c) ?: emptyList()).all { seg -> tokenize(seg)?.let { READ_ONLY.any { r -> matches(r, it, "") } } == true }
            }
            if (ok) Decision.ALLOW else Decision.DENY
        }
        "read", "list", "glob", "grep", "codesearch", "lsp", "todowrite", "todoread" -> decide(req, root)
        else -> Decision.DENY
    }

    /**
     * Otonom modda kuralların "sor" dediği istek: kullanıcı yok, karar burada verilir. Web'den bilgi okuma serbest;
     * komut yalnızca çalışma dizininde kalıyorsa ve yasak listesinde değilse çalışır; geri kalan her şey DENY'dır.
     */
    fun decideAutonomous(req: PermissionRequest, root: File): Decision = when (req.permission) {
        in WEB -> Decision.ALLOW
        "bash" -> (listOfNotNull(req.command) + req.patterns).distinct().ifEmpty { return Decision.DENY }
            .map { autonomousCommand(it, root) }.let { if (it.all { d -> d == Decision.ALLOW }) Decision.ALLOW else Decision.DENY }
        else -> Decision.DENY // doom_loop, external_directory ve bilinmeyenler
    }

    /** Otonom komut kararı: ALLOW ya da DENY (hiç ASK değil). */
    fun autonomousCommand(command: String, root: File): Decision {
        val cmd = command.trim()
        if (cmd.isEmpty() || cmd.contains("$(") || cmd.contains('`') || cmd.contains("<(") || cmd.contains(">(")) return Decision.DENY
        // Yönlendirme yalnızca çalışma dizinine (ya da /dev/null'a) yazabilir; doğrulanınca komuttan çıkarılır.
        val plain = stripQuoted(cmd)
        for (m in REDIRECT.findAll(plain)) {
            val target = m.groupValues[2]
            if (target.startsWith("&") || target == "/dev/null") continue
            if (!pathInside(root, target)) return Decision.DENY
        }
        val segments = splitChain(cmd.replace(REDIRECT, " ")) ?: return Decision.DENY
        for (seg in segments) {
            var words = tokenize(seg) ?: return Decision.DENY
            // Başta ortam değişkeni ataması (FOO=1 cmd): değişkenler atlanır, değerleri yol olarak denetlenir.
            while (words.isNotEmpty() && ASSIGN.containsMatchIn(words[0])) {
                if (!argInside(root, words[0].substringAfter('='))) return Decision.DENY
                words = words.drop(1)
            }
            if (words.isEmpty()) continue
            val name = words[0].substringAfterLast('/')
            if (name in AUTONOMY_DENY || name.startsWith("termux-")) return Decision.DENY
            if (name in SHELLS && (words.size == 1 || words.drop(1).any { it == "-c" || (it.startsWith("-") && it.contains('c')) })) return Decision.DENY
            if (name == "git" && words.drop(1).firstOrNull { !it.startsWith("-") } in GIT_DENY) return Decision.DENY
            if (name == "git" && words.any { it == "--global" || it == "--system" }) return Decision.DENY
            if (name in setOf("npm", "pnpm", "yarn") && "publish" in words) return Decision.DENY
            if (name == "find" && words.any { it in FIND_DANGEROUS }) return Decision.DENY
            if (words[0].contains('/') && !argInside(root, words[0])) return Decision.DENY
            if (words.drop(1).any { !argInside(root, it.substringAfter('=', it)) }) return Decision.DENY
        }
        return Decision.ALLOW
    }

    /** Yol gibi görünen argüman (mutlak, `~` ya da `..` içeren) çalışma dizininde mi; diğerleri serbest. */
    private fun argInside(root: File, arg: String): Boolean {
        if (arg.startsWith("-") && !arg.contains('=')) return true
        if (!(arg.contains("..") || arg.startsWith("/") || arg.startsWith("~"))) return true
        return pathInside(root, arg)
    }

    private fun pathInside(root: File, p: String): Boolean {
        val f = File(p.replaceFirst(Regex("^~"), System.getProperty("user.home")))
        return isInside(root, if (f.isAbsolute) f else File(root, p))
    }

    fun decideCommand(command: String, root: File): Decision {
        val cmd = command.trim()
        if (cmd.isEmpty()) return Decision.ASK
        // Komut ikamesi ve yönlendirme her zaman sorulur.
        if (cmd.contains("$(") || cmd.contains('`') || Regex("(^|[^0-9&])[<>]").containsMatchIn(stripQuoted(cmd))) return Decision.ASK
        val segments = splitChain(cmd) ?: return Decision.ASK
        return segments.map { decideSimple(it, root) }.worst()
    }

    private fun decideSimple(segment: String, root: File): Decision {
        val words = tokenize(segment) ?: return Decision.ASK
        if (words.isEmpty()) return Decision.ASK
        if (Regex("^[A-Za-z_][A-Za-z0-9_]*=").containsMatchIn(words[0])) return Decision.ASK
        val joined = words.joinToString(" ")
        if (alwaysAsk.any { matches(it, words, joined) }) return Decision.ASK
        if (words[0] == "find" && words.any { it in FIND_DANGEROUS }) return Decision.ASK
        if (allow.none { matches(it, words, joined) }) return Decision.ASK
        // İzinli komutun yol argümanları çalışma dizininde kalmalı.
        for (arg in words.drop(1)) {
            if (arg.startsWith("-")) continue
            if (arg.contains("..") || arg.startsWith("/") || arg.startsWith("~")) {
                if (!isInside(root, File(arg.replaceFirst("~", System.getProperty("user.home"))).let { if (it.isAbsolute) it else File(root, arg) })) return Decision.ASK
            }
        }
        return Decision.ALLOW
    }

    /** Kural: boşlukla ayrılmış önek; `*` son kelimede joker. */
    private fun matches(rule: String, words: List<String>, joined: String): Boolean {
        val r = rule.trim().split(Regex("\\s+"))
        if (r.last() == "*") return words.size >= r.size - 1 && r.dropLast(1).withIndex().all { (i, w) -> words.getOrNull(i) == w }
        return r.withIndex().all { (i, w) -> words.getOrNull(i) == w }
    }

    private fun List<Decision>.worst() = when {
        contains(Decision.DENY) -> Decision.DENY
        contains(Decision.ASK) -> Decision.ASK
        else -> Decision.ALLOW
    }

    private fun List<Decision>.worstOr(empty: Decision) = if (isEmpty()) empty else worst()

    companion object {
        val DEFAULT_ALLOW = listOf(
            "git status *", "git diff *", "git log *", "git add *", "git commit *", "git checkout *", "git switch *",
            "git branch *", "git stash *", "git merge *", "git show *", "git rev-parse *", "git merge-base *", "git restore *",
            "./gradlew *", "gradle *", "npm test *", "npm run *", "pnpm test *", "yarn test *", "pytest *",
            "python -m pytest *", "cargo test *", "cargo build *", "go test *", "go build *", "make *",
            "ls *", "cat *", "head *", "tail *", "grep *", "rg *", "find *", "wc *", "echo *", "pwd",
            "mkdir *", "touch *", "cp *", "mv *", "sed -n *", "diff *", "sort *", "uniq *", "tree *", "which *",
        )
        val READ_ONLY = listOf(
            "git status *", "git diff *", "git log *", "git show *", "git rev-parse *", "git branch",
            "ls *", "cat *", "head *", "tail *", "grep *", "rg *", "find *", "wc *", "pwd", "tree *", "sed -n *",
        )
        /** Web'den bilgi okuma (ör. Wikipedia): yalnızca otonom modda kendiliğinden izinli. */
        val WEB = setOf("webfetch", "websearch")
        /** Otonom modda hiç çalışmayan komutlar: yetki, ağ, sistem, paket ve süreç yönetimi. */
        val AUTONOMY_DENY = setOf(
            "sudo", "su", "doas", "ssh", "scp", "sftp", "rsync", "nc", "ncat", "netcat", "telnet", "curl", "wget", "aria2c",
            "dd", "mount", "umount", "chown", "chroot", "pkg", "apt", "apt-get", "dpkg", "pip", "pip3", "pipx", "gem", "cargo-install",
            "kill", "pkill", "killall", "reboot", "shutdown", "proot-distro", "proot", "crontab", "eval", "exec", "xargs", "env",
            "nohup", "setsid", "gh", "am", "pm", "settings", "svc", "ocder",
        )
        private val SHELLS = setOf("sh", "bash", "zsh", "dash", "ash", "fish")
        private val GIT_DENY = setOf("push", "remote", "config", "credential", "submodule", "filter-branch", "daemon", "send-email")
        private val REDIRECT = Regex("(\\d*>>?|\\d*>\\||<)\\s*(&?[^\\s;&|<>'\"]+)")
        private val ASSIGN = Regex("^[A-Za-z_][A-Za-z0-9_]*=")
        private val FIND_DANGEROUS = setOf("-delete", "-exec", "-execdir", "-ok", "-okdir", "-fprint", "-fprintf", "-fls")
        val DEFAULT_ASK = listOf(
            "rm *", "rmdir *", "git push *", "git reset *", "git clean *", "git rebase *", "git remote *", "git config *",
            "curl *", "wget *", "pkg *", "apt *", "apt-get *", "pip *", "pip3 *", "npm install *", "npm i *", "npx *",
            "pnpm install *", "yarn add *", "su *", "sudo *", "chmod *", "chown *", "dd *", "ssh *", "scp *", "nc *", "kill *", "pkill *",
        )

        /** Tırnak içlerini boşaltır (yönlendirme tespitinde tırnak içindeki `>` sayılmasın diye). */
        fun stripQuoted(s: String): String = s.replace(Regex("'[^']*'|\"(?:[^\"\\\\]|\\\\.)*\""), "''")

        /** `;`, `&&`, `||`, `|`, `&` ve satır sonlarında böler; tırnaklar korunur. Kapanmamış tırnakta null. */
        fun splitChain(s: String): List<String>? {
            val out = mutableListOf<String>(); val cur = StringBuilder()
            var q: Char? = null; var i = 0
            while (i < s.length) {
                val c = s[i]
                when {
                    q != null -> { cur.append(c); if (c == q) q = null else if (c == '\\' && q == '"' && i + 1 < s.length) { cur.append(s[i + 1]); i++ } }
                    c == '\'' || c == '"' -> { q = c; cur.append(c) }
                    c == ';' || c == '\n' || c == '|' || c == '&' -> { out += cur.toString(); cur.clear(); if (i + 1 < s.length && (s[i + 1] == c)) i++ }
                    else -> cur.append(c)
                }
                i++
            }
            if (q != null) return null
            out += cur.toString()
            return out.map { it.trim() }.filter { it.isNotEmpty() }
        }

        /** Basit kabuk sözcük ayırıcı (tırnaklar ve kaçışlar). Kapanmamış tırnakta null. */
        fun tokenize(s: String): List<String>? {
            val out = mutableListOf<String>(); val cur = StringBuilder()
            var q: Char? = null; var has = false; var i = 0
            while (i < s.length) {
                val c = s[i]
                when {
                    q == '\'' -> if (c == '\'') q = null else cur.append(c)
                    q == '"' -> if (c == '"') q = null else if (c == '\\' && i + 1 < s.length) { cur.append(s[i + 1]); i++ } else cur.append(c)
                    c == '\'' || c == '"' -> { q = c; has = true }
                    c == '\\' && i + 1 < s.length -> { cur.append(s[i + 1]); i++; has = true }
                    c.isWhitespace() -> { if (cur.isNotEmpty() || has) { out += cur.toString(); cur.clear(); has = false } }
                    else -> cur.append(c)
                }
                i++
            }
            if (q != null) return null
            if (cur.isNotEmpty() || has) out += cur.toString()
            return out
        }
    }
}

package dev.ocder.daemon.provider

import dev.ocder.daemon.Proc
import dev.ocder.daemon.isInside
import dev.ocder.daemon.policy.Decision
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.policy.PermissionRequest
import dev.ocder.shared.OcderJson
import dev.ocder.shared.mask
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import java.io.File
import kotlin.time.Duration.Companion.minutes

/**
 * 2.1 API sağlayıcılarına daemon'un sunduğu araçlar. Her çağrı 1.20 izin politikasından geçer:
 * çalışma dizini dışı her şey reddedilir, belirsiz komutlar kullanıcıya sorulur ([ask]).
 */
class ToolKit(
    private val root: File,
    private val policy: PermissionPolicy,
    private val readOnly: Boolean,
    /** Kullanıcı onayı: (tür, ayrıntı) → izin verildi mi. */
    private val ask: suspend (String, String) -> Boolean,
    private val onDenied: (String) -> Unit = {},
) {
    val specs: List<ToolSpec> = buildList {
        add(spec("list_files", "Çalışma dizinindeki bir klasörün içeriğini listeler.", "path" to "klasör (varsayılan .)"))
        add(spec("read_file", "Bir metin dosyasını okur. Büyük dosyalarda offset/limit (satır) kullan.", "path" to "dosya yolu", required = listOf("path"), ints = listOf("offset", "limit")))
        add(spec("search", "Dosya içeriklerinde düzenli ifade arar (.git hariç). Eşleşen satırları dosya:satır biçiminde döner.", "pattern" to "düzenli ifade", "path" to "klasör (varsayılan .)", required = listOf("pattern")))
        if (!readOnly) {
            add(spec("write_file", "Dosyayı verilen içerikle yazar (yoksa oluşturur).", "path" to "dosya yolu", "content" to "tam içerik", required = listOf("path", "content")))
            add(spec("edit_file", "Dosyadaki old_text'i (tam olarak bir kez geçmeli) new_text ile değiştirir.", "path" to "dosya yolu", "old_text" to "değişecek metin", "new_text" to "yeni metin", required = listOf("path", "old_text", "new_text")))
        }
        add(spec("run_command", "Çalışma dizininde bir kabuk komutu çalıştırır (ör. testler, git commit). Çıktının sonunu döner.", "command" to "komut", required = listOf("command")))
    }

    suspend fun call(c: ToolCall): ToolResult = try {
        val out = when (c.name) {
            "list_files" -> listFiles(str(c, "path") ?: ".")
            "read_file" -> readFile(str(c, "path") ?: fail("path gerekli"), int(c, "offset"), int(c, "limit"))
            "search" -> search(str(c, "pattern") ?: fail("pattern gerekli"), str(c, "path") ?: ".")
            "write_file" -> write(str(c, "path") ?: fail("path gerekli"), str(c, "content") ?: fail("content gerekli"))
            "edit_file" -> edit(str(c, "path") ?: fail("path gerekli"), str(c, "old_text") ?: fail("old_text gerekli"), str(c, "new_text") ?: fail("new_text gerekli"))
            "run_command" -> command(str(c, "command") ?: fail("command gerekli"))
            else -> fail("bilinmeyen araç: ${c.name}")
        }
        ToolResult(c.id, c.name, out)
    } catch (e: ToolError) {
        ToolResult(c.id, c.name, e.message ?: "hata", isError = true)
    }

    private class ToolError(msg: String) : Exception(msg)
    private fun fail(msg: String): Nothing = throw ToolError(msg)

    private fun str(c: ToolCall, k: String) = (c.args[k] as? JsonPrimitive)?.contentOrNull
    private fun int(c: ToolCall, k: String) = (c.args[k] as? JsonPrimitive)?.let { it.intOrNull ?: it.contentOrNull?.toIntOrNull() }

    /** Yolu çözer ve izin politikasına sorar; dışarıdaysa reddeder. */
    private fun file(path: String, kind: String): File {
        val f = File(path).let { if (it.isAbsolute) it else File(root, path) }
        val d = policy.decide(PermissionRequest(kind, listOf(path), path = path), root)
        if (d != Decision.ALLOW || !isInside(root, f)) {
            onDenied("$kind: $path")
            fail("izin yok: çalışma dizini dışı ($path)")
        }
        return f
    }

    private fun rel(f: File) = runCatching { root.canonicalFile.toPath().relativize(f.canonicalFile.toPath()).toString().ifEmpty { "." } }.getOrDefault(f.path)

    private fun listFiles(path: String): String {
        val d = file(path, "list")
        if (!d.isDirectory) fail("klasör değil: $path")
        val items = d.listFiles().orEmpty().filter { it.name != ".git" }.sortedBy { it.name }
        return items.take(500).joinToString("\n") { if (it.isDirectory) it.name + "/" else it.name } +
            if (items.size > 500) "\n… (${items.size - 500} öğe daha)" else ""
    }

    private fun readFile(path: String, offset: Int?, limit: Int?): String {
        val f = file(path, "read")
        if (!f.isFile) fail("dosya yok: $path")
        if (f.length() > 5_000_000) fail("dosya çok büyük (${f.length()} bayt)")
        val lines = f.readLines()
        val from = (offset ?: 1).coerceAtLeast(1) - 1
        val n = (limit ?: 2000).coerceIn(1, 5000)
        val part = lines.drop(from).take(n).joinToString("\n")
        val text = if (part.length > MAX_OUT) part.take(MAX_OUT) + "\n… (kesildi)" else part
        val more = lines.size - from - n
        return text + if (more > 0) "\n… ($more satır daha; offset=${from + n + 1})" else ""
    }

    private fun search(pattern: String, path: String): String {
        val rx = runCatching { Regex(pattern) }.getOrElse { fail("geçersiz düzenli ifade") }
        val base = file(path, "grep")
        val hits = mutableListOf<String>()
        base.walkTopDown().onEnter { it.name != ".git" && it.name != "node_modules" && it.name != "build" }.filter { it.isFile && it.length() < 2_000_000 }.forEach { f ->
            if (hits.size >= 200) return@forEach
            val bytes = f.readBytes()
            if (bytes.take(4000).any { it == 0.toByte() }) return@forEach
            String(bytes).lineSequence().forEachIndexed { i, l -> if (hits.size < 200 && rx.containsMatchIn(l)) hits += "${rel(f)}:${i + 1}: ${l.take(300)}" }
        }
        return if (hits.isEmpty()) "eşleşme yok" else hits.joinToString("\n") + if (hits.size >= 200) "\n… (ilk 200 eşleşme)" else ""
    }

    private fun write(path: String, content: String): String {
        if (readOnly) fail("salt okunur oturum")
        val f = file(path, "write")
        f.parentFile?.mkdirs()
        f.writeText(content)
        return "yazıldı: ${rel(f)} (${content.length} karakter)"
    }

    private fun edit(path: String, old: String, new: String): String {
        if (readOnly) fail("salt okunur oturum")
        val f = file(path, "edit")
        if (!f.isFile) fail("dosya yok: $path")
        val s = f.readText()
        val count = if (old.isEmpty()) 0 else Regex(Regex.escape(old)).findAll(s).count()
        if (count != 1) fail("old_text dosyada $count kez geçiyor; tam olarak 1 olmalı")
        f.writeText(s.replace(old, new))
        return "düzenlendi: ${rel(f)}"
    }

    private suspend fun command(cmd: String): String {
        val req = PermissionRequest("bash", listOf(cmd), command = cmd)
        val d = if (readOnly) policy.decideReadOnly(req, root) else policy.decide(req, root)
        when (d) {
            Decision.DENY -> { onDenied("bash: $cmd"); fail("izin yok: $cmd") }
            Decision.ASK -> if (!ask("bash", cmd.take(500))) fail("kullanıcı izin vermedi: $cmd")
            Decision.ALLOW -> Unit
        }
        val r = Proc.run(listOf("bash", "-c", cmd), cwd = root, timeout = 10.minutes)
        val out = mask(r.output).let { if (it.length > MAX_OUT) "… (başı kesildi)\n" + it.takeLast(MAX_OUT) else it }
        return "çıkış kodu ${r.exit}${if (r.timedOut) " (zaman aşımı)" else ""}\n$out"
    }

    companion object {
        const val MAX_OUT = 60_000

        private fun spec(name: String, desc: String, vararg props: Pair<String, String>, required: List<String> = emptyList(), ints: List<String> = emptyList()): ToolSpec {
            val p = buildString {
                append("{\"type\":\"object\",\"properties\":{")
                append((props.map { (k, d) -> "\"$k\":{\"type\":\"string\",\"description\":${JsonPrimitive(d)}}" } +
                    ints.map { "\"$it\":{\"type\":\"integer\"}" }).joinToString(","))
                append("},\"required\":[")
                append(required.joinToString(",") { "\"$it\"" })
                append("]}")
            }
            return ToolSpec(name, desc, OcderJson.parseToJsonElement(p).jsonObject)
        }
    }
}

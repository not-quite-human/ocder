package dev.ocder.daemon.rules

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.newId
import dev.ocder.daemon.secureDir
import dev.ocder.shared.RuleDto
import dev.ocder.shared.RuleInput
import java.io.File
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap

/**
 * Kullanıcının bütün yapay zekâlara ve bütün projelere geçerli ortak kuralları.
 *
 * Her yapay zekâ bütün kuralları okumasın diye kurallar haritalanır:
 * - `always` kurallar her işe tam metniyle eklenir (kısa tutulmalı).
 * - Diğerleri yalnızca işin metninde anahtar kelimelerinden biri geçerse tam metniyle eklenir.
 * - Eklenmeyenler "kural haritası"nda tek satır (başlık, ne zaman okunur, dosya yolu) olarak görünür.
 *
 * Kurallar veritabanında tutulur; okunabilsin diye `~/.ocder/kurallar/` altına `HARITA.md` ve her kural için
 * bir dosya da yazılır. Pano işleri (görev, plan, yönetici) ve doğrudan sohbet aynı bloğu alır.
 */
class Rules(db: Db, private val events: EventBus, private val dir: File) {
    val rules = db.table("rules", RuleDto.serializer()) { it.id }

    /** Doğrudan sohbette hesabın son aldığı kural bloğu; değişmedikçe her mesajda yeniden gönderilmez. */
    private val sentToChat = ConcurrentHashMap<String, Int>()

    init { runCatching { writeFiles() } }

    fun list(): List<RuleDto> = rules.all()

    fun create(r: RuleInput): RuleDto {
        val n = rules.put(clean(newId(), r))
        changed(n.id); return n
    }

    fun update(id: String, r: RuleInput): RuleDto {
        rules.get(id) ?: throw NoSuchElementException("kural yok")
        val n = rules.put(clean(id, r))
        changed(id); return n
    }

    fun delete(id: String) {
        if (!rules.delete(id)) throw NoSuchElementException("kural yok")
        changed(id)
    }

    fun get(id: String): RuleDto? = rules.get(id)

    private fun changed(id: String) {
        runCatching { writeFiles() }
        events.emit("rules.updated", "id" to id)
    }

    private fun clean(id: String, r: RuleInput): RuleDto {
        val title = r.title.trim().also { require(it.length in 1..80) { "başlık 1-80 karakter olmalı" } }
        val body = r.body.trim().also { require(it.isNotEmpty()) { "kural metni boş" }; require(it.length <= 20_000) { "kural metni en çok 20000 karakter" } }
        val keywords = r.keywords.map { it.trim().lowercase(TR) }.filter { it.isNotEmpty() }.distinct()
        require(keywords.size <= 20 && keywords.all { it.length <= 40 }) { "en çok 20 anahtar kelime, her biri en çok 40 karakter" }
        return RuleDto(id, title, body, r.whenToUse.trim().take(200), keywords, r.always, System.currentTimeMillis())
    }

    /** İşin metnine göre tam metniyle eklenecek kurallar ve yalnızca haritada kalanlar. */
    fun select(text: String): Pair<List<RuleDto>, List<RuleDto>> {
        val all = list()
        val hay = text.lowercase(TR)
        return all.partition { r -> r.always || r.keywords.any { k -> wordStart(k).containsMatchIn(hay) } }
    }

    /** Yapay zekâya işin başında verilen kural bloğu; kural yoksa null. */
    fun block(text: String): String? {
        val (full, mapped) = select(text)
        if (full.isEmpty() && mapped.isEmpty()) return null
        return buildString {
            appendLine("## Kullanıcının ortak kuralları (Ocder)")
            appendLine("Bu kurallar kullanıcının bütün yapay zekâlarına ve bütün projelerine geçerlidir. İş metniyle çelişirse kurala uy ve çelişkiyi yanıtında belirt.")
            full.forEach { r -> appendLine(); appendLine("### ${r.title}"); appendLine(r.body) }
            if (mapped.isNotEmpty()) {
                appendLine()
                appendLine("### Kural haritası")
                appendLine("Aşağıdakiler bu işe eklenmedi. İşin bunlardan birine dokunuyorsa önce o kuralı oku (dosyadan ya da Ocder MCP'deki read_rule aracıyla).")
                mapped.forEach { r -> appendLine("- ${r.title} (${r.id}): ${r.whenToUse.ifBlank { "ayrıntı dosyada" }} · ${File(dir, "${r.id}.md").path}") }
            }
        }.trimEnd()
    }

    /** Kural bloğunu işin başına ekler. */
    fun apply(prompt: String, title: String = ""): String = block("$title\n$prompt")?.let { "$it\n\n---\n\n$prompt" } ?: prompt

    /**
     * Doğrudan sohbet: kural bloğu yeni oturumda ya da kurallar değişince gönderilir; aynı oturumda her mesajda
     * yinelenmez (oturum geçmişinde zaten vardır). Daemon yeniden başlarsa bir kez daha gönderilir.
     */
    fun forChat(agentId: String, text: String, newSession: Boolean): String {
        val b = block(text) ?: return text.also { sentToChat.remove(agentId) }
        val h = b.hashCode()
        if (!newSession && sentToChat[agentId] == h) return text
        sentToChat[agentId] = h
        return "$b\n\n---\n\n$text"
    }

    /** Haritanın önizlemesi (panelde gösterilir). */
    fun mapText(): String = buildString {
        appendLine("# Ortak kurallar haritası")
        appendLine("Her zaman eklenen kurallar işin başına tam metniyle konur. Diğerleri işin metninde anahtar kelimeleri geçerse eklenir; geçmezse yalnızca bu haritada görünür.")
        appendLine()
        list().forEach { r ->
            val how = if (r.always) "her zaman" else if (r.keywords.isEmpty()) "yalnızca haritada" else "anahtar: ${r.keywords.joinToString(", ")}"
            appendLine("- ${r.title} (${r.id}.md) · $how" + (r.whenToUse.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""))
        }
    }.trimEnd()

    fun dirPath(): String = dir.path

    private fun writeFiles() {
        secureDir(dir)
        val keep = list().map { "${it.id}.md" }.toSet() + "HARITA.md"
        dir.listFiles()?.filter { it.isFile && it.name.endsWith(".md") && it.name !in keep }?.forEach { it.delete() }
        list().forEach { r ->
            File(dir, "${r.id}.md").writeText(buildString {
                appendLine("# ${r.title}")
                if (r.whenToUse.isNotBlank()) appendLine("Ne zaman: ${r.whenToUse}")
                if (r.always) appendLine("Her işe eklenir.") else if (r.keywords.isNotEmpty()) appendLine("Anahtar kelimeler: ${r.keywords.joinToString(", ")}")
                appendLine()
                appendLine(r.body)
            })
        }
        File(dir, "HARITA.md").writeText(mapText() + "\n")
    }

    companion object {
        private val TR: Locale = Locale.forLanguageTag("tr")

        /** Anahtar kelime bir kelimenin başında eşleşir; Türkçe ekler ("commit'leri", "testlerde") de tutar. */
        fun wordStart(k: String) = Regex("(?<![\\p{L}\\p{N}])" + Regex.escape(k))
    }
}

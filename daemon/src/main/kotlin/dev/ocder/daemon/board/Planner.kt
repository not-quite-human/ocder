package dev.ocder.daemon.board

import dev.ocder.daemon.opencode.AgentRuntime
import dev.ocder.shared.OcderJson
import dev.ocder.shared.TaskDraft
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
private data class PlanJson(val tasks: List<TaskDraft>)

/** Hedefi tek bir yapılandırılmış çağrıyla görev listesine böler; sonuç kullanıcı onayına gider. */
class Planner(private val runtime: AgentRuntime, private val maxTasks: Int = 30) {

    suspend fun plan(leadAgentId: String, root: File, goalTitle: String, goalText: String, tree: String, goalId: String): Result<List<TaskDraft>> {
        val first = runtime.run(leadAgentId, root, "Plan: $goalTitle", prompt(goalText, tree), "plan-$goalId".take(40), 20 * 60_000L, readOnly = true)
        first.error?.let { return Result.failure(IllegalStateException(it)) }
        val p1 = parse(first.text)
        if (p1.isSuccess) return p1
        val fix = "Yanıtın geçersizdi: ${p1.exceptionOrNull()?.message}. Sadece istenen JSON'u, başka hiçbir metin olmadan yeniden yaz."
        val second = runtime.run(leadAgentId, root, "Plan düzeltme: $goalTitle", prompt(goalText, tree) + "\n\n" + fix, "plan-$goalId".take(40), 10 * 60_000L, readOnly = true)
        second.error?.let { return Result.failure(IllegalStateException(it)) }
        return parse(second.text).recoverCatching { throw IllegalStateException("${it.message}\n\nHam yanıt:\n${second.text.take(3000)}") }
    }

    fun prompt(goal: String, tree: String) = """
Sen bir proje planlayıcısısın. Aşağıdaki hedefi, birbirinden bağımsız çalışabilecek küçük görevlere böl.
Dosya düzenleme ya da komut çalıştırma YAPMA; sadece gerekirse dosyaları oku.
Her görev tek bir ajanın kendi git dalında tamamlayabileceği büyüklükte olsun. Aynı dosyalara dokunan görevleri birleştir ya da birbirine bağımlı yap.
En fazla $maxTasks görev.

Yanıtın SADECE şu biçimde tek bir JSON olsun:
{"tasks":[{"id":"t1","title":"kısa başlık","body":"ne yapılacağı, kabul ölçütleri","type":"code|test|docs|refactor","deps":["önce bitmesi gereken görev id'leri"],"files":["dokunulacak tahmini dosyalar"]}]}

HEDEF:
$goal

DOSYALAR:
$tree
""".trim()

    fun parse(text: String): Result<List<TaskDraft>> = runCatching {
        val json = extractJson(text) ?: error("JSON bulunamadı")
        val plan = OcderJson.decodeFromString(PlanJson.serializer(), json)
        validate(plan.tasks)
        plan.tasks
    }

    fun validate(tasks: List<TaskDraft>) {
        require(tasks.isNotEmpty()) { "görev listesi boş" }
        require(tasks.size <= maxTasks) { "en fazla $maxTasks görev olabilir" }
        val ids = tasks.map { it.id }
        require(ids.toSet().size == ids.size) { "görev kimlikleri benzersiz değil" }
        require(ids.all { it.matches(Regex("^[A-Za-z0-9_-]{1,20}$")) }) { "geçersiz görev kimliği" }
        tasks.forEach { t ->
            require(t.title.isNotBlank()) { "${t.id}: başlık boş" }
            t.deps.forEach { d -> require(d in ids) { "${t.id}: bilinmeyen bağımlılık $d" } }
            require(t.id !in t.deps) { "${t.id}: kendine bağımlı" }
        }
        // Döngü kontrolü (Kahn)
        val indeg = tasks.associate { it.id to it.deps.size }.toMutableMap()
        val queue = ArrayDeque(indeg.filter { it.value == 0 }.keys)
        var seen = 0
        while (queue.isNotEmpty()) {
            val n = queue.removeFirst(); seen++
            tasks.filter { n in it.deps }.forEach { t -> indeg[t.id] = indeg[t.id]!! - 1; if (indeg[t.id] == 0) queue += t.id }
        }
        require(seen == tasks.size) { "bağımlılıklarda döngü var" }
    }

    companion object {
        /** Metindeki ilk dengeli `{...}` bloğunu (kod bloğu içinde olsa da) çıkarır. */
        fun extractJson(text: String): String? {
            val start = text.indexOf('{').takeIf { it >= 0 } ?: return null
            var depth = 0; var inStr = false; var esc = false
            for (i in start until text.length) {
                val c = text[i]
                if (inStr) { if (esc) esc = false else if (c == '\\') esc = true else if (c == '"') inStr = false; continue }
                when (c) { '"' -> inStr = true; '{' -> depth++; '}' -> { depth--; if (depth == 0) return text.substring(start, i + 1) } }
            }
            return null
        }
    }
}

package dev.ocder.daemon.board

import dev.ocder.daemon.opencode.AgentRuntime
import dev.ocder.shared.AgentDto
import dev.ocder.shared.FlowMemberDto
import dev.ocder.shared.FlowRole
import dev.ocder.shared.OcderJson
import dev.ocder.shared.TaskDraft
import kotlinx.serialization.Serializable
import java.io.File

@Serializable
private data class PlanJson(val tasks: List<TaskDraft>, val flow: List<FlowMemberDto> = emptyList())

/** Koordinatörün ürettiği akış: roller ve görevler. Roller boşsa eski düzen (lider + üyeler) geçerlidir. */
data class FlowPlan(val tasks: List<TaskDraft>, val flow: List<FlowMemberDto> = emptyList())

/**
 * Hedefi tek bir yapılandırılmış çağrıyla görev listesine böler; sonuç kullanıcı onayına gider.
 * Aday ajanlar ([roster]) verilirse lider ajan akışın koordinatörüdür: rolleri (yönetici, görevli,
 * inceleyici) ve görevlerin kime gideceğini de kendisi belirler. Uygulama yalnızca doğrular.
 */
class Planner(private val runtime: AgentRuntime, private val maxTasks: Int = 30) {

    suspend fun plan(
        leadAgentId: String, root: File, goalTitle: String, goalText: String, tree: String, goalId: String,
        roster: List<AgentDto> = emptyList(),
    ): Result<FlowPlan> {
        val ids = roster.map { it.id }.toSet()
        val ask = prompt(goalText, tree, leadAgentId, roster)
        val first = runtime.run(leadAgentId, root, "Plan: $goalTitle", ask, "plan-$goalId".take(40), 20 * 60_000L, readOnly = true)
        first.error?.let { return Result.failure(IllegalStateException(it)) }
        val p1 = parseFlow(first.text, leadAgentId, ids)
        if (p1.isSuccess) return p1
        val fix = "Yanıtın geçersizdi: ${p1.exceptionOrNull()?.message}. Sadece istenen JSON'u, başka hiçbir metin olmadan yeniden yaz."
        val second = runtime.run(leadAgentId, root, "Plan düzeltme: $goalTitle", ask + "\n\n" + fix, "plan-$goalId".take(40), 10 * 60_000L, readOnly = true)
        second.error?.let { return Result.failure(IllegalStateException(it)) }
        return parseFlow(second.text, leadAgentId, ids).recoverCatching { throw IllegalStateException("${it.message}\n\nHam yanıt:\n${second.text.take(3000)}") }
    }

    fun prompt(goal: String, tree: String, leadAgentId: String? = null, roster: List<AgentDto> = emptyList()) = buildString {
        if (roster.isEmpty()) {
            appendLine("Sen bir proje planlayıcısısın. Aşağıdaki hedefi, birbirinden bağımsız çalışabilecek küçük görevlere böl.")
        } else {
            appendLine("Sen bu akışın KOORDİNATÖRÜSÜN; seni kullanıcı seçti. Akışı sen kuracaksın: hedefi görevlere böl ve aşağıdaki")
            appendLine("ajanlardan kimin hangi rolde çalışacağına sen karar ver.")
        }
        appendLine("Dosya düzenleme ya da komut çalıştırma YAPMA; sadece gerekirse dosyaları oku.")
        appendLine("Her görev tek bir ajanın kendi git dalında tamamlayabileceği büyüklükte olsun. Aynı dosyalara dokunan görevleri birleştir ya da birbirine bağımlı yap.")
        appendLine("En fazla $maxTasks görev.")
        appendLine()
        if (roster.isEmpty()) {
            appendLine("Yanıtın SADECE şu biçimde tek bir JSON olsun:")
            appendLine("""{"tasks":[{"id":"t1","title":"kısa başlık","body":"ne yapılacağı, kabul ölçütleri","type":"code|test|docs|refactor","deps":["önce bitmesi gereken görev id'leri"],"files":["dokunulacak tahmini dosyalar"]}]}""")
        } else {
            appendLine("AJANLAR (id · ad · tür · model):")
            roster.forEach { a ->
                val models = (listOf(a.model) + a.fallbackModels).filter { it.isNotBlank() }.joinToString(" > ")
                appendLine("- ${a.id} · ${a.name} · ${a.kind}${models.takeIf { it.isNotBlank() }?.let { " · $it" } ?: ""}${if (a.id == leadAgentId) " (sen)" else ""}")
            }
            appendLine()
            appendLine("ROLLER:")
            appendLine("- COORDINATOR: sensin ($leadAgentId). Başka ajana bu rolü verme.")
            appendLine("- MANAGER: en fazla bir ajan. Görevlilerin sorularını yanıtlar, iki kez başarısız olan görevi devralır.")
            appendLine("- WORKER: görevleri yapar. En az bir görevli olmalı (gerekirse kendini de görevli yapabilirsin).")
            appendLine("- REVIEWER: inceleme ve test görevlerini yapar.")
            appendLine("Koordinatör dışında her ajan en fazla bir rolde yer alır; kullanmadığın ajanı listeye koyma. Her role kısa bir \"persona\" yaz (sorumluluğu ve tarzı).")
            appendLine("Her görevin \"preferAgentId\" alanına onu yapacak görevli ya da inceleyicinin id'sini yaz.")
            appendLine()
            appendLine("Yanıtın SADECE şu biçimde tek bir JSON olsun:")
            appendLine("""{"flow":[{"agentId":"…","role":"COORDINATOR|MANAGER|WORKER|REVIEWER","persona":"kısa tanım"}],"tasks":[{"id":"t1","title":"kısa başlık","body":"ne yapılacağı, kabul ölçütleri","type":"code|test|docs|refactor|review","deps":["önce bitmesi gereken görev id'leri"],"files":["dokunulacak tahmini dosyalar"],"preferAgentId":"…"}]}""")
        }
        appendLine()
        appendLine("HEDEF:")
        appendLine(goal)
        appendLine()
        appendLine("DOSYALAR:")
        append(tree)
    }.trim()

    /** Yalnızca görev listesi (akışsız) ayrıştırma. */
    fun parse(text: String): Result<List<TaskDraft>> = parseFlow(text, null, emptySet()).map { it.tasks }

    /** Görevleri ve (varsa) akışı ayrıştırır ve doğrular. [known] boşsa ajan kimlikleri denetlenmez. */
    fun parseFlow(text: String, coordinatorId: String?, known: Set<String>): Result<FlowPlan> = runCatching {
        val plan = decodePlan(text)
        validate(plan.tasks)
        val flow = if (coordinatorId != null && known.isNotEmpty()) normalizeFlow(plan.flow, coordinatorId) { it in known } else plan.flow
        if (flow.isNotEmpty() && known.isNotEmpty()) {
            val doers = flow.filter { it.role == FlowRole.WORKER || it.role == FlowRole.REVIEWER }.map { it.agentId }.toSet()
            plan.tasks.forEach { t -> t.preferAgentId?.let { require(it in doers) { "${t.id}: $it görevli ya da inceleyici değil" } } }
        }
        FlowPlan(plan.tasks, flow)
    }

    /**
     * Akışı doğrular: koordinatör her zaman kullanıcının seçtiği ajandır (kayıt yoksa eklenir, başkasına verilemez).
     * Koordinatör ayrıca görevli, inceleyici ya da yönetici olabilir. Diğer rollerde her ajan en fazla bir kez,
     * en fazla bir yönetici ve en az bir görevli olur. Boş akış boş kalır (eski düzen).
     */
    fun normalizeFlow(flow: List<FlowMemberDto>, coordinatorId: String, exists: (String) -> Boolean): List<FlowMemberDto> {
        if (flow.isEmpty()) return flow
        flow.forEach { require(exists(it.agentId)) { "bilinmeyen ajan: ${it.agentId}" } }
        val coord = flow.filter { it.role == FlowRole.COORDINATOR }
        coord.forEach { require(it.agentId == coordinatorId) { "koordinatör yalnızca $coordinatorId olabilir" } }
        val rest = flow.filter { it.role != FlowRole.COORDINATOR }.map { it.copy(persona = it.persona.trim().take(500)) }
        val ids = rest.map { it.agentId }
        require(ids.toSet().size == ids.size) { "bir ajan birden çok rolde" }
        require(rest.count { it.role == FlowRole.MANAGER } <= 1) { "en fazla bir yönetici olabilir" }
        require(rest.any { it.role == FlowRole.WORKER }) { "en az bir görevli gerekli" }
        val persona = coord.firstOrNull()?.persona?.trim()?.take(500).orEmpty()
        return listOf(FlowMemberDto(coordinatorId, FlowRole.COORDINATOR, persona)) + rest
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
        /**
         * Yanıttaki plan JSON'unu bulur. Model bazen önce başka JSON (araç çıktısı, sohbet kaydı) yazar ya da metne
         * Markdown kaçışı (`\*`, `\_`) koyar: `"tasks"` içeren her dengeli blok sondan başa denenir, geçersiz kaçışlar onarılır.
         */
        private fun decodePlan(text: String): PlanJson {
            val blocks = jsonBlocks(text)
            if (blocks.isEmpty()) error("JSON bulunamadı")
            val candidates = blocks.filter { it.contains("\"tasks\"") }.reversed().ifEmpty { listOf(blocks.first()) }
            var first: Throwable? = null
            for (c in candidates) {
                for (j in listOf(c, repairEscapes(c)).distinct()) {
                    runCatching { OcderJson.decodeFromString(PlanJson.serializer(), j) }
                        .onSuccess { return it }.onFailure { if (first == null) first = it }
                }
            }
            throw IllegalArgumentException("plan JSON'u okunamadı: ${first?.message?.lineSequence()?.firstOrNull()?.take(200)}")
        }

        /** Metindeki bütün dengeli `{...}` blokları (iç içe olanlar dahil), başlangıç sırasıyla; en çok 300 tane. */
        fun jsonBlocks(text: String): List<String> {
            val out = ArrayList<String>()
            var from = 0
            while (out.size < 300) {
                val i = text.indexOf('{', from).takeIf { it >= 0 } ?: break
                extractJson(text, i)?.let { out += it }
                from = i + 1
            }
            return out
        }

        /** JSON dizgelerindeki geçersiz ters bölü kaçışlarını (ör. `\*`) kaldırır; geçerli olanlara dokunmaz. */
        fun repairEscapes(json: String): String = buildString(json.length) {
            var inStr = false; var i = 0
            while (i < json.length) {
                val c = json[i]
                if (!inStr) { if (c == '"') inStr = true; append(c); i++; continue }
                when (c) {
                    '"' -> { inStr = false; append(c); i++ }
                    '\\' -> {
                        val n = json.getOrNull(i + 1)
                        when {
                            n == null -> i++
                            n in "\"\\/bfnrtu" -> { append(c).append(n); i += 2 }
                            else -> { append(n); i += 2 }
                        }
                    }
                    '\n' -> { append("\\n"); i++ }
                    '\t' -> { append("\\t"); i++ }
                    '\r' -> i++
                    else -> { append(c); i++ }
                }
            }
        }

        /** Metindeki ilk dengeli `{...}` bloğunu (kod bloğu içinde olsa da) çıkarır. */
        fun extractJson(text: String, from: Int = 0): String? {
            val start = text.indexOf('{', from).takeIf { it >= 0 } ?: return null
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

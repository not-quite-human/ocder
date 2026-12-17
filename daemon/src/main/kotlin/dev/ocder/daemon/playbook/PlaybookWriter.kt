package dev.ocder.daemon.playbook

import dev.ocder.daemon.opencode.AgentRuntime
import dev.ocder.shared.AgentDto
import dev.ocder.shared.NewPlaybook
import dev.ocder.shared.OcderJson
import dev.ocder.shared.PlaybookDraftDto
import dev.ocder.shared.PlaybookDto
import dev.ocder.shared.RoleDto
import dev.ocder.shared.WorkspaceDto
import java.io.File

/**
 * Yapay zekâya playbook yazdırır: kullanıcının anlattığını Ocder'ın playbook JSON'una çevirtir, [validate] ile
 * doğrular, geçmezse hatayı bir kez geri verip düzelttirir. Sonuç kaydedilmez; kullanıcı panelde bakıp kaydeder.
 * Aynı şemayı MCP'deki `create_playbook` aracı da kullanır ([SCHEMA]).
 */
class PlaybookWriter(
    private val runtime: AgentRuntime,
    private val validate: (NewPlaybook) -> Unit,
    private val agents: () -> List<AgentDto>,
    private val roles: () -> List<RoleDto>,
    private val workspaces: () -> List<WorkspaceDto>,
    private val timeoutMs: Long = 10 * 60_000L,
) {
    suspend fun draft(description: String, agentId: String, root: File, workspaceId: String?, existing: PlaybookDto?): PlaybookDraftDto {
        require(description.isNotBlank() && description.length <= 20_000) { "ne istediğini 1-20000 karakterle yaz" }
        val ask = prompt(description, workspaceId, existing)
        val title = "Playbook yaz: " + (existing?.name ?: description.lineSequence().first()).take(60)
        val first = runtime.run(agentId, root, title, ask, null, timeoutMs, readOnly = true)
        first.error?.takeIf { first.text.isBlank() }?.let { throw IllegalStateException("yapay zekâ yanıt vermedi: $it") }
        val err = runCatching { return PlaybookDraftDto(check(first.text, workspaceId), note(first.text)) }.exceptionOrNull()
        val fix = "Yazdığın playbook geçersiz: ${err?.message}. Hatayı düzeltip yalnızca düzeltilmiş JSON'u tek bir ```json bloğunda ver."
        val second = runtime.run(agentId, root, "$title (düzeltme)", ask + "\n\n" + fix, null, timeoutMs / 2, readOnly = true)
        return runCatching { PlaybookDraftDto(check(second.text, workspaceId), note(second.text)) }
            .getOrElse { throw IllegalStateException("yapay zekâ geçerli bir playbook yazamadı: ${it.message}") }
    }

    private fun check(text: String, workspaceId: String?): NewPlaybook {
        var p = parse(text)
        if (p.workspaceId == null && workspaceId != null) p = p.copy(workspaceId = workspaceId)
        validate(p)
        return p
    }

    fun prompt(description: String, workspaceId: String?, existing: PlaybookDto?) = buildString {
        appendLine("Ocder için bir playbook (otomasyon) yaz. Kullanıcının isteği:")
        appendLine(description.trim())
        appendLine()
        if (existing != null) {
            appendLine("Bu var olan playbook'u isteğe göre değiştir; değişmeyen alanları koru:")
            appendLine("```json")
            appendLine(OcderJson.encodeToString(NewPlaybook.serializer(), NewPlaybook(existing.name, existing.description, existing.enabled, existing.workspaceId, existing.steps, existing.triggers, existing.catchUp)))
            appendLine("```")
            appendLine()
        }
        appendLine(SCHEMA)
        appendLine()
        appendLine("Kullanılabilecek hesaplar (agentId):")
        agents().forEach { appendLine("- ${it.id}: ${it.name} (${it.kind.name}${it.model.takeIf { m -> m.isNotBlank() }?.let { m -> ", $m" } ?: ""})") }
        appendLine("Roller (role):")
        roles().forEach { appendLine("- ${it.id}: ${it.name}") }
        appendLine("Çalışma alanları (workspaceId):")
        workspaces().forEach { appendLine("- ${it.id}: ${it.name}" + if (it.id == workspaceId) " (kullanıcı bunu seçti)" else "") }
        appendLine()
        appendLine("Yanıtın: tek bir ```json bloğunda NewPlaybook nesnesi; istersen bloktan sonra tek cümlelik açıklama. Dosya değiştirme, komut çalıştırma.")
    }

    companion object {
        /** Playbook JSON şeması: hem yazdırmada hem MCP aracında yapay zekâya verilir. */
        val SCHEMA = """
            Playbook JSON (NewPlaybook) alanları:
            - name (1-60 karakter), description, enabled (true/false), workspaceId (çalışma alanı kimliği), catchUp (uykuda kaçan zamanlı tetik bir kez çalışsın mı)
            - steps (1-50, sırayla çalışır), her adım:
              - prompt: ajana verilecek iş (1-20000 karakter); {{önceki.özet}}, {{önceki.durum}}, {{adım.1.sonuç}}, {{adım.1.dal}}, {{tarih}}, {{çalışma_alanı}} değişkenleri önceki adımların sonucunu taşır
              - target: AGENT (agentId gerekli) | ROLE (role gerekli) | GOAL (hedefe dönüştürülüp görevlere bölünür; agentId ya da role lider olur) | NOTIFY (yalnızca bildirim)
              - title (isteğe bağlı), workspaceId (boşsa playbook'unki), autoApprove (GOAL planı onaysız başlasın mı)
              - onError: STOP | SKIP | RETRY (RETRY için retries 1-10)
              - condition (isteğe bağlı, önceki adıma göre): status DONE|FAILED|SKIPPED, contains, notContains, testsPassed
            - triggers (en fazla 20; boşsa yalnızca elle çalışır):
              - {"kind":"CRON","cron":"0 9 * * 1-5"} (5 alanlı, telefonun saat dilimi)
              - {"kind":"AT","at":"2026-12-17T02:00"} (tek seferlik yerel saat)
              - {"kind":"AFTER_PLAYBOOK"|"AFTER_GOAL"|"AFTER_TASK","refId":"<8 harfli kimlik>","onStatus":"DONE"|"FAILED"}
            Yalnızca listede verilen agentId, role ve workspaceId değerlerini kullan; uydurma.
        """.trimIndent()

        private val FENCE = Regex("```(?:json)?\\s*\\n(\\{.*?})\\s*```", RegexOption.DOT_MATCHES_ALL)

        /** Yanıttaki ilk JSON bloğu (yoksa ilk `{` ile son `}` arası) NewPlaybook olarak okunur. */
        fun parse(text: String): NewPlaybook {
            val json = FENCE.find(text)?.groupValues?.get(1)
                ?: text.indexOf('{').takeIf { it >= 0 }?.let { a -> text.lastIndexOf('}').takeIf { it > a }?.let { b -> text.substring(a, b + 1) } }
                ?: throw IllegalArgumentException("yanıtta JSON yok")
            return runCatching { OcderJson.decodeFromString(NewPlaybook.serializer(), json) }
                .getOrElse { throw IllegalArgumentException("JSON okunamadı: ${it.message?.take(300)}") }
        }

        /** Bloktan sonraki kısa açıklama (varsa). */
        fun note(text: String): String? = FENCE.find(text)?.let { text.substring(it.range.last + 1).trim() }?.takeIf { it.isNotBlank() }?.take(500)
    }
}

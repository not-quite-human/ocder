package dev.ocder.daemon.playbook

import dev.ocder.shared.ChatEntryDto
import dev.ocder.shared.NewPlaybook
import dev.ocder.shared.PlaybookStepDto
import dev.ocder.shared.TargetKind
import dev.ocder.shared.TriggerDto
import dev.ocder.shared.TriggerKind

/**
 * "Ortamı geliştir": kullanıcının son isteklerinden yararlanıp depoyu her gece geliştiren hazır playbook.
 * Adım bir hedeftir; koordinatör planlar, plan beklemeden onaylanır (otonom modda zaten sorulmaz).
 */
object SelfImprove {
    const val NAME = "Ortamı geliştir"
    const val VAR = "son_istekler"
    const val CRON = "0 3 * * *"

    fun playbook(workspaceId: String, agentId: String): NewPlaybook = NewPlaybook(
        name = NAME,
        description = "Her gece 03.00'te son isteklerine bakar, bu depoda bir sonraki en faydalı geliştirmeyi planlar ve yapar.",
        enabled = true,
        workspaceId = workspaceId,
        steps = listOf(
            PlaybookStepDto(
                prompt = PROMPT, target = TargetKind.GOAL, title = "Ortamı geliştir ({{tarih}})",
                agentId = agentId, autoApprove = true,
            ),
        ),
        triggers = listOf(TriggerDto(TriggerKind.CRON, cron = CRON)),
    )

    /** Kullanıcının son mesajları, yeniden eskiye madde listesi (her biri en çok 400 karakter). */
    fun render(entries: List<ChatEntryDto>): String =
        entries.joinToString("\n") { "- " + it.text.replace(Regex("\\s+"), " ").trim().take(400) }.ifBlank { "(henüz istek yok)" }

    private val PROMPT = """
        Bu depo, kullanıcının yapay zekâlarla çalıştığı ortamdır. Görevin bu ortamı kullanıcının isteklerine göre sürekli geliştirmek.

        Kullanıcının son istekleri (yeniden eskiye):
        {{$VAR}}

        1. İsteklerde tekrar eden ihtiyaçları, yarım kalan ya da sık sorun çıkaran işleri bul.
        2. Bunlardan bu depoda yapılabilecek, tek seferde bitecek en faydalı 1-3 geliştirmeyi seç (eksik özellik, hata düzeltme,
           test, belge ya da tekrarlanan işi otomatikleştiren betik/kural). Zaten yapılmış olanı yeniden yapma.
        3. Her geliştirmeyi kabul ölçütleriyle görev olarak yaz. Gerekirse bilgi için güvenilir kaynaklara (ör. Wikipedia, resmî belgeler) bak.
        Kullanıcıya soru sorma; belirsiz noktada en makul seçimi yap ve gerekçesini görevde yaz.
    """.trimIndent()
}

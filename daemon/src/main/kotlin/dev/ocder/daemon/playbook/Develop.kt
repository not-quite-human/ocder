package dev.ocder.daemon.playbook

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.policy.Autonomy
import dev.ocder.shared.DEV_MAX_POWER
import dev.ocder.shared.DevFocus
import dev.ocder.shared.DevLevel
import dev.ocder.shared.DevSchedule
import dev.ocder.shared.DevelopDto
import dev.ocder.shared.NewPlaybook
import dev.ocder.shared.OcderJson
import dev.ocder.shared.PlaybookStepDto
import dev.ocder.shared.RunDto
import dev.ocder.shared.TargetKind
import dev.ocder.shared.TriggerDto
import dev.ocder.shared.TriggerKind

/**
 * Tek düğmeli "Geliştir" akışı. Kullanıcı yalnızca hesabı, depoyu, alanların gücünü (0-5), seviyeyi ve sıklığı seçer;
 * gerisi arka planda yönetilir: ayar `develop` ayarında durur, daemon bunu tek adımlı (hedef, plan beklemeden onaylı)
 * yönetilen bir playbook'a çevirir ve depo için otonom modu açar (soru sorulmaz).
 */
class Develop(
    private val db: Db,
    private val events: EventBus,
    private val playbooks: Playbooks,
    private val autonomy: Autonomy,
    private val agentExists: (String) -> Boolean,
    private val workspaceExists: (String) -> Boolean,
) {
    fun get(): DevelopDto = load().let { d -> d.copy(playbookId = d.playbookId?.takeIf { playbooks.playbooks.get(it) != null }) }

    /** Ayarı doğrular, kaydeder ve yönetilen playbook'u buna göre kurar ya da günceller. */
    fun set(req: DevelopDto): DevelopDto {
        val d = normalize(req)
        if (d.enabled) {
            val agent = requireNotNull(d.agentId) { "önce bir hesap bağla" }
            val ws = requireNotNull(d.workspaceId) { "önce bir depo seç" }
            require(agentExists(agent)) { "hesap yok" }
            require(workspaceExists(ws)) { "depo yok" }
            require(d.focus.values.any { it > 0 }) { "en az bir alan seç" }
        }
        val pbId = syncPlaybook(d)
        val saved = d.copy(playbookId = pbId)
        db.setSetting(KEY, OcderJson.encodeToString(DevelopDto.serializer(), saved))
        if (saved.enabled) allowAutonomy(saved.workspaceId!!)
        events.emit("develop.changed", "enabled" to saved.enabled.toString())
        return saved
    }

    /** "Geliştir" düğmesi: ayar açık değilse önce açar, sonra hemen bir çalıştırma başlatır. */
    fun runNow(req: DevelopDto? = null): RunDto {
        val d = set((req ?: load()).copy(enabled = true))
        return playbooks.runNow(d.playbookId!!)
    }

    private fun syncPlaybook(d: DevelopDto): String? {
        val existing = load().playbookId?.let { playbooks.playbooks.get(it) }
        if (d.agentId == null || d.workspaceId == null || d.focus.values.none { it > 0 }) {
            // Eksik ayarla playbook kurulamaz; varsa kapatılır.
            existing?.let { p -> playbooks.update(p.id, NewPlaybook(p.name, p.description, false, p.workspaceId, p.steps, p.triggers, p.catchUp)) }
            return existing?.id
        }
        val np = playbook(d)
        return if (existing != null) playbooks.update(existing.id, np).id else playbooks.create(np).id
    }

    private fun allowAutonomy(workspaceId: String) {
        val a = autonomy.get()
        if (a.enabled && workspaceId in a.workspaceIds) return
        autonomy.set(a.copy(enabled = true, workspaceIds = a.workspaceIds + workspaceId))
    }

    private fun load(): DevelopDto = db.setting(KEY)?.let {
        runCatching { OcderJson.decodeFromString(DevelopDto.serializer(), it) }.getOrNull()
    } ?: DevelopDto()

    companion object {
        const val KEY = "develop"
        const val NAME = "Geliştir"

        fun normalize(d: DevelopDto): DevelopDto = d.copy(
            focus = d.focus.mapValues { it.value.coerceIn(0, DEV_MAX_POWER) }.filterValues { it > 0 },
            hour = d.hour.coerceIn(0, 23),
            agentId = d.agentId?.takeIf { it.isNotBlank() },
            workspaceId = d.workspaceId?.takeIf { it.isNotBlank() },
        )

        fun cron(s: DevSchedule, hour: Int): String? = when (s) {
            DevSchedule.MANUAL -> null
            DevSchedule.DAILY -> "0 $hour * * *"
            DevSchedule.TWICE_DAILY -> "0 ${listOf(hour, (hour + 12) % 24).sorted().joinToString(",")} * * *"
            DevSchedule.EVERY_6H -> "0 */6 * * *"
            DevSchedule.HOURLY -> "0 * * * *"
        }

        /**
         * Görevleri güce göre paylaştırır (en büyük kalan yöntemi). Toplam görevden çok alan varsa en güçlüler alır;
         * gücü olan her alan, görev düşmese bile istemde "az da olsa bak" olarak geçer.
         */
        fun allocate(focus: Map<DevFocus, Int>, total: Int): Map<DevFocus, Int> {
            val f = focus.filterValues { it > 0 }
            if (f.isEmpty() || total <= 0) return emptyMap()
            val sum = f.values.sum().toDouble()
            val exact = f.mapValues { it.value / sum * total }
            val base = exact.mapValues { kotlin.math.floor(it.value).toInt() }.toMutableMap()
            var left = total - base.values.sum()
            val order = f.keys.sortedWith(compareByDescending<DevFocus> { exact[it]!! - base[it]!! }.thenByDescending { f[it]!! }.thenBy { it.ordinal })
            for (k in order) { if (left == 0) break; base[k] = base[k]!! + 1; left-- }
            return base
        }

        fun playbook(d: DevelopDto): NewPlaybook = NewPlaybook(
            name = NAME,
            description = "Ana ekrandaki Geliştir ayarından kurulur. Değiştirmek için ana ekranı kullan.",
            enabled = d.enabled,
            workspaceId = d.workspaceId,
            steps = listOf(
                PlaybookStepDto(
                    prompt = prompt(d), target = TargetKind.GOAL, title = "Geliştir ({{tarih}})",
                    agentId = d.agentId, autoApprove = true,
                ),
            ),
            triggers = listOfNotNull(cron(d.schedule, d.hour)?.let { TriggerDto(TriggerKind.CRON, cron = it) }),
            catchUp = false,
        )

        fun prompt(d: DevelopDto): String = buildString {
            val level = d.level
            val focus = d.focus.filterValues { it > 0 }.toList().sortedWith(compareByDescending<Pair<DevFocus, Int>> { it.second }.thenBy { it.first.ordinal })
            val sum = focus.sumOf { it.second }.coerceAtLeast(1)
            val share = allocate(d.focus, level.maxTasks)
            appendLine("Bu depoyu geliştir. Kullanıcı yalnızca neyin geliştirileceğini ve ne kadar emek verileceğini seçti; gerisi sende.")
            appendLine()
            appendLine("SEVİYE: ${level.label}. ${depth(level)}")
            appendLine("Bu çalıştırmada en fazla ${level.maxTasks} görev yaz.")
            appendLine()
            appendLine("EMEK DAĞILIMI (güç 1x-${DEV_MAX_POWER}x; ${DEV_MAX_POWER}x en yüksek):")
            focus.forEach { (f, p) ->
                val pct = p * 100 / sum
                val n = share[f] ?: 0
                val tasks = if (n > 0) "$n görev" else "ayrı görev yok, başka görevlerde göz at"
                appendLine("- ${f.label} ${p}x (emeğin ~%$pct'i, $tasks): ${describe(f)}")
            }
            appendLine()
            appendLine("Kullanıcının son istekleri (yeniden eskiye), önceliği bunlara göre ince ayarla:")
            appendLine("{{${SelfImprove.VAR}}}")
            appendLine()
            appendLine("KURALLAR:")
            appendLine("1. Önce depoyu ve varsa CLAUDE.md, README ve tasarım/marka kurallarını oku; onlara uy.")
            appendLine("2. Zaten yapılmış olanı yeniden yapma. Bozuk olanı düzeltmek yenisini eklemekten önce gelir.")
            appendLine("3. Her görevi kabul ölçütleriyle yaz; mümkünse test ekle ya da var olan testleri çalıştır.")
            appendLine("4. Kullanıcıya soru sorma; belirsiz noktada en makul seçimi yap ve gerekçesini görevde yaz.")
            append("5. Planı yalnızca istenen JSON olarak ver; metinde Markdown kaçışı (\\*, \\_) kullanma.")
        }

        private fun depth(l: DevLevel) = when (l) {
            DevLevel.LOW -> "Küçük ve güvenli tek bir dokunuş yap."
            DevLevel.MID -> "Birkaç küçük, net iyileştirme yap."
            DevLevel.HIGH -> "Belirgin iyileştirmeler yap; gerekiyorsa birkaç dosyaya yayıl."
            DevLevel.XHIGH -> "Kapsamlı çalış; seçilen alanları uçtan uca ele al."
            DevLevel.MAX -> "Çok kapsamlı çalış; seçilen alanlarda eksik bırakma."
            DevLevel.INSANE -> "Seçilen alanları baştan sona elden geçir; büyük iyileştirmelerden çekinme ama her şeyi testle doğrula."
            DevLevel.EXTREME -> "En yüksek emek: seçilen alanlarda yapılabilecek her şeyi yap, her adımı testle doğrula, hiçbir şeyi yarım bırakma."
        }

        private fun describe(f: DevFocus) = when (f) {
            DevFocus.ANIMATION -> "geçişler, mikro etkileşimler, yükleme ve durum animasyonları; akıcı ve ölçülü"
            DevFocus.THEME -> "renkler, yazı, aralıklar, koyu/açık tema tutarlılığı"
            DevFocus.LOGO -> "logo ve uygulama simgesi; markaya uygun, net ve ölçeklenebilir"
            DevFocus.VISUALS -> "simgeler, görseller, boş durum çizimleri, ekran düzeni"
            DevFocus.TESTS -> "eksik birim ve entegrasyon testleri, kırılgan testleri sağlamlaştırma"
            DevFocus.DEBUGGING -> "hataları bul ve kök nedeninden düzelt; çökme, yanlış durum, hatalı ayrıştırma"
            DevFocus.PERFORMANCE -> "yavaşlık, gereksiz yeniden çizim, bellek ve pil kullanımı"
            DevFocus.FEATURES -> "kullanıcının istediği ya da açıkça eksik olan küçük özellikler"
            DevFocus.DOCS -> "README, kullanım ve kurulum belgeleri, kod yorumları"
        }
    }
}

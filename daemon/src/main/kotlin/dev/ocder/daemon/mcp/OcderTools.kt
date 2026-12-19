package dev.ocder.daemon.mcp

import dev.ocder.daemon.Daemon
import dev.ocder.daemon.mcp.McpServer.Companion.schema
import dev.ocder.daemon.mcp.McpServer.Companion.str
import dev.ocder.daemon.mcp.McpServer.Companion.strList
import dev.ocder.daemon.mcp.Summary.Companion.counts
import dev.ocder.daemon.mcp.Summary.Companion.oneLine
import dev.ocder.shared.FlowMemberDto
import dev.ocder.shared.NewGoal
import dev.ocder.shared.OcderJson
import dev.ocder.shared.TaskDraft
import dev.ocder.shared.TaskPatch
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * 3.1 Baş yönetici araçları. Her araç panelin kullandığı aynı servis metodunu çağırır; böylece
 * doğrulama, izin, yönlendirme ve bütçe kuralları Claude için de aynen geçerlidir. Çıktılar kısa düz metindir.
 */
object OcderTools {
    private val taskItem = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            put("id", str("Plan içi kısa kimlik, ör. t1"))
            put("title", str("Kısa başlık"))
            put("body", str("Ajanın yapacağı iş, kabul ölçütleriyle"))
            put("type", str("code | test | docs | refactor | review | hard"))
            put("deps", strList("Önce birleşmesi gereken plan içi kimlikler"))
            put("files", strList("İlgili dosyalar (tahmini)"))
            put("role", str("Yönlendirme rolü (planning, hard, routine, test_fix, docs, review); boşsa türünden"))
            put("preferAgentId", str("Tek seferlik: bu ajana ver"))
        }
        put("required", JsonArray(listOf("id", "title", "body").map { kotlinx.serialization.json.JsonPrimitive(it) }))
    }

    private val flowItem = buildJsonObject {
        put("type", "object")
        putJsonObject("properties") {
            put("agentId", str("Ajan"))
            put("role", str("COORDINATOR (yalnızca hedefin lideri) | MANAGER | WORKER | REVIEWER"))
            put("persona", str("Kısa kişilik ve sorumluluk tanımı"))
        }
        put("required", JsonArray(listOf("agentId", "role").map { kotlinx.serialization.json.JsonPrimitive(it) }))
    }

    fun build(d: Daemon): List<McpTool> = listOf(
        McpTool("get_summary", "Panonun kısa özeti: hedefler, görev durumları, son hatalar/sorular, açık dalların diff istatistiği. Her işe bununla başla.",
            schema("goalId" to str("İsteğe bağlı: yalnızca bu hedef"))) { a, _ -> d.summary.render(a.str("goalId")) },

        McpTool("list_agents", "Ajanlar (id, ad, tür, model, durum) ve yönlendirme tablosu.", schema()) { _, _ ->
            val ag = d.opencode.list()
            val names = ag.associate { it.id to it.name }
            buildString {
                ag.forEach { a ->
                    val chain = d.opencode.models.models(a).joinToString(" > ") { it.ifBlank { "varsayılan" } }
                    val lim = d.opencode.models.limited(a).keys.joinToString(", ") { it.ifBlank { "varsayılan" } }
                    appendLine("${a.id} · ${a.name} · ${a.kind} · $chain · ${a.state}${if (lim.isNotEmpty()) " · kotada: $lim" else ""}")
                }
                appendLine("Roller:")
                d.router.list().forEach { r -> appendLine("${r.id} (${r.name}): ${r.agentIds.joinToString(" > ") { names[it] ?: it }.ifEmpty { "hedefin üyeleri" }}") }
            }.trimEnd()
        },

        McpTool("set_model_order", "OpenCode hesabının model sırasını kurar: ilk model ana model, gerisi kotaya takılınca sırayla denenen yedekler. " +
            "Modeller `sağlayıcı/model` biçimindedir (list_agents ve hesabın `opencode models` listesi). Güçlüden zayıfa ya da ucuzdan pahalıya sırala.",
            schema("agentId" to str("OpenCode hesabı"), "models" to strList("Sıralı modeller, en az bir"), required = listOf("agentId", "models"))) { a, _ ->
            val list = dev.ocder.daemon.opencode.OpenCodeManager.cleanModels(a.strList("models"))
            require(list.isNotEmpty()) { "en az bir model gerekli" }
            val n = d.opencode.update(a.need("agentId"), dev.ocder.shared.AgentPatch(model = list.first(), fallbackModels = list.drop(1)))
            "Sıra: ${d.opencode.models.models(n).joinToString(" > ")}"
        },

        McpTool("list_workspaces", "Çalışma alanları (klasör ya da GitHub deposu).", schema()) { _, _ ->
            d.workspaces.list().joinToString("\n") { "${it.id} · ${it.name} · ${it.type} ${it.repo ?: it.path} · dal ${it.branch}" }.ifEmpty { "çalışma alanı yok" }
        },

        McpTool("list_goals", "Hedefler ve görev sayıları.", schema()) { _, _ ->
            val ts = d.board.tasks.all()
            d.board.goals.all().joinToString("\n") { g ->
                "${g.id} · [${g.state}] ${g.title} · ${counts(ts.filter { it.goalId == g.id })}" +
                    (if (g.flow.isNotEmpty()) " · akış: " + g.flow.joinToString(", ") { "${it.agentId}=${dev.ocder.daemon.board.flowRoleName(it.role)}" } else "")
            }.ifEmpty { "hedef yok" }
        },

        McpTool("create_goal", "Yeni hedef oluşturur (DRAFT). Ardından split_goal ile böl.",
            schema(
                "title" to str("Başlık"), "text" to str("Hedefin tam metni"), "workspaceId" to str("Çalışma alanı"),
                "leadAgentId" to str("Akışın koordinatörü (planlar, rolleri dağıtır); boşsa ilk üye ya da baş yönetici"), "memberIds" to strList("Görev alabilecek ajanlar"),
                required = listOf("title", "text", "workspaceId"),
            )) { a, _ ->
            val members = a.strList("memberIds")
            val lead = a.str("leadAgentId") ?: members.firstOrNull() ?: d.managerAgentId() ?: throw McpToolError("leadAgentId ya da memberIds gerekli")
            val g = d.board.createGoal(NewGoal(a.need("title"), a.need("text"), a.need("workspaceId"), lead, members))
            "Hedef oluşturuldu: ${g.id} (${g.state})"
        },

        McpTool("split_goal", "Hedefi görevlere böler. 'tasks' verirsen plan senin planındır; vermezsen lider ajan (akışın koordinatörü) böler ve rolleri dağıtır (eşzamansız). 'flow' ile rolleri sen de verebilirsin. Plan approve_plan ile kuyruğa girer.",
            schema(
                "goalId" to str("Hedef"), "tasks" to buildJsonObject { put("type", "array"); put("items", taskItem); put("description", "En fazla 30 görev") },
                "flow" to buildJsonObject { put("type", "array"); put("items", flowItem); put("description", "Akış rolleri; boşsa eski düzen") },
                required = listOf("goalId"),
            )) { a, _ ->
            val goalId = a.need("goalId")
            val raw = a["tasks"]
            if (raw == null) { d.board.plan(goalId); "Lider ajan planlıyor; get_summary ile AWAITING_APPROVAL durumunu bekle." }
            else {
                val list = runCatching { OcderJson.decodeFromJsonElement(ListSerializer(TaskDraft.serializer()), raw) }.getOrElse { throw McpToolError("tasks biçimi geçersiz: ${it.message?.take(200)}") }
                val flow = a["flow"]?.let { f -> runCatching { OcderJson.decodeFromJsonElement(ListSerializer(FlowMemberDto.serializer()), f) }.getOrElse { throw McpToolError("flow biçimi geçersiz: ${it.message?.take(200)}") } } ?: emptyList()
                d.board.setDraft(goalId, list, flow)
                "Plan kaydedildi (${list.size} görev${if (flow.isNotEmpty()) ", ${flow.size} rol" else ""}). Kuyruğa almak için approve_plan."
            }
        },

        McpTool("approve_plan", "Hedefin taslak planını onaylar ve görevleri kuyruğa koyar.", schema("goalId" to str("Hedef"), required = listOf("goalId"))) { a, _ ->
            val plan = d.board.draft(a.need("goalId"))
            if (plan.tasks.isEmpty()) throw McpToolError("onaylanacak taslak plan yok")
            val g = d.board.approve(plan)
            "Onaylandı: ${plan.tasks.size} görev kuyrukta (hedef ${g.state})."
        },

        McpTool("list_tasks", "Görevler (isteğe bağlı hedef ya da durum filtresiyle).",
            schema("goalId" to str("Hedef"), "state" to str("QUEUED, RUNNING, QUESTION, BLOCKED, FAILED, MERGED …"))) { a, _ ->
            val st = a.str("state")?.uppercase()
            d.board.tasks.all().filter { t -> (a.str("goalId") == null || t.goalId == a.str("goalId")) && (st == null || t.state.name == st) }
                .joinToString("\n") { t -> "${t.id} · [${t.state}] ${t.title} · ${t.type}${t.role?.let { "/$it" } ?: ""} · ajan ${t.agentId ?: "-"} · deneme ${t.attempts}" + (t.lastStatus?.let { " · ${it.oneLine(160)}" } ?: "") }
                .ifEmpty { "görev yok" }
        },

        McpTool("assign_task", "Hedefe yeni görev ekler ve kuyruğa koyar. agentId verilirse o ajana, yoksa yönlendirme tablosuna göre.",
            schema(
                "goalId" to str("Hedef"), "title" to str("Başlık"), "body" to str("İş tanımı"), "type" to str("code | test | docs | refactor | review | hard"),
                "deps" to strList("Önce birleşmesi gereken görev kimlikleri"), "files" to strList("İlgili dosyalar"), "role" to str("Yönlendirme rolü"), "agentId" to str("Belirli ajan"),
                required = listOf("goalId", "title", "body"),
            )) { a, _ ->
            val t = d.board.addTask(a.need("goalId"), TaskDraft("x", a.need("title"), a.need("body"), a.str("type") ?: "code", a.strList("deps"), a.strList("files"), a.str("role"), a.str("agentId")))
            "Görev kuyrukta: ${t.id}"
        },

        McpTool("get_task_result", "Görevin durumu, son notu, dalı, diff istatistiği ve ajanın son yanıtının sonu.", schema("taskId" to str("Görev"), required = listOf("taskId"))) { a, _ ->
            val t = d.board.tasks.get(a.need("taskId")) ?: throw NoSuchElementException("görev yok")
            val ws = d.board.goals.get(t.goalId)?.let { d.workspaces.get(it.workspaceId) }
            val stat = if (ws != null && t.branch != null) runCatching { d.workspaces.diffStat(ws, t.id) }.getOrDefault("") else ""
            buildString {
                appendLine("${t.title} [${t.state}] · ajan ${t.agentId ?: "-"} · deneme ${t.attempts} · dal ${t.branch ?: "-"}")
                t.lastStatus?.let { appendLine("Son not: ${it.take(1500)}") }
                if (stat.isNotBlank()) { appendLine("Diff:"); appendLine(stat.takeLast(1500)) }
                t.result?.let { appendLine("Yanıtın sonu:"); appendLine(it.takeLast(4000)) }
            }.trimEnd()
        },

        McpTool("answer_question", "QUESTION/BLOCKED/FAILED görevi yanıtlar; görev yanıtla birlikte kuyruğa döner.",
            schema("taskId" to str("Görev"), "answer" to str("Ajan için net, uygulanabilir yanıt"), required = listOf("taskId", "answer"))) { a, _ ->
            val t = d.board.patch(a.need("taskId"), TaskPatch(answer = a.need("answer")))
            "Yanıtlandı; görev ${t.state}."
        },

        McpTool("retry_task", "Görevi deneme sayacını sıfırlayarak yeniden kuyruğa koyar; isteğe bağlı not gövdeye eklenir.",
            schema("taskId" to str("Görev"), "note" to str("Ajana ek talimat"), required = listOf("taskId"))) { a, _ ->
            val id = a.need("taskId")
            a.str("note")?.let { n -> val t = d.board.tasks.get(id) ?: throw NoSuchElementException("görev yok"); d.board.patch(id, TaskPatch(body = t.body + "\n\nYönetici notu: " + n)) }
            val t = d.board.retry(id)
            "Yeniden kuyrukta: ${t.id}"
        },

        McpTool("list_rules", "Kullanıcının bütün yapay zekâlara geçerli ortak kurallarının haritası: başlık, ne zaman okunur, anahtar kelimeler.", schema()) { _, _ ->
            d.rules.mapText()
        },

        McpTool("read_rule", "Ortak kurallardan birinin tam metni. Kimliği haritada parantez içinde yazar.",
            schema("ruleId" to str("Kural kimliği"), required = listOf("ruleId"))) { a, _ ->
            val r = d.rules.get(a.need("ruleId")) ?: throw NoSuchElementException("kural yok")
            "# ${r.title}\n${r.whenToUse.takeIf { it.isNotBlank() }?.let { "Ne zaman: $it\n" } ?: ""}\n${r.body}"
        },

        McpTool("get_playbook", "Playbook'un tam JSON'u (update_playbook için temel).", schema("playbookId" to str("Playbook"), required = listOf("playbookId"))) { a, _ ->
            val p = d.playbooks.playbooks.get(a.need("playbookId")) ?: throw NoSuchElementException("playbook yok")
            OcderJson.encodeToString(dev.ocder.shared.PlaybookDto.serializer(), p)
        },

        McpTool(
            "create_playbook",
            "Yeni playbook (otomasyon) ekler. Güvenlik için kapalı eklenir; kullanıcı panelde açınca tetikleri çalışır, run_playbook ile hemen de çalıştırılabilir.\n" +
                dev.ocder.daemon.playbook.PlaybookWriter.SCHEMA + "\nAjan, rol ve çalışma alanı kimlikleri için list_agents ve list_workspaces kullan.",
            schema("json" to str("NewPlaybook JSON nesnesi (metin olarak)"), required = listOf("json")),
        ) { a, _ ->
            val req = dev.ocder.daemon.playbook.PlaybookWriter.parse(a.need("json")).copy(enabled = false)
            val p = d.playbooks.create(req)
            d.events.emit("notify", "level" to "info", "text" to "Yapay zekâ playbook ekledi (kapalı): ${p.name}")
            "Eklendi: ${p.id} · ${p.name} · ${p.steps.size} adım (kapalı; kullanıcı açınca tetikler çalışır)"
        },

        McpTool(
            "update_playbook",
            "Var olan playbook'u değiştirir (önce get_playbook ile al). Açık/kapalı durumu korunur; yalnızca kullanıcı değiştirir.",
            schema("playbookId" to str("Playbook"), "json" to str("NewPlaybook JSON nesnesi (metin olarak)"), required = listOf("playbookId", "json")),
        ) { a, _ ->
            val id = a.need("playbookId")
            val cur = d.playbooks.playbooks.get(id) ?: throw NoSuchElementException("playbook yok")
            val p = d.playbooks.update(id, dev.ocder.daemon.playbook.PlaybookWriter.parse(a.need("json")).copy(enabled = cur.enabled))
            d.events.emit("notify", "level" to "info", "text" to "Yapay zekâ playbook'u güncelledi: ${p.name}")
            "Güncellendi: ${p.id} · ${p.name} · ${p.steps.size} adım"
        },

        McpTool("list_playbooks", "Playbook'lar.", schema()) { _, _ ->
            d.playbooks.list().joinToString("\n") { "${it.id} · ${it.name}${if (!it.enabled) " (kapalı)" else ""} · ${it.steps.size} adım" }.ifEmpty { "playbook yok" }
        },

        McpTool("run_playbook", "Playbook'u hemen çalıştırır.", schema("playbookId" to str("Playbook"), required = listOf("playbookId"))) { a, _ ->
            val r = d.playbooks.runNow(a.need("playbookId"))
            "Çalıştırma başladı: ${r.id}"
        },

        McpTool("list_repos", "Bağlı GitHub hesaplarının depoları.", schema()) { _, _ ->
            d.github.repos().take(100).joinToString("\n") { "${it.fullName}${if (it.private) " (özel)" else ""} · ${it.accountLogin} · ${it.defaultBranch}" }.ifEmpty { "depo yok (GitHub hesabı bağlı değil)" }
        },
    )
}

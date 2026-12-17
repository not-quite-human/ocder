package dev.ocder.daemon.board

import dev.ocder.daemon.EventBus
import dev.ocder.daemon.Log
import dev.ocder.daemon.github.PrApi
import dev.ocder.daemon.workspace.Workspaces
import dev.ocder.shared.CheckState
import dev.ocder.shared.Mergeable
import dev.ocder.shared.PrState
import dev.ocder.shared.TaskDto
import dev.ocder.shared.WorkspaceDto
import dev.ocder.shared.mask

data class PrConfig(
    /** 3.7 Sorgu aralıkları: her sorguda bir sonrakine geçilir, durum değişince başa dönülür. */
    val pollMs: List<Long> = listOf(30_000, 60_000, 120_000, 240_000, 480_000, 600_000),
) {
    fun interval(step: Int): Long = pollMs[step.coerceIn(0, pollMs.lastIndex)]
}

/** Panonun uygulayacağı sonuç; durum geçişleri panoda kalır. */
sealed interface PrOutcome {
    data class Opened(val number: Int, val url: String, val autoMerge: Boolean) : PrOutcome
    /** Dalda ana dala göre yeni commit yok: birleştirilecek bir şey kalmadı. */
    data object NothingToMerge : PrOutcome
    data object Merged : PrOutcome
    /** Görev nedeniyle yeniden kuyruğa: [role] verilirse o role ("Test düzeltme"), [sameAgent] ise aynı ajana. */
    data class Retry(val reason: String, val role: String? = null, val sameAgent: Boolean = false) : PrOutcome
    /** Beklemeye devam; [note] kullanıcıya bir kez gösterilecek bilgi (ör. birleştirme engelli). */
    data class Wait(val checks: CheckState, val autoMerge: Boolean, val note: String? = null) : PrOutcome
    data class Failed(val reason: String) : PrOutcome
}

/**
 * 3.6-3.9 Görev başına PR: dal push edilir, PR açılır, kontroller izlenir, yeşilken birleşir (auto-merge,
 * merge queue ya da daemon'un kendisi), sorunlar görev olarak geri döner. Yapay zekâ kullanılmaz.
 */
class PrPipeline(
    private val api: PrApi,
    private val workspaces: Workspaces,
    private val events: EventBus,
    val cfg: PrConfig = PrConfig(),
) {
    suspend fun publish(t: TaskDto, ws: WorkspaceDto, goalTitle: String): PrOutcome {
        val repo = ws.repo ?: return PrOutcome.Failed("çalışma alanının deposu yok")
        val acc = ws.githubAccountId ?: return PrOutcome.Failed("çalışma alanının GitHub hesabı yok")
        return try {
            // Önceki PR'ı zaten birleştiyse (ör. daemon yeniden başladı) ikinci PR açılmaz.
            t.prNumber?.let { n -> if (runCatching { api.status(acc, repo, n).state }.getOrNull() == PrState.MERGED) return PrOutcome.Merged }
            runCatching { workspaces.syncBase(ws) }.onFailure { Log.warn("ana dal çekilemedi: ${it.message}") }
            val (ahead, testFail) = workspaces.prepareForPr(ws, t.id, t.title)
            if (testFail != null) return PrOutcome.Retry("Testler başarısız. Çıktının sonu:\n${testFail.output}", role = "test_fix")
            val branch = workspaces.branchFor(t.id)
            if (ahead == 0) {
                // Daha önce açılmış bir PR varsa onun sonucu beklenir; yoksa yapılacak bir şey kalmadı.
                val open = api.findOpen(acc, repo, branch) ?: return PrOutcome.NothingToMerge
                return PrOutcome.Opened(open.number, open.url, t.autoMerge)
            }
            workspaces.push(ws, t.id)
            val pr = api.findOpen(acc, repo, branch) ?: api.create(acc, repo, branch, ws.branch, title(t), body(t, goalTitle, workspaces.shortStat(ws, t.id)))
            val auto = t.autoMerge && t.prNumber == pr.number || runCatching { api.enableAutoMerge(acc, repo, pr.number, ws.mergeMethod) }
                .onFailure { Log.warn("auto-merge açılamadı: ${it.message}") }.getOrDefault(false)
            events.emit("pr.opened", "taskId" to t.id, "number" to pr.number.toString(), "url" to pr.url, "autoMerge" to auto.toString())
            PrOutcome.Opened(pr.number, pr.url, auto)
        } catch (e: Exception) {
            PrOutcome.Retry("PR açılamadı: ${mask(e.message ?: e::class.simpleName ?: "hata").take(500)}")
        }
    }

    suspend fun poll(t: TaskDto, ws: WorkspaceDto): PrOutcome {
        val repo = ws.repo ?: return PrOutcome.Failed("çalışma alanının deposu yok")
        val acc = ws.githubAccountId ?: return PrOutcome.Failed("çalışma alanının GitHub hesabı yok")
        val n = t.prNumber ?: return PrOutcome.Retry("PR numarası kayıp; yeniden açılacak")
        val s = try { api.status(acc, repo, n) } catch (e: Exception) {
            Log.warn("PR #$n sorgulanamadı: ${e.message}")
            return PrOutcome.Wait(t.checks ?: CheckState.PENDING, t.autoMerge)
        }
        return when {
            s.state == PrState.MERGED -> PrOutcome.Merged
            s.state == PrState.CLOSED -> PrOutcome.Failed("PR #$n birleştirilmeden kapatıldı")
            s.mergeable == Mergeable.CONFLICTING -> {
                runCatching { workspaces.syncBase(ws) }
                PrOutcome.Retry(
                    "PR #$n ana dalla çakışıyor. Çalışma dizininde `git merge origin/${ws.branch}` yap, çakışmaları çöz ve commit at.",
                    sameAgent = true,
                )
            }
            s.checks == CheckState.FAILURE -> {
                val log = runCatching { api.failedLog(acc, repo, s.failed) }.getOrDefault("")
                val names = s.failed.joinToString(", ") { it.name }.ifBlank { "kontroller" }
                PrOutcome.Retry("PR #$n kırmızı: $names başarısız. Hatayı düzelt ve commit at.\n\nBaşarısız işin log özeti:\n$log".take(8000), role = "test_fix")
            }
            s.checks == CheckState.PENDING -> PrOutcome.Wait(CheckState.PENDING, s.autoMerge || t.autoMerge)
            // Yeşil (ya da hiç kontrol yok): auto-merge/merge queue açıksa GitHub birleştirir, değilse daemon.
            s.autoMerge || t.autoMerge -> PrOutcome.Wait(s.checks, true)
            s.mergeable == Mergeable.UNKNOWN -> PrOutcome.Wait(s.checks, false)
            else -> {
                val err = runCatching { api.merge(acc, repo, n, ws.mergeMethod, s.headSha.ifBlank { null }) }.getOrElse { it.message ?: "hata" }
                if (err == null) PrOutcome.Merged else PrOutcome.Wait(s.checks, false, "PR #$n birleştirilemedi: $err")
            }
        }
    }

    companion object {
        fun title(t: TaskDto) = t.title.take(120)

        fun body(t: TaskDto, goalTitle: String, stat: String) = buildString {
            appendLine("Ocder görevi `${t.id}` · hedef: ${goalTitle.take(200)}")
            appendLine()
            appendLine(mask(t.body).take(3000))
            if (stat.isNotBlank()) { appendLine(); appendLine("Değişiklik: $stat") }
            appendLine()
            append("_Bu PR Ocder tarafından açıldı; kontroller yeşil olunca birleştirilir. Kırmızı CI ya da çakışma göreve geri döner._")
        }
    }
}

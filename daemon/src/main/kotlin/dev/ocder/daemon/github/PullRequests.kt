package dev.ocder.daemon.github

import dev.ocder.daemon.ProcResult
import dev.ocder.daemon.REPO_RX
import dev.ocder.shared.CheckDto
import dev.ocder.shared.CheckState
import dev.ocder.shared.MergeMethod
import dev.ocder.shared.Mergeable
import dev.ocder.shared.OcderJson
import dev.ocder.shared.PrCommentDto
import dev.ocder.shared.PrDetailDto
import dev.ocder.shared.PrFileDto
import dev.ocder.shared.PrState
import dev.ocder.shared.PullRequestDto
import dev.ocder.shared.mask
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put

data class PrRef(val number: Int, val url: String)

/** Başarısız bir kontrol; Actions işi ise [jobId] ile logu alınabilir. */
data class FailedCheck(val name: String, val url: String?, val jobId: Long?)

data class PrStatus(
    val state: PrState,
    val mergeable: Mergeable,
    val checks: CheckState,
    val headSha: String,
    val autoMerge: Boolean,
    val failed: List<FailedCheck> = emptyList(),
)

/**
 * 3.6-3.10 PR işlemleri. Kararlar (ne zaman push, ne zaman birleştir, ne zaman yeniden kuyruğa al)
 * panoda verilir; bu arayüz yalnızca GitHub'la konuşur, böylece testlerde sahtesi kullanılır.
 */
interface PrApi {
    suspend fun findOpen(accountId: String, repo: String, branch: String): PrRef?
    suspend fun create(accountId: String, repo: String, branch: String, base: String, title: String, body: String): PrRef
    suspend fun status(accountId: String, repo: String, number: Int): PrStatus
    /** 3.8 Depoda açıksa auto-merge'ü etkinleştirir ya da merge queue'ya ekler; uygun değilse false. */
    suspend fun enableAutoMerge(accountId: String, repo: String, number: Int, method: MergeMethod): Boolean
    /** Doğrudan birleştirme; başarılıysa null, değilse kısa neden. [sha] verilirse yalnızca o commit birleşir. */
    suspend fun merge(accountId: String, repo: String, number: Int, method: MergeMethod, sha: String? = null): String?
    /** 3.9 Başarısız işlerin kısa, maskelenmiş log özeti. */
    suspend fun failedLog(accountId: String, repo: String, failed: List<FailedCheck>): String
    suspend fun list(accountId: String, repo: String, state: String = "open"): List<PullRequestDto>
    suspend fun detail(accountId: String, repo: String, number: Int): PrDetailDto
    suspend fun close(accountId: String, repo: String, number: Int)
    suspend fun comment(accountId: String, repo: String, number: Int, body: String)
}

class GithubApiException(msg: String) : Exception(msg)

/**
 * `gh api` (REST) üzerinden uygulama. Gövdeler stdin'den JSON olarak gider: süreç argümanları JVM yerel
 * ayarıyla kodlandığı için Türkçe karakterler argümanda bozulabilir. Auto-merge GraphQL gerektirdiği için
 * `gh pr merge --auto` kullanılır (merge queue'lu dalda PR'ı kuyruğa ekler).
 */
class GhPrApi(private val gh: suspend (accountId: String, args: List<String>, stdin: String?) -> ProcResult) : PrApi {

    private suspend fun call(accountId: String, vararg args: String, stdin: String? = null): String {
        val r = gh(accountId, args.toList(), stdin)
        if (!r.ok) throw GithubApiException("gh ${args.take(3).joinToString(" ")}: ${mask(r.output).take(400)}")
        return r.stdout
    }

    private suspend fun json(accountId: String, vararg args: String, stdin: String? = null): JsonElement =
        OcderJson.parseToJsonElement(call(accountId, *args, stdin = stdin).ifBlank { "null" })

    private fun check(repo: String) = require(REPO_RX.matches(repo)) { "geçersiz depo adı" }

    override suspend fun findOpen(accountId: String, repo: String, branch: String): PrRef? {
        check(repo)
        val owner = repo.substringBefore('/')
        val arr = json(accountId, "api", "repos/$repo/pulls?state=open&head=$owner:$branch&per_page=5") as? JsonArray ?: return null
        return arr.firstOrNull()?.jsonObject?.let { PrRef(it.int("number")!!, it.str("html_url") ?: "") }
    }

    override suspend fun create(accountId: String, repo: String, branch: String, base: String, title: String, body: String): PrRef {
        check(repo)
        val payload = buildJsonObject { put("title", title); put("head", branch); put("base", base); put("body", body); put("maintainer_can_modify", true) }
        val o = json(accountId, "api", "-X", "POST", "repos/$repo/pulls", "--input", "-", stdin = payload.toString()).jsonObject
        return PrRef(o.int("number")!!, o.str("html_url") ?: "")
    }

    override suspend fun status(accountId: String, repo: String, number: Int): PrStatus {
        check(repo)
        val pr = json(accountId, "api", "repos/$repo/pulls/$number").jsonObject
        val sha = pr["head"]?.jsonObject?.str("sha") ?: ""
        val (checks, list) = checksOf(accountId, repo, sha)
        return PrStatus(prState(pr), mergeableOf(pr), checks, sha, pr["auto_merge"].let { it != null && it !is JsonNull }, list.second)
    }

    /** Commit'in kontrolleri: check run'lar + eski tip durumlar. */
    private suspend fun checksOf(accountId: String, repo: String, sha: String): Pair<CheckState, Pair<List<CheckDto>, List<FailedCheck>>> {
        if (sha.isBlank()) return CheckState.NONE to (emptyList<CheckDto>() to emptyList())
        val runs = json(accountId, "api", "repos/$repo/commits/$sha/check-runs?per_page=100").jsonObject
        val statuses = json(accountId, "api", "repos/$repo/commits/$sha/status").jsonObject
        return combineChecks(runs, statuses)
    }

    override suspend fun enableAutoMerge(accountId: String, repo: String, number: Int, method: MergeMethod): Boolean {
        check(repo)
        val info = json(accountId, "api", "repos/$repo").jsonObject
        val allowAuto = info["allow_auto_merge"]?.jsonPrimitive?.booleanOrNull == true
        val base = json(accountId, "api", "repos/$repo/pulls/$number").jsonObject["base"]?.jsonObject?.str("ref") ?: return false
        val queue = runCatching { hasMergeQueue(json(accountId, "api", "repos/$repo/rules/branches/$base")) }.getOrDefault(false)
        if (!allowAuto && !queue) return false
        val flag = when (method) { MergeMethod.SQUASH -> "--squash"; MergeMethod.MERGE -> "--merge"; MergeMethod.REBASE -> "--rebase" }
        return gh(accountId, listOf("pr", "merge", number.toString(), "--repo", repo, "--auto", flag), null).ok
    }

    override suspend fun merge(accountId: String, repo: String, number: Int, method: MergeMethod, sha: String?): String? {
        check(repo)
        val payload = buildJsonObject { put("merge_method", method.name.lowercase()); sha?.let { put("sha", it) } }
        val r = gh(accountId, listOf("api", "-X", "PUT", "repos/$repo/pulls/$number/merge", "--input", "-"), payload.toString())
        if (r.ok) return null
        return mask(r.output).lines().firstOrNull { it.isNotBlank() }?.take(300) ?: "birleştirilemedi"
    }

    override suspend fun failedLog(accountId: String, repo: String, failed: List<FailedCheck>): String {
        check(repo)
        return buildString {
            for (f in failed.take(3)) {
                appendLine("### ${f.name}")
                val log = f.jobId?.let { id -> gh(accountId, listOf("api", "repos/$repo/actions/jobs/$id/logs"), null).takeIf { it.ok }?.stdout }
                if (log != null) appendLine(summarizeLog(log)) else appendLine("(log alınamadı${f.url?.let { "; $it" } ?: ""})")
            }
        }.trim().take(6000)
    }

    override suspend fun list(accountId: String, repo: String, state: String): List<PullRequestDto> {
        check(repo)
        require(state in setOf("open", "closed", "all")) { "geçersiz durum" }
        val arr = json(accountId, "api", "repos/$repo/pulls?state=$state&per_page=30&sort=updated&direction=desc") as? JsonArray ?: return emptyList()
        return arr.mapIndexed { i, e ->
            val o = e.jsonObject
            val base = prDto(o)
            // Açık PR'ların ilk 10'unun kontrolleri listede gösterilir; geri kalanı ayrıntıda.
            if (base.state == PrState.OPEN && i < 10) {
                val sha = o["head"]?.jsonObject?.str("sha") ?: ""
                base.copy(checks = runCatching { checksOf(accountId, repo, sha).first }.getOrDefault(CheckState.NONE))
            } else base
        }
    }

    override suspend fun detail(accountId: String, repo: String, number: Int): PrDetailDto {
        check(repo)
        val o = json(accountId, "api", "repos/$repo/pulls/$number").jsonObject
        val sha = o["head"]?.jsonObject?.str("sha") ?: ""
        val (state, lists) = checksOf(accountId, repo, sha)
        val files = (json(accountId, "api", "repos/$repo/pulls/$number/files?per_page=100") as? JsonArray).orEmpty().map { it.jsonObject }.map {
            PrFileDto(it.str("filename") ?: "", it.str("status") ?: "", it.int("additions") ?: 0, it.int("deletions") ?: 0)
        }
        val comments = buildList {
            (json(accountId, "api", "repos/$repo/issues/$number/comments?per_page=50") as? JsonArray).orEmpty().forEach { add(comment(it.jsonObject, "comment")) }
            (json(accountId, "api", "repos/$repo/pulls/$number/reviews?per_page=50") as? JsonArray).orEmpty().map { it.jsonObject }
                .filter { !it.str("body").isNullOrBlank() || it.str("state") in setOf("APPROVED", "CHANGES_REQUESTED") }
                .forEach { add(comment(it, "review:" + (it.str("state") ?: "")).let { c -> c.copy(createdAt = it.str("submitted_at") ?: "") }) }
            (json(accountId, "api", "repos/$repo/pulls/$number/comments?per_page=50") as? JsonArray).orEmpty().forEach { add(comment(it.jsonObject, "review_comment")) }
        }.sortedBy { it.createdAt }
        return PrDetailDto(prDto(o).copy(checks = state), mask(o.str("body") ?: "").take(20_000), lists.first, files, comments)
    }

    override suspend fun close(accountId: String, repo: String, number: Int) {
        check(repo)
        call(accountId, "api", "-X", "PATCH", "repos/$repo/pulls/$number", "--input", "-", stdin = buildJsonObject { put("state", "closed") }.toString())
    }

    override suspend fun comment(accountId: String, repo: String, number: Int, body: String) {
        check(repo)
        require(body.isNotBlank() && body.length <= 20_000) { "yorum 1-20000 karakter olmalı" }
        call(accountId, "api", "-X", "POST", "repos/$repo/issues/$number/comments", "--input", "-", stdin = buildJsonObject { put("body", body) }.toString())
    }

    companion object {
        private val TASK_BRANCH = Regex("^ocder/([a-z0-9]{8})$")
        private val TIMESTAMP = Regex("^\\d{4}-\\d\\d-\\d\\dT[\\d:.]+Z ?")
        private val ANSI = Regex("\u001B\\[[;\\d]*[A-Za-z]")
        private val INTERESTING = Regex("(error|fail|exception|e: |expected|assert|✗|FAILED)", RegexOption.IGNORE_CASE)

        fun taskIdOf(branch: String): String? = TASK_BRANCH.find(branch)?.groupValues?.get(1)

        fun prState(o: JsonObject): PrState = when {
            o["merged"]?.jsonPrimitive?.booleanOrNull == true || o.str("merged_at") != null -> PrState.MERGED
            o.str("state") == "closed" -> PrState.CLOSED
            else -> PrState.OPEN
        }

        fun mergeableOf(o: JsonObject): Mergeable = when {
            o.str("mergeable_state") == "dirty" -> Mergeable.CONFLICTING
            o["mergeable"]?.jsonPrimitive?.booleanOrNull == true -> Mergeable.MERGEABLE
            o["mergeable"]?.jsonPrimitive?.booleanOrNull == false -> Mergeable.CONFLICTING
            else -> Mergeable.UNKNOWN
        }

        fun prDto(o: JsonObject) = PullRequestDto(
            number = o.int("number") ?: 0,
            title = o.str("title") ?: "",
            state = prState(o),
            url = o.str("html_url") ?: "",
            headRef = o["head"]?.jsonObject?.str("ref") ?: "",
            baseRef = o["base"]?.jsonObject?.str("ref") ?: "",
            author = o["user"]?.jsonObject?.str("login") ?: "",
            draft = o["draft"]?.jsonPrimitive?.booleanOrNull ?: false,
            updatedAt = o.str("updated_at") ?: "",
            mergeable = mergeableOf(o),
            autoMerge = o["auto_merge"].let { it != null && it !is JsonNull },
            additions = o.int("additions") ?: 0,
            deletions = o.int("deletions") ?: 0,
            changedFiles = o.int("changed_files") ?: 0,
            taskId = taskIdOf(o["head"]?.jsonObject?.str("ref") ?: ""),
        )

        private fun runState(o: JsonObject): CheckState = when {
            o.str("status") != "completed" -> CheckState.PENDING
            o.str("conclusion") in setOf("success", "neutral", "skipped") -> CheckState.SUCCESS
            else -> CheckState.FAILURE
        }

        private fun statusState(s: String?): CheckState = when (s) {
            "success" -> CheckState.SUCCESS
            "failure", "error" -> CheckState.FAILURE
            else -> CheckState.PENDING
        }

        /** Check run'lar ve eski tip commit durumları tek duruma indirgenir: bir hata → FAILURE, bekleyen → PENDING. */
        fun combineChecks(runs: JsonObject, statuses: JsonObject): Pair<CheckState, Pair<List<CheckDto>, List<FailedCheck>>> {
            val checks = mutableListOf<CheckDto>()
            val failed = mutableListOf<FailedCheck>()
            (runs["check_runs"] as? JsonArray).orEmpty().map { it.jsonObject }.forEach { r ->
                val st = runState(r)
                val name = r.str("name") ?: "?"
                val url = r.str("html_url") ?: r.str("details_url")
                checks += CheckDto(name, st, url)
                if (st == CheckState.FAILURE) {
                    val actions = r["app"]?.jsonObject?.str("slug") == "github-actions"
                    failed += FailedCheck(name, url, if (actions) r["id"]?.jsonPrimitive?.longOrNull else null)
                }
            }
            (statuses["statuses"] as? JsonArray).orEmpty().map { it.jsonObject }.forEach { s ->
                val st = statusState(s.str("state"))
                checks += CheckDto(s.str("context") ?: "?", st, s.str("target_url"))
                if (st == CheckState.FAILURE) failed += FailedCheck(s.str("context") ?: "?", s.str("target_url"), null)
            }
            val overall = when {
                checks.any { it.state == CheckState.FAILURE } -> CheckState.FAILURE
                checks.any { it.state == CheckState.PENDING } -> CheckState.PENDING
                checks.isNotEmpty() -> CheckState.SUCCESS
                else -> CheckState.NONE
            }
            return overall to (checks to failed)
        }

        fun hasMergeQueue(rules: JsonElement): Boolean =
            (rules as? JsonArray).orEmpty().any { (it as? JsonObject)?.str("type") == "merge_queue" }

        /**
         * 3.9 Ham iş logundan kısa özet: zaman damgaları ve renk kodları atılır; hata içeren satırlar
         * (çevreleriyle) ve logun sonu kalır. Sırlar maskelenir. Büyük modele ham log gitmez.
         */
        fun summarizeLog(raw: String, maxChars: Int = 3000): String {
            val lines = raw.lines().map { it.replace(ANSI, "").replace(TIMESTAMP, "").trimEnd() }.filter { it.isNotBlank() && !it.startsWith("##[group]") && !it.startsWith("##[endgroup]") }
            val keep = sortedSetOf<Int>()
            lines.forEachIndexed { i, l -> if (INTERESTING.containsMatchIn(l)) (maxOf(0, i - 1)..minOf(lines.lastIndex, i + 2)).forEach { keep += it } }
            (maxOf(0, lines.size - 25) until lines.size).forEach { keep += it }
            val out = StringBuilder()
            var prev = -2
            for (i in keep) {
                if (i != prev + 1 && out.isNotEmpty()) out.appendLine("…")
                out.appendLine(lines[i].take(300)); prev = i
            }
            val text = mask(out.toString().trim())
            return if (text.length <= maxChars) text else "…\n" + text.takeLast(maxChars)
        }

        private fun comment(o: JsonObject, kind: String) = PrCommentDto(
            author = o["user"]?.jsonObject?.str("login") ?: "",
            body = mask(o.str("body") ?: "").take(5000),
            createdAt = o.str("created_at") ?: "",
            path = o.str("path"),
            kind = kind,
        )

        private fun JsonArray?.orEmpty(): List<JsonElement> = this ?: emptyList()
        private fun JsonObject.str(k: String) = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
        private fun JsonObject.int(k: String) = (this[k] as? JsonPrimitive)?.intOrNull
    }
}

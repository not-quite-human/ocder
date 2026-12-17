package dev.ocder.daemon.github

import dev.ocder.daemon.ProcResult
import dev.ocder.shared.CheckState
import dev.ocder.shared.MergeMethod
import dev.ocder.shared.Mergeable
import dev.ocder.shared.OcderJson
import dev.ocder.shared.PrState
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class GhPrApiTest {
    data class Invocation(val args: List<String>, val stdin: String?)

    private val calls = CopyOnWriteArrayList<Invocation>()

    /** `gh` yerine geçer: yol → yanıt; eşleşme yoksa hata. */
    private fun api(responses: Map<String, String>, fail: Set<String> = emptySet()) = GhPrApi { _, args, stdin ->
        calls += Invocation(args, stdin)
        val key = args.firstOrNull { it.startsWith("repos/") } ?: args.joinToString(" ")
        when {
            fail.any { key.startsWith(it) } -> ProcResult(1, "", "HTTP 405: Pull Request is not mergeable")
            responses.containsKey(key) -> ProcResult(0, responses.getValue(key), "")
            args.firstOrNull() == "pr" -> ProcResult(0, "", "")
            else -> ProcResult(1, "", "bilinmeyen çağrı: $key")
        }
    }

    private val pr = """{"number":7,"title":"Görev","state":"open","merged":false,"mergeable":true,"mergeable_state":"clean",
        "html_url":"https://github.com/o/r/pull/7","head":{"ref":"ocder/abcd1234","sha":"s7"},"base":{"ref":"main"},
        "user":{"login":"u"},"auto_merge":null,"additions":3,"deletions":1,"changed_files":2}"""

    private val greenRuns = """{"total_count":1,"check_runs":[{"id":11,"name":"check","status":"completed","conclusion":"success","html_url":"h","app":{"slug":"github-actions"}}]}"""
    private val noStatuses = """{"state":"pending","total_count":0,"statuses":[]}"""

    @Test fun statusCombinesChecksAndMapsFields() = runBlocking {
        val s = api(mapOf("repos/o/r/pulls/7" to pr, "repos/o/r/commits/s7/check-runs?per_page=100" to greenRuns, "repos/o/r/commits/s7/status" to noStatuses))
            .status("acc", "o/r", 7)
        assertEquals(PrState.OPEN, s.state)
        assertEquals(Mergeable.MERGEABLE, s.mergeable)
        // Durumu olmayan commit'in "pending" birleşik durumu kontrolleri bekletmemeli.
        assertEquals(CheckState.SUCCESS, s.checks)
        assertEquals("s7", s.headSha)
        assertFalse(s.autoMerge)
    }

    @Test fun failingActionsRunIsReportedWithJobId() {
        val runs = OcderJson.parseToJsonElement("""{"check_runs":[
            {"id":1,"name":"a","status":"completed","conclusion":"success","app":{"slug":"github-actions"}},
            {"id":2,"name":"b","status":"completed","conclusion":"failure","html_url":"u2","app":{"slug":"github-actions"}},
            {"id":3,"name":"c","status":"in_progress","conclusion":null,"app":{"slug":"other"}}]}""").jsonObject
        val st = OcderJson.parseToJsonElement("""{"statuses":[{"context":"ext","state":"error","target_url":"t"}]}""").jsonObject
        val (overall, lists) = GhPrApi.combineChecks(runs, st)
        assertEquals(CheckState.FAILURE, overall)
        assertEquals(listOf(FailedCheck("b", "u2", 2L), FailedCheck("ext", "t", null)), lists.second)
        assertEquals(4, lists.first.size)
        val pending = GhPrApi.combineChecks(OcderJson.parseToJsonElement("""{"check_runs":[{"id":3,"name":"c","status":"queued"}]}""").jsonObject,
            OcderJson.parseToJsonElement(noStatuses).jsonObject).first
        assertEquals(CheckState.PENDING, pending)
        assertEquals(CheckState.NONE, GhPrApi.combineChecks(OcderJson.parseToJsonElement("{}").jsonObject, OcderJson.parseToJsonElement("{}").jsonObject).first)
    }

    @Test fun mergedAndConflictingStatesAreRecognised() {
        fun o(s: String) = OcderJson.parseToJsonElement(s).jsonObject
        assertEquals(PrState.MERGED, GhPrApi.prState(o("""{"state":"closed","merged":true}""")))
        assertEquals(PrState.CLOSED, GhPrApi.prState(o("""{"state":"closed","merged":false,"merged_at":null}""")))
        assertEquals(Mergeable.CONFLICTING, GhPrApi.mergeableOf(o("""{"mergeable":false,"mergeable_state":"dirty"}""")))
        assertEquals(Mergeable.UNKNOWN, GhPrApi.mergeableOf(o("""{"mergeable":null,"mergeable_state":"unknown"}""")))
        assertEquals("abcd1234", GhPrApi.taskIdOf("ocder/abcd1234"))
        assertNull(GhPrApi.taskIdOf("feature/x"))
    }

    @Test fun createSendsUtf8BodyThroughStdin() = runBlocking {
        val r = api(mapOf("repos/o/r/pulls" to """{"number":9,"html_url":"https://github.com/o/r/pull/9"}"""))
            .create("acc", "o/r", "ocder/abcd1234", "main", "Çalışma: ğüşıöç", "Gövde ğ")
        assertEquals(9, r.number)
        val body = OcderJson.parseToJsonElement(calls.single().stdin!!).jsonObject
        assertEquals("Çalışma: ğüşıöç", body["title"]!!.jsonPrimitive.content)
        assertEquals("ocder/abcd1234", body["head"]!!.jsonPrimitive.content)
        assertTrue(calls.single().args.containsAll(listOf("--input", "-")))
    }

    @Test fun autoMergeOnlyWhenRepoAllowsIt() = runBlocking {
        val base = mapOf("repos/o/r/pulls/7" to pr, "repos/o/r/rules/branches/main" to "[]")
        assertFalse(api(base + ("repos/o/r" to """{"allow_auto_merge":false}""")).enableAutoMerge("acc", "o/r", 7, MergeMethod.SQUASH))
        assertTrue(calls.none { it.args.first() == "pr" })
        assertTrue(api(base + ("repos/o/r" to """{"allow_auto_merge":true}""")).enableAutoMerge("acc", "o/r", 7, MergeMethod.REBASE))
        assertEquals(listOf("pr", "merge", "7", "--repo", "o/r", "--auto", "--rebase"), calls.last().args)
        // Merge queue'lu dal auto-merge kapalı olsa da kuyruğa eklenir.
        assertTrue(api(base + ("repos/o/r" to """{"allow_auto_merge":false}""") + ("repos/o/r/rules/branches/main" to """[{"type":"merge_queue"}]"""))
            .enableAutoMerge("acc", "o/r", 7, MergeMethod.SQUASH))
    }

    @Test fun mergeReturnsReasonOnFailure() = runBlocking {
        val a = api(emptyMap(), fail = setOf("repos/o/r/pulls/7/merge"))
        val err = a.merge("acc", "o/r", 7, MergeMethod.SQUASH, "s7")
        assertTrue(err!!.contains("not mergeable"), err)
        val payload = OcderJson.parseToJsonElement(calls.single().stdin!!).jsonObject
        assertEquals("squash", payload["merge_method"]!!.jsonPrimitive.content)
        assertEquals("s7", payload["sha"]!!.jsonPrimitive.content)
    }

    @Test fun logSummaryKeepsErrorsAndTailAndMasksSecrets() {
        val raw = buildString {
            appendLine("2026-12-17T04:00:00.0000000Z ##[group]Run setup")
            repeat(200) { appendLine("2026-12-17T04:00:01.0000000Z gürültü satırı $it") }
            appendLine("2026-12-17T04:00:02.0000000Z \u001B[31mFooTest > bar() FAILED\u001B[0m")
            appendLine("2026-12-17T04:00:02.1000000Z     java.lang.AssertionError: expected 1 but was 2")
            repeat(100) { appendLine("2026-12-17T04:00:03.0000000Z gürültü sonra $it") }
            appendLine("token " + "ghp" + "_" + "Q".repeat(36))
            appendLine("##[error]Process completed with exit code 1.")
        }
        val s = GhPrApi.summarizeLog(raw)
        assertTrue(s.contains("FooTest > bar() FAILED"), s)
        assertTrue(s.contains("AssertionError"), s)
        assertTrue(s.contains("exit code 1"), s)
        assertFalse(s.contains("gürültü satırı 50"), s)
        assertFalse(s.contains("\u001B["), s)
        assertFalse(s.contains("2026-12-17T"), s)
        assertFalse(s.contains("Q".repeat(20)), s)
        assertTrue(s.length <= 3002)
    }
}

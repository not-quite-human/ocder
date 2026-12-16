package dev.ocder.daemon.board

import dev.ocder.shared.TaskDraft
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class PlannerTest {
    private val p = Planner(FakeRuntime())

    @Test fun parsesPlainJson() {
        val r = p.parse("""{"tasks":[{"id":"t1","title":"A","body":"a"},{"id":"t2","title":"B","body":"b","deps":["t1"]}]}""")
        assertEquals(listOf("t1", "t2"), r.getOrThrow().map { it.id })
    }

    @Test fun parsesJsonInsideFenceWithProse() {
        val r = p.parse("Plan şu:\n```json\n{\"tasks\":[{\"id\":\"x\",\"title\":\"X {süslü}\",\"body\":\"\"}]}\n```\nBitti.")
        assertEquals("X {süslü}", r.getOrThrow().single().title)
    }

    @Test fun rejectsCycle() {
        val r = p.parse("""{"tasks":[{"id":"a","title":"A","body":"","deps":["b"]},{"id":"b","title":"B","body":"","deps":["a"]}]}""")
        assertTrue(r.exceptionOrNull()!!.message!!.contains("döngü"))
    }

    @Test fun rejectsUnknownDep() {
        val r = p.parse("""{"tasks":[{"id":"a","title":"A","body":"","deps":["zz"]}]}""")
        assertTrue(r.exceptionOrNull()!!.message!!.contains("bilinmeyen"))
    }

    @Test fun rejectsDuplicateIds() = assertTrue(p.parse("""{"tasks":[{"id":"a","title":"A","body":""},{"id":"a","title":"B","body":""}]}""").isFailure)
    @Test fun rejectsEmpty() = assertTrue(p.parse("""{"tasks":[]}""").isFailure)
    @Test fun rejectsNoJson() = assertTrue(p.parse("üzgünüm").isFailure)
    @Test fun rejectsTooMany() = assertTrue(runCatching { p.validate((1..31).map { TaskDraft("t$it", "T", "") }) }.isFailure)

    @Test fun retriesOnceThenSucceeds() = kotlinx.coroutines.test.runTest {
        val rt = FakeRuntime().apply {
            script += { _ -> "bozuk yanıt" }
            script += { _ -> """{"tasks":[{"id":"t1","title":"A","body":"a"}]}""" }
        }
        val r = Planner(rt).plan("ag", java.io.File("."), "h", "hedef", "", "g1")
        assertEquals(1, r.getOrThrow().size)
        assertEquals(2, rt.calls.size)
        assertTrue(rt.calls.all { it.readOnly })
    }
}

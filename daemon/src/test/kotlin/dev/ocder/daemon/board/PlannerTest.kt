package dev.ocder.daemon.board

import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentKind
import dev.ocder.shared.FlowMemberDto
import dev.ocder.shared.FlowRole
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

    /** Telefonda görülen hata: önce yankılanan sohbet kaydı JSON'u, sonra Markdown kaçışlı (`\*`) plan. */
    @Test fun skipsEchoedJsonAndRepairsMarkdownEscapes() {
        val text = "Kayıt: {\"id\":\"x\",\"at\":5947525,\"kind\":\"TASK\",\"text\":\"Sen bu akışın KOORDİNATÖRÜSÜN; \\*önemli\\*\"}\n" +
            "Plan:\n{\"tasks\":[{\"id\":\"t1\",\"title\":\"\\*Animasyon\\* ekle\",\"body\":\"satır\\_bir\"}]}"
        val t = p.parse(text).getOrThrow().single()
        assertEquals("*Animasyon* ekle", t.title)
        assertEquals("satır_bir", t.body)
    }

    @Test fun repairEscapesKeepsValidOnes() {
        assertEquals("""{"a":"x\n\"y\" \\ *"}""", Planner.repairEscapes("""{"a":"x\n\"y\" \\ \*"}"""))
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
        assertEquals(1, r.getOrThrow().tasks.size)
        assertEquals(2, rt.calls.size)
        assertTrue(rt.calls.all { it.readOnly })
    }

    // ---------------------------------------------------------------- akış

    private val known = setOf("koord", "g1", "g2", "y1")

    @Test fun parsesFlowAndAddsCoordinator() {
        val r = p.parseFlow("""{"flow":[{"agentId":"y1","role":"MANAGER","persona":"karar verir"},{"agentId":"g1","role":"WORKER"}],
            "tasks":[{"id":"t1","title":"A","body":"a","preferAgentId":"g1"}]}""", "koord", known).getOrThrow()
        assertEquals(FlowMemberDto("koord", FlowRole.COORDINATOR), r.flow.first())
        assertEquals(listOf("koord", "y1", "g1"), r.flow.map { it.agentId })
    }

    @Test fun coordinatorMayAlsoWork() {
        val r = p.parseFlow("""{"flow":[{"agentId":"koord","role":"COORDINATOR","persona":"lider"},{"agentId":"koord","role":"WORKER"}],
            "tasks":[{"id":"t1","title":"A","body":"a","preferAgentId":"koord"}]}""", "koord", known).getOrThrow()
        assertEquals(listOf(FlowRole.COORDINATOR, FlowRole.WORKER), r.flow.map { it.role })
        assertEquals("lider", r.flow.first().persona)
    }

    @Test fun onlyUserChosenAgentCoordinates() {
        val r = p.parseFlow("""{"flow":[{"agentId":"g1","role":"COORDINATOR"},{"agentId":"g2","role":"WORKER"}],"tasks":[{"id":"t1","title":"A","body":""}]}""", "koord", known)
        assertTrue(r.exceptionOrNull()!!.message!!.contains("koordinatör"))
    }

    @Test fun rejectsBadFlows() {
        fun bad(flow: String, task: String = """{"id":"t1","title":"A","body":""}""") =
            assertTrue(p.parseFlow("""{"flow":$flow,"tasks":[$task]}""", "koord", known).isFailure, flow)
        bad("""[{"agentId":"yok","role":"WORKER"}]""")
        bad("""[{"agentId":"g1","role":"MANAGER"},{"agentId":"g2","role":"MANAGER"},{"agentId":"y1","role":"WORKER"}]""")
        bad("""[{"agentId":"g1","role":"MANAGER"}]""")
        bad("""[{"agentId":"g1","role":"WORKER"},{"agentId":"g1","role":"REVIEWER"}]""")
        bad("""[{"agentId":"g1","role":"WORKER"},{"agentId":"y1","role":"MANAGER"}]""", """{"id":"t1","title":"A","body":"","preferAgentId":"y1"}""")
    }

    @Test fun flowlessPlanStaysFlowless() {
        val r = p.parseFlow("""{"tasks":[{"id":"t1","title":"A","body":""}]}""", "koord", known).getOrThrow()
        assertTrue(r.flow.isEmpty())
    }

    @Test fun coordinatorPromptListsAgentsAndRoles() = kotlinx.coroutines.test.runTest {
        val rt = FakeRuntime().apply { script += { _ -> """{"flow":[{"agentId":"g1","role":"WORKER"}],"tasks":[{"id":"t1","title":"A","body":"a","preferAgentId":"g1"}]}""" } }
        val roster = listOf(AgentDto("koord", "Claude", AgentKind.CLAUDE_CODE), AgentDto("g1", "Gemini", AgentKind.GEMINI, "gemini-2.5-pro"))
        val r = Planner(rt).plan("koord", java.io.File("."), "h", "hedef", "", "g1", roster).getOrThrow()
        assertEquals(listOf("koord", "g1"), r.flow.map { it.agentId })
        val prompt = rt.calls.single().prompt
        assertTrue("KOORDİNATÖR" in prompt && "g1 · Gemini · GEMINI · gemini-2.5-pro" in prompt && "MANAGER" in prompt, prompt)
    }
}

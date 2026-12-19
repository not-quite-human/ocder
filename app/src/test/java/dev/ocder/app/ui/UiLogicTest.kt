package dev.ocder.app.ui

import dev.ocder.shared.AgentDto
import dev.ocder.shared.AgentState
import dev.ocder.shared.AutonomyDto
import dev.ocder.shared.ChatEntryDto
import dev.ocder.shared.ChatKind
import dev.ocder.shared.FlowMemberDto
import dev.ocder.shared.FlowRole
import dev.ocder.shared.GoalDto
import dev.ocder.shared.GoalState
import dev.ocder.shared.RepoDto
import dev.ocder.shared.TaskDto
import dev.ocder.shared.TaskState
import dev.ocder.shared.WorkspaceDto
import dev.ocder.shared.WorkspaceType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UiLogicTest {
    private fun task(id: String, s: TaskState, at: Long = 0) = TaskDto(id = id, goalId = "g", title = id, body = "", state = s, updatedAt = at)
    private fun repo(name: String, acc: String, desc: String? = null) =
        RepoDto(fullName = name, private = false, defaultBranch = "main", updatedAt = "2026-01-01", accountId = acc, accountLogin = "u$acc", description = desc)

    @Test fun greetingFollowsTheClock() {
        assertEquals("Günaydın", greeting(8))
        assertEquals("İyi günler", greeting(14))
        assertEquals("İyi akşamlar", greeting(20))
        assertEquals("İyi geceler", greeting(2))
    }

    @Test fun flowSummaryListsRolesInOrder() {
        val flow = listOf(
            FlowMemberDto("w2", FlowRole.WORKER), FlowMemberDto("c", FlowRole.COORDINATOR), FlowMemberDto("m", FlowRole.MANAGER), FlowMemberDto("w1", FlowRole.WORKER),
        )
        assertEquals("Koordinatör: C · Yönetici: M · Görevli: W2, W1", flowSummary(flow) { it.uppercase() })
        assertEquals(null, flowSummary(emptyList()) { it })
        FlowRole.entries.forEach { assertTrue("rol: $it", flowRoleLabels[it]?.isNotBlank() == true) }
    }

    @Test fun everyStateHasALabel() {
        TaskState.entries.forEach { assertTrue("görev: $it", taskLabels[it]?.isNotBlank() == true) }
        GoalState.entries.forEach { assertTrue("hedef: $it", goalLabels[it]?.isNotBlank() == true) }
        AgentState.entries.forEach { assertTrue("hesap: $it", agentLabel(it).isNotBlank()) }
    }

    @Test fun tonesMatchMeaning() {
        assertEquals(Tone.DANGER, taskTone(TaskState.FAILED))
        assertEquals(Tone.WARNING, taskTone(TaskState.QUESTION))
        assertEquals(Tone.SUCCESS, taskTone(TaskState.MERGED))
        assertEquals(Tone.WARNING, goalTone(GoalState.AWAITING_APPROVAL))
        assertEquals(Tone.ACTIVE, agentTone(AgentState.BUSY))
    }

    @Test fun attentionIsNewestFirstAndOnlyDecisions() {
        val l = listOf(task("a", TaskState.RUNNING, 5), task("b", TaskState.QUESTION, 1), task("c", TaskState.FAILED, 9), task("d", TaskState.BLOCKED, 3))
        assertEquals(listOf("c", "d", "b"), needsAttention(l).map { it.id })
        assertEquals(1, activeTasks(l))
    }

    @Test fun progressIgnoresCancelled() {
        assertEquals(0f, goalProgress(emptyList()), 0f)
        val l = listOf(task("a", TaskState.DONE), task("b", TaskState.MERGED), task("c", TaskState.RUNNING), task("d", TaskState.CANCELLED))
        assertEquals(2f / 3f, goalProgress(l), 0.0001f)
    }

    @Test fun repoSearchMatchesNameDescriptionAndAccount() {
        val l = listOf(repo("me/ocder", "1", "Android panel"), repo("me/site", "1"), repo("work/api", "2", "Backend"))
        assertEquals(3, filterRepos(l, "  ").size)
        assertEquals(listOf("me/ocder"), filterRepos(l, "OCDER").map { it.fullName })
        assertEquals(listOf("me/ocder"), filterRepos(l, "panel").map { it.fullName })
        assertEquals(listOf("work/api"), filterRepos(l, "u2").map { it.fullName })
        assertEquals(listOf("work/api"), filterRepos(l, "", "2").map { it.fullName })
        assertTrue(filterRepos(l, "api", "1").isEmpty())
    }

    @Test fun gettingStartedTicksFromState() {
        val empty = gettingStarted(UiState())
        assertEquals(4, empty.size)
        assertTrue(empty.none { it.done })
        val st = UiState(
            agents = listOf(AgentDto(id = "a", name = "A", state = AgentState.IDLE)),
            workspaces = listOf(WorkspaceDto(id = "w", name = "W", type = WorkspaceType.LOCAL, path = "~/x")),
            goals = listOf(GoalDto("g", "G", "t", "w", "a", listOf("a"), GoalState.RUNNING)),
        )
        assertTrue(gettingStarted(st).all { it.done })
        val stopped = st.copy(agents = listOf(AgentDto(id = "a", name = "A", state = AgentState.STOPPED)))
        assertFalse(gettingStarted(stopped)[1].done)
    }

    @Test fun setupStepsCountUp() {
        assertEquals(listOf(0, 1, 2, 3, 4), Conn.entries.map { setupDone(it) })
    }

    @Test fun relativeTimeIsShortAndTurkish() {
        val now = 10_000_000_000L
        assertEquals("", relativeTime(now, 0))
        assertEquals("az önce", relativeTime(now, now - 5_000))
        assertEquals("3 dk önce", relativeTime(now, now - 3 * 60_000))
        assertEquals("2 sa önce", relativeTime(now, now - 2 * 3_600_000))
        assertEquals("4 gün önce", relativeTime(now, now - 4 * 86_400_000L))
        assertEquals("az önce", relativeTime(now, now + 60_000)) // saat kayması: gelecekteyse "az önce"
    }

    @Test fun quickCommandsAreReadOnly() {
        val risky = listOf("rm ", "push", "reset", "checkout", "> ", "sudo")
        quickCommands.forEach { c -> risky.forEach { r -> assertFalse("$c içinde $r", c.contains(r)) } }
    }

    @Test fun daemonVersionComparison() {
        assertEquals(DaemonVersion.OLDER, compareDaemon("1.1.30", "1.1.16"))
        assertEquals(DaemonVersion.OLDER, compareDaemon("1.2.0", "1.1.99"))
        assertEquals(DaemonVersion.SAME, compareDaemon("1.1.30", "1.1.30"))
        assertEquals(DaemonVersion.SAME, compareDaemon("1.1", "1.1.0"))
        assertEquals(DaemonVersion.NEWER, compareDaemon("1.1.16", "1.1.30"))
        assertEquals(DaemonVersion.UNKNOWN, compareDaemon("0.0.0-dev", "1.1.16"))
        assertEquals(DaemonVersion.UNKNOWN, compareDaemon("1.1.30", "0.0.0-dev"))
        assertEquals(DaemonVersion.UNKNOWN, compareDaemon("1.1.30", null))
        assertEquals(DaemonVersion.UNKNOWN, compareDaemon("1.1.30", "garip"))
    }

    // --- Sohbet ekranı ---
    private fun entry(seq: Long, kind: ChatKind, text: String = "x", title: String? = null, taskId: String? = null, error: Boolean = false) =
        ChatEntryDto(seq, "a", seq, kind, text, title, taskId, error)

    @Test fun mergeChatDedupesAndSorts() {
        val m = mergeChat(listOf(entry(2, ChatKind.USER), entry(3, ChatKind.AGENT)), listOf(entry(1, ChatKind.USER), entry(3, ChatKind.AGENT)))
        assertEquals(listOf(1L, 2L, 3L), m.map { it.seq })
        assertEquals(listOf(9L, 10L), mergeChat((1L..10L).map { entry(it, ChatKind.USER) }, emptyList(), max = 2).map { it.seq })
    }

    @Test fun consecutiveToolStepsBecomeOneGroup() {
        val g = groupChat(listOf(entry(1, ChatKind.USER), entry(2, ChatKind.TOOL, "bash"), entry(3, ChatKind.TOOL, "edit", error = true), entry(4, ChatKind.TOOL, "bash"), entry(5, ChatKind.AGENT)))
        assertEquals(3, g.size)
        val tools = g[1] as ChatItem.Tools
        assertEquals(3, tools.steps.size)
        assertEquals("3 adım · bash, edit · 1 hata", toolSummary(tools.steps))
    }

    @Test fun filterSeparatesDirectChatFromBoardWork() {
        val direct = entry(1, ChatKind.USER); val reply = entry(2, ChatKind.AGENT)
        val newSession = entry(3, ChatKind.USER, title = "Yeni oturum")
        val task = entry(4, ChatKind.TASK, title = "Testleri yaz", taskId = "t1"); val taskReply = entry(5, ChatKind.AGENT, title = "Plan: x")
        val tool = entry(6, ChatKind.TOOL, taskId = "t1")
        val all = listOf(direct, reply, newSession, task, taskReply, tool)
        assertEquals(listOf(1L, 2L, 3L), all.filter { ChatFilter.CHAT.accepts(it) }.map { it.seq })
        assertEquals(listOf(4L, 5L, 6L), all.filter { ChatFilter.WORK.accepts(it) }.map { it.seq })
        assertEquals(6, all.count { ChatFilter.ALL.accepts(it) })
    }

    @Test fun markdownBlocks() {
        val b = parseMarkdown("# Başlık\nilk satır\nikinci\n\n- madde\n2. sıralı\n> alıntı\n```kotlin\nval x = 1\n```\nson")
        assertEquals(
            listOf(
                MdBlock.Heading("Başlık"), MdBlock.Para("ilk satır\nikinci"), MdBlock.Bullet("madde", "•"), MdBlock.Bullet("sıralı", "2."),
                MdBlock.Quote("alıntı"), MdBlock.Code("val x = 1", "kotlin"), MdBlock.Para("son"),
            ),
            b,
        )
        assertEquals(listOf(MdBlock.Code("a\nb", "")), parseMarkdown("```\na\nb"))
        assertEquals(listOf(MdBlock.Para("#etiket")), parseMarkdown("#etiket"))
    }

    @Test fun inlineSpansFindCodeAndBold() {
        assertEquals(
            listOf(Span("çalıştır "), Span("gradle test", code = true), Span(" sonra "), Span("dikkat", bold = true)),
            inlineSpans("çalıştır `gradle test` sonra **dikkat**"),
        )
        assertEquals(listOf(Span("düz")), inlineSpans("düz"))
    }

    @Test fun activityLabelsAreReadable() {
        assertEquals("bash çalışıyor", activityLabel("bash", "running"))
        assertEquals("araç hata verdi", activityLabel(null, "error"))
        assertTrue(isLongReply("x".repeat(1_600)))
        assertFalse(isLongReply("kısa"))
    }

    @Test fun ruleKeywordsAndScope() {
        assertEquals(listOf("git", "commit", "pr"), parseKeywords("git, Commit ,\n pr, git,"))
        assertEquals("Her işe eklenir", ruleScope(true, listOf("x")))
        assertEquals("Şu kelimeler geçince: git, pr", ruleScope(false, listOf("git", "pr")))
        assertEquals("Yalnızca haritada", ruleScope(false, emptyList()))
    }

    @Test fun cancelRules() {
        assertTrue(canCancelTask(TaskState.RUNNING)); assertTrue(canCancelTask(TaskState.QUEUED)); assertTrue(canCancelTask(TaskState.PR_OPEN))
        assertFalse(canCancelTask(TaskState.MERGED)); assertFalse(canCancelTask(TaskState.CANCELLED))
        assertTrue(canCancelGoal(GoalState.PLANNING)); assertFalse(canCancelGoal(GoalState.DONE)); assertFalse(canCancelGoal(GoalState.CANCELLED))
        assertEquals("iptal edildi", goalLabels[GoalState.CANCELLED])
    }

    @Test fun modelSearchAndGroups() {
        val ms = listOf("google/gemini-x-flash", "google/gemini-x-pro", "opencode/big-pickle", "opus")
        assertEquals(listOf("google/gemini-x-flash"), filterModels(ms, " Gemini  FLASH "))
        assertEquals(ms, filterModels(ms, ""))
        assertEquals(listOf("google", "opencode", ""), groupModels(ms).map { it.first })
        assertEquals(2, groupModels(ms).first().second.size)
    }

    @Test fun autonomyRepoToggleAndSummary() {
        val a = toggleAutonomyRepo(AutonomyDto(), "w1")
        assertEquals(listOf("w1"), a.workspaceIds)
        assertTrue(canEnableAutonomy(a))
        val on = a.copy(enabled = true)
        assertTrue(autonomySummary(on).startsWith("Açık: 1"))
        val off = toggleAutonomyRepo(on, "w1")
        assertFalse(off.enabled)
        assertFalse(canEnableAutonomy(off))
        assertTrue(autonomySummary(off).startsWith("Kapalı"))
    }

    @Test fun modelOrderAndMoves() {
        assertEquals(listOf("a/x", "b/y"), modelOrder(" a/x", listOf("b/y", "a/x", "")))
        assertEquals(listOf("b/y"), modelOrder("", listOf("b/y")))
        assertEquals(listOf(2, 1, 3), moveItem(listOf(1, 2, 3), 1, -1))
        assertEquals(listOf(1, 2, 3), moveItem(listOf(1, 2, 3), 0, -1))
        assertEquals(listOf(1, 3, 2), moveItem(listOf(1, 2, 3), 1, 1))
        assertEquals("5 dk", cooldownLabel(4 * 60_000 + 1))
        assertEquals("6 sa", cooldownLabel(6 * 3_600_000L))
    }

    @Test fun developPowerAndReadiness() {
        assertEquals(3, tapPower(0, 3))
        assertEquals(0, tapPower(3, 3))
        assertEquals(5, tapPower(2, 9))
        val d0 = dev.ocder.shared.DevelopDto()
        val d1 = setPower(d0, dev.ocder.shared.DevFocus.ANIMATION, 5)
        assertEquals(mapOf(dev.ocder.shared.DevFocus.ANIMATION to 5), d1.focus)
        assertTrue(setPower(d1, dev.ocder.shared.DevFocus.ANIMATION, 0).focus.isEmpty())

        val a = listOf(AgentDto(id = "a", name = "A"))
        val w = listOf(WorkspaceDto(id = "w", name = "W", type = WorkspaceType.LOCAL, path = "~/x"))
        assertEquals("Önce bir hesap bağla.", developMissing(d1, emptyList(), w))
        val filled = developDefaults(d1, a, w)
        assertEquals("a", filled.agentId); assertEquals("w", filled.workspaceId)
        assertEquals(null, developMissing(filled, a, w))
        assertEquals("En az bir alan seç.", developMissing(filled.copy(focus = emptyMap()), a, w))
        // İki hesap varsa kendiliğinden seçilmez.
        assertEquals(null, developDefaults(d1, a + AgentDto(id = "b", name = "B"), w).agentId)
    }

    @Test fun developStatusLine() {
        val d = dev.ocder.shared.DevelopDto(enabled = true, schedule = dev.ocder.shared.DevSchedule.DAILY, hour = 3)
        assertEquals("Her gün 03.00'te kendiliğinden geliştirir.", developStatus(d, false))
        assertEquals("Şu an geliştiriyor.", developStatus(d, true))
        assertEquals("Yalnızca sen deyince geliştirir.", developStatus(d.copy(enabled = false), false))
        assertEquals("Her gün 03.00 ve 15.00'te geliştirir.", developStatus(d.copy(schedule = dev.ocder.shared.DevSchedule.TWICE_DAILY), false))
    }
}

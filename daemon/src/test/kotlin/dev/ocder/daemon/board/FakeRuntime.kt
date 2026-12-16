package dev.ocder.daemon.board

import dev.ocder.daemon.opencode.AgentRuntime
import dev.ocder.daemon.opencode.PromptResult
import java.io.File
import java.util.concurrent.CopyOnWriteArrayList

data class Call(val agentId: String, val root: File, val prompt: String, val taskId: String?, val readOnly: Boolean)

/** Senaryolu sahte ajan: her çağrıda sıradaki işlevi çalıştırır (yoksa varsayılanı). */
class FakeRuntime(var default: (Call) -> String = { "tamam\nOCDER-STATUS: DONE" }) : AgentRuntime {
    val calls = CopyOnWriteArrayList<Call>()
    val script = ArrayDeque<(Call) -> String>()
    val aborted = CopyOnWriteArrayList<String>()

    override suspend fun run(agentId: String, root: File, title: String, prompt: String, taskId: String?, timeoutMs: Long, readOnly: Boolean): PromptResult {
        val c = Call(agentId, root, prompt, taskId, readOnly)
        calls += c
        val f = synchronized(script) { script.removeFirstOrNull() } ?: default
        return PromptResult(f(c))
    }

    override suspend fun abort(taskId: String) { aborted += taskId }
}

package dev.ocder.daemon.policy

import dev.ocder.daemon.Db
import dev.ocder.daemon.EventBus
import dev.ocder.daemon.Log
import dev.ocder.daemon.newId
import dev.ocder.shared.ApprovalDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap
import kotlin.time.Duration
import kotlin.time.Duration.Companion.minutes

/** Kullanıcı onayı bekleyen izin istekleri. Zaman aşımında ret. */
class Approvals(db: Db, private val events: EventBus, private val scope: CoroutineScope, private val timeout: Duration = 15.minutes) {
    private val table = db.table("approvals", ApprovalDto.serializer()) { it.id }
    private data class Pending(val reply: suspend (Boolean) -> Unit, val timer: Job)
    private val pending = ConcurrentHashMap<String, Pending>()

    init {
        // Daemon yeniden başladıysa eski istekler artık yanıtlanamaz.
        table.all().forEach { table.delete(it.id) }
    }

    fun list(): List<ApprovalDto> = table.all()

    fun request(agentId: String, taskId: String?, kind: String, detail: String, reply: suspend (Boolean) -> Unit): ApprovalDto {
        val a = ApprovalDto(newId(), agentId, taskId, kind, detail, System.currentTimeMillis())
        table.put(a)
        val timer = scope.launch { delay(timeout); decide(a.id, false, timedOut = true) }
        pending[a.id] = Pending(reply, timer)
        events.emit("approval.requested", "id" to a.id, "agentId" to agentId, "taskId" to taskId, "kind" to kind, "detail" to detail)
        return a
    }

    suspend fun decide(id: String, allow: Boolean, timedOut: Boolean = false): Boolean {
        val p = pending.remove(id) ?: return false
        if (!timedOut) p.timer.cancel()
        table.delete(id)
        runCatching { p.reply(allow) }.onFailure { Log.error("izin yanıtı gönderilemedi", it) }
        events.emit("approval.resolved", "id" to id, "allow" to allow.toString(), "timedOut" to timedOut.toString())
        return true
    }
}

package dev.ocder.daemon

import dev.ocder.daemon.board.Board
import dev.ocder.daemon.board.Planner
import dev.ocder.daemon.github.GithubAccounts
import dev.ocder.daemon.handoff.Handoff
import dev.ocder.daemon.opencode.OpenCodeManager
import dev.ocder.daemon.policy.Approvals
import dev.ocder.daemon.policy.PermissionPolicy
import dev.ocder.daemon.workspace.Git
import dev.ocder.daemon.workspace.Workspaces
import io.ktor.client.HttpClient
import io.ktor.client.engine.cio.CIO
import io.ktor.client.plugins.HttpTimeout
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import java.io.Closeable

/** Tüm servislerin bağlandığı yer. */
class Daemon(val paths: OcderPaths, val version: String) : Closeable {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val db = Db(paths.db)
    val tokens = TokenStore(paths.token)
    val events = EventBus(db)
    val http = HttpClient(CIO) {
        install(HttpTimeout) { requestTimeoutMillis = 60_000; connectTimeoutMillis = 10_000 }
        expectSuccess = false
    }
    var policy = PermissionPolicy()
    val approvals = Approvals(db, events, scope)
    val github = GithubAccounts(paths, db, events, scope, ghCmd = { db.setting("ghCmd") ?: "gh" })
    val workspaces = Workspaces(paths, db, events, Git(), githubEnv = { github.env(it) }, clone = { a, r, d -> github.clone(a, r, d) })
    val opencode = OpenCodeManager(
        paths, db, events, { policy }, approvals, http, scope,
        opencodeCmd = { opencodeCommand().split(' ').filter { it.isNotBlank() } },
        workspaceRoot = { workspaces.root(it) },
    )
    val board = Board(db, events, workspaces, opencode, Planner(opencode), scope, agentExists = { opencode.agents.get(it) != null })
    val handoff = Handoff(board, workspaces)

    /** Ayar yoksa kurulumun yazdığı grun sarmalayıcısı (~/.ocder/bin/opencode), o da yoksa PATH'teki opencode. */
    fun opencodeCommand(): String = db.setting("opencodeCmd") ?: defaultOpencode(paths)

    fun start() {
        board.recover()
        board.start()
        opencode.startHealthMonitor()
        events.emit("daemon.started", "version" to version)
    }

    override fun close() {
        opencode.stopAll()
        scope.cancel()
        http.close()
        db.close()
    }
}

fun defaultOpencode(paths: OcderPaths): String =
    java.io.File(paths.root, "bin/opencode").takeIf { it.canExecute() }?.path ?: "opencode"

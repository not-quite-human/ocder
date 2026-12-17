package dev.ocder.daemon

import dev.ocder.daemon.api.ocderModule
import dev.ocder.shared.DAEMON_PORT
import io.ktor.server.cio.CIO
import io.ktor.server.engine.embeddedServer
import kotlinx.coroutines.runBlocking
import kotlin.system.exitProcess

fun daemonVersion(): String =
    object {}.javaClass.getResourceAsStream("/ocder-version.txt")?.bufferedReader()?.readText()?.trim() ?: "0.0.0-dev"

fun main(args: Array<String>) {
    val paths = OcderPaths.default().ensure()
    when (args.firstOrNull() ?: "serve") {
        "version" -> println(daemonVersion())
        // Panel eşleştirmesi: token'ı sadece Termux içinden (RUN_COMMAND ile) okunabilir şekilde yazar.
        "pair" -> println(TokenStore(paths.token).token)
        "doctor" -> runBlocking { doctor(paths) }
        // 3.1 Claude Code'u MCP sunucusuna bağlama komutu (token yalnızca Termux içinde görünür).
        "mcp-config" -> println(mcpAddCommand(TokenStore(paths.mcpToken).token, args.getOrNull(1)?.toIntOrNull() ?: DAEMON_PORT))
        "serve" -> serve(paths, args.getOrNull(1)?.toIntOrNull() ?: DAEMON_PORT)
        else -> { System.err.println("kullanım: ocder-daemon [serve [port]|pair|version|doctor|mcp-config [port]]"); exitProcess(2) }
    }
}

private fun serve(paths: OcderPaths, port: Int) {
    Log.init(paths.logs)
    val d = Daemon(paths, daemonVersion())
    d.tokens.token // ilk çalıştırmada üret
    d.port = port
    Runtime.getRuntime().addShutdownHook(Thread { runCatching { d.close() } })
    d.start()
    Log.info("ocder-daemon ${d.version} 127.0.0.1:$port üzerinde")
    embeddedServer(CIO, host = "127.0.0.1", port = port) { ocderModule(d) }.start(wait = true)
}

private suspend fun doctor(paths: OcderPaths) {
    // java, git ve gh zorunlu; opencode ve claude isteğe bağlıdır, yoklukları sadece uyarıdır.
    val r = Doctor.run(paths, listOf(defaultOpencode(paths)), listOf(java.io.File(paths.root, "bin/claude").takeIf { it.canExecute() }?.path ?: "claude"))
    println(Doctor.format(r))
    if (!r.ok) exitProcess(1)
}

fun mcpUrl(port: Int = DAEMON_PORT) = "http://127.0.0.1:$port/mcp"

fun mcpAddCommand(token: String, port: Int = DAEMON_PORT) =
    "claude mcp add --transport http --scope user ocder ${mcpUrl(port)} --header \"Authorization: Bearer $token\""

package dev.ocder.app

enum class Role { USER, AGENT, ROUTED, SYSTEM, ERROR }

data class ChatLine(
    val ts: Long,
    val role: Role,
    val text: String,
    val from: String = "",
    val to: String = ""
)

data class Account(
    val id: String,
    val name: String,
    val model: String,
    val workdir: String,
    val hasKey: Boolean = false,
    val hasSession: Boolean = false
)

data class Settings(
    val ocCmd: String = "opencode",
    val maxHops: Int = 20,
    val warnHidden: Boolean = false,
    val defaultDir: String = "/storage/emulated/0/Download"
)

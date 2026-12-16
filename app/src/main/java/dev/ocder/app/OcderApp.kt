package dev.ocder.app

import android.app.Application
import android.content.Context
import dev.ocder.app.data.DaemonClient
import dev.ocder.app.data.TokenVault

/** Uygulama genelinde tek örnekler. */
class OcderApplication : Application() {
    val vault by lazy { TokenVault(this) }
    @Volatile private var cachedToken: String? = null
    val client by lazy { DaemonClient { cachedToken ?: vault.load().also { cachedToken = it } } }

    fun setToken(t: String?) { if (t == null) vault.clear() else vault.save(t); cachedToken = t }
    fun hasToken() = (cachedToken ?: vault.load().also { cachedToken = it }) != null

    val prefs get() = getSharedPreferences("ocder", Context.MODE_PRIVATE)
}

val Context.ocder get() = applicationContext as OcderApplication

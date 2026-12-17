package dev.ocder.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.ocder.app.notify.Notifier
import dev.ocder.app.ui.OcderRoot
import dev.ocder.app.ui.OcderTheme
import dev.ocder.app.ui.OcderViewModel
import dev.ocder.app.ui.isDark

class MainActivity : ComponentActivity() {
    private val vm: OcderViewModel by viewModels()
    private val notifPermission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Notifier.channels(this)
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) notifPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent {
            val st by vm.state.collectAsStateWithLifecycle()
            val dark = isDark(st.themeMode)
            // Durum ve gezinme çubuğu simgeleri sistemin değil, uygulamanın seçili temasına uysun.
            SideEffect {
                WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            // 1.32 İsteğe bağlı ekran görüntüsü engeli (FLAG_SECURE).
            LaunchedEffect(st.secureScreen) {
                if (st.secureScreen) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            OcderTheme(st.themeMode, st.dynamicColor) { OcderRoot(vm) }
        }
    }

    override fun onResume() {
        super.onResume()
        vm.check() // Termux'tan dönünce (izin, kurulum) durumu yenile.
    }
}

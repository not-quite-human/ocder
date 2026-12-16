package dev.ocder.app

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.core.content.ContextCompat
import dev.ocder.app.notify.Notifier
import dev.ocder.app.ui.OcderRoot
import dev.ocder.app.ui.OcderTheme
import dev.ocder.app.ui.OcderViewModel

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
        setContent { OcderTheme { OcderRoot(vm) } }
    }

    override fun onResume() {
        super.onResume()
        vm.check() // Termux'tan dönünce (izin, kurulum) durumu yenile.
    }
}

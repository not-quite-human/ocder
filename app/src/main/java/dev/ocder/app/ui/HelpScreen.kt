package dev.ocder.app.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.expandVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import dev.ocder.app.BuildConfig
import dev.ocder.shared.DoctorDto

/** Sık sorulanlar: kısa, düz yanıtlar. Kurulumda takılınca ilk bakılacak yer. */
private val faq = listOf(
    "Termux'u nereden kurmalıyım?" to
        "F-Droid ya da Termux'un GitHub sürümlerinden. Play Store'daki sürüm uzun süredir güncellenmiyor ve Ocder'in kullandığı komut iznini desteklemiyor.",
    "\"allow-external-apps\" ne işe yarar?" to
        "Termux'un, izin verdiğin uygulamaların komut çalıştırmasına izin vermesini sağlar. Kurulumdaki tek satır yalnızca bu ayarı açar; başka bir şey değiştirmez.",
    "OpenCode ve Claude Code neden Ubuntu'da çalışıyor?" to
        "İkisinin resmî Linux sürümü glibc ister, Termux ise farklı bir C kütüphanesi kullanır. Ocder kurulumu Termux'un içine Ubuntu (proot-distro) kurar ve bu araçları orada çalıştırır. Ubuntu yaklaşık 1-2 GB yer kaplar.",
    "Daemon sürekli kapanıyor" to
        "Çoğu zaman pil tasarrufudur. Termux'un uygulama bilgisinde pil kullanımını \"Kısıtlanmamış\" yap ve Termux bildirimini kapatma. Ocder bağlantı koparsa daemon'u kendisi yeniden başlatmayı dener.",
    "İndirilenler klasörüne erişemiyorum" to
        "Termux'ta bir kez termux-setup-storage çalıştırıp izni onayla. Sistem kontrolü bunun yapılıp yapılmadığını gösterir.",
    "API anahtarlarım nerede duruyor?" to
        "Yalnızca telefonundaki daemon'da, şifreli olarak. Panel anahtarın sadece son dört hanesini görür; daemon dışarıya değil, yalnızca bu telefona açık bir adreste dinler.",
    "Bir görev takıldı, ne yapmalıyım?" to
        "Pano'da görevin altındaki kutuya yanıtını yaz. İstersen görevi Claude'a devret ya da yeniden dene.",
)

@Composable
fun HelpScreen(vm: OcderViewModel, st: UiState, online: Boolean, onReplayIntro: () -> Unit, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        ScreenHeader("Yardım", "Sistem kontrolü, kurulum rehberi ve sık sorulanlar")

        OcderCard {
            TitleWithInfo(
                "Sistem kontrolü", "Sistem kontrolü",
                "Termux'taki araçları (Java, git, gh, OpenCode, Claude Code), klasör izinlerini ve depolama erişimini denetler.",
                style = MaterialTheme.typography.titleMedium,
            )
            if (online) Button(shape = MaterialTheme.shapes.small, enabled = st.busy == null, onClick = { vm.runDoctor() }) { Text(if (st.doctor == null) "Kontrol et" else "Yeniden kontrol et") }
            else Text("Kontrol için önce kurulumu bitir; daemon çalışınca burası açılır.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            AnimatedVisibility(st.doctor != null, enter = expandVertically() + fadeIn()) {
                st.doctor?.let { DoctorResults(it) { text -> copyText(ctx, "ocder-doctor", text) } }
            }
        }

        SectionTitle("Kurulum rehberi") {
            InfoButton(
                "Kurulum rehberi",
                "Yapay zekâ araçlarının Termux'a nasıl kurulduğu. Komutlar üreticinin resmî belgesinden ya da Termux'un paket deposundan alındı; " +
                    "resmî desteği olmayan araçlarda bu açıkça yazar. Yeni hesap eklerken sağlayıcının yanındaki i düğmesi de o aracın rehberini açar.",
            )
        }
        InstallGuideList()

        SectionTitle("Sık sorulanlar")
        faq.forEach { (q, a) ->
            ExpandableSection(q) { Text(a, style = MaterialTheme.typography.bodyMedium) }
        }

        OcderCard {
            Text("Kurulum komutu", style = MaterialTheme.typography.titleSmall)
            SelectionContainer { Text(ALLOW_CMD, fontFamily = OcderMono, style = MaterialTheme.typography.bodySmall) }
            TextButton(onClick = { copyText(ctx, "termux", ALLOW_CMD) }) { Text("Kopyala") }
        }

        OutlinedButton(shape = MaterialTheme.shapes.small, onClick = onReplayIntro, modifier = Modifier.fillMaxWidth()) { Text("Tanıtımı tekrar göster") }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            BrandMark(size = 22.dp)
            Spacer(Modifier.width(10.dp))
            Text(
                "Ocder ${BuildConfig.VERSION_NAME}" + (st.health?.version?.let { " · daemon $it" } ?: ""),
                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun DoctorResults(d: DoctorDto, onCopy: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        StatusChip(if (d.ok) "Gerekenlerin hepsi tamam" else "Eksik var", if (d.ok) Tone.SUCCESS else Tone.DANGER)
        d.checks.forEach { c ->
            val tone = when { c.ok -> Tone.SUCCESS; c.required -> Tone.DANGER; else -> Tone.WARNING }
            Row(verticalAlignment = Alignment.Top) {
                Icon(
                    when { c.ok -> OcderIcons.Done; c.required -> OcderIcons.Close; else -> OcderIcons.Info },
                    null, tint = tone.color(), modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(c.name + if (!c.required) " (isteğe bağlı)" else "", style = MaterialTheme.typography.bodyMedium)
                    Text(c.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    c.hint?.takeIf { !c.ok }?.let { Text(it, style = MaterialTheme.typography.bodySmall, fontFamily = OcderMono, color = MaterialTheme.colorScheme.primary) }
                }
            }
        }
        TextButton(onClick = {
            onCopy(d.checks.joinToString("\n") { (if (it.ok) "✓ " else "✗ ") + it.name + ": " + it.detail + (it.hint?.takeIf { _ -> !it.ok }?.let { h -> "  → $h" } ?: "") })
        }) { Text("Sonucu kopyala") }
    }
}

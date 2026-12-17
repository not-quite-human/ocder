package dev.ocder.app.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

private data class Intro(val title: String, val text: String, val icon: ImageVector?)

private val pages = listOf(
    Intro("Ocder'e hoş geldin", "Telefonundaki kodlama ajanlarını tek yerden yönet: OpenCode, Claude Code ve API hesapları birlikte çalışır.", null),
    Intro("Sen hedef ver, onlar çalışsın", "Ne istediğini yaz. Lider hesap işi görevlere böler, sen planı onaylarsın. Takılan bir şey olursa sana sorar.", OcderIcons.Done),
    Intro("Her şey telefonunda kalır", "Ajanlar Termux içinde, yalnızca bu telefondan erişilebilen bir adreste çalışır. Anahtarlar şifreli saklanır.", OcderIcons.Lock),
)

/**
 * İlk açılıştaki üç sayfalık kısa tanıtım. Atla ya da Başla ile kapanır, Yardım'dan tekrar açılabilir.
 * Metin sola hizalı ve ekranın alt yarısında; ilk sayfada logo şeritleri bir kez sırayla belirir.
 */
@Composable
fun WelcomeScreen(onDone: () -> Unit) {
    val pager = rememberPagerState(pageCount = { pages.size })
    val scope = rememberCoroutineScope()
    val last = pager.currentPage == pages.lastIndex
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).safeDrawingPadding().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically) {
            Wordmark(style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.weight(1f))
            if (!last) TextButton(onClick = onDone) { Text("Atla") }
        }
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth()) { i ->
            val p = pages[i]
            Column(Modifier.fillMaxSize().padding(bottom = 24.dp), verticalArrangement = Arrangement.Bottom) {
                if (p.icon == null) BrandMark(size = 120.dp, intro = true)
                else Icon(p.icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(44.dp))
                Spacer(Modifier.height(40.dp))
                Text(p.title, style = MaterialTheme.typography.displaySmall)
                Spacer(Modifier.height(12.dp))
                Text(p.text, style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
        // Sayfa göstergesi: logodaki gibi kısa şeritler; geçerli sayfa uzun ve yeşil.
        Row(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            pages.indices.forEach { i ->
                val selected = i == pager.currentPage
                val w by animateDpAsState(if (selected) 28.dp else 12.dp, tween(200), label = "lane")
                val c by animateColorAsState(if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant, tween(200), label = "laneColor")
                Box(Modifier.height(3.dp).width(w).background(c, MaterialTheme.shapes.extraSmall))
            }
        }
        Button(
            onClick = { if (last) onDone() else scope.launch { pager.animateScrollToPage(pager.currentPage + 1) } },
            modifier = Modifier.fillMaxWidth().height(52.dp), shape = MaterialTheme.shapes.small,
        ) { Text(if (last) "Başla" else "İleri") }
    }
}

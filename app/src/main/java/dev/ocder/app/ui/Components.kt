package dev.ocder.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.ocder.shared.mask

/**
 * Ton → renk (temaya göre). Yeşil başarılı/hazır, kırmızı hata; çalışan işler için mavi,
 * bekleyenler için amber yalnızca küçük nokta ve çiplerde kullanılır.
 */
@Composable
fun Tone.color(): Color {
    val s = LocalStatusColors.current
    return when (this) {
        Tone.NEUTRAL -> MaterialTheme.colorScheme.onSurfaceVariant
        Tone.ACTIVE -> s.info
        Tone.SUCCESS -> s.success
        Tone.WARNING -> s.warning
        Tone.DANGER -> s.danger
    }
}

/**
 * Logonun parçaları (res/drawable/ic_launcher_foreground.xml ile aynı yollar, 108'lik tuvalde).
 * Sıra: üst şerit, ikinci şeridin solu ve sağı, üçüncünün solu ve sağı, alt şerit. [LIT] yeşil yanan parça.
 */
private val LogoPieces = listOf(
    "M54,24 L54,24 A30,30 0 0,1 78,36 L30,36 A30,30 0 0,1 54,24 Z",
    "M44.36,40 L27.47,40 A30,30 0 0,0 24.07,52 L37.12,52 A17,17 0 0,1 44.36,40 Z",
    "M63.64,40 L80.53,40 A30,30 0 0,1 83.93,52 L70.88,52 A17,17 0 0,0 63.64,40 Z",
    "M37.12,56 L24.07,56 A30,30 0 0,0 27.47,68 L44.36,68 A17,17 0 0,1 37.12,56 Z",
    "M70.88,56 L83.93,56 A30,30 0 0,1 80.53,68 L63.64,68 A17,17 0 0,0 70.88,56 Z",
    "M30,72 L78,72 A30,30 0 0,1 54,84 L54,84 A30,30 0 0,1 30,72 Z",
).map { PathParser().parsePathString(it).toPath() }
private const val LIT = 4
/** Şerit sırası (yukarıdan aşağı); açılış animasyonunda parçalar bu sırayla belirir. */
private val LaneOf = intArrayOf(0, 1, 1, 2, 2, 3)

/**
 * Ocder logosu "Şerit": dört şeride bölünmüş bir O, sağdaki bir parça yeşil yanar.
 * [intro] açıkken şeritler ilk çizimde yukarıdan aşağı bir kez belirir (toplam ~0.5 sn); sürekli hareket yok.
 */
@Composable
fun BrandMark(modifier: Modifier = Modifier, size: Dp = 48.dp, intro: Boolean = false) {
    val ink = MaterialTheme.colorScheme.onBackground
    val lit = MaterialTheme.colorScheme.primary
    val reveal = remember { Animatable(if (intro) 0f else 1f) }
    LaunchedEffect(intro) { if (intro) reveal.animateTo(1f, tween(520, easing = FastOutSlowInEasing)) }
    Canvas(modifier.size(size).semantics { contentDescription = "Ocder" }) {
        // Logo 108'lik tuvalin ortasındaki 60'lık karede durur; burada o kare tüm alanı doldurur.
        val s = this.size.minDimension / 60f
        withTransform({ scale(s, s, pivot = Offset.Zero); translate(-24f, -24f) }) {
            LogoPieces.forEachIndexed { i, p ->
                // Her şerit ilerlemenin kendi dilimine düşünce görünür; yeşil parça en son yanar.
                val start = if (i == LIT) 0.6f else LaneOf[i] * 0.15f
                val a = ((reveal.value - start) / 0.4f).coerceIn(0f, 1f)
                if (a > 0f) drawPath(p, if (i == LIT) lit else ink, alpha = a)
            }
        }
    }
}

/** Yazı logosu: küçük harf "ocder", dar ve kalın. Logonun yanında ya da tek başına kullanılır. */
@Composable
fun Wordmark(modifier: Modifier = Modifier, style: TextStyle = MaterialTheme.typography.headlineMedium) {
    Text("ocder", modifier, style = style.copy(fontFamily = OcderDisplay, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp))
}

/** Durum noktası; [pulsing] açıkken etrafında yavaşça genişleyen bir halka çizer ("meşgul"). */
@Composable
fun PulseDot(color: Color, pulsing: Boolean = false, size: Dp = 8.dp) {
    val progress = if (pulsing) {
        val t = rememberInfiniteTransition(label = "pulse")
        t.animateFloat(0f, 1f, infiniteRepeatable(tween(1_600, easing = LinearOutSlowInEasing), RepeatMode.Restart), label = "pulse").value
    } else 0f
    Box(
        Modifier.size(size).drawBehind {
            if (pulsing) drawCircle(color.copy(alpha = 0.4f * (1f - progress)), radius = this.size.minDimension / 2f * (1f + progress * 1.1f))
            drawCircle(color)
        }
    )
}

/** Küçük renkli etiket: durumlar için. Köşesi küçük (6), zemini rengin hafif tonu. */
@Composable
fun StatusChip(text: String, tone: Tone, pulsing: Boolean = false) {
    val c = tone.color()
    Surface(shape = MaterialTheme.shapes.extraSmall, color = c.copy(alpha = 0.12f)) {
        Row(Modifier.padding(horizontal = 8.dp, vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
            PulseDot(c, pulsing = pulsing, size = 6.dp)
            Spacer(Modifier.width(6.dp))
            Text(text, color = c, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** İnce ayırıcı çizgi (yalnızca yapı için; süs değil). */
@Composable
fun Hairline(modifier: Modifier = Modifier) = HorizontalDivider(modifier, thickness = 1.dp, color = MaterialTheme.colorScheme.outlineVariant)

/**
 * Liste öğesi: kutu yok; üstünde ince bir çizgi, içerik doğrudan zeminde.
 * Ekranlar bu öğeleri alt alta dizerek çizgiyle ayrılmış sade listeler kurar.
 */
@Composable
fun OcderCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(modifier.fillMaxWidth()) {
        Hairline()
        Column(
            Modifier.fillMaxWidth().then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(vertical = 14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
        )
    }
}

/** İç içe gruplar için dolgulu yüzey (ör. açılır bölüm içindeki anahtar ya da adım). Çerçevesiz. */
@Composable
fun Panel(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        modifier.fillMaxWidth().clip(MaterialTheme.shapes.small).background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .then(if (onClick != null) Modifier.clickable(onClick = onClick) else Modifier).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp), content = content,
    )
}

/** Ekran başlığı: büyük başlık, kısa açıklama ve sağda isteğe bağlı bir eylem. */
@Composable
fun ScreenHeader(title: String, subtitle: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineMedium)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        action?.invoke()
    }
}

/** Bölüm başlığı: küçük, ikincil renkte; büyük harf ya da üst etiket yok. */
@Composable
fun SectionTitle(title: String, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 16.dp).heightIn(min = 32.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Boş liste yerine: simge, kısa başlık, tek cümle ve tek bir net düğme. Sola hizalı, hareketsiz. */
@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    Column(Modifier.fillMaxWidth().padding(vertical = 24.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Icon(icon, null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(28.dp))
        Spacer(Modifier.height(4.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (actionLabel != null && onAction != null) {
            Spacer(Modifier.height(4.dp))
            Button(shape = MaterialTheme.shapes.small, onClick = onAction) { Text(actionLabel) }
        }
    }
}

/** Özet sayısı: dar yazıyla büyük sayı, altında kısa ad. Sayı sıfırdan büyükse yanında tonun noktası. */
@Composable
fun StatTile(label: String, value: Int, tone: Tone, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shown by animateIntAsState(value, tween(400), label = "stat")
    Column(
        modifier.clip(MaterialTheme.shapes.small).clickable(onClickLabel = label, onClick = onClick).padding(vertical = 10.dp, horizontal = 4.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "$shown", style = MaterialTheme.typography.displaySmall,
                color = if (value > 0) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (value > 0) { Spacer(Modifier.width(6.dp)); PulseDot(tone.color(), size = 6.dp) }
        }
        Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

/** Hızlı işlem düğmesi: dolgulu küçük kare içinde simge, altında kısa ad. */
@Composable
fun QuickAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clip(MaterialTheme.shapes.small).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            Modifier.size(52.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, MaterialTheme.shapes.medium),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp)) }
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** Başlığına dokununca açılıp kapanan bölüm (ayarları sade tutmak için). Kutu yok, üstünde ince çizgi. */
@Composable
fun ExpandableSection(title: String, subtitle: String? = null, initiallyOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(initiallyOpen) }
    val turn by animateFloatAsState(if (open) 180f else 0f, tween(180), label = "chevron")
    Column(Modifier.fillMaxWidth()) {
        Hairline()
        Row(
            Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable(onClickLabel = if (open) "Kapat" else "Aç") { open = !open }.padding(vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Icon(OcderIcons.ChevronDown, null, Modifier.size(20.dp).rotate(turn), tint = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        AnimatedVisibility(open, enter = expandVertically(tween(200)) + fadeIn(tween(160)), exit = shrinkVertically(tween(160)) + fadeOut(tween(120))) {
            Column(Modifier.padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

/**
 * Küçük "i" düğmesi: nasıl ve neden sorularının cevabını ekranı kalabalıklaştırmadan bir pencerede gösterir.
 * Uzun açıklamalar ekranda değil burada durur. Dokunma alanı 48dp.
 */
@Composable
fun InfoButton(title: String, text: String, modifier: Modifier = Modifier, link: Pair<String, String>? = null) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = modifier) {
        Icon(OcderIcons.Info, "$title hakkında bilgi", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
    if (open) {
        val ctx = LocalContext.current
        AlertDialog(
            onDismissRequest = { open = false },
            title = { Text(title, style = MaterialTheme.typography.titleLarge) },
            text = { Text(text, style = MaterialTheme.typography.bodyMedium) },
            confirmButton = { TextButton(onClick = { open = false }) { Text("Tamam") } },
            dismissButton = link?.let { (label, url) ->
                @Composable {
                    TextButton(onClick = {
                        open = false
                        runCatching { ctx.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                    }) { Text(label) }
                }
            },
        )
    }
}

/** Başlık + sağda info düğmesi. Diyalog başlıkları ve bölüm başlıkları için. */
@Composable
fun TitleWithInfo(title: String, infoTitle: String, info: String, style: TextStyle = MaterialTheme.typography.titleLarge) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = style, modifier = Modifier.weight(1f, fill = false))
        InfoButton(infoTitle, info)
    }
}

/**
 * Açılır seçim alanı: diğer metin kutularıyla aynı boyda ve aynı çerçevede durur
 * (bağlantı gibi görünen metin düğmeleri yerine).
 */
@Composable
fun <T> PickerField(
    label: String, value: T, options: List<T>, display: (T) -> String,
    modifier: Modifier = Modifier, info: Pair<String, String>? = null,
    /** "i" düğmesinin yerine kendi düğmesi (ör. sağlayıcının kurulum rehberi). */
    infoButton: (@Composable () -> Unit)? = null, onPick: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = display(value), onValueChange = {}, readOnly = true, singleLine = true,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    if (infoButton != null) infoButton() else info?.let { (t, text) -> InfoButton(t, text) }
                    Icon(OcderIcons.ChevronDown, null, Modifier.padding(end = 12.dp).size(20.dp).clickable { open = true })
                }
            },
            shape = MaterialTheme.shapes.small,
            modifier = Modifier.fillMaxWidth(),
        )
        // Metin kutusu salt okunur; dokunuşu üstteki şeffaf katman alır ("i" düğmesinin alanı hariç).
        Box(
            Modifier.matchParentSize().padding(top = 8.dp, end = if (info != null || infoButton != null) 84.dp else 0.dp)
                .clip(MaterialTheme.shapes.small).clickable(onClickLabel = label) { open = true },
        )
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            options.forEach { o -> DropdownMenuItem(text = { Text(display(o)) }, onClick = { open = false; onPick(o) }) }
        }
    }
}

fun copyText(ctx: Context, label: String, text: String) {
    ctx.getSystemService(ClipboardManager::class.java).setPrimaryClip(ClipData.newPlainText(label, text))
}

/** Metni başka bir uygulamaya (ör. Claude) paylaşır; içindeki anahtarlar önce maskelenir. */
fun shareText(ctx: Context, title: String, text: String) {
    val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, mask(text)).putExtra(Intent.EXTRA_SUBJECT, title)
    ctx.startActivity(Intent.createChooser(send, title).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
}

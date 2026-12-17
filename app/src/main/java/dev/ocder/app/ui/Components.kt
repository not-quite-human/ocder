package dev.ocder.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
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
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.ocder.shared.mask

/**
 * Ton → renk (temaya göre). Yeşil başarılı/hazır, kırmızı hata; çalışan işler için mavi,
 * bekleyenler için sarı yalnızca küçük nokta ve çiplerde kullanılır.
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
 * Ocder logosu (uygulama simgesiyle aynı çizim): beyaz daire içinde kalın siyah "O", ardından yeşil
 * terminal imleci "_" ve sağ üstte kırmızı "canlı" noktası. [animated] açıkken imleç yanıp söner ve
 * nokta yavaşça nabız atar; başka hareket yok.
 */
@Composable
fun BrandMark(modifier: Modifier = Modifier, size: Dp = 48.dp, animated: Boolean = false) {
    val t = if (animated) rememberInfiniteTransition(label = "brand") else null
    val cursor = t?.animateFloat(1f, 0.15f, infiniteRepeatable(tween(650, easing = LinearEasing), RepeatMode.Reverse), label = "cursor")?.value ?: 1f
    val pulse = t?.animateFloat(0f, 1f, infiniteRepeatable(tween(1_600), RepeatMode.Restart), label = "pulse")?.value ?: 0f
    val ring = MaterialTheme.colorScheme.outlineVariant
    Canvas(modifier.size(size)) {
        // Simgenin 108'lik tuvali; görünen alan, başlatıcının kırptığı ortadaki 72'lik daire.
        val s = this.size.minDimension / 72f
        fun p(x: Float, y: Float) = Offset((x - 18f) * s, (y - 18f) * s)
        drawCircle(Color.White, radius = 36f * s, center = p(54f, 54f))
        drawCircle(ring, radius = 36f * s - 0.5f.dp.toPx(), center = p(54f, 54f), style = Stroke(1.dp.toPx()))
        drawCircle(Brand.Ink, radius = 16.5f * s, center = p(48.5f, 52f), style = Stroke(11f * s))
        drawLine(Brand.LogoGreen.copy(alpha = cursor), p(66.5f, 74.5f), p(76.5f, 74.5f), strokeWidth = 6f * s, cap = StrokeCap.Round)
        if (pulse > 0f) drawCircle(Brand.Red.copy(alpha = 0.5f * (1f - pulse)), radius = 4.5f * s * (1f + pulse), center = p(73f, 33.5f))
        drawCircle(Brand.Red, radius = 4.5f * s, center = p(73f, 33.5f))
    }
}

/** Durum noktası; [pulsing] açıkken etrafında yavaşça genişleyen bir halka çizer. */
@Composable
fun PulseDot(color: Color, pulsing: Boolean = false, size: Dp = 10.dp) {
    val progress = if (pulsing) {
        val t = rememberInfiniteTransition(label = "pulse")
        t.animateFloat(0f, 1f, infiniteRepeatable(tween(1_400), RepeatMode.Restart), label = "pulse").value
    } else 0f
    Box(
        Modifier.size(size).drawBehind {
            if (pulsing) drawCircle(color.copy(alpha = 0.45f * (1f - progress)), radius = this.size.minDimension / 2f * (1f + progress * 1.2f))
            drawCircle(color)
        }
    )
}

/** Küçük renkli etiket: durumlar için. */
@Composable
fun StatusChip(text: String, tone: Tone, pulsing: Boolean = false) {
    val c = tone.color()
    Surface(shape = CircleShape, color = c.copy(alpha = 0.14f)) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            PulseDot(c, pulsing = pulsing, size = 7.dp)
            Spacer(Modifier.width(6.dp))
            Text(text, color = c, style = MaterialTheme.typography.labelMedium, maxLines = 1)
        }
    }
}

/** AMOLED'de siyah zemin üzerinde ince çerçeveli, sade kart. */
@Composable
fun OcderCard(modifier: Modifier = Modifier, onClick: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    val colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh)
    val border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    if (onClick != null) Card(onClick = onClick, modifier = modifier.fillMaxWidth(), colors = colors, border = border) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
    else Card(modifier = modifier.fillMaxWidth(), colors = colors, border = border) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp), content = content)
    }
}

/** Ekran başlığı: büyük başlık, kısa açıklama ve sağda isteğe bağlı bir eylem. */
@Composable
fun ScreenHeader(title: String, subtitle: String? = null, action: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        action?.invoke()
    }
}

@Composable
fun SectionTitle(title: String, trailing: (@Composable () -> Unit)? = null) {
    Row(Modifier.fillMaxWidth().padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
        trailing?.invoke()
    }
}

/** Boş liste yerine: hafifçe süzülen simge, kısa açıklama ve tek bir net düğme. */
@Composable
fun EmptyState(icon: ImageVector, title: String, text: String, actionLabel: String? = null, onAction: (() -> Unit)? = null) {
    val t = rememberInfiniteTransition(label = "float")
    val dy by t.animateFloat(-4f, 4f, infiniteRepeatable(tween(1_800), RepeatMode.Reverse), label = "float")
    Column(Modifier.fillMaxWidth().padding(vertical = 28.dp, horizontal = 16.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Box(
            Modifier.size(72.dp).graphicsLayer { translationY = dy * density }
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f), CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(34.dp)) }
        Text(title, style = MaterialTheme.typography.titleMedium, textAlign = TextAlign.Center)
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        if (actionLabel != null && onAction != null) Button(onClick = onAction) { Text(actionLabel) }
    }
}

/** Sayısı yumuşakça değişen sade özet kutusu: büyük sayı, kısa ad ve küçük renkli nokta. */
@Composable
fun StatTile(label: String, value: Int, tone: Tone, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val shown by animateIntAsState(value, tween(600), label = "stat")
    val c = if (value > 0) tone.color() else MaterialTheme.colorScheme.outline
    Card(
        onClick = onClick, modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("$shown", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
                PulseDot(c, size = 6.dp)
            }
            Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Hızlı işlem düğmesi: simge + kısa ad. */
@Composable
fun QuickAction(icon: ImageVector, label: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Column(
        modifier.clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Box(
            Modifier.size(48.dp).border(1.dp, MaterialTheme.colorScheme.outline, CircleShape),
            contentAlignment = Alignment.Center,
        ) { Icon(icon, null, tint = MaterialTheme.colorScheme.onSurface, modifier = Modifier.size(22.dp)) }
        Text(label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center, maxLines = 2)
    }
}

/** Başlığına dokununca açılıp kapanan kart (ayarları sade tutmak için). */
@Composable
fun ExpandableSection(title: String, subtitle: String? = null, initiallyOpen: Boolean = false, content: @Composable ColumnScope.() -> Unit) {
    var open by rememberSaveable(title) { mutableStateOf(initiallyOpen) }
    val turn by animateFloatAsState(if (open) 180f else 0f, label = "chevron")
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Row(Modifier.fillMaxWidth().clickable { open = !open }.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(title, style = MaterialTheme.typography.titleMedium)
                subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
            }
            Icon(Icons.Default.KeyboardArrowDown, if (open) "Kapat" else "Aç", Modifier.rotate(turn))
        }
        AnimatedVisibility(open, enter = expandVertically() + fadeIn(), exit = shrinkVertically() + fadeOut()) {
            Column(Modifier.padding(start = 16.dp, end = 16.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
        }
    }
}

/**
 * Küçük "i" düğmesi: nasıl ve neden sorularının cevabını ekranı kalabalıklaştırmadan bir pencerede gösterir.
 * Uzun açıklamalar ekranda değil burada durur.
 */
@Composable
fun InfoButton(title: String, text: String, modifier: Modifier = Modifier, link: Pair<String, String>? = null) {
    var open by remember { mutableStateOf(false) }
    IconButton(onClick = { open = true }, modifier = modifier.size(36.dp)) {
        Icon(Icons.Outlined.Info, "$title hakkında bilgi", tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
    }
    if (open) {
        val ctx = LocalContext.current
        AlertDialog(
            onDismissRequest = { open = false },
            icon = { Icon(Icons.Outlined.Info, null, tint = MaterialTheme.colorScheme.primary) },
            title = { Text(title) },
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
fun TitleWithInfo(title: String, infoTitle: String, info: String, style: androidx.compose.ui.text.TextStyle = MaterialTheme.typography.titleLarge) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(title, style = style, modifier = Modifier.weight(1f, fill = false))
        Spacer(Modifier.width(4.dp))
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
    modifier: Modifier = Modifier, info: Pair<String, String>? = null, onPick: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(modifier.fillMaxWidth()) {
        OutlinedTextField(
            value = display(value), onValueChange = {}, readOnly = true, singleLine = true,
            label = { Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            trailingIcon = {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    info?.let { (t, text) -> InfoButton(t, text) }
                    Icon(Icons.Default.ArrowDropDown, null, Modifier.padding(end = 8.dp).clickable { open = true })
                }
            },
            modifier = Modifier.fillMaxWidth(),
        )
        // Metin kutusu salt okunur; dokunuşu üstteki şeffaf katman alır ("i" düğmesinin alanı hariç).
        Box(
            Modifier.matchParentSize().padding(top = 8.dp, end = if (info != null) 76.dp else 0.dp)
                .clip(MaterialTheme.shapes.extraSmall).clickable(onClickLabel = label) { open = true },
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

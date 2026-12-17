package dev.ocder.app.ui

import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

/**
 * Ocder'in kendi simge takımı. 24'lük ızgara, 1.75 kalınlıkta yuvarlak uçlu çizgi; dolgu yok.
 * Material simgeleri yerine bunlar kullanılır ki tüm arayüz aynı çizgi dilinde dursun.
 * Renk, Icon'un tint'inden gelir.
 */
object OcderIcons {
    val Summary by lazy { icon("ozet", rr(4f, 4f, 6.5f, 6.5f, 1.5f), rr(13.5f, 4f, 6.5f, 6.5f, 1.5f), rr(4f, 13.5f, 6.5f, 6.5f, 1.5f), rr(13.5f, 13.5f, 6.5f, 6.5f, 1.5f)) }
    val Board by lazy { icon("pano", rr(3.5f, 4.5f, 17f, 15f, 2f), "M9.5 4.5v15M15 4.5v8") }
    val Account by lazy { icon("hesap", circle(12f, 8.5f, 3.5f), "M5 19.5c1.2-3.3 3.9-5 7-5s5.8 1.7 7 5") }
    val Repo by lazy { icon("depo", "M3.5 7.5a2 2 0 0 1 2-2h3.6l2 2h7.4a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-13a2 2 0 0 1-2-2z") }
    val Automation by lazy { icon("otomasyon", circle(12f, 12f, 8f), "M12 7.5V12l3 2") }
    val Terminal by lazy { icon("terminal", rr(3f, 4.5f, 18f, 15f, 2f), "M7 9.5l3 2.5-3 2.5M12.5 15h4.5") }
    val Settings by lazy { icon("ayarlar", "M4 8h9M17 8h3M4 16h3M11 16h9", circle(15f, 8f, 2f), circle(9f, 16f, 2f)) }
    val Info by lazy { icon("bilgi", circle(12f, 12f, 8.5f), "M12 11v5", dot(12f, 8f)) }
    val Add by lazy { icon("ekle", "M12 5v14M5 12h14") }
    val Close by lazy { icon("kapat", "M6.5 6.5l11 11M17.5 6.5l-11 11") }
    val Done by lazy { icon("tamam", circle(12f, 12f, 8.5f), "M8.5 12.2l2.4 2.4 4.6-4.8") }
    val Check by lazy { icon("onay", "M5 12.5l4.5 4.5L19 7.5") }
    val Play by lazy { icon("baslat", "M8 5.5v13l10-6.5z") }
    val ChevronDown by lazy { icon("asagi", "M6 9.5l6 6 6-6") }
    val ChevronUp by lazy { icon("yukari", "M6 14.5l6-6 6 6") }
    val Lock by lazy { icon("kilit", rr(5f, 10.5f, 14f, 9.5f, 2f), "M8 10.5V8a4 4 0 0 1 8 0v2.5") }
    val Refresh by lazy { icon("yenile", "M19.5 12a7.5 7.5 0 1 1-2.2-5.3M19.5 4.5v4h-4") }
    val More by lazy { icon("diger", dot(12f, 5.5f), dot(12f, 12f), dot(12f, 18.5f)) }
    val Back by lazy { icon("geri", "M19 12H5M11 6l-6 6 6 6") }
    val Warning by lazy { icon("uyari", "M12 4.5l8.5 15H3.5z", "M12 10v4", dot(12f, 16.8f)) }
    val Share by lazy { icon("paylas", "M12 3.5v11M7.5 8L12 3.5 16.5 8M5 12.5v6A1.5 1.5 0 0 0 6.5 20h11a1.5 1.5 0 0 0 1.5-1.5v-6") }
    val Search by lazy { icon("ara", circle(10.5f, 10.5f, 6f), "M15 15l5 5") }
    val Edit by lazy { icon("duzenle", "M4.5 19.5l1-4L15.8 5.2a1.8 1.8 0 0 1 2.5 0l.5.5a1.8 1.8 0 0 1 0 2.5L8.5 18.5zM13.5 7.5l3 3") }
    val Delete by lazy { icon("sil", "M4.5 7h15M9.5 7V4.5h5V7M6.5 7l.9 12.1A1.5 1.5 0 0 0 8.9 20.5h6.2a1.5 1.5 0 0 0 1.5-1.4L17.5 7") }
    val Send by lazy { icon("gonder", "M12 19V5M6 11l6-6 6 6") }
}

private const val STROKE = 1.75f

/** Nokta: yuvarlak uçlu sıfır boylu çizgi, kalın kalemle. */
private fun dot(x: Float, y: Float) = "DOT $x $y"

private fun circle(cx: Float, cy: Float, r: Float) = "M${cx - r} ${cy}a$r $r 0 1 0 ${2 * r} 0a$r $r 0 1 0 ${-2 * r} 0z"

private fun rr(x: Float, y: Float, w: Float, h: Float, r: Float) =
    "M${x + r} ${y}h${w - 2 * r}a$r $r 0 0 1 $r ${r}v${h - 2 * r}a$r $r 0 0 1 ${-r} ${r}h${-(w - 2 * r)}a$r $r 0 0 1 ${-r} ${-r}v${-(h - 2 * r)}a$r $r 0 0 1 $r ${-r}z"

private fun icon(name: String, vararg paths: String): ImageVector {
    val b = ImageVector.Builder(name = "ocder.$name", defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
    paths.forEach { p ->
        val isDot = p.startsWith("DOT ")
        val data = if (isDot) p.removePrefix("DOT ").split(" ").let { (x, y) -> "M$x ${y}h0.01" } else p
        b.addPath(
            pathData = addPathNodes(data),
            stroke = SolidColor(Color.Black),
            strokeLineWidth = if (isDot) 2.6f else STROKE,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    return b.build()
}

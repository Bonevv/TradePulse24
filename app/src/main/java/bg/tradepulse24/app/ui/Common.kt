package bg.tradepulse24.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.em
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.Speech
import java.math.BigDecimal
import java.math.RoundingMode

val Buy = Color(0xFF3DDC97)
val Sell = Color(0xFFFF6B6B)
val Warn = Color(0xFFFFC857)
val Info = Color(0xFF4FC3F7)
val Muted = Color(0xFF8C9AB3)
val High = Color(0xFFFF5370)
val Medium = Color(0xFFFFB454)
val Low = Color(0xFF7F8CA3)

private val Colors = darkColorScheme(
    primary = Info, onPrimary = Color(0xFF00131D),
    secondary = Buy, onSecondary = Color(0xFF00210F),
    secondaryContainer = Color(0xFF1F3A52), onSecondaryContainer = Color(0xFFBFE9FF),
    background = Color(0xFF0E1420), onBackground = Color(0xFFE6EBF5),
    surface = Color(0xFF151D2C), onSurface = Color(0xFFE6EBF5),
    surfaceVariant = Color(0xFF1C2638), onSurfaceVariant = Color(0xFFB7C2D6),
    surfaceContainer = Color(0xFF151D2C), surfaceContainerHigh = Color(0xFF1C2638), surfaceContainerHighest = Color(0xFF233049),
    surfaceContainerLow = Color(0xFF121A27), surfaceContainerLowest = Color(0xFF0B111B),
    outline = Color(0xFF34425C), outlineVariant = Color(0xFF26324A), error = Sell,
)

/**
 * Междуредието следва шрифта (em, не sp): текст с по-малък fontSize не наследява 24sp на bodyLarge —
 * иначе при пренасяне на нов ред остават големи празнини.
 */
private fun TextStyle.rel(k: Float = lineHeight.value / fontSize.value) = copy(lineHeight = k.em)
private val Type = Typography().let { t ->
    t.copy(
        displayLarge = t.displayLarge.rel(), displayMedium = t.displayMedium.rel(), displaySmall = t.displaySmall.rel(),
        headlineLarge = t.headlineLarge.rel(), headlineMedium = t.headlineMedium.rel(), headlineSmall = t.headlineSmall.rel(),
        titleLarge = t.titleLarge.rel(), titleMedium = t.titleMedium.rel(), titleSmall = t.titleSmall.rel(),
        bodyLarge = t.bodyLarge.rel(1.4f), bodyMedium = t.bodyMedium.rel(), bodySmall = t.bodySmall.rel(),
        labelLarge = t.labelLarge.rel(), labelMedium = t.labelMedium.rel(), labelSmall = t.labelSmall.rel(),
    )
}

@Composable
fun TpTheme(content: @Composable () -> Unit) = MaterialTheme(colorScheme = Colors, typography = Type, content = content)

fun dirColor(dir: Int): Color = when { dir > 0 -> Buy; dir < 0 -> Sell; else -> Warn }
fun dirText(dir: Int): String = when { dir > 0 -> "КУПУВА"; dir < 0 -> "ПРОДАВА"; else -> "ДВЕ ПОСОКИ" }
fun impactColor(impact: String?): Color = when (impact) { "high" -> High; "medium" -> Medium; else -> Low }
fun impactText(impact: String?): String = when (impact) { "high" -> "Важна"; "medium" -> "Средна"; "holiday" -> "Почивен ден"; else -> "Ниска" }

fun px(v: Double?, pair: String) = Speech.price(v, pair)
fun num(v: Double?, digits: Int = 2): String = if (v == null) "—" else BigDecimal(v).setScale(digits, RoundingMode.HALF_UP).toPlainString().replace('.', ',')
fun signed(v: Double?, digits: Int = 2): String = if (v == null) "—" else (if (v > 0) "+" else "") + num(v, digits)

@Composable
fun Pill(text: String, color: Color, modifier: Modifier = Modifier) {
    Box(modifier.background(color.copy(alpha = 0.16f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 2.dp)) {
        Text(text, color = color, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun SectionTitle(text: String, modifier: Modifier = Modifier) =
    Text(text, modifier.padding(top = 14.dp, bottom = 6.dp), style = MaterialTheme.typography.titleSmall, color = Muted, fontWeight = FontWeight.SemiBold)

@Composable
fun Panel(modifier: Modifier = Modifier, border: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    Card(modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        border = border?.let { androidx.compose.foundation.BorderStroke(1.dp, it.copy(alpha = 0.5f)) }) {
        Column(Modifier.padding(14.dp), content = content)
    }
}

@Composable
fun Stat(label: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface, modifier: Modifier = Modifier, width: androidx.compose.ui.unit.Dp = IntrinsicStat) {
    Column(modifier.width(width)) {
        Text(label, fontSize = 11.sp, color = Muted, maxLines = 1)
        Text(value, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val IntrinsicStat = 84.dp

@Composable
fun Line(label: String, value: String, color: Color = MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(label, color = Muted, fontSize = 13.sp)
        Text(value, color = color, fontSize = 13.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun Hint(text: String, color: Color = Muted) = Text(text, color = color, fontSize = 12.sp, lineHeight = 16.sp)

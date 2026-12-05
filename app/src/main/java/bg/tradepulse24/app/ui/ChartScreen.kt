package bg.tradepulse24.app.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.engine.ChartData
import bg.tradepulse24.engine.ChartPanel
import bg.tradepulse24.engine.ChartTrade
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.Order
import bg.tradepulse24.engine.Signal
import bg.tradepulse24.engine.Speech
import kotlin.math.ceil
import kotlin.math.floor
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/** Цветовете на линиите на индикаторите (по реда в легендата). */
val LINE_COLORS = listOf(Color(0xFFFFC857), Color(0xFF4FC3F7), Color(0xFFCE93D8), Color(0xFFFF8A65), Color(0xFFA5D6A7), Color(0xFF90A4AE), Color(0xFFF48FB1))

/** Хоризонтално ниво на текущия сигнал: вход, стоп, цели. from — от кой момент се рисува. */
data class Level(val price: Double, val label: String, val color: Color, val from: Long)

private fun orderLabel(o: Order) = when (o.type) {
    "market" -> if (o.dir > 0) "Buy" else "Sell"
    "limit" -> if (o.dir > 0) "Buy Limit" else "Sell Limit"
    else -> if (o.dir > 0) "Buy Stop" else "Sell Stop"
}

fun levels(s: Signal?): List<Level> {
    if (s == null || !s.current) return emptyList()
    if (s.status == "open") {
        val t = s.fillTime ?: s.signalTime
        return listOfNotNull(s.fillPrice?.let { Level(it, "Вход", Info, t) }, s.stop?.let { Level(it, "Стоп", Sell, t) },
            s.tp1?.let { Level(it, "Цел 1", Buy, t) }, s.tp2?.let { Level(it, "Цел 2", Buy, t) })
    }
    val many = s.orders.size > 1
    return s.orders.flatMap { o ->
        val mark = if (!many) "" else if (o.dir > 0) " ▲" else " ▼"
        listOfNotNull(o.entry?.let { Level(it, orderLabel(o), Info, s.signalTime) }, o.stop?.let { Level(it, "Стоп$mark", Sell, s.signalTime) },
            o.tp1?.let { Level(it, "Цел$mark", Buy, s.signalTime) })
    }
}

@Composable
fun ChartScreen(state: UiState, vm: MainViewModel) {
    val s = state.chartSignal ?: return
    BackHandler { vm.closeChart() }
    val data = state.chart
    BoxWithConstraints(Modifier.fillMaxSize()) {
        val wide = maxWidth >= 720.dp
        Column(Modifier.fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = { vm.closeChart() }) { Text("← Назад") }
                Column(Modifier.weight(1f)) {
                    Text("${s.pairName.ifEmpty { s.pair }} · ${s.tfLabel}", fontWeight = FontWeight.Bold, fontSize = 17.sp, maxLines = 1)
                    Hint(s.strategyName + when (s.status) { "open" -> " · отворена"; "pending" -> " · чакаща"; "closed" -> " · приключила ${signed(s.r)}R"; else -> " · отменена" })
                }
                if (s.direction != 0) Pill(dirText(s.direction), dirColor(s.direction))
                Spacer(Modifier.width(8.dp))
            }
            when {
                state.chartLoading || data == null -> Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    CircularProgressIndicator()
                    Hint("Смятам свещите и сделките на стратегията…", Muted)
                }
                data.error != null -> Panel(Modifier.padding(12.dp)) { Hint("⚠ " + data.error, Warn) }
                wide -> Row(Modifier.fillMaxSize()) {
                    PriceChart(data, s, Modifier.weight(1f).fillMaxHeight())
                    Legend(data, s, Modifier.width(340.dp).fillMaxHeight())
                }
                else -> Column(Modifier.fillMaxSize()) {
                    PriceChart(data, s, Modifier.fillMaxWidth().weight(0.64f))
                    Legend(data, s, Modifier.fillMaxWidth().weight(0.36f))
                }
            }
        }
    }
}

/** Свещите със зуум и местене: плъзни с пръст, разтвори с два пръста; двоен тап — най-новите свещи. */
@Composable
fun PriceChart(data: ChartData, signal: Signal?, modifier: Modifier = Modifier) {
    val n = data.bars.size
    if (n == 0) { Box(modifier.padding(12.dp)) { Hint("Няма свещи.") }; return }
    val first = min(n, 70).toFloat()
    var count by remember(data) { mutableFloatStateOf(first) }
    var end by remember(data) { mutableFloatStateOf(n + 3f) }
    val measurer = rememberTextMeasurer()
    val levels = remember(signal) { levels(signal) }
    val bg = MaterialTheme.colorScheme.surfaceContainerLow
    val grid = MaterialTheme.colorScheme.outlineVariant
    val onSurface = MaterialTheme.colorScheme.onSurface
    fun clampEnd(e: Float, c: Float) = e.coerceIn(min(8f, n.toFloat()), n + c * 0.25f)
    // Същото местене и приближаване и в полетата с осцилатори — свещите и осцилаторът остават един под друг.
    val gestures = Modifier
        .pointerInput(data) {
            detectTransformGestures { centroid, pan, zoom, _ ->
                val plotW = size.width - 62.dp.toPx()
                val c = (count / zoom).coerceIn(12f, n + 6f)
                val frac = (centroid.x / plotW).coerceIn(0f, 1f)
                val under = end - count + frac * count
                var e = under + (1 - frac) * c
                e -= pan.x / (plotW / c)
                count = c
                end = clampEnd(e, c)
            }
        }
        .pointerInput(data) { detectTapGestures(onDoubleTap = { count = first; end = n + 3f }) }
    val panels = data.panels
    Column(modifier) {
        Canvas(Modifier.fillMaxWidth().weight(1f).background(bg).then(gestures)) { drawChart(data, signal, levels, count, end, measurer, grid, onSurface) }
        for (panel in panels) Canvas(Modifier.fillMaxWidth().weight(if (panels.size > 1) 0.26f else 0.34f).background(bg).then(gestures)) {
            drawPanel(data, panel, count, end, measurer, grid)
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { val c = min(n + 6f, count * 1.5f); count = c; end = clampEnd(end, c) }) { Text("−") }
            OutlinedButton(onClick = { val c = max(12f, count / 1.5f); count = c; end = clampEnd(end, c) }) { Text("+") }
            OutlinedButton(onClick = { end = clampEnd(end - count * 0.6f, count) }) { Text("◀") }
            OutlinedButton(onClick = { end = clampEnd(end + count * 0.6f, count) }) { Text("▶") }
            TextButton(onClick = { count = first; end = n + 3f }) { Text("Сега") }
        }
    }
}

private fun niceStep(range: Double): Double {
    if (range <= 0) return 1.0
    val raw = range / 5
    val mag = 10.0.pow(floor(log10(raw)))
    return listOf(1.0, 2.0, 2.5, 5.0, 10.0).map { it * mag }.first { it >= raw }
}

private fun DrawScope.drawChart(data: ChartData, signal: Signal?, levels: List<Level>, count: Float, end: Float, measurer: TextMeasurer, grid: Color, onSurface: Color) {
    val n = data.bars.size
    val axisW = 62.dp.toPx(); val timeH = 18.dp.toPx(); val top = 8.dp.toPx()
    val plotW = size.width - axisW; val plotH = size.height - timeH - top
    if (plotW <= 0 || plotH <= 0) return
    val left = end - count
    val i0 = max(0, floor(left).toInt()); val i1 = min(n - 1, ceil(end).toInt())
    if (i0 > i1) return
    var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
    for (i in i0..i1) { lo = min(lo, data.bars[i][3]); hi = max(hi, data.bars[i][2]) }
    for (l in levels) { lo = min(lo, l.price); hi = max(hi, l.price) }
    data.quote?.let { lo = min(lo, it); hi = max(hi, it) }
    val pad = (hi - lo).coerceAtLeast(hi * 1e-5) * 0.06
    lo -= pad; hi += pad
    val bw = plotW / count
    fun x(i: Int) = (i - left + 0.5f) * bw
    fun y(p: Double) = top + ((hi - p) / (hi - lo) * plotH).toFloat()
    val small = TextStyle(color = Muted, fontSize = 10.sp)
    val pair = data.pair

    // Мрежа и цени вдясно.
    val step = niceStep(hi - lo)
    var p = ceil(lo / step) * step
    while (p <= hi) {
        val yy = y(p)
        drawLine(grid.copy(alpha = 0.35f), Offset(0f, yy), Offset(plotW, yy), 1f)
        val t = measurer.measure(Speech.price(p, pair), small)
        drawText(t, topLeft = Offset(plotW + 4.dp.toPx(), yy - t.size.height / 2f))
        p += step
    }
    // Време отдолу.
    val labels = max(2, (plotW / 120.dp.toPx()).toInt())
    for (k in 0..labels) {
        val idx = (left + k * count / labels).roundToInt()
        if (idx !in 0 until n) continue
        val xx = x(idx)
        if (xx < 0 || xx > plotW) continue
        drawLine(grid.copy(alpha = 0.2f), Offset(xx, top), Offset(xx, top + plotH), 1f)
        val z = MarketTime.sofia(data.time(idx))
        val text = if (data.tf == "D1") "%02d.%02d".format(z.dayOfMonth, z.monthValue) else "%02d.%02d %02d:%02d".format(z.dayOfMonth, z.monthValue, z.hour, z.minute)
        val t = measurer.measure(text, small)
        drawText(t, topLeft = Offset((xx - t.size.width / 2f).coerceIn(0f, plotW - t.size.width), top + plotH + 3.dp.toPx()))
    }

    clipRect(0f, 0f, plotW, top + plotH) {
        // Свещи.
        for (i in i0..i1) {
            val b = data.bars[i]
            val o = b[1]; val h = b[2]; val l = b[3]; val c = b[4]
            val cx = x(i)
            val col = if (c >= o) Buy else Sell
            drawLine(col, Offset(cx, y(h)), Offset(cx, y(l)), max(1f, bw * 0.08f))
            val bodyW = max(1f, bw * 0.66f)
            val yt = y(max(o, c)); val yb = y(min(o, c))
            drawRect(col, Offset(cx - bodyW / 2, yt), Size(bodyW, max(1f, yb - yt)))
        }
        // Линии на индикаторите.
        data.lines.forEachIndexed { k, line ->
            val path = Path()
            var down = false
            for (i in max(0, i0 - 1)..min(n - 1, i1 + 1)) {
                val v = line.values.getOrNull(i)
                if (v == null) { down = false; continue }
                if (!down) { path.moveTo(x(i), y(v)); down = true } else path.lineTo(x(i), y(v))
            }
            drawPath(path, LINE_COLORS[k % LINE_COLORS.size], style = Stroke(1.6.dp.toPx()))
        }
        // Нивата на текущия сигнал.
        val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 7f))
        for (lv in levels) {
            val from = data.index(lv.from).let { if (it < 0) 0f else x(it) }.coerceAtLeast(0f)
            val yy = y(lv.price)
            drawLine(lv.color, Offset(from, yy), Offset(plotW, yy), 1.4.dp.toPx(), pathEffect = dash)
            val t = measurer.measure(lv.label, TextStyle(color = lv.color, fontSize = 10.sp, fontWeight = FontWeight.SemiBold))
            drawText(t, topLeft = Offset(plotW - t.size.width - 4.dp.toPx(), yy - t.size.height - 1.dp.toPx()))
        }
        data.quote?.let { q -> drawLine(onSurface.copy(alpha = 0.5f), Offset(0f, y(q)), Offset(plotW, y(q)), 1f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(4f, 5f))) }
        // Сделките на стратегията: стрелка при входа, пунктир до изхода и резултат в R.
        for (t in data.trades) drawTrade(data, t, signal?.id == t.id, ::x, ::y, measurer, count <= 160)
    }
    // Етикети на нивата и текущата цена върху оста.
    fun tag(price: Double, color: Color, textColor: Color) {
        val yy = y(price)
        if (yy < top || yy > top + plotH) return
        val t = measurer.measure(Speech.price(price, pair), TextStyle(color = textColor, fontSize = 10.sp, fontWeight = FontWeight.Bold))
        val h = t.size.height + 2.dp.toPx()
        drawRoundRect(color, Offset(plotW + 1.dp.toPx(), yy - h / 2), Size(axisW - 2.dp.toPx(), h), CornerRadius(3.dp.toPx()))
        drawText(t, topLeft = Offset(plotW + 4.dp.toPx(), yy - t.size.height / 2f))
    }
    for (lv in levels) tag(lv.price, lv.color, Color(0xFF0B1220))
    data.quote?.let { tag(it, onSurface.copy(alpha = 0.85f), Color(0xFF0B1220)) }
}

/** Стойност на осцилатор за надписа: RSI 56,3; MACD 0,00042. */
private fun oscText(v: Double): String = when {
    kotlin.math.abs(v) >= 100 -> num(v, 0)
    kotlin.math.abs(v) >= 1 -> num(v, 1)
    kotlin.math.abs(v) >= 0.01 -> num(v, 3)
    else -> num(v, 5)
}

/** Поле с осцилатор под свещите: същият хоризонтален мащаб, нивата от правилата с пунктир, хистограмата — със стълбчета. */
private fun DrawScope.drawPanel(data: ChartData, panel: ChartPanel, count: Float, end: Float, measurer: TextMeasurer, grid: Color) {
    val n = data.bars.size
    val axisW = 62.dp.toPx(); val top = 16.dp.toPx(); val bottom = 4.dp.toPx()
    val plotW = size.width - axisW; val plotH = size.height - top - bottom
    if (plotW <= 0 || plotH <= 0) return
    drawLine(grid, Offset(0f, 0f), Offset(size.width, 0f), 1f)
    val left = end - count
    val i0 = max(0, floor(left).toInt()); val i1 = min(n - 1, ceil(end).toInt())
    val small = TextStyle(color = Muted, fontSize = 10.sp)
    if (i0 > i1) return
    var lo = Double.MAX_VALUE; var hi = -Double.MAX_VALUE
    for (line in panel.lines) for (i in i0..i1) line.values.getOrNull(i)?.let { lo = min(lo, it); hi = max(hi, it) }
    if (lo > hi) { drawText(measurer.measure(panel.label + " · няма стойности тук", small), topLeft = Offset(4.dp.toPx(), 2.dp.toPx())); return }
    for (lv in panel.levels) { lo = min(lo, lv); hi = max(hi, lv) }
    if (panel.lines.any { it.bars }) { lo = min(lo, 0.0); hi = max(hi, 0.0) }
    if (hi - lo < 1e-12) { hi += 1.0; lo -= 1.0 }
    val pad = (hi - lo) * 0.08
    lo -= pad; hi += pad
    val bw = plotW / count
    fun x(i: Int) = (i - left + 0.5f) * bw
    fun y(v: Double) = top + ((hi - v) / (hi - lo) * plotH).toFloat()
    val dash = PathEffect.dashPathEffect(floatArrayOf(6f, 6f))
    // Нивата от правилата (30/70 за RSI…); ако няма — две линии от мрежата.
    val marks = panel.levels.ifEmpty { val st = niceStep(hi - lo) * 2; var v = ceil(lo / st) * st; buildList { while (v <= hi) { add(v); v += st } } }
    for (lv in marks) {
        val yy = y(lv)
        drawLine(grid.copy(alpha = if (panel.levels.isEmpty()) 0.3f else 0.9f), Offset(0f, yy), Offset(plotW, yy), 1f, pathEffect = if (panel.levels.isEmpty()) null else dash)
        val t = measurer.measure(oscText(lv), small)
        drawText(t, topLeft = Offset(plotW + 4.dp.toPx(), (yy - t.size.height / 2f).coerceIn(0f, size.height - t.size.height)))
    }
    clipRect(0f, top - 2.dp.toPx(), plotW, size.height) {
        panel.lines.forEachIndexed { k, line ->
            if (line.bars) {
                val zero = y(0.0)
                for (i in i0..i1) {
                    val v = line.values.getOrNull(i) ?: continue
                    val yy = y(v)
                    drawRect((if (v >= 0) Buy else Sell).copy(alpha = 0.55f), Offset(x(i) - bw * 0.33f, min(yy, zero)), Size(max(1f, bw * 0.66f), max(1f, kotlin.math.abs(zero - yy))))
                }
            } else {
                val path = Path()
                var down = false
                for (i in max(0, i0 - 1)..min(n - 1, i1 + 1)) {
                    val v = line.values.getOrNull(i)
                    if (v == null) { down = false; continue }
                    if (!down) { path.moveTo(x(i), y(v)); down = true } else path.lineTo(x(i), y(v))
                }
                drawPath(path, LINE_COLORS[k % LINE_COLORS.size], style = Stroke(1.4.dp.toPx()))
            }
        }
    }
    // Името и стойностите при последната видима свещ.
    val last = min(n - 1, floor(end).toInt().coerceAtLeast(i0))
    val values = panel.lines.mapNotNull { l -> l.values.getOrNull(last)?.let { oscText(it) } }
    drawText(measurer.measure(panel.label + if (values.isEmpty()) "" else "  " + values.joinToString("  "), small), topLeft = Offset(4.dp.toPx(), 2.dp.toPx()))
}

private fun DrawScope.drawTrade(data: ChartData, t: ChartTrade, current: Boolean, x: (Int) -> Float, y: (Double) -> Float, measurer: TextMeasurer, labels: Boolean) {
    val ft = t.fillTime ?: return
    val fp = t.fillPrice ?: return
    val fi = data.index(ft)
    if (fi < 0) return
    val d = t.dir ?: 0
    val ex = t.exitTime; val ep = t.exitPrice
    if (ex != null && ep != null && t.status == "closed") {
        val ei = data.index(ex).coerceAtLeast(fi)
        val col = if ((t.r ?: 0.0) >= 0) Buy else Sell
        drawLine(col.copy(alpha = 0.85f), Offset(x(fi), y(fp)), Offset(x(ei), y(ep)), 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(6f, 5f)))
        drawCircle(col, 3.5.dp.toPx(), Offset(x(ei), y(ep)))
        if (labels && t.r != null) {
            val txt = measurer.measure(signed(t.r, 1) + "R", TextStyle(color = col, fontSize = 10.sp, fontWeight = FontWeight.Bold))
            val above = (if ((t.r ?: 0.0) >= 0) d else -d) > 0
            drawText(txt, topLeft = Offset(x(ei) + 4.dp.toPx(), y(ep) + if (above) -txt.size.height - 2.dp.toPx() else 2.dp.toPx()))
        }
    }
    if (d == 0) return
    val s = (if (current) 8 else 6).dp.toPx()
    val cx = x(fi); val cy = y(fp)
    val path = Path().apply {
        if (d > 0) { moveTo(cx, cy); lineTo(cx - s, cy + 1.6f * s); lineTo(cx + s, cy + 1.6f * s) }
        else { moveTo(cx, cy); lineTo(cx - s, cy - 1.6f * s); lineTo(cx + s, cy - 1.6f * s) }
        close()
    }
    drawPath(path, if (d > 0) Buy else Sell)
    if (current) drawPath(path, Color.White, style = Stroke(1.5.dp.toPx()))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun Legend(data: ChartData, s: Signal, modifier: Modifier) {
    Column(modifier.verticalScroll(rememberScrollState()).padding(horizontal = 12.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        val lv = levels(s)
        if (lv.isNotEmpty()) FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            for (l in lv) Stat(l.label, px(l.price, s.pair), l.color)
        }
        if (data.lines.isNotEmpty()) {
            Text("Линии от правилата на стратегията", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            data.lines.forEachIndexed { k, l ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(10.dp).background(LINE_COLORS[k % LINE_COLORS.size], CircleShape))
                    Spacer(Modifier.width(8.dp))
                    Text(l.label.replaceFirstChar { it.uppercase() }, fontSize = 13.sp)
                }
            }
        }
        if (data.panels.isNotEmpty()) {
            Text("Под графиката", fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            for (p in data.panels) {
                Text(p.label + if (p.levels.isNotEmpty()) " · нива " + p.levels.joinToString(", ") { num(it, if (it % 1.0 == 0.0) 0 else 2) } else "", fontSize = 13.sp)
                p.lines.forEachIndexed { k, l ->
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(start = 8.dp)) {
                        Box(Modifier.size(10.dp).background(if (l.bars) Buy.copy(alpha = 0.55f) else LINE_COLORS[k % LINE_COLORS.size], CircleShape))
                        Spacer(Modifier.width(8.dp))
                        Text(l.label + if (l.bars) " (стълбчета: зелено над 0, червено под 0)" else "", fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
        if (data.coded) Hint("Тази стратегия няма линии върху цената (работи с нива и свещи) — правилата ѝ са в описанието на сигнала.", Muted)
        if (data.hidden.isNotEmpty()) Hint("Не се рисуват върху цената (друг мащаб): " + data.hidden.joinToString(", "), Muted)
        val (cnt, wins, sum) = data.summary()
        Text(if (cnt == 0) "Няма приключили сделки на стратегията в тези свещи." else "Сделки на стратегията тук: $cnt · печеливши $wins · общо ${signed(sum, 1)}R",
            fontWeight = FontWeight.SemiBold, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
        for (t in data.trades.filter { it.status == "closed" }.sortedByDescending { it.exitTime ?: 0 }.take(6)) {
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Text(t.fillTime?.let { MarketTime.sofia(it).let { z -> "%02d.%02d %02d:%02d".format(z.dayOfMonth, z.monthValue, z.hour, z.minute) } } ?: "—", fontSize = 12.sp, color = Muted, modifier = Modifier.width(92.dp))
                Text(if ((t.dir ?: 0) > 0) "▲ покупка" else "▼ продажба", fontSize = 12.sp, color = dirColor(t.dir ?: 0), modifier = Modifier.width(86.dp))
                Text(signed(t.r, 2) + "R", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = if ((t.r ?: 0.0) >= 0) Buy else Sell, modifier = Modifier.width(62.dp))
                Text(Speech.reason(t.reason), fontSize = 12.sp, color = Muted, maxLines = 1)
            }
        }
        Hint("▲ / ▼ — вход за покупка / продажба (с бяла рамка — този сигнал). Пунктирът води до изхода, до него е резултатът в R. " +
            "Пунктирните хоризонтални линии са входът, стопът и целите на сигнала; сивата — текущата цена." +
            if (data.panels.isNotEmpty()) " Осцилаторът отдолу се мести и приближава заедно със свещите." else "", Muted)
        Hint("Минали сделки от симулацията на стратегията със спред и разходи (като в теста) — не са твои реални сделки и не гарантират следващите.", Muted)
        Hint("Плъзни с пръст за назад/напред, разтвори с два пръста за приближаване, двоен тап — най-новите свещи. Часовете са по София.", Muted)
    }
}

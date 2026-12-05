package bg.tradepulse24.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import android.graphics.Canvas
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.performScrollToKey
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import bg.tradepulse24.app.ui.AppScreen
import bg.tradepulse24.app.ui.MainViewModel
import bg.tradepulse24.app.ui.Tab
import bg.tradepulse24.app.ui.TpTheme
import bg.tradepulse24.engine.Announcement
import bg.tradepulse24.engine.Brief
import bg.tradepulse24.engine.CalendarEvent
import bg.tradepulse24.engine.CalendarState
import bg.tradepulse24.engine.ChatMessage
import bg.tradepulse24.engine.CycleState
import bg.tradepulse24.engine.Headline
import bg.tradepulse24.engine.HeadlineState
import bg.tradepulse24.engine.JSON
import bg.tradepulse24.engine.MarketStatus
import bg.tradepulse24.engine.Order
import bg.tradepulse24.engine.Signal
import bg.tradepulse24.engine.SignalRun
import bg.tradepulse24.engine.writeAtomic
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Рисува всички екрани с примерни данни и записва картинки в build/screens — за преглед без телефон. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<TradePulseApp>()

    @Before fun sample() {
        val now = nowSeconds()
        val f = app.files
        val catalog = app.catalog
        val first = catalog.defaults().first().split('|')
        val signals = listOf(
            Signal("s1", first[0], "Супертренд + EMA", first[1], "USD/JPY", "H4", "4 часа", "swing", "open", signalTime = now - 7200, orders = emptyList(),
                why = "Цената затвори над Супертренда, а EMA 200 сочи нагоре.", dir = 1, fillPrice = 154.321, fillTime = now - 3600, stop = 153.5, stop0 = 153.5, tp1 = 155.9, tp2 = 157.2, exitRules = listOf("Стоп на входа след първа цел.")),
            Signal("s2", "lib_psar_ema-H1", "Parabolic SAR + EMA", "XAUUSD", "XAU/USD", "H1", "1 час", "day", "pending", signalTime = now - 900, validUntil = now + 3 * 3600,
                orders = listOf(Order(1, "stop", 2650.5, 2640.0, 2671.0, 2690.0), Order(-1, "stop", 2630.0, 2641.0, 2610.0, 2590.0)), why = "Две поръчки около диапазона."),
            Signal("s4", "lib_donchian-H1", "Пробив на Дончиан", "XAUUSD", "XAU/USD", "H1", "1 час", "day", "open", signalTime = now - 5400,
                why = "Пробив на 20-часовия връх.", dir = 1, fillPrice = 2641.0, fillTime = now - 3000, stop = 2633.0, stop0 = 2633.0, tp1 = 2657.0, tp2 = 2665.0),
            Signal("s3", "lib_bb_revert-H4", "Връщане от Болинджър", "AUDUSD", "AUD/USD", "H4", "4 часа", "swing", "closed", reason = "tp2", signalTime = now - 86400, exitTime = now - 4000, dir = -1, r = 1.8),
        )
        f.store.saveState(bg.tradepulse24.engine.PriceState(quotes = mapOf(
            "USDJPY" to bg.tradepulse24.engine.Quote(154.36, now - 300, "tiingo"), "XAUUSD" to bg.tradepulse24.engine.Quote(2646.2, now - 300, "tiingo"),
            "EURUSD" to bg.tradepulse24.engine.Quote(1.0850, now - 300, "tiingo")), updated = now - 300, source = "Tiingo"))
        bg.tradepulse24.engine.Settings.save(f.settings, f.settings().copy(balance = 5000.0, riskPct = 1.0, accountCurrency = "USD"))
        f.saveUpdate(bg.tradepulse24.engine.UpdateState(now - 600, bg.tradepulse24.engine.UpdateInfo(99, "TradePulse24 1.0.99", "Групи по инструмент, лот и цели.", "", "https://example.com/a.apk", 1)))
        writeAtomic(f.signals, JSON.encodeToString(SignalRun.serializer(), SignalRun(now, MarketStatus(true, false, "Пазарът е отворен"), signals)))
        val events = listOf(
            CalendarEvent("e1", now + 600, "USD", "Non-Farm Employment Change", "high", "150K", "120K", null, "Нови работни места извън земеделието", "Основният доклад за пазара на труда в САЩ."),
            CalendarEvent("e2", now - 3600, "EUR", "CPI Flash Estimate y/y", "high", "2.1%", "2.0%", "2.4%", "Инфлация (бърза оценка)", "Ключово за ЕЦБ."),
            CalendarEvent("e3", now + 86400, "JPY", "BOJ Policy Rate", "medium", "0.75%", "0.5%", null, "Лихва на Японската централна банка", ""),
        )
        // Следващата седмица: решение на ФЕД (вградени дати) и инфлация във Великобритания (ONS).
        val nextWeek = bg.tradepulse24.engine.CalendarNav.range(bg.tradepulse24.engine.CalendarNav.Mode.WEEK, now, 1).first
        val later = listOf(
            CalendarEvent("e4", nextWeek + 2 * 86400 + 21 * 3600, "USD", "Federal Funds Rate", "high", titleBg = "Лихвено решение на ФЕД", src = "banks"),
            CalendarEvent("e5", nextWeek + 86400 + 9 * 3600, "GBP", "CPI y/y", "high", titleBg = "Инфлация (Великобритания)", src = "ons"),
            CalendarEvent("e6", nextWeek + 3 * 86400 + 5 * 3600, "JPY", "BOJ Policy Rate", "high", titleBg = "Лихва на Японската централна банка", src = "banks", tentative = true),
        )
        val sources = mapOf(
            "forexfactory" to bg.tradepulse24.engine.SourceStatus(now - 600, now - 600, 106),
            "ons" to bg.tradepulse24.engine.SourceStatus(now - 3000, now - 3000, 14),
            "banks" to bg.tradepulse24.engine.SourceStatus(now - 3000, now - 3000, 6),
        )
        writeAtomic(f.calendar, JSON.encodeToString(CalendarState.serializer(), CalendarState(events + later, now, now, sources = sources)))
        val headlines = listOf(
            Headline("h1", "fxstreet", "FXStreet", "Gold hits record as Fed cut bets rise", "https://example.com", now - 1200, currencies = listOf("XAU", "USD"), titleBg = "Златото на рекорд при залози за понижение от Фед", impact = "high", tone = mapOf("XAU" to 1, "USD" to -1), why = "По-ниски лихви подкрепят златото."),
            Headline("h2", "ecb", "ЕЦБ", "ECB publishes Financial Stability Review", "", now - 5000, currencies = listOf("EUR")),
        )
        writeAtomic(f.headlines, JSON.encodeToString(HeadlineState.serializer(), HeadlineState(headlines, now)))
        writeAtomic(f.cycle, JSON.encodeToString(CycleState.serializer(), CycleState(lastRun = now - 120, log = listOf(Announcement("a", "signal", now - 900, "Нов сигнал · XAU/USD", "покупка над 2650,5 · стоп 2640", "", false)))))
        writeAtomic(f.brief, JSON.encodeToString(Brief.serializer(), Brief("d", now - 3000, "Днес в 15:30 излизат данните за заетостта в САЩ. Златото е близо до рекорда.", "gpt-oss-120b")))
        // Моите сделки: отворена по пробива на Дончиан и две затворени.
        val mine = bg.tradepulse24.engine.MyTrades.open(signals[2], 1, 2641.5, 0.06, 2633.0, 2657.0, 2665.0, now - 2900, "USD", "по сигнала, малко по-късно")
        val done = bg.tradepulse24.engine.MyTrades.open(signals[3], -1, 0.6612, 0.5, 0.6640, 0.6560, null, now - 86000, "USD")
        var book = bg.tradepulse24.engine.TradeBook(open = listOf(mine))
        book = bg.tradepulse24.engine.MyTrades.close(bg.tradepulse24.engine.MyTrades.add(book, done), done.id, 0.6570, now - 4000, "tp1") { null }
        f.saveTrades(book)
        f.saveChat(listOf(ChatMessage("user", "Какво да следя днес?"), ChatMessage("assistant", "Основното събитие е докладът за заетостта в САЩ в 15:30. Внимавай с отворената позиция по USD/JPY.")))
    }

    private fun chartSample(): Pair<Signal, bg.tradepulse24.engine.ChartData> {
        val data = JSON.decodeFromString(bg.tradepulse24.engine.ChartData.serializer(), javaClass.getResource("/chart-sample.json")!!.readText())
        val last = data.trades.last { it.status == "open" }
        val signal = Signal(last.id, "lib_ema_9_21-H1", "EMA 9/21 пресичане", data.pair, "USD/JPY", "H1", "1 час", "day", "open", signalTime = last.signalTime,
            dir = last.dir, fillPrice = last.fillPrice, fillTime = last.fillTime, stop = last.stop, stop0 = last.stop0, tp1 = last.fillPrice!! + 2 * (last.fillPrice!! - last.stop0!!))
        return signal to data
    }

    /** Графиката с поле за RSI(14) под свещите (смята се тук от свещите в примера). */
    private fun chartWithRsi(): Pair<Signal, bg.tradepulse24.engine.ChartData> {
        val (s, d) = chartSample()
        val closes = d.bars.map { it[4] }
        val rsi = MutableList<Double?>(closes.size) { null }
        var gain = 0.0; var loss = 0.0
        for (i in 1 until closes.size) {
            val ch = closes[i] - closes[i - 1]
            val g = maxOf(ch, 0.0); val l = maxOf(-ch, 0.0)
            if (i <= 14) { gain += g / 14; loss += l / 14 } else { gain = (gain * 13 + g) / 14; loss = (loss * 13 + l) / 14 }
            if (i >= 14) rsi[i] = if (loss == 0.0) 100.0 else 100 - 100 / (1 + gain / loss)
        }
        val panel = bg.tradepulse24.engine.ChartPanel("RSI(14)", listOf(bg.tradepulse24.engine.ChartLine("RSI(14)", rsi)), listOf(30.0, 50.0, 70.0))
        return s to d.copy(panels = listOf(panel))
    }

    /** Отваря страница от Настройки по заглавието ѝ. */
    private fun page(title: String) { compose.onAllNodesWithText(title)[0].performScrollTo().performClick(); compose.waitForIdle() }

    /** Списъкът със сигналите е мързелив: първо се превърта до реда с ключа. */
    private fun scrollTo(key: String) { compose.onAllNodes(hasScrollToKeyAction())[0].performScrollToKey(key); compose.waitForIdle() }

    /** Най-горният прозорец (диалог) — рисува се отделно, защото не е част от екрана на приложението. */
    private fun topWindow(): android.view.View? = runCatching {
        val wmg = Class.forName("android.view.WindowManagerGlobal").getMethod("getInstance").invoke(null)
        val f = wmg.javaClass.getDeclaredField("mViews").apply { isAccessible = true }
        @Suppress("UNCHECKED_CAST") (f.get(wmg) as List<android.view.View>).lastOrNull()
    }.getOrNull()

    private fun shoot(name: String, tab: Tab, expect: String, prepare: (MainViewModel) -> Unit = {}, dialog: Boolean = false, action: () -> Unit = {}) {
        val vm = MainViewModel(app)
        prepare(vm)
        val flow = MutableStateFlow(tab)
        compose.setContent { TpTheme { AppScreen(vm, flow) } }
        compose.waitForIdle()
        Thread.sleep(300); compose.waitForIdle()
        action(); compose.waitForIdle()
        assertTrue("$name: липсва „$expect“", compose.onAllNodesWithText(expect, substring = true).fetchSemanticsNodes().isNotEmpty())
        val out = File("build/screens").apply { mkdirs() }
        val root = compose.activity.window.decorView.rootView
        val bitmap = Bitmap.createBitmap(root.width, root.height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        root.draw(canvas)
        val top = if (dialog) topWindow()?.takeIf { it !== root } else null
        if (top != null) {
            canvas.drawColor(android.graphics.Color.argb(150, 0, 0, 0))
            canvas.save(); canvas.translate((root.width - top.width) / 2f, (root.height - top.height) / 2f); top.draw(canvas); canvas.restore()
        }
        File(out, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignals() = shoot("phone-1-signals", Tab.SIGNALS, "Активни сигнали") { scrollTo("h-active") }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneNews() = shoot("phone-2-news", Tab.NEWS, "Нови работни места")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAsk() = shoot("phone-3-ask", Tab.ASK, "докладът за заетостта")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStrategies() = shoot("phone-4-strategies", Tab.STRATEGIES, "Следиш")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettings() = shoot("phone-5-settings", Tab.SETTINGS, "Цени и графики")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalDetail() = shoot("phone-6-signal-detail", Tab.SIGNALS, "Примерни цели") {
        scrollTo("h-active")
        compose.onAllNodesWithText("USD/JPY · 1", substring = true)[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Супертренд", substring = true)[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Примерни цели", substring = true)[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsUpdates() = shoot("phone-7-settings-updates", Tab.SETTINGS, "Изтегли и инсталирай") {
        page("Обновления")
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsRisk() = shoot("phone-26-settings-risk", Tab.SETTINGS, "Пауза около важни новини") {
        page("Риск и стил")
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneNewsImpact() = shoot("phone-8-news-impact", Tab.NEWS, "Твой сигнал USD/JPY")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalNewsWait() = shoot("phone-9-signal-news", Tab.SIGNALS, "Изчакай — след") { scrollTo("h-active") }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneChart() = shoot("phone-10-chart", Tab.SIGNALS, "EMA(9)", prepare = { vm -> chartSample().let { (s, d) -> vm.showChart(s, d) } })
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletChart() = shoot("tablet-3-chart", Tab.SIGNALS, "Сделки на стратегията тук", prepare = { vm -> chartSample().let { (s, d) -> vm.showChart(s, d) } })
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneChartRsi() = shoot("phone-11-chart-rsi", Tab.SIGNALS, "нива 30, 50, 70", prepare = { vm -> chartWithRsi().let { (s, d) -> vm.showChart(s, d) } })
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCalendarWeek() = shoot("phone-12-calendar-week", Tab.NEWS, "Тази седмица") {
        compose.onAllNodesWithText("Седмица")[0].performClick()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCalendarDay() = shoot("phone-13-calendar-day", Tab.NEWS, "Утре, ") {
        compose.onAllNodesWithText("Ден")[0].performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("▶")[0].performClick()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneMyTrades() = shoot("phone-14-my-trades", Tab.SIGNALS, "По сигнал: Пробив на Дончиан")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneEnterTrade() = shoot("phone-15-enter-trade", Tab.SIGNALS, "Цена на входа") {
        scrollTo("h-active")
        compose.onAllNodesWithText("USD/JPY · 1", substring = true)[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Супертренд", substring = true)[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("✅ Влязох")[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Запиши")[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneTradeHistory() = shoot("phone-16-trade-history", Tab.SIGNALS, "печеливши 1") { scrollTo("hist") }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsAi() = shoot("phone-17-settings-ai", Tab.SETTINGS, "Ред на доставчиците") {
        page("AI")
        compose.onAllNodesWithText("Дневен лимит извън Groq и Gemini")[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsResults() = shoot("phone-18-settings-results", Tab.SETTINGS, "Официални статистики") {
        page("Резултати от новините")
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsFeeds() = shoot("phone-19-settings-feeds", Tab.SETTINGS, "Статистика Канада") {
        page("Заглавия")
        compose.onAllNodesWithText("Статистика Канада", substring = true)[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsKeys() = shoot("phone-20-settings-keys", Tab.SETTINGS, "Claude (Anthropic)") {
        page("Ключове")
        compose.onAllNodesWithText("Още AI", substring = true)[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Claude (Anthropic)")[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsPrices() = shoot("phone-21-settings-prices", Tab.SETTINGS, "Polygon / Massive") {
        page("Цени и графики")
        compose.onAllNodesWithText("Последните цени са от", substring = true)[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsCalendar() = shoot("phone-22-settings-calendar", Tab.SETTINGS, "Централни банки (вградени дати)") {
        page("Календар")
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneHelpDialog() = shoot("phone-23-help-calendar", Tab.SETTINGS, "С КОЕ СЕ ПРЕПОРЪЧВА И ЗАЩО", dialog = true) {
        page("Календар")
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Описание: Календар — източници"))[0].performScrollTo().performClick()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneHelpOanda() = shoot("phone-24-help-oanda", Tab.SETTINGS, "Manage API Access", dialog = true) {
        page("Цени и графики")
        compose.onAllNodes(androidx.compose.ui.test.hasContentDescription("Описание: OANDA (демо сметка)"))[0].performScrollTo().performClick()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCalendarNextWeek() = shoot("phone-25-calendar-next-week", Tab.NEWS, "Източник: Централни банки") {
        compose.onAllNodesWithText("Седмица")[0].performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("▶")[0].performClick()
    }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletCalendarWeek() = shoot("tablet-4-calendar-week", Tab.NEWS, "Тази седмица") {
        compose.onAllNodesWithText("Седмица")[0].performClick()
    }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletSignals() = shoot("tablet-1-signals", Tab.SIGNALS, "Активни сигнали")
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletNews() = shoot("tablet-2-news", Tab.NEWS, "Нови работни места")
}

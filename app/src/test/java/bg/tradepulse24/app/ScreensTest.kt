package bg.tradepulse24.app

import android.graphics.Bitmap
import androidx.activity.ComponentActivity
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import android.graphics.Canvas
import androidx.compose.ui.test.hasScrollToKeyAction
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onLast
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
import bg.tradepulse24.engine.MyTrade
import bg.tradepulse24.engine.Prop
import bg.tradepulse24.engine.PropAccount
import bg.tradepulse24.engine.PropFirms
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
        // Сигналът по USD/JPY в примера — от одобрена суинг комбинация (цените по-долу са за USD/JPY).
        val first = "lib_supertrend_ema-H4|USDJPY".also { check(it in catalog.approved) }.split('|')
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
        // Данни като от версия 4: сметката в Настройки, личен стоп в prop сметката, хартия без сметка — при пускане стават „Лична сметка“, „Моите правила“ и „На хартия“.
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
        val feedStatus = mapOf(
            "fxstreet" to bg.tradepulse24.engine.FeedStatus(true, now - 600, 25),
            "google" to bg.tradepulse24.engine.FeedStatus(false, now - 900, 0, "временно ограничен до ${bg.tradepulse24.engine.MarketTime.label(now + 6300, now)} — твърде много заявки (429). Другите източници работят.", now + 6300),
            "fed" to bg.tradepulse24.engine.FeedStatus(true, now - 600, 4),
        )
        writeAtomic(f.headlines, JSON.encodeToString(HeadlineState.serializer(), HeadlineState(headlines, now, feedStatus)))
        writeAtomic(f.cycle, JSON.encodeToString(CycleState.serializer(), CycleState(lastRun = now - 120, log = listOf(Announcement("a", "signal", now - 900, "Нов сигнал · XAU/USD", "покупка над 2650,5 · стоп 2640", "", false)))))
        writeAtomic(f.brief, JSON.encodeToString(Brief.serializer(), Brief("d", now - 3000, "Днес в 15:30 излизат данните за заетостта в САЩ. Златото е близо до рекорда.", "gpt-oss-120b")))
        // Моите сделки: отворена по пробива на Дончиан и две затворени.
        val mine = bg.tradepulse24.engine.MyTrades.open(signals[2], 1, 2641.5, 0.06, 2633.0, 2657.0, 2665.0, now - 2900, "USD", "по сигнала, малко по-късно")
        val done = bg.tradepulse24.engine.MyTrades.open(signals[3], -1, 0.6612, 0.5, 0.6640, 0.6560, null, now - 86000, "USD")
        var book = bg.tradepulse24.engine.TradeBook(open = listOf(mine))
        book = bg.tradepulse24.engine.MyTrades.close(bg.tradepulse24.engine.MyTrades.add(book, done), done.id, 0.6570, now - 4000, "tp1") { null }
        // Моите сметки: FTMO 100K (фаза 1) и The5ers 10K (финансирана), плюс една загубена — за честния баланс.
        val ftmo = Prop.create("acc-ftmo", "FTMO 100K", PropFirms.get("ftmo-2step"), 100_000.0, "USD", 1, now - 6 * 86400, 540.0, "", now - 6 * 86400).copy(stopLosses = 3, platform = "MT5")
        val t5 = Prop.create("acc-t5", "The5ers 10K", PropFirms.get("the5ers-hs-new"), 10_000.0, "USD", 0, now - 40 * 86400, 69.0, "", now - 20 * 86400)
            .copy(payouts = listOf(bg.tradepulse24.engine.PropPayout(now - 5 * 86400, 500.0, 400.0)), platform = "MT5")
        val lost = Prop.fail(Prop.create("acc-old", "The5ers 5K (стара)", PropFirms.get("the5ers-hs-new"), 5_000.0, "USD", 1, now - 90 * 86400, 35.0, "", now - 90 * 86400), now - 60 * 86400)
        f.saveAccounts(bg.tradepulse24.engine.AccountBook(listOf(ftmo, t5, lost)))
        fun acc(id: String, a: PropAccount, pair: String, dir: Int, entry: Double, stop: Double, lots: Double, opened: Long, closed: Long? = null, money: Double? = null) = MyTrade(
            id = id, signalId = "x-$id", strategy = "lib_ema_9_21-H1", strategyName = "EMA 9/21 пресичане", pair = pair, pairName = bg.tradepulse24.engine.Instruments.get(pair)!!.name,
            tf = "H1", tfLabel = "1 час", dir = dir, entry = entry, lots = lots, stop = stop, openedAt = opened, risk = kotlin.math.abs(entry - stop), currency = "USD",
            status = if (closed == null) "open" else "closed", exitPrice = closed?.let { entry }, closedAt = closed, exitReason = closed?.let { "manual" }, money = money, account = a.id, accountName = a.name)
        val d = 86400L
        val accountTrades = listOf(
            acc("f1", ftmo, "EURUSD", 1, 1.0790, 1.0760, 2.0, now - 4 * d - 3600, now - 4 * d, 1850.0),
            acc("f2", ftmo, "GBPUSD", -1, 1.2710, 1.2740, 1.5, now - 3 * d - 3600, now - 3 * d, -420.0),
            acc("f3", ftmo, "XAUUSD", 1, 2620.0, 2612.0, 0.8, now - 2 * d - 3600, now - 2 * d, 960.0),
            acc("f4", ftmo, "USDJPY", 1, 154.9, 154.5, 1.6, now - 3 * 3600, now - 2 * 3600, -650.0),
            acc("t1", t5, "EURUSD", 1, 1.0700, 1.0680, 0.3, now - 15 * d - 3600, now - 15 * d, 450.0),
            acc("t2", t5, "XAUUSD", 1, 2600.0, 2594.0, 0.1, now - 12 * d - 3600, now - 12 * d, 380.0),
            acc("t3", t5, "GBPUSD", -1, 1.2800, 1.2820, 0.25, now - 8 * d - 3600, now - 8 * d, 210.0),
            acc("t4", t5, "EURUSD", 1, 1.0760, 1.0740, 0.3, now - 3 * d - 3600, now - 3 * d, 320.0),
            acc("t5", t5, "USDJPY", -1, 155.2, 155.5, 0.2, now - d - 3600, now - d, -90.0),
        )
        val openOnAccounts = listOf(acc("f5", ftmo, "EURUSD", 1, 1.0820, 1.0790, 2.0, now - 3600))
        val paper = bg.tradepulse24.engine.MyTrades.open(signals[0], 1, 154.33, 0.5, 153.5, 155.9, 157.2, now - 3000, "USD").copy(paper = true)
        book = book.copy(open = book.open + openOnAccounts + paper, closed = book.closed + accountTrades)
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

    /** Промяна в настройките преди теста (след примерните данни). */
    private fun settings(change: (bg.tradepulse24.engine.Settings) -> bg.tradepulse24.engine.Settings) =
        bg.tradepulse24.engine.Settings.save(app.files.settings, change(app.files.settings()))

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
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStrategies() = shoot("phone-4-strategies", Tab.STRATEGIES, "Коя е по-вероятно да печели")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettings() = shoot("phone-5-settings", Tab.SETTINGS, "Цени и графики")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalDetail() = settings { it.copy(showDetails = true) }.let { shoot("phone-6-signal-detail", Tab.SIGNALS, "Примерни цели") {
        scrollTo("h-active")
        compose.onAllNodesWithText("USD/JPY · 1", substring = true)[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Супертренд + EMA · 4 часа")[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Примерни цели", substring = true)[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsUpdates() = shoot("phone-7-settings-updates", Tab.SETTINGS, "Изтегли и инсталирай") {
        page("Обновления")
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
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneMyTrades() = shoot("phone-14-my-trades", Tab.SIGNALS, "По сигнал: Пробив на Дончиан") { scrollTo("h-mine") }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneEnterTrade() = shoot("phone-15-enter-trade", Tab.SIGNALS, "Цена на входа") {
        scrollTo("h-active")
        compose.onAllNodesWithText("USD/JPY · 1", substring = true)[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Супертренд + EMA · 4 часа")[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("✅ Влязох")[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Запиши")[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneTradeHistory() = shoot("phone-16-trade-history", Tab.SIGNALS, "сделки · печеливши") { scrollTo("hist") }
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
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAccounts() = shoot("phone-27-accounts", Tab.ACCOUNTS, "До дневния ти стоп")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAccountFunded() = shoot("phone-28-account-funded", Tab.ACCOUNTS, "Път към скалиране") { scrollTo("a-acc-t5") }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAccountRules() = shoot("phone-29-account-rules", Tab.ACCOUNTS, "Дневна загуба") {
        compose.onAllNodesWithText("📋 Правила")[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Максимална загуба")[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneRulesHelp() = shoot("phone-30-rules-help", Tab.ACCOUNTS, "ПРИМЕР", dialog = true) {
        compose.onAllNodesWithText("📋 Правила")[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Дневна загуба")[0].performScrollTo(); compose.waitForIdle()
        // „?“ на същия ред като „Дневна загуба“ (по височина), а не първият в картата.
        val label = compose.onAllNodesWithText("Дневна загуба")[0].fetchSemanticsNode().boundsInRoot
        val help = hasText("?") and androidx.compose.ui.test.hasClickAction()
        val i = compose.onAllNodes(help).fetchSemanticsNodes().indexOfFirst { kotlin.math.abs(it.boundsInRoot.center.y - label.center.y) < label.height }
        compose.onAllNodes(help)[i].performClick()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAccountsBottom() = shoot("phone-31-honest-balance", Tab.ACCOUNTS, "Честен баланс") { scrollTo("honest") }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAddAccount() = shoot("phone-32-add-account", Tab.ACCOUNTS, "Нова prop сметка") {
        compose.onAllNodesWithText("＋ Добави")[0].performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("The5%ers")[0].performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Етап")[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneEnterAccounts() = shoot("phone-33-enter-accounts", Tab.SIGNALS, "Предложено") {
        scrollTo("h-active")
        compose.onAllNodesWithText("USD/JPY · 1", substring = true)[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Супертренд + EMA · 4 часа")[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("✅ Влязох")[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("The5ers 10K").onLast().performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Предложено", substring = true)[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalLots() = settings { it.copy(showDetails = true) }.let { shoot("phone-34-signal-lots", Tab.SIGNALS, "Лот по сметки") {
        scrollTo("h-active")
        compose.onAllNodesWithText("USD/JPY · 1", substring = true)[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Супертренд + EMA · 4 часа")[0].performClick()
        compose.waitForIdle()
        compose.onAllNodes(hasScrollToKeyAction())[0].performScrollToNode(hasText("Пулс: обясни"))
        compose.waitForIdle()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStatus() = shoot("phone-35-status", Tab.SETTINGS, "временно ограничен до") {
        page("Състояние"); compose.onAllNodesWithText("Google News е неофициален", substring = true)[0].performScrollTo()
    }
    // ——— Версия 5 ———
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneFirstSteps() = shoot("phone-36-first-steps", Tab.SIGNALS, "Първи стъпки")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneVerdict() = settings { it.copy(rulesChosen = true, newsGuardMinutes = 0) }.let {
        shoot("phone-37-verdict", Tab.SIGNALS, "лота сега") { scrollTo("h-active") }
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneMyRules() = shoot("phone-38-my-rules", Tab.ACCOUNTS, "Спри след губещи сделки за деня") {
        compose.onAllNodesWithText("Промени")[0].performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Риск на сделка")[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phonePath() = shoot("phone-39-path", Tab.ACCOUNTS, "По правилата") {
        scrollTo("path")
        compose.onAllNodesWithText("Резултати")[0].performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("По правилата")[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phonePaperAccount() = shoot("phone-40-paper-account", Tab.ACCOUNTS, "На хартия — без истински пари") {
        compose.onAllNodes(hasScrollToKeyAction())[0].performScrollToNode(hasText("На хартия — без истински пари", substring = true))
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAddPaper() = shoot("phone-41-add-paper", Tab.ACCOUNTS, "Нова сметка на хартия") {
        compose.onAllNodesWithText("＋ Добави")[0].performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("📝 На хартия")[0].performClick()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCompareHelp() = shoot("phone-42-compare-help", Tab.STRATEGIES, "Поправка за късмета", dialog = true) {
        compose.onAllNodes(hasText("?") and androidx.compose.ui.test.hasClickAction())[0].performClick()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStrategyCards() = shoot("phone-43-strategy-cards", Tab.STRATEGIES, "за плюс след 30 сделки") { scrollTo("filters") }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCompareMine() = settings { it.copy(tradeStyle = "swing", selected = setOf("lib_ha_trend-H4|XAUUSD", "lib_supertrend_ema-H4|USDJPY", "lib_bb_revert-H4|USDJPY")) }.let {
        shoot("phone-44-compare-mine", Tab.STRATEGIES, "Твоят избор")
    }
    // Версия 6: следене и затваряне в дневника, „Следвай стратегията“ / „Моите нива“, „колко може да спечели“.
    private fun v6Book() {
        val f = app.files
        val now = nowSeconds()
        val book = f.trades()
        val gold = book.open.first { it.pair == "XAUUSD" }
        // Взета половината на цел 1 (автоматично), стопът — на входа.
        val half = bg.tradepulse24.engine.MyTrades.partial(gold, 0.03, 2657.0, now - 1200, "tp1", { null }, auto = true)
            .copy(stop = gold.entry, follow = true, doneParts = listOf(0), alerts = listOf("done:tp1"))
        // Затворена от приложението: стопът и целта в една свещ — неясно.
        val auto = bg.tradepulse24.engine.MyTrades.open(f.run()!!.signals[1], 1, 2650.5, 0.05, 2640.0, 2671.0, null, now - 20000, "USD")
        var b = book.copy(open = book.open.map { if (it.id == gold.id) half else it })
        b = bg.tradepulse24.engine.MyTrades.close(bg.tradepulse24.engine.MyTrades.add(b, auto), auto.id, 2640.0, now - 1800, "sl", auto = true, unclear = true) { null }
        f.saveTrades(b)
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneTradeFollow() = v6Book().let { shoot("phone-45-trade-follow", Tab.SIGNALS, "Следвам стратегията") {
        scrollTo("h-mine")
        compose.onAllNodesWithText("Следвам стратегията", substring = true)[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneTradeHistoryFix() = v6Book().let { shoot("phone-46-history-fix", Tab.SIGNALS, "Върни отворена") {
        scrollTo("hist")
        compose.onAllNodesWithText("неясно", substring = true)[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Поправи изхода")[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Цена на изхода")[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneEnterMyLevels() = shoot("phone-47-enter-my-levels", Tab.SIGNALS, "Бърза цел") {
        scrollTo("h-active")
        compose.onAllNodesWithText("USD/JPY · 1", substring = true)[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Супертренд + EMA · 4 часа")[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("✅ Влязох")[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Моите нива")[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("2R")[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Бърза цел", substring = true)[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalPayoff() = shoot("phone-48-signal-payoff", Tab.SIGNALS, "печелят ~") {
        scrollTo("h-active")
        compose.onAllNodesWithText("USD/JPY · 1", substring = true)[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Супертренд + EMA · 4 часа")[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("печелят ~", substring = true)[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsAutoClose() = shoot("phone-49-settings-auto-close", Tab.SETTINGS, "Затваряй сделките от „Влязох“") {
        page("Известия")
        compose.onAllNodesWithText("Затваряй сделките", substring = true)[0].performScrollTo()
    }
    // Версия 6.1: от известието се вижда дали засяга моя сделка (💼) или е само сигнал (📡).
    private fun v61Log() {
        val f = app.files
        val now = nowSeconds()
        val gold = f.trades().open.first { it.pair == "XAUUSD" }
        val log = listOf(
            Announcement("trade:${gold.id}:stop:2641,5", "trade", now - 600, "💼 Твоята сделка · нов стоп за XAU/USD",
                "Стратегията премести стопа на 2641,5. Ти следиш твоите нива — твоят стоп остава 2633. Ако искаш като стратегията: „Стоп и цели“ → „Следвай стратегията“.",
                "", false, about = listOf(gold.id)),
            Announcement("sig:s1:stop:154", "signal", now - 900, "📡 Нов стоп · USD/JPY", "Стопът е преместен от 153,5 на 154 · Супертренд + EMA, 4 часа. Нямаш сделка по него — не правиш нищо.", "", false),
            Announcement("remind:e1", "event", now - 1200, "💼 След 20 мин · USD Нови работни места извън земеделието",
                "15:30 · прогноза 150K, предишна 120K\n💼 Твоята покупка XAU/USD: по-добри данни за USD — срещу нея, по-слаби — в нейна полза.\nОколо новината цената скача и стопът може да се изпълни по-лошо — не го мести по-близо.",
                "", false, about = listOf(gold.id)),
            Announcement("sig:s2:new", "signal", now - 1500, "💼 Нов сигнал · XAU/USD", "Sell Stop 2630, стоп 2641, цел 2610 · Parabolic SAR + EMA, 1 час. Внимание: срещу твоята покупка XAU/USD (Пробив на Дончиан).", "", false, about = listOf(gold.id)),
            Announcement("news:h1", "headline", now - 2400, "Важна новина · ЕЦБ", "ЕЦБ публикува доклад за финансовата стабилност", "", false),
        )
        writeAtomic(f.cycle, JSON.encodeToString(CycleState.serializer(), CycleState(lastRun = now - 120, log = log)))
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneLogMine() = v61Log().let { shoot("phone-50-log-mine", Tab.SIGNALS, "засяга твоя сделка") {
        scrollTo("h-log")
        compose.onAllNodesWithText("💼 Моите сделки")[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("💼 Моите сделки")[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCardLast() = v61Log().let { shoot("phone-51-card-last", Tab.SIGNALS, "🔔") {
        scrollTo("h-mine")
        compose.onAllNodesWithText("🔔", substring = true)[0].performScrollTo()
    } }
    // Версия 6.2: „＋ Добави сделка“ — сделка без сигнал (отворена сам).
    private fun chip(text: String) { compose.onAllNodes(hasClickAction() and hasText(text))[0].performScrollTo().performClick(); compose.waitForIdle() }
    private fun type(label: String, value: String) { compose.onAllNodes(hasSetTextAction() and hasText(label))[0].performScrollTo().performTextInput(value); compose.waitForIdle() }
    private fun addGold() {
        compose.onAllNodesWithText("＋ Добави сделка")[0].performScrollTo().performClick(); compose.waitForIdle()
        chip("XAU/USD"); chip("Купих")
        type("Стоп", "2636")
        compose.onAllNodesWithText("2R")[0].performScrollTo().performClick(); compose.waitForIdle()
        type("Лотове", "0,05")
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAddTrade() = shoot("phone-52-add-trade", Tab.SIGNALS, "＋ Сделка без сигнал · XAU/USD") {
        addGold()
        compose.onAllNodesWithText("Бърза цел", substring = true)[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAddTradeAccounts() = shoot("phone-53-add-trade-accounts", Tab.SIGNALS, "Записва се само в телефона") {
        addGold()
        compose.onAllNodesWithText("Записва се само в телефона", substring = true)[0].performScrollTo()
    }
    /** Сделката без сигнал в FTMO; връща ключа на картата ѝ. */
    private fun v62Book(): String {
        val f = app.files
        val now = nowSeconds()
        val ftmo = f.accounts().accounts.first { it.id == "acc-ftmo" }
        val t = bg.tradepulse24.engine.MyTrades.manual(bg.tradepulse24.engine.MyTrades.manualGroup("EURUSD", now - 5400), "EURUSD", -1, 1.0880, 0.5, 1.0910, 1.0820, null,
            now - 7200, now - 5400, "USD", "отскок от съпротивата", ftmo)
        f.saveTrades(bg.tradepulse24.engine.MyTrades.add(f.trades(), t))
        return "m-" + t.id
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneManualCard() = v62Book().let { key -> shoot("phone-54-manual-card", Tab.SIGNALS, "Без сигнал · записана на ръка") {
        scrollTo(key)
        compose.onAllNodesWithText("📝 отскок от съпротивата", substring = true)[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAccountTrade() = shoot("phone-55-account-trade", Tab.ACCOUNTS, "＋ Сделка без сигнал · EUR/USD") {
        compose.onAllNodesWithText("＋ Сделка")[0].performScrollTo().performClick(); compose.waitForIdle()
        chip("EUR/USD"); chip("Продадох")
        type("Стоп", "1.0880")
        compose.onAllNodes(hasSetTextAction() and hasText("Лотове"))[0].performScrollTo()
    }
    // Версия 6.3: „шанс сега“ (целта преди стопа по разстоянието) и колко мести новината.
    private fun v63Moves() {
        val f = app.files
        val now = nowSeconds()
        val moves = listOf(
            bg.tradepulse24.engine.Chance.NewsMove("XAUUSD", "USD", 14, 9.0, 21.0, 3.0, now - 50 * 86400L),
            bg.tradepulse24.engine.Chance.NewsMove("USDJPY", "USD", 14, 0.35, 0.82, 0.09, now - 50 * 86400L))
        writeAtomic(f.cycle, JSON.encodeToString(CycleState.serializer(), f.cycleState().copy(lastRun = now - 120, moves = moves, movesAt = now - 600)))
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneChanceCard() = v63Moves().let { shoot("phone-56-chance-card", Tab.SIGNALS, "преди стопа") {
        scrollTo("h-mine")
        compose.onAllNodesWithText("размах", substring = true)[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneChanceHelp() = v63Moves().let { shoot("phone-57-chance-help", Tab.SIGNALS, "до стопа ÷", dialog = true) {
        scrollTo("h-mine")
        compose.onAllNodesWithText("преди стопа", substring = true)[0].performScrollTo()
        compose.onAllNodesWithText("?")[0].performClick(); compose.waitForIdle()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalNewsMove() = v63Moves().let { shoot("phone-58-signal-news-move", Tab.SIGNALS, "размах") {
        scrollTo("h-active")
        compose.onAllNodesWithText("USD/JPY · 1", substring = true)[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Супертренд + EMA · 4 часа")[0].performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("размах", substring = true).onLast().performScrollTo()
    } }
    // Версия 6.4: лотът по риска — „🧮 Колко лота?“, как е сметнат, при новина и без цена.
    private fun calcGold() {
        compose.onAllNodesWithText("🧮 Колко лота?")[0].performScrollTo().performClick(); compose.waitForIdle()
        chip("XAU/USD"); chip("Купувам")
        type("Стоп", "2636")
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneLotCalc() = settings { it.copy(newsGuardMinutes = 0) }.let {
        shoot("phone-59-lot-calc", Tab.SIGNALS, "от сметката") {
            calcGold()
            compose.onAllNodesWithText("от сметката", substring = true)[0].performScrollTo()
        }
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneLotCalcNews() = shoot("phone-60-lot-calc-news", Tab.SIGNALS, "След новината: Купи") {
        calcGold()
        compose.onAllNodesWithText("След новината: Купи", substring = true)[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneLotCalcHelp() = settings { it.copy(newsGuardMinutes = 0) }.let {
        shoot("phone-61-lot-help", Tab.SIGNALS, "Лот = риск в пари", dialog = true) {
            calcGold()
            compose.onAllNodesWithText("от сметката", substring = true)[0].performScrollTo()
            compose.onAllNodesWithText("?")[0].performClick(); compose.waitForIdle()
        }
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneLotCalcRecord() = settings { it.copy(newsGuardMinutes = 0) }.let {
        shoot("phone-62-lot-calc-record", Tab.SIGNALS, "Предложено") {
            calcGold()
            compose.onAllNodesWithText("✅ Влязох — запиши")[0].performScrollTo().performClick(); compose.waitForIdle()
            compose.onAllNodesWithText("Предложено", substring = true)[0].performScrollTo()
        }
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalLotWhy() = settings { it.copy(newsGuardMinutes = 0) }.let {
        shoot("phone-63-signal-lot-why", Tab.SIGNALS, "Лотът по риска") {
            scrollTo("h-active")
            compose.onAllNodesWithText("USD/JPY · 1", substring = true)[0].performClick()
            compose.waitForIdle()
            compose.onAllNodesWithText("Супертренд + EMA · 4 часа")[0].performClick()
            compose.waitForIdle()
            compose.onAllNodesWithText("Лотът по риска", substring = true)[0].performScrollTo()
        }
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalNoPrice() {
        val f = app.files
        // Без цена за златото: чакащият сигнал (без сделка по него) казва лота по своя вход и стоп.
        f.store.saveState(f.store.state().let { it.copy(quotes = it.quotes - "XAUUSD") })
        shoot("phone-64-signal-no-price", Tab.SIGNALS, "Лот по нивата на сигнала") {
            scrollTo("g-XAUUSD")
            compose.onAllNodesWithText("Лот по нивата на сигнала", substring = true)[0].performScrollTo()
        }
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAccountCalc() = settings { it.copy(newsGuardMinutes = 0) }.let {
        shoot("phone-65-account-calc", Tab.ACCOUNTS, "Продай") {
            compose.onAllNodesWithText("🧮 Лот")[0].performScrollTo().performClick(); compose.waitForIdle()
            chip("EUR/USD"); chip("Продавам")
            type("Стоп", "1.0880")
            compose.onAllNodesWithText("от сметката", substring = true)[0].performScrollTo()
        }
    }
    /** Версия 6.5: всички валутни двойки — EUR/CHF и кръстосаните, среброто. */
    private fun chfQuotes() {
        val f = app.files
        val now = nowSeconds()
        f.store.saveState(f.store.state().let { it.copy(quotes = it.quotes + mapOf(
            "EURCHF" to bg.tradepulse24.engine.Quote(0.9400, now - 300, "tiingo"), "USDCHF" to bg.tradepulse24.engine.Quote(0.8050, now - 300, "tiingo"))) })
    }
    private fun morePairs(button: String) {
        compose.onAllNodesWithText(button)[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Още 22", substring = true)[0].performScrollTo().performClick(); compose.waitForIdle()
        chip("EUR/CHF")
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneMorePairs() = shoot("phone-66-more-pairs", Tab.SIGNALS, "EUR/CHF е без сигнали") {
        morePairs("＋ Добави сделка")
        chip("Купих")
        compose.onAllNodesWithText("По-малко", substring = true)[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCalcEurChf() = settings { it.copy(newsGuardMinutes = 0) }.let {
        chfQuotes()
        shoot("phone-67-calc-eurchf", Tab.SIGNALS, "Продай 0,") {
            morePairs("🧮 Колко лота?")
            chip("Продавам")
            type("Стоп", "0.9425")
            compose.onAllNodesWithText("Цел 1 (по желание)", substring = true)[0].performScrollTo()
        }
    }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletStrategies() = shoot("tablet-6-strategies", Tab.STRATEGIES, "Препоръката, от най-вероятната")
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletAccounts() = shoot("tablet-5-accounts", Tab.ACCOUNTS, "Моите правила")
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletSignals() = shoot("tablet-1-signals", Tab.SIGNALS, "Активни сигнали") { scrollTo("h-active") }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletNews() = shoot("tablet-2-news", Tab.NEWS, "Нови работни места")
}

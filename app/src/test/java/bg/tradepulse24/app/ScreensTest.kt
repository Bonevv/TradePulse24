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
import bg.tradepulse24.engine.Manage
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
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

/** Сряда 9.12.2026, 13:10 UTC (15:10 по София). */
private const val FIXED = 1_796_821_800L

/** Управлението на примерните сигнали — както го описва двигателят (FX.manageOf) за тези стратегии. */
private val LINE_ST = Manage(stop = "line", lineBuy = "линията на Supertrend(10, 3)", lineSell = "линията на Supertrend(10, 3)", parts = listOf(listOf(1.0, null)),
    exitsBuy = listOf("Supertrend(10, 3) обърне надолу"), exitsSell = listOf("Supertrend(10, 3) обърне нагоре"), maxBars = 500, bar = "4 часа")
private val SAR_D1 = Manage(parts = listOf(listOf(1.0, null)), exitsBuy = listOf("Параболата (SAR) обърне надолу"), exitsSell = listOf("Параболата (SAR) обърне нагоре"),
    maxBars = 200, bar = "1 ден")
private val ROLE_H1 = Manage(parts = listOf(listOf(1.0, null)), exitsBuy = listOf("свещ затвори от другата страна на EMA 20"),
    exitsSell = listOf("свещ затвори от другата страна на EMA 20"), closeAt = 22 * 60, maxBars = 20, bar = "1 час")

/** Рисува всички екрани с примерни данни и записва картинки в build/screens — за преглед без телефон. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35])
class ScreensTest {
    @get:Rule val compose = createAndroidComposeRule<ComponentActivity>()
    private val app get() = ApplicationProvider.getApplicationContext<TradePulseApp>()

    @Before fun sample() {
        // Сряда 9 декември 2026, 15:10 по София: пазарът е отворен, не е петък — снимките не зависят от това кога вървят тестовете.
        AppClock.fixed = FIXED
        // Батерията вече е без ограничение (молбата има своя снимка) — иначе е над всяка карта.
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, true)
        // Точните будилници са разрешени (USE_EXACT_ALARM от Android 13 нагоре се дава при инсталиране).
        org.robolectric.shadows.ShadowAlarmManager.setCanScheduleExactAlarms(true)
        val now = nowSeconds()
        val f = app.files
        val catalog = app.catalog
        // Сигналът по USD/JPY в примера — от одобрена суинг комбинация (цените по-долу са за USD/JPY).
        val first = "lib_supertrend_ema-H4|USDJPY".also { check(it in catalog.approved) }.split('|')
        val signals = listOf(
            Signal("s1", first[0], "Супертренд + EMA", first[1], "USD/JPY", "H4", "4 часа", "swing", "open", signalTime = now - 7200, orders = emptyList(),
                why = "Цената затвори над Супертренда, а EMA 200 сочи нагоре.", dir = 1, fillPrice = 154.321, fillTime = now - 3600, stop = 153.5, stop0 = 153.5,
                exitRules = listOf("Стоп: линията на Supertrend, която следва цената.", "Изход, когато Supertrend обърне посоката."), manage = LINE_ST),
            Signal("s2", "lib_psar_ema-H1", "Parabolic SAR + EMA", "XAUUSD", "XAU/USD", "H1", "1 час", "day", "pending", signalTime = now - 900, validUntil = now + 3 * 3600,
                orders = listOf(Order(1, "stop", 2650.5, 2640.0, 2671.0, 2690.0), Order(-1, "stop", 2630.0, 2641.0, 2610.0, 2590.0)), why = "Две поръчки около диапазона.",
                manage = Manage(stop = "tp1", afterFirst = true, parts = listOf(listOf(0.5, null), listOf(0.5, null)), closeAt = 23 * 60, maxBars = 14, bar = "1 час")),
            Signal("s4", "lib_donchian-H1", "Пробив на Дончиан", "XAUUSD", "XAU/USD", "H1", "1 час", "day", "open", signalTime = now - 5400,
                why = "Пробив на 20-часовия връх.", dir = 1, fillPrice = 2641.0, fillTime = now - 3000, stop = 2633.0, stop0 = 2633.0, tp1 = 2657.0, tp2 = 2665.0,
                manage = Manage(stop = "line", lineBuy = "долната граница на канала на Дончиан (10)", lineSell = "горната граница на канала на Дончиан (10)",
                    parts = listOf(listOf(0.5, 2.0), listOf(0.5, 3.0)), closeAt = 23 * 60, maxBars = 14, bar = "1 час")),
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
        forwardSample(now)
    }

    /**
     * Проверката „от теста насам“ ~6 седмици след края на теста: две препоръчани вече потвърдени, другите още се проверяват,
     * предварителна по пътя към препоръката (22/30) и една ясно по-слаба след теста. В препоръката са същите комбинации
     * (редът им се мени — по очаквания резултат на месец с новите сделки).
     */
    private fun forwardSample(now: Long) {
        val catalog = app.catalog
        val start = bg.tradepulse24.engine.Forward.start(catalog.dataEnd)
        fun combo(key: String, n: Int, avg: Double): Pair<String, bg.tradepulse24.engine.FwdCombo> {
            val step = (now - 4 * 3600 - start) / n
            // Средно точно avg (при стрес): ±1R около него, а при нечетен брой последната е точно avg.
            val trades = (0 until n).map { i ->
                val t = start + 3600 + i * step
                val s = avg + if (n % 2 == 1 && i == n - 1) 0.0 else if (i % 2 == 0) 1.0 else -1.0
                bg.tradepulse24.engine.FwdTrade(t, t + 5400, if (i % 3 == 0) -1 else 1, s + 0.05, s)
            }
            return key to bg.tradepulse24.engine.FwdCombo(trades, now - 4 * 3600, catalog.entry(key.substringBefore('|'))!!.version)
        }
        val combos = mapOf(
            combo("lib_chandelier-H1|USDJPY", 34, 0.15), combo("lib_ema_9_21-H1|USDJPY", 25, -0.1), combo("lib_psar_ema-H1|XAUUSD", 32, 0.1),
            combo("research_kama-H4|XAUUSD", 13, 0.3), combo("lib_psar_ema-H4|XAUUSD", 7, -0.4), combo("st_kumo-H1|XAUUSD", 8, 0.2),
            combo("lib_ha_trend-H4|XAUUSD", 22, 0.25), combo("lib_macd_signal-H1|XAUUSD", 29, -1.0),
        )
        val before = catalog.recommended()
        bg.tradepulse24.engine.Forward.save(app.files.forward, bg.tradepulse24.engine.ForwardBook(catalog.dataEnd, combos, passAt = now - 3 * 3600,
            doneAt = now - 3 * 3600 + 600, announced = mapOf("all" to before)))
        check(app.catalog.recommended().toSet() == before.toSet()) { "примерът не мени кои са препоръчаните" }
        check(app.catalog.forwardState("lib_macd_signal-H1|XAUUSD") == bg.tradepulse24.engine.Forward.State.WEAKER)
    }

    @After fun clock() { AppClock.fixed = null }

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

    /** Частта на „Сигнали“: „Сега“, „Моите“ или „История“. */
    private fun seg(label: String) { compose.onAllNodesWithText(label)[0].performClick(); compose.waitForIdle() }

    /**
     * Бутонът text в картата с ключ key: картата отива най-горе в списъка и се натиска най-горният такъв бутон в него
     * (само поставените на екрана — списъкът държи и подготвени редове извън него).
     */
    private fun press(key: String, text: String) {
        scrollTo(key)
        val list = compose.onAllNodes(hasScrollToKeyAction())[0].fetchSemanticsNode().boundsInRoot
        val nodes = compose.onAllNodesWithText(text).fetchSemanticsNodes()
        // Истинското място (не отрязаното от края на списъка): карта, която е почти изцяло над него, не се брои. Ако картата е по-висока
        // от екрана, бутонът ѝ е под края му — тогава най-горният под края (performScrollTo го показва).
        val placed = nodes.filter { it.layoutInfo.isPlaced && it.positionInRoot.y >= list.top - 1 }
        val id = (placed.filter { it.positionInRoot.y < list.bottom }.ifEmpty { placed }).minByOrNull { it.positionInRoot.y }?.id
            ?: error("$key: няма „$text“ на екрана")
        // По номера на елемента, не по поредния номер: списъкът може да подготви още редове между двете търсения.
        compose.onNode(androidx.compose.ui.test.SemanticsMatcher("id $id") { it.id == id }).performScrollTo().performClick()
        compose.waitForIdle()
    }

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
        // Снимката — преди проверката, за да се види какво е на екрана и когато текстът липсва.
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
        assertTrue("$name: липсва „$expect“", compose.onAllNodesWithText(expect, substring = true).fetchSemanticsNodes().isNotEmpty())
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignals() = v7().let { shoot("phone-1-signals", Tab.SIGNALS, "Кой е най-добър сега") }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneNews() = shoot("phone-2-news", Tab.NEWS, "Нови работни места")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAsk() = shoot("phone-3-ask", Tab.ASK, "докладът за заетостта")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStrategies() = shoot("phone-4-strategies", Tab.SETTINGS, "Коя е по-вероятно да печели") { page("Стратегии") }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettings() = shoot("phone-5-settings", Tab.SETTINGS, "Цени и графики")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalDetail() = v7().let { shoot("phone-6-signal-why", Tab.SIGNALS, "Шансът:") {
        press("su-v2", "Защо?")
        compose.onAllNodesWithText("Шансът:", substring = true)[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsUpdates() = shoot("phone-7-settings-updates", Tab.SETTINGS, "Изтегли и инсталирай") {
        page("Обновления")
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneNewsImpact() = shoot("phone-8-news-impact", Tab.NEWS, "Твой сигнал USD/JPY")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalNewsWait() = shoot("phone-9-signal-news", Tab.SIGNALS, "Изчакай — след") { scrollTo("h-wait") }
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
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneMyTrades() = shoot("phone-14-my-trades", Tab.SIGNALS, "Премести стопа на входа") { seg("Моите") }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneEnterTrade() = v7().let { shoot("phone-15-enter-trade", Tab.SIGNALS, "Цена на входа") {
        press("su-v1", "✅ Влязох")
        compose.onAllNodesWithText("Цена на входа")[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneTradeHistory() = shoot("phone-16-trade-history", Tab.SIGNALS, "сделки · печеливши") { seg("История"); scrollTo("hist") }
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
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneEnterAccounts() = v7().let { shoot("phone-33-enter-accounts", Tab.SIGNALS, "Предложено") {
        press("su-v1", "✅ Влязох")
        compose.onAllNodesWithText("The5ers 10K").onLast().performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Предложено", substring = true)[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalLots() = v7().let { shoot("phone-34-signal-lots", Tab.SIGNALS, "Лот по сметки") {
        press("su-v1", "Защо?")
        compose.onAllNodes(hasScrollToKeyAction())[0].performScrollToNode(hasText("Пулс: обясни", substring = true))
        compose.waitForIdle()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStatus() = shoot("phone-35-status", Tab.SETTINGS, "временно ограничен до") {
        page("Състояние"); compose.onAllNodesWithText("Google News е неофициален", substring = true)[0].performScrollTo()
    }
    // ——— Версия 5 ———
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneFirstSteps() = shoot("phone-36-first-steps", Tab.SIGNALS, "Първи стъпки")
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneVerdict() = v7().let { shoot("phone-37-verdict", Tab.SIGNALS, "лота сега") { scrollTo("su-v1") } }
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
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCompareHelp() = shoot("phone-42-compare-help", Tab.SETTINGS, "Поправка за късмета", dialog = true) {
        page("Стратегии")
        compose.onAllNodes(hasText("?") and androidx.compose.ui.test.hasClickAction())[0].performClick()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStrategyCards() = shoot("phone-43-strategy-cards", Tab.SETTINGS, "предварителна · 22/30") { page("Стратегии"); scrollTo("filters") }

    /** Проверката „от теста насам“ в картите: ясно по-слабата след теста и защо не е в препоръката. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStrategyForward() =
        shoot("phone-86-strategy-forward", Tab.SETTINGS, "по-слаба след теста") { page("Стратегии"); scrollTo("lib_macd_signal-H1|XAUUSD") }

    /** Редът на проверката и препоръката с „🔭“ под всяка — до сбора на месец най-долу. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStrategiesForwardLine() =
        shoot("phone-87-strategies-forward", Tab.SETTINGS, "Провери сега") {
            page("Стратегии"); compose.onAllNodesWithText("Общо ≈", substring = true)[0].performScrollTo(); compose.waitForIdle()
        }

    /** „?“ до „Провери сега“ — какво е проверката „от теста насам“. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneForwardHelp() =
        shoot("phone-88-forward-help", Tab.SETTINGS, "чиста проверка", dialog = true) {
            page("Стратегии")
            compose.onAllNodes(hasText("?") and androidx.compose.ui.test.hasClickAction())[1].performClick()
        }

    // Версия 9: проверка назад, разходите при брокера и часовете, по-простата карта.

    /**
     * Проверката назад насред пътя: златото (от 2015 г.) и йената (от 2016 г.) са изтеглени и част от комбинациите им са сметнати;
     * другите инструменти още се теглят. Предварителната на злато (22 сделки след теста) получава 60 назад — и се потвърждава.
     */
    private fun backSample() {
        val catalog = app.catalog
        val files = app.files
        val pool = bg.tradepulse24.engine.Backward.pool(catalog, files.settings().selection(catalog))
        fun utc(y: Int, m: Int, d: Int) = java.time.LocalDate.of(y, m, d).atStartOfDay().toEpochSecond(java.time.ZoneOffset.UTC)
        val starts = mapOf("XAUUSD" to utc(2015, 1, 2), "USDJPY" to utc(2016, 3, 1))
        val pairs = pool.keys.associateWith { pair ->
            val until = bg.tradepulse24.engine.Backward.until(catalog, pair)!!
            if (pair in starts) bg.tradepulse24.engine.PastPair(until, starts[pair]!!, true, listOf("Twelve Data"))
            else bg.tradepulse24.engine.PastPair(until, utc(2021, 6, 1), false, listOf("Twelve Data"))
        }
        // Средно точно avg: по години около него (±0,08R), последната година — остатъкът.
        fun stats(key: String, n: Int, avg: Double): Pair<String, bg.tradepulse24.engine.BackStats> {
            val pair = key.substringAfter('|')
            val from = java.time.Instant.ofEpochSecond(starts[pair]!!).atZone(java.time.ZoneOffset.UTC).year
            val years = (from..2023).toList()
            val per = n / years.size
            val rows = ArrayList<List<Double>>()
            years.forEachIndexed { i, y ->
                val k = if (i == years.lastIndex) n - per * (years.size - 1) else per
                val sum = if (i == years.lastIndex) n * avg - rows.sumOf { it[2] } else k * (avg + if (i % 2 == 0) 0.08 else -0.08)
                rows += listOf(y.toDouble(), k.toDouble(), Math.round(sum * 100) / 100.0)
            }
            val sumS = rows.sumOf { it[2] }
            return key to bg.tradepulse24.engine.BackStats(n, sumS + n * 0.03, sumS, (n * 0.44).toInt(), starts[pair]!! + 5 * 86400,
                pairs[pair]!!.until - 3 * 86400, rows, catalog.entry(key.substringBefore('|'))!!.version)
        }
        val combos = mapOf(
            stats("lib_chandelier-H1|USDJPY", 262, 0.12), stats("lib_ema_9_21-H1|USDJPY", 301, 0.05),
            stats("lib_psar_ema-H1|XAUUSD", 384, -0.03), stats("lib_ha_trend-H4|XAUUSD", 60, 0.22),
        ).filterKeys { it.substringAfter('|') in pool && it.substringBefore('|') in pool[it.substringAfter('|')]!! }
        check(combos.size == 4) { "примерът назад е за комбинации от проверката" }
        bg.tradepulse24.engine.Backward.save(files.backward, bg.tradepulse24.engine.BackBook(catalog.dataEnd, pairs, combos))
    }

    /** „Моят брокер и часове“: по-скъпо злато (спред 6 + 7 $ комисиона) и търговия 9–18 ч. */
    private fun brokerSample() = settings {
        it.copy(broker = mapOf("XAUUSD" to bg.tradepulse24.engine.BrokerCost(6.0, 7.0), "EURUSD" to bg.tradepulse24.engine.BrokerCost(0.2, 7.0)),
            hours = bg.tradepulse24.engine.TradeHours(9, 18))
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneBroker() = brokerSample().let {
        shoot("phone-89-broker", Tab.SETTINGS, "в тези часове идват") { page("Моят брокер и часове") }
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneBrokerGold() = brokerSample().let {
        shoot("phone-95-broker-gold", Tab.SETTINGS, "се смята с 0,7 пипса повече") {
            page("Моят брокер и часове")
            compose.onAllNodesWithText("се смята с 0,7 пипса повече", substring = true)[0].performScrollTo(); compose.waitForIdle()
        }
    }

    /** Редовете под „Какво следиш“: разходите и часовете ми, общата проверка на следените, проверката след теста и назад. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStrategiesBack() = brokerSample().let { backSample(); shoot("phone-90-strategies-back", Tab.SETTINGS, "Назад, преди теста") {
        page("Стратегии"); compose.onAllNodesWithText("Провери сега")[0].performScrollTo(); compose.waitForIdle()
    } }

    /** „?“ до проверката назад. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneBackHelp() = backSample().let {
        shoot("phone-91-back-help", Tab.SETTINGS, "затова се показва реалното начало", dialog = true) {
            page("Стратегии")
            compose.onAllNodes(hasText("?") and androidx.compose.ui.test.hasClickAction())[2].performClick()
        }
    }

    /** Картата в 3 реда и отворена „Подробно“: предварителната, потвърдена от сделките назад и след теста. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStrategyDetail() = backSample().let {
        shoot("phone-92-strategy-detail", Tab.SETTINGS, "Потвърди се") {
            page("Стратегии"); press("lib_ha_trend-H4|XAUUSD", "Подробно ▾")
            compose.onAllNodesWithText("Назад, преди теста", substring = true).fetchSemanticsNodes().let { check(it.isNotEmpty()) { "картата не се отвори" } }
            compose.onAllNodesWithText("Потвърди се", substring = true)[0].performScrollTo(); compose.waitForIdle()
        }
    }

    /** Картите затворени: по 3 реда. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStrategyShort() =
        shoot("phone-93-strategy-short", Tab.SETTINGS, "Подробно ▾") { page("Стратегии"); scrollTo("lib_chandelier-H1|USDJPY") }

    /** AI: платените доставчици без ключ — под „Още…“. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAiMore() = shoot("phone-94-ai-more", Tab.SETTINGS, "доставчици — повечето платени") {
        page("AI")
        compose.onAllNodesWithText("доставчици — повечето платени", substring = true)[0].performScrollTo(); compose.waitForIdle()
    }

    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCompareMine() = settings { it.copy(tradeStyle = "swing", selected = setOf("lib_ha_trend-H4|XAUUSD", "lib_supertrend_ema-H4|USDJPY", "lib_bb_revert-H4|USDJPY")) }.let {
        shoot("phone-44-compare-mine", Tab.SETTINGS, "Твоят избор") { page("Стратегии") }
    }
    // Версия 6: следене и затваряне в дневника, „Следвай стратегията“ / „Моите нива“, „колко може да спечели“.
    private fun v6Book(): String {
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
        return "m-" + gold.id
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneTradeFollow() = v6Book().let { key -> shoot("phone-45-trade-follow", Tab.SIGNALS, "Следвам стратегията") {
        seg("Моите")
        press(key, "Още ▾")
        compose.onAllNodesWithText("Следвам стратегията", substring = true)[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneTradeHistoryFix() = v6Book().let { shoot("phone-46-history-fix", Tab.SIGNALS, "Върни отворена") {
        seg("История")
        scrollTo("hist")
        compose.onAllNodesWithText("неясно", substring = true)[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Поправи изхода")[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Цена на изхода")[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneEnterMyLevels() = v7().let { shoot("phone-47-enter-my-levels", Tab.SIGNALS, "Бърза цел") {
        press("su-v1", "✅ Влязох")
        compose.onAllNodesWithText("Моите нива")[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("2R")[0].performScrollTo().performClick()
        compose.waitForIdle()
        compose.onAllNodesWithText("Бърза цел", substring = true)[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalPayoff() = v7().let { shoot("phone-48-signal-payoff", Tab.SIGNALS, "печелят ~") {
        scrollTo("su-v1")
        compose.onAllNodesWithText("печелят ~", substring = true)[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSettingsAutoClose() = shoot("phone-49-settings-auto-close", Tab.SETTINGS, "Затваряй моите сделки") {
        page("Известия")
        compose.onAllNodesWithText("Затваряй моите сделки", substring = true)[0].performScrollTo()
    }
    // Версия 6.1: от известието се вижда дали засяга моя сделка (💼) или е само сигнал (📡).
    private fun v61Log(): String {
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
        return "m-" + gold.id
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneLogMine() = v61Log().let { shoot("phone-50-log-mine", Tab.SIGNALS, "засяга твоя сделка") {
        seg("История")
        scrollTo("h-log")
        compose.onAllNodesWithText("💼 Моите сделки")[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("💼 Моите сделки")[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCardLast() = v61Log().let { key -> shoot("phone-51-card-last", Tab.SIGNALS, "🔔") {
        seg("Моите")
        press(key, "Още ▾")
        compose.onAllNodesWithText("🔔", substring = true)[0].performScrollTo()
    } }
    // Версия 6.2: „＋ Добави сделка“ — сделка без сигнал (отворена сам).
    private fun chip(text: String) { compose.onAllNodes(hasClickAction() and hasText(text))[0].performScrollTo().performClick(); compose.waitForIdle() }
    private fun type(label: String, value: String) { compose.onAllNodes(hasSetTextAction() and hasText(label))[0].performScrollTo().performTextInput(value); compose.waitForIdle() }
    private fun addGold() {
        seg("Моите")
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
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneManualCard() = v62Book().let { key -> shoot("phone-54-manual-card", Tab.SIGNALS, "📝 отскок от съпротивата") {
        seg("Моите")
        press(key, "Още ▾")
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
        seg("Моите")
        press(goldKey(), "Още ▾")
        compose.onAllNodesWithText("размах", substring = true)[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneChanceHelp() = v63Moves().let { shoot("phone-57-chance-help", Tab.SIGNALS, "до стопа ÷", dialog = true) {
        seg("Моите")
        press(goldKey(), "Още ▾")
        compose.onAllNodesWithText("преди стопа", substring = true)[0].performScrollTo()
        compose.onAllNodesWithText("?")[0].performClick(); compose.waitForIdle()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalNewsMove() = v63Moves().let { shoot("phone-58-signal-news-move", Tab.SIGNALS, "Обикновено мести") {
        scrollTo("su-s2")
        compose.onAllNodesWithText("Обикновено мести", substring = true)[0].performScrollTo()
    } }
    // Версия 6.4: лотът по риска — „🧮 Колко лота?“, как е сметнат, при новина и без цена.
    private fun calcGold() {
        seg("Моите")
        compose.onAllNodesWithText("🧮 Колко лота?")[0].performScrollTo().performClick(); compose.waitForIdle()
        chip("XAU/USD"); chip("Купувам")
        type("Стоп", "2636")
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneLotCalc() = settings { it.copy(newsGuardMinutes = 0) }.let {
        shoot("phone-59-lot-calc", Tab.SIGNALS, "1 пипс =") {
            calcGold()
            compose.onAllNodesWithText("1 пипс =", substring = true)[0].performScrollTo()
        }
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneLotCalcNews() = shoot("phone-60-lot-calc-news", Tab.SIGNALS, "След новината: Купи") {
        calcGold()
        compose.onAllNodesWithText("След новината: Купи", substring = true)[0].performScrollTo()
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneLotCalcHelp() = settings { it.copy(newsGuardMinutes = 0) }.let {
        shoot("phone-61-lot-help", Tab.SIGNALS, "Лот = риск в пари", dialog = true) {
            calcGold()
            compose.onAllNodesWithText("1 пипс =", substring = true)[0].performScrollTo()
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
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalLotWhy() = v7().let {
        shoot("phone-63-signal-lot-why", Tab.SIGNALS, "дневният стоп −") {
            press("su-v1", "Защо?")
            compose.onAllNodesWithText("дневният стоп −", substring = true)[0].performScrollTo()
        }
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSignalNoPrice() {
        val f = app.files
        // Без цена за златото: чакащият сигнал (без сделка по него) казва лота по своя вход и стоп.
        f.store.saveState(f.store.state().let { it.copy(quotes = it.quotes - "XAUUSD") })
        shoot("phone-64-signal-no-price", Tab.SIGNALS, "Лот по нивата на сигнала") {
            scrollTo("su-s2")
            compose.onAllNodesWithText("Лот по нивата на сигнала", substring = true)[0].performScrollTo()
        }
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneAccountCalc() = settings { it.copy(newsGuardMinutes = 0) }.let {
        shoot("phone-65-account-calc", Tab.ACCOUNTS, "Продай") {
            compose.onAllNodesWithText("🧮 Лот")[0].performScrollTo().performClick(); compose.waitForIdle()
            chip("EUR/USD"); chip("Продавам")
            type("Стоп", "1.0880")
            compose.onAllNodesWithText("1 пипс =", substring = true)[0].performScrollTo()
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
        seg("Моите")
        compose.onAllNodesWithText(button)[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("▾ Още:", substring = true)[0].performScrollTo().performClick(); compose.waitForIdle()
        chip("EUR/CHF")
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneMorePairs() = shoot("phone-66-more-pairs", Tab.SIGNALS, "Сигнали за EUR/CHF идват само от стратегия по нея") {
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
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletStrategies() = shoot("tablet-6-strategies", Tab.SETTINGS, "Препоръката — първо") { page("Стратегии") }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletAccounts() = shoot("tablet-5-accounts", Tab.ACCOUNTS, "Моите правила")
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletSignals() = v7().let { shoot("tablet-1-signals", Tab.SIGNALS, "Кой е най-добър сега") }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletNews() = shoot("tablet-2-news", Tab.NEWS, "Нови работни места")

    // ——— Версия 7: сигналите като напътствие ———
    /** Ключът на картата на моята сделка по златото (Пробив на Дончиан). */
    private fun goldKey() = "m-" + app.files.trades().open.first { it.pair == "XAUUSD" }.id

    /** Ключът на картата на сделката на хартия по USD/JPY. */
    private fun paperKey() = "m-" + app.files.trades().open.first { it.paper }.id

    /**
     * Двете поръчки по златото важат: стопът на продажбата е над цената (2649). В основния пример е 2641 — под цената 2646,2,
     * т.е. продажбата вече не важи и се казва „само Buy Stop“.
     */
    private fun bothGold() {
        val f = app.files
        val run = f.run()!!
        writeAtomic(f.signals, JSON.encodeToString(SignalRun.serializer(), run.copy(signals = run.signals.map { s ->
            if (s.id == "s2") s.copy(orders = s.orders.map { if (it.dir < 0) it.copy(stop = 2649.0) else it }) else s })))
    }

    /**
     * Повече сигнали за „Сега“: USD/CAD — влез сега (дневна), EUR/USD — сложи Buy Stop (суинг), XAU/USD — двете поръчки;
     * GBP/USD — изчакай (новина за паунда след 20 мин), AUD/USD — пропусни (късно). Докладът за заетостта в САЩ е след nfpMinutes.
     * Моите: поръчка Sell Stop по USD/CHF и сделката на хартия по USD/JPY, която чака „стоп и цел при брокера“.
     */
    private fun v7(nfpMinutes: Int = 150) {
        val f = app.files
        val now = nowSeconds()
        settings { it.copy(rulesChosen = true) }
        val old = f.run()!!
        val extra = listOf(
            Signal("v1", "graal-H1", "Светия Граал", "USDCAD", "USD/CAD", "H1", "1 час", "day", "open", signalTime = now - 1800,
                why = "Отскок от EMA 20 в посоката на тренда.", dir = 1, fillPrice = 1.3820, fillTime = now - 1500, stop = 1.3800, stop0 = 1.3800, tp1 = 1.3840, tp2 = 1.3860,
                exitRules = listOf("Стоп под дъното на свещта, която докосна EMA 20.", "Дневна — затваря до 23:00."),
                manage = Manage(stop = "tp1", afterFirst = true, parts = listOf(listOf(0.5, 1.0), listOf(0.5, 2.0)), closeAt = 23 * 60, maxBars = 14, bar = "1 час")),
            Signal("v2", "lib_psar_ema-D1", "Парабола + 200 EMA", "EURUSD", "EUR/USD", "D1", "1 ден", "swing", "pending", signalTime = now - 3600, validUntil = now + 20 * 3600,
                orders = listOf(Order(1, "stop", 1.0868, 1.0826, null, null)), why = "Параболата обърна нагоре над 200 EMA — купува при пробив на върха.",
                exitRules = listOf("Стоп: 1.5 × ATR(14) от входа.", "Без цел — изход, когато параболата обърне."), manage = SAR_D1),
            Signal("v3", "book_role_reversal-H1", "Role Reversal · пробив и ретест", "GBPUSD", "GBP/USD", "H1", "1 час", "day", "open", signalTime = now - 2700,
                why = "Пробив и ретест на 1,2700.", dir = 1, fillPrice = 1.2704, fillTime = now - 2400, stop = 1.2684, stop0 = 1.2684,
                exitRules = listOf("Изход при затваряне под EMA 20 или след 20 свещи.", "Дневният H1 вариант затваря до 22:00."), manage = ROLE_H1),
            Signal("v4", "lib_triple_supertrend-H4", "Тройно Supertrend", "AUDUSD", "AUD/USD", "H4", "4 часа", "swing", "open", signalTime = now - 4 * 3600,
                why = "И трите Supertrend обърнаха надолу.", dir = -1, fillPrice = 0.6540, fillTime = now - 4 * 3600 + 600, stop = 0.6570, stop0 = 0.6570,
                manage = Manage(parts = listOf(listOf(1.0, null)), exitsBuy = listOf("Supertrend(10, 1) обърне надолу"), exitsSell = listOf("Supertrend(10, 1) обърне нагоре"),
                    maxBars = 500, bar = "4 часа")),
            Signal("v5", "day_v3_rev_book_role_reversal-H1", "Role Reversal · пробив и ретест · преработка · дневен лимит", "USDCHF", "USD/CHF", "H1", "1 час", "day", "pending",
                signalTime = now - 1200, validUntil = now + 3 * 3600, orders = listOf(Order(-1, "stop", 0.8030, 0.8052, null, null)), why = "Пробив надолу и ретест.", manage = ROLE_H1),
        )
        writeAtomic(f.signals, JSON.encodeToString(SignalRun.serializer(), old.copy(signals = old.signals + extra)))
        f.store.saveState(f.store.state().let { it.copy(quotes = it.quotes + mapOf(
            "USDCAD" to bg.tradepulse24.engine.Quote(1.3822, now - 300, "tiingo"), "GBPUSD" to bg.tradepulse24.engine.Quote(1.2707, now - 300, "tiingo"),
            "AUDUSD" to bg.tradepulse24.engine.Quote(0.6515, now - 300, "tiingo"), "USDCHF" to bg.tradepulse24.engine.Quote(0.8050, now - 300, "tiingo"))) })
        // Докладът за заетостта — след nfpMinutes; новина за паунда — след 20 мин.
        val cal = f.calendar()
        val events = cal.events.map { if (it.id == "e1") it.copy(time = now + nfpMinutes * 60L) else it } +
            CalendarEvent("e7", now + 1200, "GBP", "BOE Gov Bailey Speaks", "high", titleBg = "Говори управителят на Английската банка")
        writeAtomic(f.calendar, JSON.encodeToString(CalendarState.serializer(), cal.copy(events = events)))
        fun move(pair: String, cur: String, typical: Double) = bg.tradepulse24.engine.Chance.NewsMove(pair, cur, 14, typical, typical * 2.3, typical / 3, now - 50 * 86400L)
        val moves = listOf(move("XAUUSD", "USD", 9.0), move("USDJPY", "USD", 0.35), move("EURUSD", "USD", 0.0018), move("USDCAD", "USD", 0.0016), move("GBPUSD", "GBP", 0.0015))
        writeAtomic(f.cycle, JSON.encodeToString(CycleState.serializer(), f.cycleState().copy(moves = moves, movesAt = now - 600)))
        // Моите: без сделката по EUR/USD в FTMO; на хартия по USD/JPY — първата стъпка след „Влязох“; поръчка Sell Stop по USD/CHF.
        val book = f.trades()
        val order = bg.tradepulse24.engine.MyTrades.place(extra[4], -1, "stop", 0.8030, 0.2, 0.8052, 0.7998, null, now - 900, "USD")
        f.saveTrades(bg.tradepulse24.engine.MyTrades.addOrder(book.copy(open = book.open.filter { it.id != "f5" }
            .map { if (it.paper) it.copy(todo = listOf(bg.tradepulse24.engine.MyTrades.TODO_LEVELS)) else it }), order))
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneOrderForm() = v7().let { shoot("phone-68-order-form", Tab.SIGNALS, "Вид: Buy Stop") {
        press("su-v2", "✅ Сложих поръчката")
        compose.onAllNodesWithText("Вид: Buy Stop")[0].performScrollTo()
    } }
    /** Двете поръчки: всяка със свой лот по своя стоп — както в „СЕГА“ (Buy Stop 0,02, Sell Stop 0,01). */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneOcoForm() = v7().also { bothGold() }.let { shoot("phone-69-oco-form", Tab.SIGNALS, "Предложено 0,01 лота") {
        press("su-s2", "✅ Сложих поръчката")
        compose.onAllNodesWithText("Запиши двете", substring = true)[0].performScrollTo()
        assertTrue(compose.onAllNodesWithText("Предложено 0,02 лота", substring = true).fetchSemanticsNodes().isNotEmpty())
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneOrderCard() = v7().let { shoot("phone-70-order-card", Tab.SIGNALS, "Чака цената") { seg("Моите") } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneOrderNews() = v7(nfpMinutes = 25).let { shoot("phone-71-order-news", Tab.SIGNALS, "по-сигурно изтрий поръчката") { seg("Моите") } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneTradeTodo() = v7().let { shoot("phone-72-trade-todo", Tab.SIGNALS, "Сложи при брокера стоп") {
        seg("Моите")
        scrollTo(paperKey())
        compose.onAllNodesWithText("✅ Направих го")[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneEnterNews() = v7().let { shoot("phone-73-enter-news", Tab.SIGNALS, "Внимание: новина по пътя на сделката") {
        press("su-v1", "✅ Влязох")
        compose.onAllNodesWithText("Внимание: новина по пътя на сделката", substring = true)[0].performScrollTo()
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneSkip() = v7().let { shoot("phone-74-skip", Tab.SIGNALS, "Късно") {
        scrollTo("h-skip")
        compose.onAllNodesWithText("Покажи защо")[0].performClick(); compose.waitForIdle()
        scrollTo("su-v4")
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneWaitNews() = v7().let { shoot("phone-75-wait-news", Tab.SIGNALS, "новина за GBP") { scrollTo("h-wait") } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneBest() = v7().let { shoot("phone-76-best", Tab.SIGNALS, "Ако влизаш само в една сделка") { scrollTo("best") } }
    @Test @Config(qualifiers = "w1280dp-h800dp-land-mdpi") fun tabletMine() = v7().let { shoot("tablet-7-mine", Tab.SIGNALS, "Чака цената") { seg("Моите") } }
    /** От двете поръчки по златото важи само Buy Stop: цената (2646,2) мина стопа на продажбата (2641). */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneOneOfTwo() = v7().let { shoot("phone-77-one-of-two", Tab.SIGNALS, "✖ Sell Stop 2630 — не: цената мина стопа ѝ (2641)") {
        scrollTo("su-s2")
    } }
    /** „Защо?“: накъде мести новината (заетостта в САЩ) при по-добри и по-слаби данни — срещу покупката на EUR/USD или в нейна полза. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneWhyNews() = v7().let {
        shoot("phone-78-why-news", Tab.SIGNALS, "📰 По-добри данни за USD → EUR/USD ↓ — срещу покупката; по-слаби данни — в нейна полза.") {
            press("su-v2", "Защо?")
            compose.onAllNodesWithText("📰 По-добри данни за USD", substring = true)[0].performScrollTo()
        }
    }

    // Версия 7.1: смесен режим — стопът следва стратегията (само към по-малък риск), целите са мои.
    /** „✅ Влязох“ по USD/CAD: „Стоп по стратегията · мои цели“ и бърза цел 2R — стопът е на стратегията (полето е заключено), целта е моя. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneEnterMixed() = v7().let { shoot("phone-79-enter-mixed", Tab.SIGNALS, "Стопът следва стратегията, но само към по-малък риск") {
        press("su-v1", "✅ Влязох")
        chip("Стоп по стратегията · мои цели")
        compose.onAllNodesWithText("2R")[0].performScrollTo().performClick(); compose.waitForIdle()
        compose.onAllNodesWithText("Бърза цел", substring = true)[0].performScrollTo()
    } }

    /**
     * Сделката по златото в смесен режим: моите цели 2652 и 2668, а стратегията (пробивът на Дончиан) вдигна стопа от 2633 на 2638 —
     * в дневника вече е преместен, а „СЕГА“ казва да го преместиш и при брокера.
     */
    private fun mixedGold(): String {
        val f = app.files
        val run = f.run()!!
        writeAtomic(f.signals, JSON.encodeToString(SignalRun.serializer(), run.copy(signals = run.signals.map { if (it.id == "s4") it.copy(stop = 2638.0) else it })))
        // Докладът за заетостта — след 2,5 ч. (след 10 мин указанието в „СЕГА“ щеше да е за новината).
        val cal = f.calendar()
        writeAtomic(f.calendar, JSON.encodeToString(CalendarState.serializer(), cal.copy(events = cal.events.map { if (it.id == "e1") it.copy(time = nowSeconds() + 150 * 60L) else it })))
        val book = f.trades()
        val gold = book.open.first { it.pair == "XAUUSD" }
        f.saveTrades(book.copy(open = book.open.map {
            if (it.id == gold.id) it.copy(stopFollow = true, stop = 2638.0, modelStop = 2638.0, tp1 = 2652.0, tp2 = 2668.0, todo = listOf(bg.tradepulse24.engine.MyTrades.TODO_STOP)) else it
        }))
        return "m-" + gold.id
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneTradeMixed() = mixedGold().let { key -> shoot("phone-80-trade-mixed", Tab.SIGNALS, "Стопът следва стратегията (само към по-малък риск)") {
        seg("Моите")
        press(key, "Още ▾")
        compose.onAllNodesWithText("🧭 Стопът следва стратегията", substring = true)[0].performScrollTo()
        assertTrue(compose.onAllNodesWithText("Премести стопа на 2638", substring = true).fetchSemanticsNodes().isNotEmpty())
    } }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneEditMixed() = mixedGold().let { key -> shoot("phone-81-edit-mixed", Tab.SIGNALS, "Стопът сега: 2638.") {
        seg("Моите")
        press(key, "Стоп и цели")
        compose.onAllNodesWithText("Лотове (поправка)")[0].performScrollTo()
    } }

    // Версия 7.1: индексите и петролът — с договора от брокера; цената е само от OANDA, сделката не се затваря от приложението.
    private fun us30Quote() {
        val f = app.files
        f.store.saveState(f.store.state().let { it.copy(quotes = it.quotes + ("US30" to bg.tradepulse24.engine.Quote(44_180.5, nowSeconds() - 300, "OANDA"))) })
    }
    /** „🧮 Колко лота?“ за US30: договор 1 (1 лот = 1 $ на пункт), стоп 100 пункта под цената. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCalcIndex() = settings { it.copy(newsGuardMinutes = 0) }.let {
        us30Quote()
        shoot("phone-82-calc-us30", Tab.SIGNALS, "1 лот = 1") {
            seg("Моите")
            compose.onAllNodesWithText("🧮 Колко лота?")[0].performScrollTo().performClick(); compose.waitForIdle()
            compose.onAllNodesWithText("▾ Още:", substring = true)[0].performScrollTo().performClick(); compose.waitForIdle()
            chip("US30")
            type("Размер на договора (Contract size)", "1")
            chip("Купувам")
            type("Стоп", "44080")
            // Под договора: лотът, сметнат с него.
            compose.onAllNodes(hasSetTextAction() and hasText("Цел 1 (по желание)"))[0].performScrollTo(); compose.waitForIdle()
        }
        // 24 $ до дневния стоп / 100,5 пункта × 1 $ на пункт → 0,23 лота (надолу), в пунктове, не в пипсове.
        assertTrue(compose.onAllNodesWithText("Купи 0,23 лота", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText("стоп 100,5 пункта · 1 пункт = 0,23", substring = true).fetchSemanticsNodes().isNotEmpty())
    }
    /** „🧮 Колко лота?“ за WTI: договор 1000 барела (1 лот = 10 $ на пипс от 0,01), стоп 35 пипса над цената. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCalcOil() = settings { it.copy(newsGuardMinutes = 0) }.let {
        val f = app.files
        f.store.saveState(f.store.state().let { it.copy(quotes = it.quotes + ("USOIL" to bg.tradepulse24.engine.Quote(68.452, nowSeconds() - 300, "OANDA"))) })
        shoot("phone-84-calc-wti", Tab.SIGNALS, "1000 барела = 10") {
            seg("Моите")
            compose.onAllNodesWithText("🧮 Колко лота?")[0].performScrollTo().performClick(); compose.waitForIdle()
            compose.onAllNodesWithText("▾ Още:", substring = true)[0].performScrollTo().performClick(); compose.waitForIdle()
            chip("WTI")
            type("Размер на договора (Contract size)", "1000")
            chip("Продавам")
            type("Стоп", "68.802")
            compose.onAllNodes(hasSetTextAction() and hasText("Цел 1 (по желание)"))[0].performScrollTo(); compose.waitForIdle()
        }
        // До 24 $ (дневният стоп) / (35 пипса × 10 $ на лот) → 0,06 лота, в пипсове от 0,01.
        assertTrue(compose.onAllNodesWithText("Продай 0,06 лота", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText("стоп 35 пипса · 1 пипс = 0,6", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText("Петрол WTI е без сигнали", substring = true).fetchSemanticsNodes().isNotEmpty())
    }
    /** Отворена US30 (договор 1, 0,5 лота): новината за USD след малко — посоката за индекса е „неясна“, а сделката не се затваря сама. */
    private fun us30Trade(): String {
        us30Quote()
        val f = app.files
        val now = nowSeconds()
        val t = bg.tradepulse24.engine.MyTrades.manual(bg.tradepulse24.engine.MyTrades.manualGroup("US30", now - 5400), "US30", 1, 44_100.0, 0.5, 44_000.0, 44_300.0, null,
            now - 5400, now - 5400, "USD", account = f.accounts().main, spec = bg.tradepulse24.engine.ContractSpec(1.0, "USD"))
        f.saveTrades(f.trades().let { it.copy(open = listOf(t) + it.open) })
        return "m-" + t.id
    }
    /** „Стоп и цели“ на US30, записана без договор: предлага се запомненият за инструмента (1 лот = 1 $ на пункт). */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneEditIndexContract() {
        us30Quote()
        val f = app.files
        val now = nowSeconds()
        val t = bg.tradepulse24.engine.MyTrades.manual(bg.tradepulse24.engine.MyTrades.manualGroup("US30", now - 5400), "US30", 1, 44_100.0, 0.5, 44_000.0, 44_300.0, null,
            now - 5400, now - 5400, "USD", account = f.accounts().main)
        assertTrue(t.spec == null)
        f.saveTrades(f.trades().let { it.copy(open = listOf(t) + it.open) })
        settings { it.copy(contracts = mapOf("US30" to bg.tradepulse24.engine.ContractSpec(1.0, "USD"))) }
        shoot("phone-85-edit-us30", Tab.SIGNALS, "1 лот = 1") {
            seg("Моите")
            press("m-" + t.id, "Стоп и цели")
            compose.onAllNodesWithText("1 лот = 1", substring = true)[0].performScrollTo(); compose.waitForIdle()
        }
        // Сделката с индекс не се затваря сама — и подсказката на режима го казва.
        assertTrue(compose.onAllNodesWithText("Не я затварям сам — при брокера цената е малко различна", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText("Затварям в дневника при твоя стоп", substring = true).fetchSemanticsNodes().isEmpty())
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneTradeIndex() = us30Trade().let { key -> shoot("phone-83-trade-us30", Tab.SIGNALS, "посоката за US30 е неясна") {
        seg("Моите")
        press(key, "Още ▾")
        compose.onAllNodesWithText("не я затварям сам", substring = true)[0].performScrollTo()
    } }

    // Версия 10: как се управлява сделката — стопът (фиксиран или кога и къде се мести), целите (фиксирани и къде), изходът и часът.
    /** Новият сигнал по USD/CAD (Светия Граал): Цел 1 при +1R — половината и стопът на входа, Цел 2 при +2R, затваря до 23:00. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneManageSignal() = v7().let { shoot("phone-96-manage-signal", Tab.SIGNALS, "След Цел 1 — на входа (1,382)") {
        scrollTo("su-v1")
        compose.onAllNodesWithText("След Цел 1 — на входа (1,382)", substring = true)[0].performScrollTo()
        assertTrue(compose.onAllNodesWithText("Цел 1 1,384 (+1R) — затвори половината и премести стопа на входа.", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText("Ако още е отворена — затвори до 23:00 (по София).", substring = true).fetchSemanticsNodes().isNotEmpty())
    } }
    /** Role Reversal по GBP/USD: стопът е фиксиран, без цел — изход по правило, до 22:00; 💡 — „стоп на входа при +1R“ в теста е по-лошо. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneManageFixed() = v7().let { shoot("phone-97-manage-fixed", Tab.SIGNALS, "Стоп на входа при +1R (1,2724)? В теста — по-лошо") {
        scrollTo("su-v3")
        compose.onAllNodesWithText("Стоп на входа при +1R (1,2724)?", substring = true)[0].performScrollTo()
        assertTrue(compose.onAllNodesWithText("Стоп 1,2684 — фиксиран: стратегията не го мести, не го мести и ти.", substring = true).fetchSemanticsNodes().isNotEmpty())
        assertTrue(compose.onAllNodesWithText("Без фиксирана цел — не слагай цел при брокера: изходът е по правилото долу.", substring = true).fetchSemanticsNodes().isNotEmpty())
    } }
    /**
     * Сделката по златото, следвана по стратегията: стопът следва долната граница на канала и стратегията вече го вдигна (2633 → 2638),
     * целите са фиксирани (+2R и +3R), затваря до 23:00.
     */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneManageTrade() = mixedGold().let { key ->
        val f = app.files
        f.saveTrades(f.trades().let { b -> b.copy(open = b.open.map {
            if ("m-" + it.id == key) it.copy(follow = true, stopFollow = false, tp1 = 2657.0, tp2 = 2665.0, todo = emptyList()) else it }) })
        shoot("phone-98-manage-trade", Tab.SIGNALS, "Сега стопът е 2638 (при стопа загубата е −0,38R вместо −1R).") {
            seg("Моите")
            press(key, "Още ▾")
            compose.onAllNodesWithText("🧭 Как я управлява стратегията", substring = true)[0].performScrollTo()
        }
    }
    /** Препоръката като портфейл: „Парабола + 200 EMA“ (4 ч.) по златото не влиза — седмичният ѝ резултат в теста върви с KAMA. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phonePortfolio() = shoot("phone-99-portfolio", Tab.SETTINGS, "двете са по-скоро един залог") {
        page("Стратегии"); scrollTo("lib_psar_ema-H4|XAUUSD")
    }
    /** Кръстосаната двойка GBP/JPY — сметната от GBP/USD × USD/JPY; минава с трите възможни свещи, но шансът ѝ е под прага за препоръка. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneCrossCard() = shoot("phone-100-cross", Tab.SETTINGS, "Кръстосана двойка: цените ѝ са сметнати от GBP/USD × USD/JPY") {
        page("Стратегии"); press("lib_psar_adx-D1|GBPJPY", "Подробно ▾")
        compose.onAllNodesWithText("Кръстосана двойка: цените ѝ са сметнати", substring = true)[0].performScrollTo(); compose.waitForIdle()
    }

    // ——— Версия 11 ———
    /** Android още пести батерията за приложението: молбата „Без ограничение на батерията“ в „Сега“. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneBattery() {
        org.robolectric.Shadows.shadowOf(app.getSystemService(android.os.PowerManager::class.java)).setIgnoringBatteryOptimizations(app.packageName, false)
        shoot("phone-101-battery", Tab.SIGNALS, "Без ограничение на батерията")
    }
    /** „Състояние“: проверката точно след всяка свещ и колко след затварянето са идвали сигналите (последните 40 свещи). */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneStatusLags() {
        val f = app.files
        val now = nowSeconds()
        val last = now - now % 900
        val lags = (0 until 40).map { i -> listOf(last - (39 - i) * 900L, when { i == 17 -> 420L; i % 9 == 0 -> 230L; else -> 80L + (i * 7) % 35 }) }
        f.store.saveState(f.store.state().copy(lags = lags, covered = last, attempt = last + 80))
        shoot("phone-102-status-lags", Tab.SETTINGS, "сама точно след всяка 15-минутна свещ") {
            page("Състояние"); compose.onAllNodesWithText("Закъснение на сигналите", substring = true)[0].performScrollTo()
        }
    }
    /** „Стратегии“: рискът на препоръчаните заедно по сделките им в теста — спад, най-лош ден, серия, отворени наведнъж. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneRisk() = shoot("phone-103-risk", Tab.SETTINGS, "Рискът на следените заедно") {
        page("Стратегии"); scrollTo("risk")
    }
    /** Долната част: без най-добрия 1% от сделките, разумният риск срещу лимитите на FTMO и как е вървял наборът, когато USD/JPY е падал. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneRiskAdvice() = shoot("phone-104-risk-advice", Tab.SETTINGS, "Разумен риск на сделка") {
        page("Стратегии"); scrollTo("risk")
        compose.onAllNodesWithText("Бъдещият спад може да е по-голям", substring = true)[0].performScrollTo(); compose.waitForIdle()
    }
    /** Сделката по златото е с вход 2641,5, а стратегията влезе на 2641: нивата от плана и спрямо моя вход (📍). */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneMyEntry() = mixedGold().let { key ->
        val f = app.files
        f.saveTrades(f.trades().let { b -> b.copy(open = b.open.map {
            if ("m-" + it.id == key) it.copy(follow = true, stopFollow = false, tp1 = 2657.0, tp2 = 2665.0, todo = emptyList()) else it }) })
        shoot("phone-105-my-entry", Tab.SIGNALS, "Твоят вход 2641,5 е с 5 п. по-лош от входа на стратегията (2641)") {
            seg("Моите")
            press(key, "Още ▾")
            compose.onAllNodesWithText("+1R за теб е при", substring = true)[0].performScrollTo()
        }
    }
    /** „📝 На хартия“ в „Стратегии“: защо на EUR/USD и GBP/USD няма препоръчани и бутонът за най-близките до одобрение. */
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phonePaperPanel() = shoot("phone-106-paper", Tab.SETTINGS, "На хартия: по 2 дневни на EUR/") {
        page("Стратегии"); scrollTo("paper")
    }
    /** Четири на хартия от 2 седмици: записаните им сделки и сигналите им в „Сега“ — отделно, без лот и без „Влязох“. */
    private fun paperSample(): List<String> {
        val f = app.files
        val now = nowSeconds()
        val keys = bg.tradepulse24.engine.Paper.suggest(app.catalog, listOf("EURUSD", "GBPUSD"), 2, emptyList(), "day")
        val since = now - 14 * 86400
        settings { it.copy(paper = keys.associateWith { since }) }
        val rs = listOf(1.4, -1.0, -1.0, 2.1, -1.0, 0.6, -1.0, 1.8, -1.0)
        bg.tradepulse24.engine.Paper.save(f.paper, bg.tradepulse24.engine.PaperBook(rs.mapIndexed { i, r ->
            val k = keys[i % keys.size]
            val t = since + 3600 + i * 30_000L
            bg.tradepulse24.engine.PaperTrade("p$i", k, k.substringAfter('|'), if (i % 2 == 0) 1 else -1, t, t + 900, t + 9000, r)
        }))
        val e = keys.first { it.endsWith("EURUSD") }
        val g = keys.first { it.endsWith("GBPUSD") }
        fun name(k: String) = app.catalog.entry(k.substringBefore('|'))!!.name
        writeAtomic(f.paperSignals, JSON.encodeToString(SignalRun.serializer(), SignalRun(now, signals = listOf(
            Signal("pp1", e.substringBefore('|'), name(e), "EURUSD", "EUR/USD", "H1", "1 час", "day", "pending", signalTime = now - 900, validUntil = now + 4 * 3600,
                orders = listOf(Order(1, "stop", 1.0866, 1.0841, 1.0916))),
            Signal("pp2", g.substringBefore('|'), name(g), "GBPUSD", "GBP/USD", "H1", "1 час", "day", "open", signalTime = now - 4000, dir = -1, fillPrice = 1.2702,
                fillTime = now - 3500, stop = 1.2731, stop0 = 1.2731),
        ))))
        return keys
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phonePaperFollowing() = paperSample().let {
        shoot("phone-107-paper-following", Tab.SETTINGS, "Общо на хартия: 9 сделки") { page("Стратегии"); scrollTo("paper") }
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phonePaperSignals() = paperSample().let {
        shoot("phone-108-paper-signals", Tab.SIGNALS, "НА ХАРТИЯ") { scrollTo("h-paper") }
    }

    /**
     * Версия 11: лотът — колко, от какъв риск и защо е по-малък. Като при сметка 5000 $ с риск 1% на сделка: отвореното злато (−51 $ до стопа)
     * и загуба −18 $ днес оставят до дневния стоп −1,5% (75 $) само 6 $ — затова лотът е 0,03, а не 0,3.
     */
    private fun lotCut() {
        v7()
        val f = app.files
        val now = nowSeconds()
        bg.tradepulse24.engine.Migrate.run(f, now)
        val book = f.accounts()
        val me = book.accounts.first { it.kind == "personal" }
        // Рискът 1% е зададен на сметката; началото ѝ — преди загубата днес (по-старите затворени сделки не са в баланса ѝ).
        f.saveAccounts(book.copy(accounts = book.accounts.map { if (it.id == me.id) it.copy(riskPct = 1.0, stageStart = now - 3000) else it }))
        val loss = MyTrade(id = "l1", signalId = "x-l1", strategy = "lib_ema_9_21-H1", strategyName = "EMA 9/21 пресичане", pair = "EURUSD", pairName = "EUR/USD",
            tf = "H1", tfLabel = "1 час", dir = 1, entry = 1.0850, lots = 0.06, stop = 1.0820, openedAt = now - 5400, risk = 0.003, currency = "USD",
            status = "closed", exitPrice = 1.0820, closedAt = now - 1800, exitReason = "stop", money = -18.0, r = -1.0, account = me.id, accountName = me.name)
        f.saveTrades(f.trades().let { it.copy(closed = it.closed + loss) })
    }
    @Test @Config(qualifiers = "w411dp-h891dp-xxhdpi") fun phoneLotCut() = lotCut().let {
        // Картата на EUR/USD отгоре: указанието, нивата, 📐 и защо лотът е 0,01 (✂, ↓, ℹ).
        shoot("phone-109-lot-cut", Tab.SIGNALS, "Причината — дневният ти стоп −1,5%") { scrollTo("su-v2") }
    }
}

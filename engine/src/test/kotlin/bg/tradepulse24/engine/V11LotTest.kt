package bg.tradepulse24.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime

/**
 * Версия 11: лотът — винаги колко, от какъв риск и защо е по-малък. Случаят от сметка 5000 $ с риск 1% на сделка: USD/JPY 0,02 лота,
 * защото дневният стоп −1,5% от „Начинаещ“ е почти изпълнен от отвореното злато и загубата от днес. Всяко намаление се казва с числата.
 */
class V11LotTest {
    private fun at(dt: String): Long = LocalDateTime.parse(dt).atZone(MarketTime.SOFIA).toEpochSecond()
    private val now = at("2026-12-09T15:00")
    private fun q(vararg p: Pair<String, Double>) = p.associate { it.first to Quote(it.second, now) }
    /** Сумите са с неделим интервал — за сравнение с обикновен. */
    private fun plain(s: String) = s.replace('\u00A0', ' ')
    private fun plain(l: List<String>) = l.map { plain(it) }
    private val quotes = q("USDJPY" to 156.50, "XAUUSD" to 2650.0, "EURUSD" to 1.1)

    /** Лична сметка 5000 $ с риск 1% на сделка, зададен на самата сметка (правилата са „Начинаещ“ — 0,5%). */
    private fun account(risk: Double? = 1.0, since: Long = now - 7 * 86_400) =
        Prop.create("p", "Лична", null, 5_000.0, "USD", 0, since, 0.0, "", since).copy(riskPct = risk)
    /** Отворено злато: 0,05 лота, стоп 100 пипса → −50 $ при стопа (1% от 5000 $). */
    private val gold = MyTrade(id = "g", signalId = "sg", strategy = "x", strategyName = "X", pair = "XAUUSD", pairName = "XAU/USD", dir = 1, entry = 2650.0,
        lots = 0.05, stop = 2640.0, openedAt = now - 3600, risk = 10.0, account = "p")
    private fun loss(money: Double, closed: Long = now - 5400) = MyTrade(id = "c$money$closed", signalId = "sc$closed", strategy = "x", strategyName = "X",
        pair = "EURUSD", pairName = "EUR/USD", dir = 1, entry = 1.1, lots = 0.04, stop = 1.095, openedAt = closed - 1800, risk = 0.005, status = "closed",
        closedAt = closed, exitReason = "manual", money = money, r = money / 50, account = "p")
    private val book = TradeBook(open = listOf(gold), closed = listOf(loss(-18.0)))
    private fun status(b: TradeBook = book, a: PropAccount = account()) = Prop.status(a, b, quotes, now, MyRules.BEGINNER)
    /** Продажба на USD/JPY от 156,50 със стоп 43 пипса (156,93). */
    private fun guard(st: PropStatus, stop: Double = 156.93, b: TradeBook = book) = Prop.guard(st, "USDJPY", -1, 156.50, stop, now, emptyList(), quotes, book = b)
    private val jpy = Signal("j", "lib_ema_9_21-H1", strategyName = "EMA 9/21", pair = "USDJPY", pairName = "USD/JPY", tf = "H1", status = "open",
        signalTime = now - 3600, dir = -1, fillPrice = 156.50, fillTime = now - 600, stop = 156.93, stop0 = 156.93, tp1 = 155.64)

    /** 0,02 лота при риск 1%: кое го е намалило, с какви числа и какво още е под риска на сделка. */
    @Test fun whyOnlyTwoHundredths() {
        val st = status()
        assertEquals(1.0, st.riskPct, 1e-9)
        val g = guard(st)
        assertEquals(0.02, g.lots, 1e-9)
        assertEquals(49.82, g.planned, 0.001)
        assertEquals(7.0, g.allowed, 0.001)
        // Най-строгият лимит: дневният стоп — 75 $ минус загубата днес и отвореното злато до стопа.
        assertEquals(listOf("Лотът е намален: рискът ти 1% е 49,82 $, а сега са позволени само 7 $. Причината — дневният ти стоп −1,5% (75 $): " +
            "днес затворени −18 $, отворените до стоповете −50 $ (XAU/USD −50 $) → остават 7 $."), plain(g.issues.filter { it.code == Prop.CUT }.map { it.text }))
        // По-слабите лимити под риска на сделка — за „Защо?“.
        assertEquals(listOf("Още един лимит — рискът в USD до 1,5% (74,73 $): ако USD поскъпне, отворените губят 50 $ (XAU/USD −50 $) → остават 24,73 $.",
            "Още един лимит — общият риск в отворени сделки до 2% (99,64 $): отворените рискуват 50 $ (XAU/USD −50 $) → остават 49,64 $."),
            plain(g.issues.filter { it.code == Prop.MORE }.map { it.text }))
        // На картата и в известието: колко и как е сметнат, причината, закръглянето и откъде е рискът 1%.
        assertEquals(listOf(
            "📐 Лична: 0,02 лота = риск 5,5 $ (0,11% от 4 982 $) · стоп 43 пипса · 1 пипс = 0,13 $",
            "✂ Лотът е намален: рискът ти 1% е 49,82 $, а сега са позволени само 7 $. Причината — дневният ти стоп −1,5% (75 $): " +
                "днес затворени −18 $, отворените до стоповете −50 $ (XAU/USD −50 $) → остават 7 $.",
            "↓ Закръглено надолу до 0,01 лота: 0,02 лота рискуват 5,5 $, а 0,03 — 8,24 $ (над позволените 7 $).",
            "ℹ Рискът 1% е зададен за сметката „Лична“ (Сметки → ⋯ → Още), а не от „Моите правила“ (0,5%)."), plain(Prop.lotLines(g, st)))
        assertEquals(2, Prop.lotMore(g).size)
        assertTrue(Prop.lotMore(g).all { it.startsWith("✂ Още един лимит — ") })
        assertEquals("Лотът е намален заради дневния ти стоп.", Prop.lotSpoken(g, st))
        // Без загубата днес и без златото — пълният риск: 49,82 → 50 $ при 5000 $, 0,18 лота при стоп 43 пипса.
        val free = guard(status(TradeBook()), b = TradeBook())
        assertEquals(0.18, free.lots, 1e-9)
        assertTrue(free.cuts.isEmpty())
        assertEquals("", Prop.lotSpoken(free, status(TradeBook())))
    }

    /** Картата, известието и гласът казват същото: лота, причината с числата и с една дума за гласа. */
    @Test fun theCardTheNotificationAndTheVoiceSayWhy() {
        val st = status()
        val v = SignalNews.verdict(jpy, now, Settings(), quotes, emptyList(), st, false, book)!!
        assertTrue(v.text, v.text.startsWith("✅ Продай 0,02 лота сега"))
        assertEquals(plain(Prop.lotLines(guard(st), st)), plain(v.lot))
        assertEquals(2, v.lotMore.size)
        assertTrue(v.spoken, v.spoken.startsWith("Продай 0,02 лота сега.") && v.spoken.endsWith(" Лотът е намален заради дневния ти стоп."))
        // Известието: под указанието — 📐 и ✂ с числата; гласът — причината с една дума.
        val (n, _) = SignalNews.build(emptyList(), listOf(jpy), now, Settings(), quotes, main = st, trades = book) { false }.single()
        val lines = plain(n.body).split("\n")
        assertTrue(n.body, lines[0].startsWith("✅ Продай 0,02 лота сега"))
        assertTrue(n.body, lines.contains("📐 Лична: 0,02 лота = риск 5,5 $ (0,11% от 4 982 $) · стоп 43 пипса · 1 пипс = 0,13 $"))
        assertTrue(n.body, lines.any { it.startsWith("✂ Лотът е намален: рискът ти 1% е 49,82 $, а сега са позволени само 7 $. Причината — дневният ти стоп") })
        assertFalse("по-слабите лимити — само в „Защо?“", n.body.contains("Още един лимит"))
        assertTrue(n.speech, n.speech.contains("Лотът е намален заради дневния ти стоп."))
        // Без сметка — без редове за лота.
        assertTrue(SignalNews.verdict(jpy, now, Settings(), quotes, emptyList(), null, false, book)!!.lot.isEmpty())
    }

    /** Няма място: „не“ казва причината и числата — на картата под указанието, в известието и с една дума на глас. */
    @Test fun noRoomSaysWhy() {
        val b = TradeBook(open = listOf(gold), closed = listOf(loss(-30.0)))
        val st = status(b)
        val g = guard(st, b = b)
        assertTrue(g.blocked)
        val no = g.issues.first { it.level == "stop" }
        assertEquals("room", no.code)
        assertEquals("Няма място за нова сделка. Причината — дневният ти стоп −1,5% (75 $): днес затворени −30 $, отворените до стоповете −50 $ (XAU/USD −50 $) " +
            "→ не остава нищо (−5 $).", plain(no.text))
        val v = SignalNews.verdict(jpy, now, Settings(), quotes, emptyList(), st, false, b)!!
        assertEquals("⛔ Няма място за нова сделка", v.text)
        assertTrue(v.detail, plain(v.detail).startsWith("Причината — дневният ти стоп −1,5% (75 $): днес затворени −30 $"))
        assertEquals("Няма място за нова сделка. Заради дневния ти стоп.", v.spoken)
        assertTrue(v.lot.isEmpty())
        // Сметка 100 $: дори 0,01 лота е над риска — казва се защо (без лимит — рискът и стопът).
        val tiny = Prop.status(Prop.create("t", "Малка", null, 100.0, "USD", 0, now - 86_400, 0.0, "", now - 86_400), TradeBook(), quotes, now, MyRules.BEGINNER)
        val small = Prop.guard(tiny, "USDJPY", -1, 156.50, 156.93, now, emptyList(), quotes, book = TradeBook()).issues.first { it.level == "stop" }
        assertEquals("small", small.code)
        assertEquals("Дори 0,01 лота рискува 2,75 $ — повече от позволените 0,5 $. Рискът ти е 0,5% от 100 $, а стопът е 43 пипса.", plain(small.text))
    }

    /** Далечен стоп: лотът е малък без никакъв лимит — само закръгляне надолу; откъде е рискът 1% не се казва (няма какво да обяснява). */
    @Test fun farStopIsOnlyRounding() {
        val st = status(TradeBook())
        val g = guard(st, stop = 159.50, b = TradeBook())
        assertEquals(0.02, g.lots, 1e-9)
        assertTrue(g.cuts.isEmpty())
        assertEquals(listOf("📐 Лична: 0,02 лота = риск 38,34 $ (0,77% от 5 000 $) · стоп 300 пипса · 1 пипс = 0,13 $",
            "↓ Закръглено надолу до 0,01 лота: 0,02 лота рискуват 38,34 $, а 0,03 — 57,51 $ (над позволените 50 $)."), plain(Prop.lotLines(g, st)))
        assertEquals("", Prop.lotSpoken(g, st))
    }

    /** Спад от върха: рискът наполовина — казва се защо и колко, и откъде е пълният риск. */
    @Test fun halfRiskAfterADrop() {
        val st = status(TradeBook(closed = listOf(loss(-300.0, now - 10 * 86_400))), account(since = now - 20 * 86_400))
        assertTrue(st.halved)
        assertEquals(0.5, st.riskPct, 1e-9); assertEquals(1.0, st.fullRiskPct, 1e-9)
        val g = guard(st, b = TradeBook())
        val lines = plain(Prop.lotLines(g, st))
        assertTrue(lines.toString(), lines.contains("½ Рискът е наполовина — 0,5% вместо 1%: сметката е 6% под върха си (5 000 $). " +
            "Правилото ти: при спад от 5% рискът е наполовина, докато спадът не стане до 2,5%."))
        assertTrue(lines.toString(), lines.any { it.startsWith("ℹ Рискът 1% е зададен за сметката „Лична“") })
        assertEquals("Рискът е наполовина заради спада на сметката.", Prop.lotSpoken(g, st))
    }

    /** Колко пълни сделки побират лимитите — при риск 1% дневният стоп 1,5% стига само за една пълна загуба. */
    @Test fun howManyFullTradesTheRulesHold() {
        assertEquals("При риск 1% на сделка: дневният стоп −1,5% стига за 1 пълна загуба, седмичният −4% — за 4 пълни загуби, " +
            "отворените сделки до 2% — 2 сделки наведнъж, една валута до 1,5% — 1 сделка. " +
            "Когато до някой лимит остава по-малко от риска на сделка, лотът се намалява до това, което остава.", Prop.capacity(1.0, MyRules.BEGINNER))
        assertTrue(Prop.capacity(0.5, MyRules.BEGINNER).startsWith("При риск 0,5% на сделка: дневният стоп −1,5% стига за 3 пълни загуби, седмичният −4% — за 8 пълни загуби, " +
            "отворените сделки до 2% — 4 сделки наведнъж, една валута до 1,5% — 3 сделки."))
        assertTrue(Prop.capacity(2.0, MyRules.BEGINNER).contains("дневният стоп −1,5% стига за по-малко от 1 пълна загуба"))
        assertEquals("", Prop.capacity(1.0, MyRules(dayLosses = 0, dayPct = 0.0, weekPct = 0.0, openPct = 0.0, currencyPct = 0.0)))
        // В „Моите правила“ (сгънати) — само когато някой лимит побира под 2: при 0,5% не, при 1% (дневният стоп — 1 загуба) да.
        assertEquals("", Prop.capacity(0.5, MyRules.BEGINNER, tight = true))
        assertEquals(Prop.capacity(1.0, MyRules.BEGINNER), Prop.capacity(1.0, MyRules.BEGINNER, tight = true))
        assertEquals("", Prop.capacity(1.0, MyRules.EXPERIENCED, tight = true))
    }

    /** Без текуща цена: „Лот по нивата на сигнала“ казва и какво го е намалило. */
    @Test fun lotByTheLevelsSaysTheCut() {
        val eur = Signal("e", "x-H1", strategyName = "X", pair = "EURUSD", pairName = "EUR/USD", tf = "H1", status = "pending", signalTime = now - 1800,
            orders = listOf(Order(1, "limit", entry = 1.1, stop = 1.095, tp1 = 1.11)))
        val text = plain(SignalNews.byLevels(eur, now, Settings(), quotes - "EURUSD", emptyList(), status(), book)!!)
        assertTrue(text, text.contains("): 0,01 лота за Лична · риск 5 $ (0,1% от 4 982 $) · стоп 50 пипса · 1 пипс = 0,1 $ · ✂ намален — дневният ти стоп −1,5% (75 $): " +
            "днес затворени −18 $, отворените до стоповете −50 $ (XAU/USD −50 $) → остават 7 $. Провери цената"))
    }
}

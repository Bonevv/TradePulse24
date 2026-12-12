package bg.tradepulse24.engine

import kotlinx.serialization.Serializable

/** Начин на теглене (някои фирми дават избор при покупката: по-чест цикъл срещу по-малък дял). */
@Serializable
data class PayoutOption(
    val id: String,
    val name: String,
    /** Дял на трейдъра в %. */
    val split: Double,
    /** Първото теглене — след толкова дни; после на всеки everyDays. 0 = при условие (виж долу). */
    val firstDays: Int = 14,
    val everyDays: Int = 14,
    /** От кога се броят дните: first_trade — първата сделка във финансираната сметка; funded — получаването ѝ. */
    val from: String = "first_trade",
    val businessDays: Boolean = false,
    /** При поискване: най-добрият ден ≤ толкова % от печалбата. */
    val consistencyPct: Double? = null,
    /** При поискване: поне толкова % ръст. */
    val minGrowthPct: Double? = null,
    /** Поне толкова печеливши дни, всеки ≥ profitableDayPct % от размера. */
    val profitableDays: Int = 0,
    val profitableDayPct: Double = 0.0,
    val note: String = "",
)

/** План за скалиране. */
@Serializable
data class Scaling(
    /** none, periodic (на N месеца с ръст и тегления), rewards (брой тегления с ръст), milestone (всеки +10% → следващо ниво), double (всеки +10% → двоен размер) */
    val kind: String = "none",
    val months: Int = 0,
    val profitPct: Double = 0.0,
    val payouts: Int = 0,
    /** rewards: ръст поне толкова % във всяко от тегленията. */
    val perPayoutPct: Double = 0.0,
    val boostPct: Double = 0.0,
    val splitAfter: Double? = null,
    /** Таван на капитала (общо, ако фирмата го брои общо). */
    val cap: Double = 0.0,
    /** milestone: нивата по ред и делът на всяко. */
    val levels: List<Double> = emptyList(),
    val levelSplits: List<Double> = emptyList(),
    val profitDays: Int = 0,
    val note: String = "",
)

/** Правила, които зависят от размера (цена, по-малки лимити при големите сметки, таван на тегленето). */
@Serializable
data class SizeRule(val size: Double, val price: Double? = null, val dailyPct: Double? = null, val maxPct: Double? = null, val payoutCap: Double? = null, val minPayout: Double? = null)

/**
 * Правилата на една програма на prop фирма. Сметката пази копие към деня на покупката — фирмите обикновено
 * оставят старите правила за вече купените сметки. Всичко може да се редактира.
 */
@Serializable
data class PropRules(
    val firm: String,
    val firmName: String,
    val program: String,
    val name: String,
    /** Брой фази на изпитанието: 1 или 2. */
    val phases: Int,
    /** Цел на печалбата за всяка фаза в % от началния размер. */
    val targets: List<Double>,
    val dailyPct: Double,
    /** initial — днешното дъно = баланс в началото на деня − dailyPct % от началния размер (FTMO, FundedNext);
     *  day_high — дъно = по-голямото от баланса и equity в началото на деня × (1 − dailyPct %) (The5ers, FundingPips). */
    val dailyBase: String,
    /** true — при дневния лимит сметката само спира до утре (The5ers Hyper Growth); false — нарушение. */
    val dailyPause: Boolean = false,
    /** Часова зона на нулирането (00:00 в нея). */
    val zone: String,
    val resetLabel: String,
    val maxPct: Double,
    /** static — от началния размер; eod_trailing — от най-високия баланс в края на ден (не пада). */
    val maxType: String,
    /** Плаващото дъно се нулира при теглене (FTMO 1 фаза). */
    val resetsAfterPayout: Boolean = false,
    val minDays: Int = 0,
    /** trade — ден с поне една отворена сделка; profit — печеливш ден ≥ profitDayPct % от размера. */
    val minDaysKind: String = "trade",
    val profitDayPct: Double = 0.0,
    val consistencyPct: Double? = null,
    /** total — най-добрият ден / нетната печалба; positive_days — / сбора на печелившите дни; winning_trades — само печелившите сделки. */
    val consistencyKind: String = "total",
    /** all — и в изпитанието, и за теглене; funded — само за теглене/скалиране. */
    val consistencyIn: String = "funded",
    /** Сметки, купени преди тази дата (гггг-мм-дд), ползват legacyConsistencyKind. */
    val legacyConsistencyBefore: String? = null,
    val legacyConsistencyKind: String? = null,
    /** ± минути около важна новина. */
    val newsMinutes: Int = 0,
    /** none, funded, all */
    val newsIn: String = "none",
    val newsEffect: String = "",
    /** FundingPips: сделки, отворени поне толкова минути преди новината, не се засягат. */
    val newsSafeOpenMinutes: Int = 0,
    /** allowed, funded_close (затваряш преди уикенда във финансираната), auto_close (системата затваря) */
    val weekend: String = "allowed",
    /** Максимален отворен риск (до стоповете) в % от началния размер във финансираната сметка. */
    val riskCapPct: Double? = null,
    val payoutOptions: List<PayoutOption> = emptyList(),
    val minPayout: Double = 0.0,
    val refund: String = "",
    val inactivityDays: Int = 0,
    val fundedInactivityDays: Int = 0,
    val leverage: String = "",
    /** Ливъридж като число (0 = неизвестен) — за проверка на маржина. */
    val fxLeverage: Double = 0.0,
    val metalLeverage: Double = 0.0,
    /** За индексите и петрола (0 = неизвестен — в прочетените страници не е посочен). */
    val indexLeverage: Double = 0.0,
    val oilLeverage: Double = 0.0,
    val platforms: String = "",
    val scaling: Scaling = Scaling(),
    val sizes: List<SizeRule> = emptyList(),
    val notes: List<String> = emptyList(),
    val forbidden: List<String> = emptyList(),
    /** Неясно или непроверено — показва се като „провери“. */
    val unclear: List<String> = emptyList(),
    val sources: List<String> = emptyList(),
    val asOf: String = "",
) {
    fun forSize(size: Double): SizeRule? = sizes.firstOrNull { kotlin.math.abs(it.size - size) < 1 }
    fun daily(size: Double): Double = forSize(size)?.dailyPct ?: dailyPct
    fun max(size: Double): Double = forSize(size)?.maxPct ?: maxPct
    fun target(stage: Int): Double? = if (stage in 1..phases) targets.getOrNull(stage - 1) else null
    fun option(id: String): PayoutOption? = payoutOptions.firstOrNull { it.id == id } ?: payoutOptions.firstOrNull()
}

/**
 * Вградените шаблони — от официалните страници на фирмите към 06.12.2026. Числата са проверени там, където сайтът
 * позволява четене; FundingPips не допуска автоматично четене и данните му са от индексираните му страници — за проверка.
 */
object PropFirms {
    const val AS_OF = "06.12.2026"
    const val FTMO = "ftmo"
    const val THE5ERS = "the5ers"
    const val FUNDEDNEXT = "fundednext"
    const val FUNDINGPIPS = "fundingpips"
    const val CUSTOM = "custom"
    val FIRMS = linkedMapOf(FTMO to "FTMO", THE5ERS to "The5%ers", FUNDEDNEXT to "FundedNext", FUNDINGPIPS to "FundingPips", CUSTOM to "Друга фирма")

    private const val SERVER = "Europe/Sofia" // MT5 сървърите: GMT+2 зиме / GMT+3 лете — същото като София
    private fun sizes(vararg s: Pair<Double, Double?>) = s.map { SizeRule(it.first, it.second) }

    private val FTMO_SCALING = Scaling("periodic", months = 4, profitPct = 10.0, payouts = 2, boostPct = 25.0, splitAfter = 90.0, cap = 2_000_000.0,
        note = "На всеки 4 месеца: поне +10% нетна печалба за периода, поне 2 изплатени награди и положителен баланс → +25% от размера. Таван 2 000 000 $ общо за всички FTMO сметки.")
    private val FTMO_FORBIDDEN = listOf(
        "Еднакви или почти еднакви сделки в няколко сметки (включително по едни и същи сигнали) — общо до 400 000 $ на трейдър или стратегия, иначе може да спрат сметките.",
        "Търговия, която не може да се повтори на истински пазар (виж Forbidden Trading Practices).",
        "До 200 поръчки едновременно и 2000 позиции на ден на сървъра.",
    )
    private val FTMO_SOURCES = listOf("https://ftmo.com/en/trading-objectives/", "https://ftmo.com/en/comparison-table/", "https://ftmo.com/en/scaling-plan/",
        "https://ftmo.com/en/faq/can-i-trade-news/", "https://ftmo.com/en/faq/can-i-hold-positions-overnight-or-over-the-weekend/",
        "https://ftmo.com/en/faq/how-do-i-withdraw-my-profits/", "https://ftmo.com/en/faq/how-many-accounts-can-i-have/", "https://ftmo.com/en/forbidden-trading-practices/")
    private val FTMO_NEWS = "Във финансираната сметка (Standard): никакво изпълнение на поръчки (вход, стоп, цел) 2 мин преди до 2 мин след избрани важни новини по засегнатата валута — нарушение, може да закрият сметката. В изпитанието няма ограничение. Засегнати: USD (лихва на Фед, NFP, безработица, предварителен БВП, протокол FOMC, CPI), EUR (лихва на ЕЦБ), GBP (лихва и CPI), CAD, AUD, NZD, CHF; златото — при новините за USD."
    private val FTMO_WEEKEND = "funded_close"

    val ALL: List<PropRules> = listOf(
        PropRules(FTMO, "FTMO", "ftmo-2step", "2 фази (Standard)", 2, listOf(10.0, 5.0),
            dailyPct = 5.0, dailyBase = "initial", zone = "Europe/Prague", resetLabel = "00:00 Прага (CET/CEST)",
            maxPct = 10.0, maxType = "static", minDays = 4, minDaysKind = "trade",
            newsMinutes = 2, newsIn = "funded", newsEffect = FTMO_NEWS, weekend = FTMO_WEEKEND,
            payoutOptions = listOf(PayoutOption("reward", "Награда", 80.0, 14, 14, "first_trade", note = "От 14-ия ден след първата сделка. Всички позиции затворени. Дял 80%, 90% след скалиране.")),
            minPayout = 20.0, refund = "Таксата се връща с първата награда.", inactivityDays = 0,
            leverage = "до 1:100", fxLeverage = 100.0, platforms = "MT4, MT5, cTrader, TradingView", scaling = FTMO_SCALING,
            sizes = listOf(10_000.0, 25_000.0, 50_000.0, 100_000.0, 200_000.0).map { SizeRule(it) },
            notes = listOf("Целта се брои по баланса при затворени позиции.", "Дневното дъно = балансът в 00:00 Прага − 5% от началния размер. В първия ден — началният размер.",
                "Максималното дъно е фиксирано: 90% от началния размер.", "Търговски ден = ден с поне една отворена позиция (00:00–23:59 Прага).",
                "Във финансираната сметка позициите се затварят преди почивки на пазара над 2 часа (уикенд)."),
            forbidden = FTMO_FORBIDDEN, unclear = listOf("Цените по размер не са в страниците, които прочетох (от €89) — въведи платеното.", "Срок за неактивност не е посочен в прочетените страници."),
            sources = FTMO_SOURCES, asOf = AS_OF),
        PropRules(FTMO, "FTMO", "ftmo-2step-swing", "2 фази (Swing)", 2, listOf(10.0, 5.0),
            dailyPct = 5.0, dailyBase = "initial", zone = "Europe/Prague", resetLabel = "00:00 Прага (CET/CEST)",
            maxPct = 10.0, maxType = "static", minDays = 4, minDaysKind = "trade",
            newsIn = "none", newsEffect = "Swing: без ограничение за новини.", weekend = "allowed",
            payoutOptions = listOf(PayoutOption("reward", "Награда", 80.0, 14, 14, "first_trade", note = "От 14-ия ден след първата сделка. Дял 80%, 90% след скалиране.")),
            minPayout = 20.0, refund = "Таксата се връща с първата награда.",
            leverage = "до 1:30", fxLeverage = 30.0, platforms = "MT4, MT5, cTrader, TradingView", scaling = FTMO_SCALING,
            sizes = listOf(10_000.0, 25_000.0, 50_000.0, 100_000.0, 200_000.0).map { SizeRule(it) },
            notes = listOf("Като Standard, но с ливъридж до 1:30 и без ограничения за новини и задържане през уикенда."),
            forbidden = FTMO_FORBIDDEN, unclear = listOf("Цените по размер — въведи платеното."), sources = FTMO_SOURCES, asOf = AS_OF),
        PropRules(FTMO, "FTMO", "ftmo-1step", "1 фаза", 1, listOf(10.0),
            dailyPct = 3.0, dailyBase = "initial", zone = "Europe/Prague", resetLabel = "00:00 Прага (CET/CEST)",
            maxPct = 10.0, maxType = "eod_trailing", resetsAfterPayout = true,
            consistencyPct = 50.0, consistencyKind = "total", consistencyIn = "all", legacyConsistencyBefore = "2026-10-12", legacyConsistencyKind = "positive_days",
            newsMinutes = 2, newsIn = "funded", newsEffect = FTMO_NEWS, weekend = FTMO_WEEKEND,
            payoutOptions = listOf(PayoutOption("reward", "Награда", 90.0, 14, 14, "first_trade", note = "От 14-ия ден след първата сделка. Дял 90%.")),
            minPayout = 20.0, refund = "Таксата не се връща.",
            leverage = "до 1:100", fxLeverage = 100.0, platforms = "MT4, MT5, cTrader, TradingView", scaling = FTMO_SCALING.copy(splitAfter = 90.0),
            sizes = listOf(10_000.0, 25_000.0, 50_000.0, 100_000.0, 200_000.0).map { SizeRule(it) },
            notes = listOf("Дневното дъно = балансът в 00:00 Прага − 3% от началния размер.",
                "Максималното дъно е плаващо в края на деня: най-високият баланс в 00:00 (или началният размер, ако е по-висок) − 10% от началния размер. Само се качва. След награда се нулира.",
                "Постоянство (поръчки от 12.10.2026): най-добрият ден ≤ 50% от общата нетна печалба — за минаване и за награда. Не е нарушение — просто търгуваш още.",
                "По-стари поръчки: правилото „най-добър ден“ — ≤ 50% от сбора на печелившите дни."),
            forbidden = FTMO_FORBIDDEN, unclear = listOf("Цените по размер (от €79) — въведи платеното."), sources = FTMO_SOURCES, asOf = AS_OF),

        PropRules(THE5ERS, "The5%ers", "the5ers-hs-new", "High Stakes (New)", 2, listOf(10.0, 5.0),
            dailyPct = 5.0, dailyBase = "day_high", zone = SERVER, resetLabel = "00:00 сървърно време (GMT+2/+3, като София)",
            maxPct = 10.0, maxType = "static", minDays = 3, minDaysKind = "profit", profitDayPct = 0.5,
            newsMinutes = 2, newsIn = "all", newsEffect = "Не се изпълняват поръчки (вход или чакаща поръчка) 2 мин преди до 2 мин след важна новина (червена във ForexFactory) по засегнатата валута. Печалбата от тях се отнема, загубата остава. Задържането на отворени сделки е позволено.",
            weekend = "allowed",
            payoutOptions = listOf(PayoutOption("biweekly", "На 14 дни", 80.0, 14, 14, "funded", note = "Първото — 14 дни след финансирането, после на 14 дни. Цикълът се нулира при скалиране. Всички сделки затворени. Нужни са 3 печеливши дни.")),
            minPayout = 150.0, refund = "Стъпка 1: 10% в Hub кредити; стъпка 2: 20% в Hub кредити; 70% от таксата се връщат с първото теглене (след 14 дни и печалба от поне 150 $).",
            inactivityDays = 30, fundedInactivityDays = 60, leverage = "1:100 валути, 1:25 метали и индекси", fxLeverage = 100.0, metalLeverage = 25.0, indexLeverage = 25.0, platforms = "MT5, cTrader (+10 $)",
            scaling = Scaling("milestone", profitPct = 10.0, profitDays = 3, cap = 500_000.0,
                levels = listOf(2500.0, 3500.0, 5000.0, 7500.0, 10_000.0, 12_500.0, 15_000.0, 20_000.0, 25_000.0, 30_000.0, 40_000.0, 50_000.0, 60_000.0, 70_000.0, 80_000.0, 100_000.0, 125_000.0, 150_000.0, 175_000.0, 200_000.0, 250_000.0, 300_000.0, 350_000.0, 400_000.0, 450_000.0, 500_000.0),
                levelSplits = listOf(80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 80.0, 85.0, 85.0, 90.0, 90.0, 100.0, 100.0, 100.0, 100.0),
                note = "На всеки +10% (и 3 печеливши дни) затваряш сделките и сметката минава на следващото ниво. От 350 000 $ — 100% дял и фиксирано месечно плащане 4 000 $ (10 000 $ при 500 000 $)."),
            sizes = listOf(SizeRule(2500.0, 19.0), SizeRule(5000.0, 35.0), SizeRule(10_000.0, 69.0), SizeRule(25_000.0, 176.0),
                SizeRule(50_000.0, 249.0, 4.0, 8.0, 3000.0, 300.0), SizeRule(100_000.0, 405.0, 4.0, 8.0, 4000.0, 500.0)),
            notes = listOf("Дневното дъно = по-голямото от баланса и equity в 00:00 сървърно време × 95% (при 50K и 100K — × 96%). Пример от фирмата: equity 110 000 $ в края на деня → дъно 104 500 $.",
                "Максималното дъно е фиксирано: 90% от началния размер (при 50K и 100K — 92%).",
                "Печеливш ден: затворените сделки дават поне 0,5% от началния размер (мин(баланс, equity) в полунощ − баланса от предния ден). Нужни са 3 във всяка фаза, за теглене и за скалиране.",
                "Без срок. Сметката изтича след 30 дни без нова сделка (60 дни за Pro).", "Таван на теглене: 3 000 $ (50K), 4 000 $ (100K); минимум 300 $ / 500 $."),
            forbidden = listOf("Копиране на чужди сигнали, тик скалпинг, арбитраж, високочестотна търговия, емулатори.", "Стопът трябва да е видим в платформата (без „скрит“ стоп).", "Собствените сделки може да се копират между собствените сметки."),
            unclear = listOf("Цените са от сайта и може да са с отстъпка — въведи платеното.", "Правилото за постоянство не е посочено за High Stakes (има го при други планове)."),
            sources = listOf("https://the5ers.com/high-stakes/", "https://the5ers.com/faqs/what-is-the-drawdown-rule-for-high-stakes/", "https://the5ers.com/faqs/is-news-trading-allowed-in-the-high-stakes-program2024/",
                "https://the5ers.com/faqs/how-do-you-define-a-profitable-day-in-the-high-stakes-program/", "https://the5ers.com/faqs/payout-policy-and-hub-credit-in-the-high-stakes-program/",
                "https://the5ers.com/faqs/withdrawals-everything-you-need-to-know/", "https://the5ers.com/faqs/what-is-the-inactivity-rule-account-feature/"), asOf = AS_OF),
    ).let { list ->
        val hs = list.last()
        list + hs.copy(program = "the5ers-hs-classic", name = "High Stakes (Classic)", targets = listOf(8.0, 5.0),
            sizes = listOf(SizeRule(2500.0, 22.0), SizeRule(5000.0, 39.0), SizeRule(10_000.0, 78.0), SizeRule(25_000.0, 195.0),
                SizeRule(50_000.0, 279.0, 4.0, 8.0, 3000.0, 300.0), SizeRule(100_000.0, 455.0, 4.0, 8.0, 4000.0, 500.0)),
            notes = listOf("Classic: цел 8% в стъпка 1 и 5% в стъпка 2; другото е като New.") + hs.notes)
    } + listOf(
        PropRules(THE5ERS, "The5%ers", "the5ers-hyper", "Hyper Growth (1 фаза)", 1, listOf(10.0),
            dailyPct = 3.0, dailyBase = "day_high", dailyPause = true, zone = SERVER, resetLabel = "00:00 сървърно време (GMT+2/+3)",
            maxPct = 6.0, maxType = "static",
            newsIn = "none", newsEffect = "Търговията по новини е позволена, без „скоби“ (едновременно buy stop и sell stop около новината).", weekend = "allowed",
            payoutOptions = listOf(PayoutOption("biweekly", "На 14 дни", 75.0, 14, 14, "funded", note = "Първото — 14 дни след Pro сметката, после на 14 дни; нулира се при скалиране. В изпитанието 50%.")),
            refund = "Таксата не се връща.", inactivityDays = 30, leverage = "1:30 валути, 1:7,5 метали", fxLeverage = 30.0, metalLeverage = 7.5, platforms = "MT5",
            scaling = Scaling("double", profitPct = 10.0, cap = 4_000_000.0, note = "На всеки +10% в Pro сметката размерът се удвоява, до 4 000 000 $. Делът расте от 75% до 100%."),
            sizes = listOf(SizeRule(5000.0, 260.0), SizeRule(10_000.0, 450.0), SizeRule(20_000.0, 850.0)),
            notes = listOf("Дневна пауза: 3% от по-голямото от баланса и equity в полунощ. При удар сделките се затварят и сметката спира до утре — НЕ е нарушение. Пример от фирмата: 10 500 $ → пауза под 10 185 $.",
                "Стоп-аут: 6% под началния размер — сметката се закрива.", "Ниво 1 се минава веднага при целта, без минимум дни.", "Общо до 40 000 $ начален капитал в изпитания."),
            forbidden = listOf("Скоби около новини, копиране на чужди сигнали, арбитраж, тик скалпинг."),
            unclear = listOf("Сайтът показва общ раздел „1 фаза“ за Hyper Growth и ProGrowth — провери дали твоята сметка е Hyper Growth."),
            sources = listOf("https://the5ers.com/hyper-growth/", "https://the5ers.com/faqs/how-does-the-daily-pause-work/", "https://the5ers.com/faqs/how-does-the-hyper-growth-scaling-plan-work/"), asOf = AS_OF),
        PropRules(THE5ERS, "The5%ers", "the5ers-progrowth", "ProGrowth (1 фаза)", 1, listOf(10.0),
            dailyPct = 3.0, dailyBase = "day_high", zone = SERVER, resetLabel = "00:00 сървърно време (GMT+2/+3)",
            maxPct = 6.0, maxType = "static", minDays = 3, minDaysKind = "profit", profitDayPct = 0.5,
            newsIn = "none", newsEffect = "Търговията по новини е позволена, без „скоби“ около новината.", weekend = "allowed",
            payoutOptions = listOf(PayoutOption("biweekly", "На 14 дни", 75.0, 14, 14, "funded", note = "Първото — 14 дни след Pro сметката, после на 14 дни; нулира се при скалиране.")),
            refund = "Не е посочено.", inactivityDays = 30, leverage = "1:30 валути, 1:7,5 метали", fxLeverage = 30.0, metalLeverage = 7.5, platforms = "MT5",
            scaling = Scaling("milestone", profitPct = 10.0, cap = 500_000.0,
                levels = listOf(5000.0, 7500.0, 10_000.0, 12_500.0, 15_000.0, 20_000.0, 25_000.0, 30_000.0, 40_000.0, 50_000.0, 60_000.0, 70_000.0, 80_000.0, 100_000.0, 125_000.0, 150_000.0, 175_000.0, 200_000.0, 250_000.0, 300_000.0, 350_000.0, 400_000.0, 450_000.0, 500_000.0),
                levelSplits = List(20) { 75.0 } + listOf(80.0, 80.0, 80.0, 80.0), note = "На всеки +10% → следващото ниво от таблицата. Дял 75%, от 350 000 $ — 80% и повече."),
            sizes = listOf(SizeRule(5000.0, 52.0), SizeRule(10_000.0, 98.0), SizeRule(20_000.0, 189.0), SizeRule(50_000.0, 329.0)),
            notes = listOf("Дневна загуба: 3% от по-голямото от баланса и equity в 00:00 — нарушение.", "Максимална загуба: 6% от началния размер — нарушение.", "3 печеливши дни (≥ 0,5% от размера)."),
            unclear = listOf("Таблицата за скалиране е от общата страница за 1 фаза; дяловете над 300 000 $ — „80%–100%“."),
            sources = listOf("https://the5ers.com/hyper-growth/", "https://the5ers.com/faqs/what-is-the-drawdown-rule-for-progrowth/", "https://the5ers.com/faqs/how-do-you-define-a-profitable-day-in-the-progrowth-program/"), asOf = AS_OF),

        PropRules(FUNDEDNEXT, "FundedNext", "fundednext-stellar-2step", "Stellar 2 фази", 2, listOf(8.0, 5.0),
            dailyPct = 5.0, dailyBase = "initial", zone = SERVER, resetLabel = "00:00 сървърно време (GMT+2/+3)",
            maxPct = 10.0, maxType = "static", minDays = 5, minDaysKind = "trade",
            newsMinutes = 5, newsIn = "funded", newsEffect = "Във финансираната сметка: от сделки, отворени или затворени 5 мин преди до 5 мин след важна новина по свързаната валута, се брои само 40% от печалбата. Загубите остават. В изпитанието няма ограничение.",
            weekend = "allowed", riskCapPct = 3.0,
            payoutOptions = listOf(
                PayoutOption("21days", "21 дни, после на 14", 80.0, 21, 14, "first_trade", note = "Стандартният вариант."),
                PayoutOption("3days", "3 печеливши дни", 60.0, 0, 0, profitableDays = 3, profitableDayPct = 1.0, note = "Поне 3 печеливши дни в цикъла, всеки ≥ 1% от размера."),
                PayoutOption("ondemand", "При поискване", 90.0, 0, 0, consistencyPct = 40.0, minGrowthPct = 2.0, note = "Ръст поне 2% и най-добрият ден ≤ 40% от печалбата."),
            ),
            minPayout = 20.0, refund = "Таксата се връща с първото теглене.", inactivityDays = 30, leverage = "провери в таблото (таблиците на фирмата са картинки)", platforms = "MT4, MT5, cTrader, Match-Trader",
            scaling = Scaling("rewards", months = 2, payouts = 4, perPayoutPct = 4.0, boostPct = 25.0, splitAfter = 90.0, cap = 4_000_000.0,
                note = "FundedNext Pro (купени от 12.01.2026): 4 тегления с поне 4% ръст всяко и поне 2 месеца → +25%, дял 90%, до 4 000 000 $. Плюс 15% от целта на изпитанието. Купените преди това: 4 месеца, +10%, 2 тегления → +40%."),
            sizes = listOf(SizeRule(6000.0, 59.99), SizeRule(15_000.0, 119.99), SizeRule(25_000.0, 199.99), SizeRule(50_000.0, 299.99), SizeRule(100_000.0, 549.99), SizeRule(200_000.0, 999.99)),
            notes = listOf("Дневно дъно = балансът в 00:00 сървърно време − 5% от началния размер. Пример от фирмата: днес +2 000 $ затворени → може да загубиш до 7 000 $ общо за деня. Суаповете и комисионите се броят.",
                "Максималното дъно е фиксирано: 90% от началния размер.", "Минимум 5 дни с поне 1 сделка във всяка фаза; във финансираната — без минимум.",
                "Във финансираната сметка: отвореният риск (до стоповете, плюс плаващите загуби) ≤ 3% от началния размер. 1-во нарушение — предупреждение и отнета печалба от тези сделки; 2-ро — лимитът става 1% завинаги.",
                "„Бърз удар“: печалбата от сделки, затворени до 30 секунди, трябва да е под 30%.", "Сметката изтича след 30 дни без сделка.", "Общо до 300 000 $ във финансирани сметки."),
            forbidden = listOf("Копиране на сделки, в което участва финансирана сметка, е забранено; между собствени сметки в изпитание — позволено.", "Роботи (EA) — само под 50 000 $.", "Манипулации, латентност, арбитраж."),
            unclear = listOf("Еднакви ръчни сделки по един и същи сигнал в няколко финансирани сметки може да се сметнат за копиране — питай поддръжката.", "Ливъриджът е в картинка на сайта — провери в платформата.", "Дяловете за сметки преди 12.01.2026 са различни."),
            sources = listOf("https://help.fundednext.com/en/articles/17255124-stellar-2-step-challenge", "https://help.fundednext.com/en/articles/8019811-how-can-i-calculate-the-daily-loss-limit",
                "https://help.fundednext.com/en/articles/8019812-how-can-i-calculate-the-maximum-loss-limit", "https://help.fundednext.com/en/articles/10701447-is-news-trading-allowed-at-fundednext",
                "https://help.fundednext.com/en/articles/14702245-what-are-the-risk-limits-on-a-fundednext-account", "https://help.fundednext.com/en/articles/13349186-fundednext-pro-the-scale-up-program"), asOf = AS_OF),
        PropRules(FUNDEDNEXT, "FundedNext", "fundednext-stellar-1step", "Stellar 1 фаза", 1, listOf(10.0),
            dailyPct = 3.0, dailyBase = "initial", zone = SERVER, resetLabel = "00:00 сървърно време (GMT+2/+3)",
            maxPct = 6.0, maxType = "static", minDays = 2, minDaysKind = "trade",
            newsMinutes = 5, newsIn = "funded", newsEffect = "Във финансираната сметка: от сделки 5 мин преди до 5 мин след важна новина по свързаната валута се брои само 40% от печалбата. Загубите остават.",
            weekend = "allowed", riskCapPct = 3.0,
            payoutOptions = listOf(PayoutOption("5days", "На 5 работни дни", 80.0, 5, 5, "first_trade", businessDays = true, note = "Цикъл 5 работни дни от първата сделка; теглене при печалба.")),
            minPayout = 20.0, refund = "Купени от 12.01.2026: таксата се връща с третото теглене (преди това — с първото).", inactivityDays = 30,
            leverage = "провери в таблото", platforms = "MT4, MT5, cTrader, Match-Trader",
            scaling = Scaling("rewards", months = 2, payouts = 4, perPayoutPct = 4.0, boostPct = 25.0, splitAfter = 90.0, cap = 4_000_000.0,
                note = "FundedNext Pro: 4 тегления с поне 4% ръст и поне 2 месеца → +25%, дял 90%, до 4 000 000 $."),
            sizes = listOf(SizeRule(6000.0, 65.99), SizeRule(15_000.0, 129.99), SizeRule(25_000.0, 219.99), SizeRule(50_000.0, 329.99), SizeRule(100_000.0, 569.99), SizeRule(200_000.0, 1099.99)),
            notes = listOf("Дневно дъно = балансът в 00:00 − 3% от началния размер.", "Максималното дъно: 94% от началния размер (фиксирано).", "Минимум 2 дни с поне 1 сделка.",
                "Във финансираната: отвореният риск ≤ 3% от началния размер.", "Сметката изтича след 30 дни без сделка."),
            forbidden = listOf("Копиране, в което участва финансирана сметка.", "Роботи — само под 50 000 $."),
            unclear = listOf("Еднакви сделки по един сигнал в няколко финансирани сметки — питай поддръжката дали е копиране.", "Ливъриджът — провери в платформата."),
            sources = listOf("https://help.fundednext.com/en/articles/17252927-stellar-1-step-account", "https://help.fundednext.com/en/articles/8019811-how-can-i-calculate-the-daily-loss-limit",
                "https://help.fundednext.com/en/articles/10701447-is-news-trading-allowed-at-fundednext"), asOf = AS_OF),

        PropRules(FUNDINGPIPS, "FundingPips", "fundingpips-2step", "2 фази (Standard)", 2, listOf(8.0, 5.0),
            dailyPct = 5.0, dailyBase = "day_high", zone = SERVER, resetLabel = "00:00 време на платформата (UTC+3 — провери)",
            maxPct = 10.0, maxType = "static", minDays = 3, minDaysKind = "trade",
            newsMinutes = 5, newsIn = "funded", newsSafeOpenMinutes = 300,
            newsEffect = "В Master сметката: печалбата от сделки, отворени по-малко от 5 часа преди важна новина и затворени в забранения прозорец, се отнема изцяло. Сделки, отворени 5+ часа преди новината, не се засягат.",
            weekend = "auto_close",
            payoutOptions = listOf(
                PayoutOption("biweekly", "На 14 дни", 80.0, 14, 14, "first_trade"),
                PayoutOption("weekly", "Седмично", 60.0, 7, 7, "first_trade"),
                PayoutOption("ondemand", "При поискване", 100.0, 0, 0, consistencyPct = 35.0, profitableDays = 7, profitableDayPct = 0.5, note = "35% постоянство и поне 7 печеливши дни ≥ 0,5%."),
            ),
            refund = "провери", inactivityDays = 0, leverage = "провери", platforms = "MT5, cTrader, Match-Trader",
            notes = listOf("Дневна загуба: 5% (или 3% с добавката) от по-голямото от баланса и equity в началото на деня.", "Максимална загуба: 10% от началния размер (фиксирана).",
                "Минимум 3 търговски дни (0 при добавката с 3% дневна загуба).", "Master сметка: отворените сделки се затварят автоматично преди уикенда, освен с добавката Swing — не е нарушение."),
            unclear = listOf("Сайтът на FundingPips не допуска автоматично четене — правилата са от индексираните им страници. Провери всяко число в помощния им център.",
                "Точният прозорец около новините (±5 мин или друг) зависи от модела.", "Скалиране, връщане на таксата, неактивност и ливъридж — не успях да ги потвърдя."),
            sources = listOf("https://help.fundingpips.com/hc/en-us/articles/34501809112081-2-Step-Standard", "https://help.fundingpips.com/hc/en-us/articles/34504137479441-News-Trading-Weekend-Holding",
                "https://help.fundingpips.com/hc/en-us/articles/48368490585105-Compare-Account-Models"), asOf = AS_OF),
        PropRules(FUNDINGPIPS, "FundingPips", "fundingpips-1step", "1 фаза (1 Step Model)", 1, listOf(10.0),
            dailyPct = 3.0, dailyBase = "day_high", zone = SERVER, resetLabel = "00:00 време на платформата (UTC+3 — провери)",
            maxPct = 6.0, maxType = "static", minDays = 3, minDaysKind = "trade",
            newsMinutes = 5, newsIn = "funded", newsSafeOpenMinutes = 300,
            newsEffect = "В Master сметката: сделки, отворени по-малко от 5 часа преди важна новина и затворени в 10-минутния прозорец, губят печалбата си.",
            weekend = "auto_close",
            payoutOptions = listOf(
                PayoutOption("biweekly", "На 14 дни", 80.0, 14, 14, "first_trade"),
                PayoutOption("weekly", "Седмично", 60.0, 7, 7, "first_trade"),
                PayoutOption("monthly", "Месечно", 100.0, 30, 30, "first_trade"),
                PayoutOption("ondemand", "При поискване", 90.0, 0, 0, consistencyPct = 35.0, minGrowthPct = 2.0, note = "35% постоянство и поне 2% печалба."),
            ),
            refund = "провери", leverage = "провери", platforms = "MT5, cTrader, Match-Trader",
            notes = listOf("Цел 10%, минимум 3 търговски дни.", "Дневна загуба: 3% от по-голямото от баланса и equity в началото на деня.", "Максимална загуба: 6% от началния размер."),
            unclear = listOf("Данните са от индексираните страници на FundingPips — провери в помощния им център.", "Скалиране и неактивност — не успях да ги потвърдя."),
            sources = listOf("https://help.fundingpips.com/hc/en-us/articles/48982278587665-1-Step-Model", "https://help.fundingpips.com/hc/en-us/articles/34504137479441-News-Trading-Weekend-Holding"), asOf = AS_OF),
    )

    /** Празен шаблон за друга фирма: всичко се попълва ръчно. */
    fun custom(name: String) = PropRules(CUSTOM, name.ifBlank { "Друга фирма" }, "custom", "Ръчни правила", 2, listOf(8.0, 5.0),
        dailyPct = 5.0, dailyBase = "initial", zone = SERVER, resetLabel = "00:00 сървърно време (GMT+2/+3)", maxPct = 10.0, maxType = "static",
        payoutOptions = listOf(PayoutOption("biweekly", "На 14 дни", 80.0)), notes = listOf("Попълни правилата от сайта на фирмата."), asOf = "")

    fun byFirm(firm: String): List<PropRules> = ALL.filter { it.firm == firm }
    fun get(program: String): PropRules? = ALL.firstOrNull { it.program == program }
}

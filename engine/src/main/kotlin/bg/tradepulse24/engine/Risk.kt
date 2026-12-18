package bg.tradepulse24.engine

import java.math.BigDecimal
import java.math.RoundingMode
import kotlin.math.abs
import kotlin.math.floor

/** Колко да взема: лот според сметката, риска в % и разстоянието до стопа. */
data class Sizing(
    val lots: Double,
    val units: Double,
    val riskMoney: Double,
    /** Рискът при закръгления лот (може да е по-малък; при минималния лот — и по-голям). */
    val actualRisk: Double,
    val stopPips: Double,
    /** Стойност на 1 пипс (при индексите — 1 пункт) при 1 лот във валутата на сметката. */
    val pipValue: Double,
    val currency: String,
    val tooSmall: Boolean,
    /** Мерната единица: „пипс“ / „пипса“, при индексите — „пункт“ / „пункта“. */
    val unit: String = "пипс",
    val unitPlural: String = "пипса",
) {
    /** Печалба/загуба при цена target (със същия лот), във валутата на сметката. */
    fun money(entry: Double, target: Double, dir: Int, inst: Instrument): Double = (target - entry) * dir / inst.pip * pipValue * lots
}

data class Target(val r: Double, val price: Double, val label: String)

object Risk {
    val CURRENCIES = listOf("USD", "EUR")

    /** Курс за превръщане на 1 единица от валутата cur във валутата на сметката. null, ако липсва цена. */
    fun rate(cur: String, account: String, price: (String) -> Double?): Double? {
        if (cur == account) return 1.0
        fun toUsd(c: String): Double? = when (c) {
            "USD" -> 1.0
            "EUR", "GBP", "AUD", "NZD" -> price(c + "USD")
            "JPY", "CHF", "CAD" -> price("USD$c")?.let { 1 / it }
            else -> null
        }
        val usd = toUsd(cur) ?: return null
        val accountInUsd = toUsd(account) ?: return null
        return usd / accountInUsd
    }

    /**
     * 1 единица от валутата на печалбата на инструмента във валутата на сметката; own — цената на самия инструмент (входът или сегашната).
     * При кръстосана двойка без курс за котировката — през първата валута и цената на двойката: EUR/CHF → CHF = EUR/USD ÷ EUR/CHF.
     * При метал, индекс и петрол — само през валутата на печалбата (те не са валута).
     */
    fun conv(inst: Instrument, account: String, own: Double, price: (String) -> Double?): Double? {
        val px = { p: String -> if (p == inst.key) own else price(p) }
        return rate(inst.quote, account, px) ?: inst.base.takeIf { inst.kind == AssetKind.FX && own > 0 }?.let { b -> rate(b, account, px)?.div(own) }
    }

    /** Двойката с USD, от която е курсът на валутата (EUR → EURUSD, JPY → USDJPY); null — USD или непозната. */
    fun usdPair(c: String): String? = when (c) { "EUR", "GBP", "AUD", "NZD" -> c + "USD"; "JPY", "CHF", "CAD" -> "USD$c"; else -> null }

    /**
     * Цените, нужни, за да се превърне печалбата по pair във валутата на сметките (без самата двойка): за EUR/CHF и сметка в USD — USD/CHF;
     * за сметка в EUR — и EUR/USD. Теглят се с цените на двойката, иначе лотът и печалбата остават „без курс“.
     * spec — договорът на индекс или петрол (валутата на печалбата може да е различна от обичайната).
     */
    fun needs(pair: String, accounts: Collection<String>, spec: ContractSpec? = null): Set<String> {
        val inst = Instruments.get(pair)?.with(spec) ?: return emptySet()
        return accounts.filter { it != inst.quote }.flatMap { listOfNotNull(usdPair(inst.quote), usdPair(it)) }.toSet() - pair
    }

    /**
     * Лот при сметка balance, риск riskPct %, вход entry и стоп stop. Минималната стъпка е 0,01 лота.
     * Без спред и комисиона — реалният риск е малко по-голям.
     * spec — договорът на индекс или петрол от брокера; без него (null) за тях лот няма — размерът е различен при всеки брокер.
     */
    fun size(pair: String, entry: Double, stop: Double, balance: Double, riskPct: Double, account: String, spec: ContractSpec? = null,
             price: (String) -> Double?): Sizing? {
        val inst = Instruments.get(pair)?.with(spec) ?: return null
        if (!inst.known) return null
        val distance = abs(entry - stop)
        if (balance <= 0 || riskPct <= 0 || distance <= 0) return null
        val conv = conv(inst, account, entry, price) ?: return null
        val pipValue = inst.pip * inst.contract * conv
        val stopPips = distance / inst.pip
        val riskMoney = balance * riskPct / 100
        val raw = riskMoney / (stopPips * pipValue)
        val lots = floor(raw * 100 + 1e-9) / 100
        val tooSmall = lots < 0.01
        val used = if (tooSmall) 0.01 else lots
        return Sizing(used, used * inst.contract, riskMoney, stopPips * pipValue * used, stopPips, pipValue, account, tooSmall, inst.unit, inst.units)
    }

    /**
     * Как е сметнат лотът — едно изречение: рискът в пари и като % от сумата, от която е рискът (base — размерът на prop сметката или
     * балансът на личната), стопът в пипсове и колко струва 1 пипс при този лот. „риск 50 $ (0,5% от 10 000 $) · стоп 20 пипса · 1 пипс = 2,5 $“.
     * При индексите — в пунктове: „стоп 80 пункта · 1 пункт = 0,62 $“.
     */
    fun explain(z: Sizing, base: Double): String {
        val pct = if (base > 0) " (${Prop.pct(z.actualRisk / base * 100)} от ${Prop.money(base, z.currency)})" else ""
        val pips = BigDecimal(z.stopPips).setScale(1, RoundingMode.HALF_UP).stripTrailingZeros().toPlainString().replace('.', ',')
        return "риск ${Prop.money(z.actualRisk, z.currency)}$pct · стоп $pips ${z.unitPlural} · 1 ${z.unit} = ${Prop.money(z.pipValue * z.lots, z.currency)}"
    }

    /** „Как се смята лотът“ — за „?“ при лота. */
    const val WHY = "Лотът е такъв, че ако цената стигне стопа, да загубиш риска на сделка от „Моите правила“ (например 0,5% от сметката) — не повече.\n\n" +
        "Лот = риск в пари ÷ (стоп в пипсове × стойност на 1 пипс при 1 лот).\n\n" +
        "По-далечен стоп — по-малко лотове; по-близък — повече. Загубата при стопа е една и съща. " +
        "Ако дневният лимит, рискът в отворените сделки или рискът в една валута оставят по-малко място, лотът се намалява до него. " +
        "Закръгля се надолу до 0,01 лота. Спредът и комисионата не са включени — истинската загуба при стопа е малко по-голяма.\n\n" +
        "При индексите стопът е в пунктове, а при тях и при петрола стойността на 1 пункт (пипс) идва от „Размер на договора“ при брокера."
    const val WHY_EXAMPLE = "Сметка 10 000 $, риск 0,5% → 50 $. EUR/USD със стоп 25 пипса; 1 пипс при 1 лот = 10 $.\n" +
        "Лот = 50 ÷ (25 × 10) = 0,2 лота.\n" +
        "Със стоп 50 пипса — 0,1 лота. И в двата случая при стопа губиш 50 $."

    /** Примерни цели в R (1R = разстоянието до стопа) + целите на самата стратегия. */
    fun targets(entry: Double, stop: Double, dir: Int, own: List<Pair<String, Double?>> = emptyList()): List<Target> {
        val risk = abs(entry - stop)
        if (risk <= 0 || dir == 0) return emptyList()
        val fixed = listOf(1.0, 1.5, 2.0, 3.0).map { r -> Target(r, entry + dir * r * risk, "${Speech.r(r)}R") }
        val strategy = own.mapNotNull { (label, tp) -> tp?.let { Target((it - entry) * dir / risk, it, label) } }
        return (strategy + fixed).sortedBy { it.r }
    }
}

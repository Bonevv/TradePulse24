package bg.tradepulse24.engine

import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.sqrt

/**
 * „Коя е по-вероятно да печели“: за всяка комбинация (стратегия + инструмент) — колко вероятно е наистина да е на плюс
 * с по-високите разходи от теста (двоен спред, приплъзване, суап) и какъв е шансът сборът от следващите 30 сделки да е на плюс.
 *
 * Как: резултатът се мери като „Шарп на сделка“ (средно R след разходите / разсейване на R), за да се сравняват честно стратегии
 * с малки и с големи печалби на сделка. Всички тествани комбинации с поне 30 сделки дават общото разпределение
 * (емпиричен Бейс, DerSimonian–Laird); резултатът на всяка се свива към общото средно толкова повече, колкото по-малко сделки има.
 * Това е поправката за късмета: при над хиляда теста някои излизат добре случайно.
 * Статистика от минали данни, не прогноза — пазарът се променя.
 */
object Odds {
    /** Под толкова сделки нормалното приближение не важи — без оценка. */
    const val MIN_TRADES = 30
    /** „Шанс за плюс след … сделки“. */
    const val TRADES = 30
    /**
     * Препоръчани (Catalog.recommended): поне такава вероятност; предварителните — само потвърдени от проверката занапред;
     * най-много PER_PAIR на инструмент в дневната и толкова в суинг търговията и MAX общо.
     */
    const val GOOD = 0.65
    const val PER_PAIR = 2
    const val MAX = 10
    /**
     * Почти същата като вече препоръчана: седмичният ѝ резултат в теста върви с нейния (корелация поне толкова — каталогът, corr).
     * Тогава в препоръката е само по-доходната от двете: две такива са по-скоро един залог в двоен размер, не два.
     */
    const val CORR = 0.5

    /** Общото разпределение на „Шарп на сделка“: средно, разсейване на истинските стойности и броя тествани комбинации. */
    data class Prior(val mean: Double, val sd: Double, val tested: Int)

    /**
     * edge — вероятност истинският резултат да е над нулата; after — шанс за плюс след TRADES сделки; r — очакван R на сделка след свиването
     * (и сделките извън теста, ако има; и по-високите разходи при моя брокер); testR — само по теста, с разходите от теста; sd — разсейването на R;
     * forward / back — колко сделки след теста / назад (преди него) са включени; cost — колко R на сделка са махнати заради разходите при брокера;
     * fresh — предварителна, съдена само по сделките извън теста (виж chance).
     */
    data class Chance(val edge: Double, val after: Double, val r: Double, val testR: Double = r, val sd: Double = 0.0, val forward: Int = 0,
                      val back: Int = 0, val cost: Double = 0.0, val fresh: Boolean = false) {
        /** Всички сделки извън теста в шанса. */
        val outside: Int get() = forward + back
    }

    /** Сделки извън теста: брой и сбор R при стрес — назад (Backward) или след теста (Forward). */
    data class Sample(val n: Int, val sumStress: Double) {
        val avg: Double? get() = if (n > 0) sumStress / n else null
        operator fun plus(o: Sample?) = if (o == null) this else Sample(n + o.n, sumStress + o.sumStress)
    }

    /** (Шарп на сделка със стрес, стандартна грешка, разсейване на R) — от средното R, t-статистиката и броя сделки. */
    private fun measure(e: PairEval): Triple<Double, Double, Double>? {
        val m = e.avgR ?: return null
        val t = e.tStat ?: return null
        val s = e.stressR ?: return null
        if (e.trades < MIN_TRADES || abs(t) < 1e-9 || abs(m) < 1e-9) return null
        val n = e.trades.toDouble()
        val sd = abs(m / t) * sqrt(n)
        return Triple(s / sd, 1 / sqrt(n), sd)
    }

    /**
     * Общото разпределение от тестваните комбинации (двойниците — веднъж). cross: true — само кръстосаните двойки, false — само
     * останалите, null — всички. Кръстосаните са отделно: разходите им са по-високи и средното им е по-ниско; така всяка група
     * се свива към своето средно и новите инструменти не местят шанса на старите.
     */
    fun prior(c: Catalog, cross: Boolean? = null): Prior {
        val seen = HashSet<String>()
        val xs = c.entries.flatMap { e ->
            e.pairs.filter { it.trades >= MIN_TRADES && (cross == null || Crosses.isCross(it.pair) == cross) && seen.add(Catalog.twin(it)) }.mapNotNull(::measure)
        }
        if (xs.size < 3) return Prior(0.0, 0.0, xs.size)
        val w = xs.map { 1 / (it.second * it.second) }
        val sw = w.sum()
        val fixed = xs.indices.sumOf { w[it] * xs[it].first } / sw
        val q = xs.indices.sumOf { (xs[it].first - fixed).let { d -> w[it] * d * d } }
        val tau2 = maxOf(0.0, (q - (xs.size - 1)) / (sw - w.sumOf { it * it } / sw))
        val w2 = xs.map { 1 / (it.second * it.second + tau2) }
        return Prior(xs.indices.sumOf { w2[it] * xs[it].first } / w2.sum(), sqrt(tau2), xs.size)
    }

    /**
     * Шансът по теста; с forward — и по сделките след теста (Forward). Те са чиста проверка и се добавят като нови наблюдения:
     * всяка тежи колкото една сделка от теста в мярката „Шарп на сделка“. Прегледът на историята (първите 70% срещу последните 30%)
     * не показва, че предимството на стратегиите се мени с времето повече от случайността, затова тестът не се „забравя“.
     */
    fun chance(e: PairEval, prior: Prior, forward: Forward.Stats? = null): Chance? =
        chance(e, prior, forward, back = null)

    /**
     * Шансът: тестът (свит към общото средно — поправката за късмета) и сделките извън него — след теста (forward) и назад, върху по-стара
     * история (back). Те са чиста проверка и се добавят като нови наблюдения: всяка тежи колкото една сделка от теста в мярката „Шарп на сделка“.
     * Прегледът на историята (първите 70% срещу последните 30%) не показва, че предимството се мени с времето повече от случайността,
     * затова тестът не се „забравя“.
     *
     * provisional — правилата са добавени или променени след разглеждане на историята от теста, затова тестът ѝ не е чист. Щом има поне
     * Forward.CONFIRM сделки извън теста, шансът ѝ е само по тях: общото средно (какво дават тестваните стратегии изобщо) + сделките извън теста.
     *
     * cost — с колко R на сделка разходите при моя брокер са над тези от стрес теста (BrokerCosts): махат се от очаквания резултат.
     * Само по-строго — по-ниски разходи не вдигат шанса (тестът вече е с двоен спред).
     */
    fun chance(e: PairEval, prior: Prior, forward: Forward.Stats?, back: Sample?, provisional: Boolean = false, cost: Double = 0.0): Chance? {
        val (sharpe, se, sd) = measure(e) ?: return null
        val tau2 = prior.sd * prior.sd
        val b = se * se / (se * se + tau2)
        val m1 = b * prior.mean + (1 - b) * sharpe
        val v1 = (1 - b) * se * se
        val fwd = forward?.let { f -> f.avgStress?.let { Sample(f.n, it * f.n) } }?.takeIf { it.n > 0 }
        val bk = back?.takeIf { it.n > 0 }
        val out = (fwd ?: Sample(0, 0.0)) + bk
        // Предварителна с достатъчно сделки извън теста: от общото средно, без теста.
        val fresh = provisional && out.n >= Forward.CONFIRM && tau2 > 0
        val m0 = if (fresh) prior.mean else m1
        val v0 = if (fresh) tau2 else v1
        var mean = m0
        var v = v0
        val avg = out.avg
        if (out.n > 0 && avg != null && sd > 0 && v0 > 0) {
            val w = 1 / v0 + out.n
            mean = (m0 / v0 + out.n * (avg / sd)) / w
            v = 1 / w
        }
        val shift = if (cost > 0 && sd > 0) cost / sd else 0.0
        mean -= shift
        val n = TRADES.toDouble()
        fun p(x: Double, s: Double) = if (s <= 0) (if (x > 0) 1.0 else 0.0) else phi(x / s)
        return Chance(p(mean, sqrt(v)), p(n * mean, sqrt(n + n * n * v)), mean * sd, m1 * sd, sd, fwd?.n ?: 0, bk?.n ?: 0, shift * sd, fresh)
    }

    /** Нормалното разпределение (грешка под 2·10⁻⁷). */
    fun phi(x: Double): Double {
        if (x.isNaN()) return 0.5
        val z = abs(x) / sqrt(2.0)
        val t = 1 / (1 + 0.5 * z)
        val erfc = t * exp(-z * z - 1.26551223 + t * (1.00002368 + t * (0.37409196 + t * (0.09678418 + t * (-0.18628806 +
            t * (0.27886807 + t * (-1.13520398 + t * (1.48851587 + t * (-0.82215223 + t * 0.17087277)))))))))
        return if (x >= 0) 1 - erfc / 2 else erfc / 2
    }
}

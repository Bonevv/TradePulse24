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
    /** Препоръчани: поне такава вероятност, без „предварителните“, най-много PER_PAIR на инструмент и MAX общо (Catalog.recommended). */
    const val GOOD = 0.65
    const val PER_PAIR = 2
    const val MAX = 8

    /** Общото разпределение на „Шарп на сделка“: средно, разсейване на истинските стойности и броя тествани комбинации. */
    data class Prior(val mean: Double, val sd: Double, val tested: Int)

    /** edge — вероятност истинският резултат да е над нулата; after — шанс за плюс след TRADES сделки; r — очакван R на сделка след свиването. */
    data class Chance(val edge: Double, val after: Double, val r: Double)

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

    /** Общото разпределение от всички тествани комбинации (двойниците — веднъж). */
    fun prior(c: Catalog): Prior {
        val seen = HashSet<String>()
        val xs = c.entries.flatMap { e -> e.pairs.filter { it.trades >= MIN_TRADES && seen.add(Catalog.twin(it)) }.mapNotNull(::measure) }
        if (xs.size < 3) return Prior(0.0, 0.0, xs.size)
        val w = xs.map { 1 / (it.second * it.second) }
        val sw = w.sum()
        val fixed = xs.indices.sumOf { w[it] * xs[it].first } / sw
        val q = xs.indices.sumOf { (xs[it].first - fixed).let { d -> w[it] * d * d } }
        val tau2 = maxOf(0.0, (q - (xs.size - 1)) / (sw - w.sumOf { it * it } / sw))
        val w2 = xs.map { 1 / (it.second * it.second + tau2) }
        return Prior(xs.indices.sumOf { w2[it] * xs[it].first } / w2.sum(), sqrt(tau2), xs.size)
    }

    fun chance(e: PairEval, prior: Prior): Chance? {
        val (sharpe, se, sd) = measure(e) ?: return null
        val tau2 = prior.sd * prior.sd
        val b = se * se / (se * se + tau2)
        val mean = b * prior.mean + (1 - b) * sharpe
        val v = (1 - b) * se * se
        val n = TRADES.toDouble()
        fun p(x: Double, s: Double) = if (s <= 0) (if (x > 0) 1.0 else 0.0) else phi(x / s)
        return Chance(p(mean, sqrt(v)), p(n * mean, sqrt(n + n * n * v)), mean * sd)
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

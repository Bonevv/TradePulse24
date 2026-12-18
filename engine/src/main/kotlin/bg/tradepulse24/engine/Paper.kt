package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import java.io.File

/**
 * Версия 11 — стратегии „на хартия“: само за наблюдение. Тестът не ги одобри (например на EUR/USD и GBP/USD нито една не бие случайните
 * входове), но може да искам да видя какво правят. Сигналите им се смятат заедно с другите, но се пазят отделно (paper-signals.json):
 * без известия, без глас, без лот и без „Влязох“ — не са за истински пари. Всяка приключила сделка се записва тук (paper.json) —
 * от деня, в който съм я добавил на хартия. Резултатът е на стратегията (R с разходите на модела), не на моя сметка.
 */
@Serializable
data class PaperTrade(val id: String, val key: String, val pair: String, val dir: Int, val signal: Long, val fill: Long, val exit: Long, val r: Double)

@Serializable
data class PaperBook(val trades: List<PaperTrade> = emptyList())

object Paper {
    /** Най-много толкова записани сделки (най-старите отпадат). */
    const val KEEP = 2000

    /** Обобщение: n сделки, сбор R, печеливши. */
    data class Stats(val n: Int, val sumR: Double, val wins: Int) {
        val avg: Double? get() = if (n > 0) sumR / n else null
    }

    fun load(file: File): PaperBook = runCatching { JSON.decodeFromString(PaperBook.serializer(), file.readText()) }.getOrDefault(PaperBook())
    fun save(file: File, book: PaperBook) = writeAtomic(file, JSON.encodeToString(PaperBook.serializer(), book))

    /**
     * Следените на хартия, които се смятат: само комбинации от каталога и без тези, които следя истински (selection) — те вече са сигнали.
     * paper — от Настройки: комбинация → кога е добавена.
     */
    fun keys(catalog: Catalog, paper: Map<String, Long>, selection: Collection<String>): Map<String, Long> =
        paper.filterKeys { k -> k !in selection && k.split('|').let { it.size == 2 && catalog.eval(it[0], it[1]) != null } }

    /**
     * Записва приключилите сделки на хартия: само затворените с резултат, със сигнал след деня на добавяне и още незаписаните.
     * since — комбинация → кога е добавена на хартия.
     */
    fun record(book: PaperBook, signals: List<Signal>, since: Map<String, Long>): PaperBook {
        val have = book.trades.map { it.id }.toHashSet()
        val fresh = signals.mapNotNull { s ->
            val from = since[s.key] ?: return@mapNotNull null
            val r = s.r ?: return@mapNotNull null
            val fill = s.fillTime ?: return@mapNotNull null
            val exit = s.exitTime ?: return@mapNotNull null
            if (s.status != "closed" || s.signalTime < from || s.id in have) null
            else PaperTrade(s.id, s.key, s.pair, s.dir ?: s.direction, s.signalTime, fill, exit, r)
        }
        if (fresh.isEmpty()) return book
        return PaperBook((book.trades + fresh).sortedBy { it.exit }.takeLast(KEEP))
    }

    /** Обобщение за комбинацията (или за всички на хартия, ако key е null). */
    fun stats(book: PaperBook, key: String? = null): Stats {
        val list = book.trades.filter { key == null || it.key == key }
        return Stats(list.size, list.sumOf { it.r }, list.count { it.r > 0 })
    }

    /**
     * Предложение за хартия по инструмент: комбинациите там, най-близо до това да бият случайните входове (по теста срещу случайни входове),
     * с поне Odds.MIN_TRADES сделки, от стила ми, без двойници и без вече следените — до n на инструмент. Не е препоръка за пари: само за наблюдение.
     */
    fun suggest(catalog: Catalog, pairs: List<String>, n: Int, exclude: Collection<String>, style: String = "all"): List<String> {
        val out = ArrayList<String>()
        for (pair in pairs) {
            val seen = HashSet<String>()
            catalog.entries.mapNotNull { e -> e.pairs.firstOrNull { it.pair == pair }?.let { e to it } }
                .filter { (e, p) -> p.trades >= Odds.MIN_TRADES && p.bench?.z != null && "${e.id}|$pair" !in exclude && catalog.styleOk(e.id, style) }
                .sortedByDescending { (_, p) -> p.bench?.z ?: 0.0 }
                .filter { (_, p) -> seen.add(Catalog.twin(p)) }
                .take(n)
                .forEach { (e, _) -> out += "${e.id}|$pair" }
        }
        return out
    }
}

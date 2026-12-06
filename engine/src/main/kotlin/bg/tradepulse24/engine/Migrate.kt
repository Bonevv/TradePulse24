package bg.tradepulse24.engine

import kotlin.math.abs

/**
 * Прехвърляне на данните от по-стари версии при пускане (под Cycle.LOCK — от цикъла и от екрана).
 * Всяка стъпка проверява дали има какво да прави, така че може да се вика много пъти.
 */
object Migrate {
    data class Data(val settings: Settings, val accounts: AccountBook, val trades: TradeBook)

    /** true — нещо е прехвърлено и записано. */
    fun run(files: AppFiles, now: Long): Boolean {
        val before = Data(files.settings(), files.accounts(), files.trades())
        val after = v5(before, now)
        if (after.accounts != before.accounts) files.saveAccounts(after.accounts)
        if (after.trades != before.trades) files.saveTrades(after.trades)
        if (after.settings != before.settings) Settings.save(files.settings, after.settings)
        return after != before
    }

    /** Версия 5: рискът е само в „Сметки“, личният стоп — в „Моите правила“, хартията — отделна сметка. */
    fun v5(d: Data, now: Long): Data {
        var s = d.settings
        var b = d.accounts
        var t = d.trades
        fun move(test: (MyTrade) -> Boolean, a: PropAccount) {
            val f = { x: MyTrade -> if (test(x)) x.copy(account = a.id, accountName = a.name) else x }
            t = t.copy(open = t.open.map(f), closed = t.closed.map(f))
        }
        // 1. Сметката от Настройки → „Лична сметка“ (основна). Сделките без сметка са в нея.
        if (s.balance > 0) {
            if (b.accounts.none { it.kind == "personal" }) {
                val a = Prop.create("personal-$now", "Лична сметка", null, s.balance, s.accountCurrency, 0, now, 0.0, "", now)
                    .copy(riskPct = s.riskPct.takeIf { abs(it - 1.0) > 1e-9 })
                b = b.copy(accounts = b.accounts + a, mainId = b.mainId ?: a.id)
                move({ it.account == null && !it.paper }, a)
            }
            s = s.copy(balance = 0.0)
        }
        // 2. Личният дневен стоп от сметките → „Моите правила“ (най-строгият).
        val losses = b.accounts.map { it.stopLosses }.filter { it > 0 }
        val dayPct = b.accounts.map { it.stopDayPct }.filter { it > 0 }
        if (losses.isNotEmpty() || dayPct.isNotEmpty()) {
            s = s.copy(rules = s.rules.copy(dayLosses = losses.minOrNull() ?: s.rules.dayLosses, dayPct = dayPct.minOrNull() ?: s.rules.dayPct))
            b = b.copy(accounts = b.accounts.map { it.copy(stopLosses = 0, stopDayPct = 0.0) })
        }
        // 3. Сделките „на хартия“ без сметка → сметка „На хартия“.
        val loose = (t.open + t.closed).filter { it.paper && it.account == null }
        if (loose.isNotEmpty()) {
            val start = minOf(now, loose.minOf { it.openedAt })
            val a = b.accounts.firstOrNull { it.paper && it.active }
                ?: Prop.create("paper-$now", "На хартия", null, if (d.settings.balance > 0) d.settings.balance else 10_000.0, loose.first().currency, 0, start, 0.0, "", start, paper = true)
            if (b.get(a.id) == null) b = b.copy(accounts = b.accounts + a)
            move({ it.paper && it.account == null }, a)
        }
        // 4. Рискът по подразбиране от версия 4 (0,5% prop, 1% лична) → по „Моите правила“. Ръчно избраният остава.
        if (b.version < 5) b = b.copy(version = 5, accounts = b.accounts.map { a ->
            val old = if (a.kind == "prop") 0.5 else 1.0
            if (a.riskPct != null && abs(a.riskPct - old) < 1e-9) a.copy(riskPct = null) else a
        })
        return Data(s, b, t)
    }
}

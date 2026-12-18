package bg.tradepulse24.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import bg.tradepulse24.app.Runner
import bg.tradepulse24.app.Secrets
import bg.tradepulse24.app.Updater
import bg.tradepulse24.app.nowSeconds
import bg.tradepulse24.app.tp
import bg.tradepulse24.engine.AiClient
import bg.tradepulse24.engine.Assistant
import bg.tradepulse24.engine.Bars
import bg.tradepulse24.engine.Brief
import bg.tradepulse24.engine.CalendarEvent
import bg.tradepulse24.engine.CalendarState
import bg.tradepulse24.engine.ChatMessage
import bg.tradepulse24.engine.Cycle
import bg.tradepulse24.engine.CycleState
import bg.tradepulse24.engine.HeadlineState
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.Levels
import bg.tradepulse24.engine.ContractSpec
import bg.tradepulse24.engine.PriceSources
import bg.tradepulse24.engine.PriceState
import bg.tradepulse24.engine.Settings
import bg.tradepulse24.engine.Risk
import bg.tradepulse24.engine.Signal
import bg.tradepulse24.engine.SignalRun
import bg.tradepulse24.engine.Speech
import bg.tradepulse24.engine.DataCheck
import bg.tradepulse24.engine.MyTrade
import bg.tradepulse24.engine.MyTrades
import bg.tradepulse24.engine.TradeBook
import bg.tradepulse24.engine.AccountBook
import bg.tradepulse24.engine.AiState
import bg.tradepulse24.engine.Migrate
import bg.tradepulse24.engine.MyRules
import bg.tradepulse24.engine.Prop
import bg.tradepulse24.engine.PropAccount
import bg.tradepulse24.engine.Backward
import bg.tradepulse24.engine.Forward
import bg.tradepulse24.engine.aiClient
import bg.tradepulse24.engine.PaperBook
import bg.tradepulse24.engine.Guide as TradeGuide
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class UiState(
    val ready: Boolean = false,
    val now: Long = nowSeconds(),
    val refreshing: Boolean = false,
    val run: SignalRun? = null,
    /** Версия 11: сигналите на следените „на хартия“ (отделно от истинските) и записаните им сделки. */
    val paperRun: SignalRun? = null,
    val paperBook: PaperBook = PaperBook(),
    val calendar: CalendarState = CalendarState(),
    val headlines: HeadlineState = HeadlineState(),
    val cycle: CycleState = CycleState(),
    val brief: Brief = Brief(),
    val settings: Settings = Settings(),
    val prices: PriceState = PriceState(),
    val keys: Map<String, Boolean> = emptyMap(),
    val selection: Set<String> = emptySet(),
    val coverage: Map<String, Long?> = emptyMap(),
    val chat: List<ChatMessage> = emptyList(),
    val asking: Boolean = false,
    val chatInfo: String? = null,
    val briefWorking: Boolean = false,
    val checking: String? = null,
    val message: String? = null,
    /** Обновления от GitHub: последната проверка, по-нова версия (ако има), сваляне 0..1. */
    val updateState: bg.tradepulse24.engine.UpdateState = bg.tradepulse24.engine.UpdateState(),
    val update: bg.tradepulse24.engine.UpdateInfo? = null,
    val updateRepo: String = "",
    val versionName: String = "",
    val versionCode: Int = 0,
    val downloading: Float? = null,
    val updateChecking: Boolean = false,
    /** Новината, която AI обяснява в момента. */
    val explaining: String? = null,
    /** Графика на сигнал: кой сигнал, данните (свещи, сделки, линии) и дали още се смятат. */
    val chartSignal: Signal? = null,
    val chart: bg.tradepulse24.engine.ChartData? = null,
    val chartLoading: Boolean = false,
    /** Моите сделки (бутонът „Влязох“). */
    val trades: TradeBook = TradeBook(),
    /** Платени AI заявки днес (за брояча в Настройки). */
    val paidToday: Int = 0,
    /** Моите сметки (prop и лични). */
    val accounts: AccountBook = AccountBook(),
    /** Състоянието на AI доставчиците — за екрана „Състояние“. */
    val aiState: AiState = AiState(),
    /** „Първи стъпки“ → „Сметки“ с отворен формуляр за този вид сметка (prop, personal, paper). */
    val addKind: String? = null,
    /** Известие за моя сделка или „Към „Моите““ → „Сигнали“ на тази част (now, mine, history); след показване — null. */
    val segment: String? = null,
    /** Страница от Настройки, която да се отвори (напр. „Стратегии“ от „Сигнали“); след показване — null. */
    val settingsPage: String? = null,
    /** Проверката „от теста насам“ — за реда в „Стратегии“. */
    val forward: Forward.Status = Forward.Status(),
    /** Проверката назад — за реда в „Стратегии“. */
    val back: Backward.Status? = null,
    /** Следените заедно след теста срещу очакваното (null — още няма сделки). */
    val setCheck: Forward.SetCheck? = null,
)

/** Един ред от „Влязох“: сметката (null — без сметка), лотът и какво предложи пазачът (за „по правилата“ и „Пътят“). */
data class Entered(val account: PropAccount?, val lots: Double, val suggested: Double? = null, val riskPct: Double? = null, val overrode: Boolean = false)

/** Една поръчка от „✅ Сложих поръчката“: посока, вид (stop/limit), вход и нивата. При две поръчки в двете посоки — две. */
data class OrderLeg(val dir: Int, val type: String, val entry: Double, val stop: Double?, val tp1: Double?, val tp2: Double?)

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application.tp
    private val _state = MutableStateFlow(UiState())
    val state: StateFlow<UiState> = _state
    val voice get() = app.voice
    val catalog get() = app.catalog

    init {
        load()
        viewModelScope.launch { app.changed.collect { load() } }
        app.voice.warmUp()
    }

    /** Данните от версия 4 са прехвърлени (сметката от Настройки → „Лична сметка“ и т.н.). */
    @Volatile private var migrated = false

    fun load() = viewModelScope.launch {
        val s = withContext(Dispatchers.IO) {
            val files = app.files
            // Веднъж при пускане, под ключа на цикъла. Ако цикълът върви, той прехвърля сам — в началото си.
            if (!migrated && Cycle.LOCK.tryLock()) {
                try { Migrate.run(files, nowSeconds()) } catch (_: Throwable) {} finally { Cycle.LOCK.unlock() }
                migrated = true
            }
            val settings = files.settings()
            val catalog = app.catalog
            val selection = settings.selection(catalog)
            UiState(
                ready = true, now = nowSeconds(), run = files.run(), paperRun = files.paperRun(), paperBook = files.paper(), calendar = files.calendar(), headlines = files.headlines(), cycle = files.cycleState(),
                brief = files.brief(), settings = settings, prices = files.store.state(),
                keys = Secrets.ALL.associateWith { app.secrets.get(it).isNotEmpty() },
                trades = files.trades(),
                accounts = files.accounts(),
                paidToday = runCatching { aiClient(app.http, app.secrets.keys(), files, settings).paidToday(nowSeconds()) }.getOrDefault(0),
                aiState = runCatching { aiClient(app.http, app.secrets.keys(), files, settings).state() }.getOrDefault(AiState()),
                selection = selection,
                forward = Forward.status(app.forwardBook),
                back = Backward.status(app.backBook, Backward.pool(catalog, selection)),
                setCheck = Forward.setCheck(catalog, selection),
                // Осемте и вече теглените кръстосани — без да се създават празни файлове за останалите.
                coverage = Instruments.KEYS.filter { files.store.has(it, Bars.M15) }.associateWith { runCatching { files.store.bars(it, Bars.M15).lastOrNull()?.get(0)?.toLong() }.getOrNull() },
                chat = files.chat(),
                updateState = files.update(),
                update = Updater.available(app, files.update()),
                updateRepo = Updater.repo(app),
                versionName = bg.tradepulse24.app.BuildConfigInfo.version(app),
                versionCode = Updater.currentCode(app),
            )
        }
        _state.update { old -> s.copy(refreshing = old.refreshing, asking = old.asking, chatInfo = old.chatInfo, briefWorking = old.briefWorking, checking = old.checking, message = old.message,
            downloading = old.downloading, updateChecking = old.updateChecking, explaining = old.explaining,
            chartSignal = old.chartSignal, chart = old.chart, chartLoading = old.chartLoading, addKind = old.addKind,
            segment = old.segment, settingsPage = old.settingsPage) }
    }

    /** Докато приложението е на екрана: обновява часовника всяка минута и пуска цикъл на 5 минути. */
    suspend fun live() {
        var tick = 0
        while (true) {
            if (tick % 5 == 0 && !_state.value.refreshing) refresh(force = tick == 0 && nowSeconds() - _state.value.cycle.lastRun > 600, quiet = true)
            _state.update { it.copy(now = nowSeconds()) }
            delay(60_000)
            tick++
        }
    }

    fun refresh(force: Boolean = true, quiet: Boolean = false, forwardNow: Boolean = false) {
        if (_state.value.refreshing) return
        _state.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            try {
                val report = withContext(Dispatchers.Default) { Runner.cycle(app, force, forwardNow) }
                if (forwardNow) say(report.errors.firstOrNull { it.startsWith("Проверка занапред") || it.startsWith("Проверка назад") }
                    ?: "Проверките са минали: занапред — всички; назад — още една част (тегли се на части заради лимитите на източника).")
                if (!quiet) say(if (report.errors.isEmpty()) "Обновено" else report.errors.first())
            } catch (e: Throwable) {
                say("Грешка: " + (e.message ?: e.javaClass.simpleName))
            } finally {
                _state.update { it.copy(refreshing = false) }
                load()
                // Избран е нов инструмент, докато вървеше обновяване — тегли и него.
                if (again) { again = false; refresh(force = true, quiet = true) }
            }
        }
    }

    /** „Провери сега“ в „Стратегии“: проверката „от теста насам“ за всички стратегии наведнъж. */
    fun checkForward() = refresh(force = false, quiet = true, forwardNow = true)

    fun say(message: String?) = _state.update { it.copy(message = message) }

    fun speak(text: String) = viewModelScope.launch { voice.say(text, _state.value.settings.speechRate, flush = true) }
    fun stopSpeaking() = voice.stop()

    fun readNews() {
        val s = _state.value
        val rank = mapOf("high" to 0, "medium" to 1)
        val items = s.headlines.items.filter { it.time >= s.now - 6 * 3600 }.sortedWith(compareBy({ rank[it.impact] ?: 2 }, { -it.time })).take(8)
        speak(Speech.digest(items, s.calendar.events, s.now))
    }

    fun readSignal(signal: Signal) {
        val s = _state.value
        val text = Speech.event(if (signal.status == "open") bg.tradepulse24.engine.SignalEvent.Filled(signal) else bg.tradepulse24.engine.SignalEvent.New(signal), s.now).speech
        speak(text.replace("Нов сигнал за", "Сигнал за").replace("Поръчката за", "Сделката по") + " " + signal.why)
    }

    fun readEvent(e: CalendarEvent) {
        val s = _state.value
        val signals = s.run?.signals.orEmpty().filter { it.current }
        val text = if (e.released) Speech.result(e, bg.tradepulse24.engine.Calendar.surprise(e, s.calendar.history), signals).speech
            else Speech.reminder(e, s.now, signals).speech.replace(Regex("^След \\d+ минути"), "В ${bg.tradepulse24.engine.MarketTime.label(e.time, s.now)}")
        val ai = if (e.released || e.time <= s.now) e.aiAfter ?: e.aiBefore else e.aiBefore
        speak(listOfNotNull(text, e.explain.takeIf { it.isNotBlank() }, ai).joinToString(" "))
    }

    /** Графиката на сигнала: свещите на стратегията, предишните ѝ сделки и линиите на индикаторите ѝ. */
    fun openChart(signal: Signal) {
        _state.update { it.copy(chartSignal = signal, chart = null, chartLoading = true) }
        viewModelScope.launch {
            val data = try {
                withContext(Dispatchers.IO) { app.engine.use { it.chart(nowSeconds(), app.files.store, signal.strategy, signal.pair, 300, listOf(signal.id)) } }
            } catch (e: Throwable) {
                bg.tradepulse24.engine.ChartData(error = e.message ?: e.javaClass.simpleName)
            }
            _state.update { if (it.chartSignal?.id == signal.id) it.copy(chart = data, chartLoading = false) else it }
        }
    }

    /** Показва готова графика (и за прегледа на екраните в тестовете). */
    fun showChart(signal: Signal, data: bg.tradepulse24.engine.ChartData) = _state.update { it.copy(chartSignal = signal, chart = data, chartLoading = false) }

    fun closeChart() = _state.update { it.copy(chartSignal = null, chart = null, chartLoading = false) }

    /** „Обясни с AI“ при новина от календара. */
    fun explain(e: CalendarEvent) {
        if (_state.value.explaining != null) return
        _state.update { it.copy(explaining = e.id) }
        viewModelScope.launch {
            try {
                Assistant(app.files, app.http, app.secrets.keys()).explain(e.id, nowSeconds())
            } catch (x: Throwable) {
                say("AI обяснение: " + (x.message ?: x.javaClass.simpleName))
            } finally {
                _state.update { it.copy(explaining = null) }
                load()
            }
        }
    }

    fun ask(question: String, spoken: Boolean = false, focus: String? = null) {
        val q = question.trim()
        if (q.isEmpty() || _state.value.asking) return
        _state.update { it.copy(asking = true, chatInfo = null, chat = it.chat + ChatMessage("user", q)) }
        viewModelScope.launch {
            try {
                val answer = withContext(Dispatchers.IO) { Assistant(app.files, app.http, app.secrets.keys()).ask(q, nowSeconds(), focus) }
                _state.update { it.copy(chatInfo = "${AiClient.NAMES[answer.provider]} · ${answer.model} · " + (COST[answer.provider] ?: Cost.FREE).label) }
                load()
                if (spoken || _state.value.settings.speakAnswers) voice.say(answer.text, _state.value.settings.speechRate, flush = true)
            } catch (e: Throwable) {
                _state.update { it.copy(chatInfo = e.message ?: e.javaClass.simpleName, chat = it.chat.dropLast(1)) }
                if (spoken) voice.say("Не успях да получа отговор. " + (e.message ?: ""), _state.value.settings.speechRate, flush = true)
            } finally {
                _state.update { it.copy(asking = false) }
            }
        }
    }

    fun askAbout(signal: Signal) = ask(
        "Обясни ми сигнала за ${signal.pairName} (${signal.strategyName}, ${signal.tfLabel}): какво казва, какви новини има около него и на какво да внимавам.",
        focus = "Сигнал ${signal.id}: ${signal.why}")

    fun clearChat() = viewModelScope.launch {
        withContext(Dispatchers.IO) { Assistant(app.files, app.http, app.secrets.keys()).clear() }
        _state.update { it.copy(chatInfo = null) }
        load()
    }

    fun makeBrief(speakIt: Boolean) {
        if (_state.value.briefWorking) return
        _state.update { it.copy(briefWorking = true) }
        viewModelScope.launch {
            val brief = withContext(Dispatchers.IO) { Cycle(app.files, app.http, app.secrets.keys(), app.catalog, app.engine).brief(nowSeconds()) }
            _state.update { it.copy(briefWorking = false) }
            load()
            if (brief.error != null) say(brief.error) else if (speakIt) voice.say(brief.text, _state.value.settings.speechRate, flush = true)
        }
    }

    fun updateSettings(change: (Settings) -> Settings) = viewModelScope.launch {
        withContext(Dispatchers.IO) { Settings.save(app.files.settings, change(app.files.settings())); app.invalidate() }
        load()
    }

    fun setSelection(keys: Set<String>) {
        updateSettings { it.copy(selected = keys) }
        viewModelScope.launch { delay(300); refresh(force = false, quiet = true) }
    }

    /** Дневна / суинг / и двете. Ако с новия стил не остане нищо избрано — добавя препоръчаните за него. */
    fun setStyle(style: String) {
        updateSettings { s ->
            val next = s.copy(tradeStyle = style)
            val selected = s.selected
            if (selected != null && next.selection(catalog).isEmpty()) next.copy(selected = selected + catalog.defaults(style = style)) else next
        }
        viewModelScope.launch { delay(300); refresh(force = false, quiet = true) }
    }

    fun checkUpdate() {
        if (_state.value.updateChecking) return
        _state.update { it.copy(updateChecking = true) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) { Updater.check(app, nowSeconds(), quiet = false) }
            _state.update { it.copy(updateChecking = false) }
            load()
            val fresh = Updater.available(app, result)
            say(result.error ?: if (fresh != null) "Има нова версия: ${fresh.name}" else "Имаш последната версия (${result.latest?.name ?: "—"})")
        }
    }

    /** Сваля новото APK и отваря инсталатора на Android. */
    fun installUpdate() {
        val info = _state.value.update ?: return
        if (_state.value.downloading != null) return
        if (!Updater.canInstall(app)) {
            Updater.openInstallPermission(app)
            say("Разреши „Инсталиране на неизвестни приложения“ за TradePulse24 и натисни „Обнови“ отново.")
            return
        }
        _state.update { it.copy(downloading = 0f) }
        viewModelScope.launch {
            try {
                val file = withContext(Dispatchers.IO) { Updater.download(app, info) { p -> _state.update { s -> s.copy(downloading = p) } } }
                Updater.install(app, file)
            } catch (e: Throwable) {
                say("Обновяване: " + (e.message ?: e.javaClass.simpleName))
            } finally {
                _state.update { it.copy(downloading = null) }
            }
        }
    }

    fun toggle(key: String) {
        val now = _state.value.selection
        setSelection(if (key in now) now - key else now + key)
    }

    /** Версия 11: следи комбинациите само „на хартия“ (on) или ги махни оттам. */
    fun setPaper(keys: Collection<String>, on: Boolean) {
        val at = nowSeconds()
        updateSettings { s -> s.copy(paper = if (on) s.paper + keys.filter { it !in s.paper }.associateWith { at } else s.paper - keys.toSet()) }
        viewModelScope.launch { delay(300); refresh(force = false, quiet = true) }
    }

    fun saveKey(name: String, value: String) = viewModelScope.launch {
        withContext(Dispatchers.IO) { app.secrets.set(name, value) }
        say(if (value.isBlank()) "Ключът е изтрит" else "Ключът е запазен криптирано в телефона")
        load()
    }

    /** Истинска кратка проверка на ключа при съответната услуга. */
    fun checkKey(name: String) {
        _state.update { it.copy(checking = name) }
        viewModelScope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    val key = app.secrets.get(name)
                    if (key.isEmpty()) return@runCatching "Няма запазен ключ."
                    when (name) {
                        Secrets.TIINGO -> app.http.get("https://api.tiingo.com/api/test", mapOf("Authorization" to "Token $key")).let {
                            if (it.code == 200) "Tiingo приема ключа." else "Tiingo отказа (${it.code}): ${bg.tradepulse24.engine.shortDetail(it.body, 120)}" }
                        Secrets.TWELVE -> app.http.get("https://api.twelvedata.com/api_usage", mapOf("Authorization" to "apikey $key")).let {
                            if (it.code == 200 && !it.body.contains("\"error\"")) "Twelve Data приема ключа. ${bg.tradepulse24.engine.shortDetail(it.body, 120)}" else "Twelve Data отказа: ${bg.tradepulse24.engine.shortDetail(it.body, 120)}" }
                        in Secrets.DATA, in Secrets.PRICE_EXTRA -> DataCheck.check(app.http, name, key, nowSeconds(), _state.value.settings.oandaLive)
                        else -> Assistant(app.files, app.http, app.secrets.keys()).check(name, nowSeconds())
                    }
                }.getOrElse { it.message ?: it.javaClass.simpleName }
            }
            _state.update { it.copy(checking = null, message = result) }
            load()
        }
    }

    // ---------------------------------------------------------------- моите сделки

    /** Записът на сделките чака текущия цикъл (той също ги проверява). */
    private fun trades(done: String? = null, change: (TradeBook) -> TradeBook) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) { Cycle.LOCK.withLock { app.files.saveTrades(change(app.files.trades())) } }
            if (done != null) say(done)
        } catch (e: Throwable) {
            say("Моите сделки: " + (e.message ?: e.javaClass.simpleName))
        }
        load()
    }

    private fun quote(pair: String): Double? = _state.value.prices.quotes[pair]?.price

    /**
     * „Влязох“ в една или няколко сметки (всяка със свой лот). Сделката в сметка „на хартия“ е хартиена.
     * Без сметка: валутата е на основната сметка (или USD). levels — как се следят стопът и целите.
     */
    fun enterTrades(signal: Signal, dir: Int, entry: Double, entries: List<Entered>, stop: Double?, tp1: Double?, tp2: Double?, note: String, levels: Levels) {
        val now = nowSeconds()
        val cur = _state.value.accounts.main?.currency ?: "USD"
        // Първото указание в картата ѝ: „Сложи при брокера стоп … и цел …“ → „✅ Направих го“ (без стоп — „Сложи стоп“).
        val list = entries.map { e -> MyTrades.open(signal, dir, entry, e.lots, stop, tp1, tp2, now, cur, note.trim(), e.account, e.suggested, e.riskPct, e.overrode,
            levels.follow, levels.stopFollow).copy(todo = listOf(MyTrades.TODO_LEVELS)) }
        val done = when {
            list.all { it.paper } -> "Записано на хартия — следя я като истинска, но не влиза в истинските сметки."
            list.size > 1 -> "Записано в ${list.size} сметки. Следващата стъпка е в „Моите“."
            else -> "Записано. Следващата стъпка е в „Моите“: стопът и целта при брокера."
        }
        trades(done) { book -> list.fold(book) { b, t -> MyTrades.add(b, t) } }
    }

    /**
     * „＋ Добави сделка“ — сделка без сигнал (отворена сам), в избраните сметки; следи се по моите стоп и цели.
     * openedAt — кога си влязъл при брокера; проверката на нивата започва от следващите 15 минути.
     * spec — договорът при брокера за индекс или петрол (записва се със сделката и се помни за следващия път).
     */
    fun addManualTrade(pair: String, dir: Int, entry: Double, entries: List<Entered>, stop: Double?, tp1: Double?, tp2: Double?, openedAt: Long, note: String,
                       spec: ContractSpec? = null) {
        val now = nowSeconds()
        val cur = _state.value.accounts.main?.currency ?: "USD"
        val group = MyTrades.manualGroup(pair, now)
        val list = entries.map { e -> MyTrades.manual(group, pair, dir, entry, e.lots, stop, tp1, tp2, openedAt, now, cur, note.trim(), e.account, e.suggested, e.riskPct, e.overrode, spec)
            .copy(todo = listOf(MyTrades.TODO_LEVELS)) }
        val cfd = Instruments.get(pair)?.cfd == true
        if (cfd && spec != null && spec.valid) rememberContract(pair, spec)
        val watch = when {
            stop == null -> " Без стоп: сложи го при брокера и тук („Стоп и цели“)."
            cfd -> " Не я затварям сам (цената при брокера е различна) — напомням при стопа и целите."
            _state.value.settings.autoClose -> " Следя стопа и целите от следващите 15 минути."
            else -> " Напомням при стопа и целите."
        }
        val done = when {
            list.all { it.paper } -> "Записано на хартия."
            list.size > 1 -> "Записано в ${list.size} сметки."
            else -> "Записано в „Моите сделки“."
        }
        trades(done + watch) { book -> list.fold(book) { b, t -> MyTrades.add(b, t) } }
    }

    /** Промяна на отворена сделка по id — върху текущия запис (цикълът може току-що да е затворил част). */
    private fun trade(id: String, done: String, change: (MyTrade) -> MyTrade) =
        trades(done) { book -> book.open.firstOrNull { it.id == id }?.let { MyTrades.update(book, change(it)) } ?: book }

    /** Ръчно затваряне — всички лотове или част. */
    fun closeTrade(id: String, lots: Double, price: Double, reason: String) {
        val all = _state.value.trades.open.firstOrNull { it.id == id }?.let { lots >= it.lots - 0.005 } ?: true
        trades(if (all) "Сделката е затворена и е в историята." else "Затворени ${Speech.r(lots)} лота — останалите още се следят.") {
            MyTrades.closeLots(it, id, lots, price, nowSeconds(), reason, ::quote)
        }
    }

    /** spec — договорът при брокера за индекс или петрол (сделка, записана без него, получава пари оттук нататък). */
    fun editTrade(id: String, stop: Double?, tp1: Double?, tp2: Double?, lots: Double, levels: Levels, spec: ContractSpec? = null) {
        if (spec != null) _state.value.trades.open.firstOrNull { it.id == id }?.takeIf { MyTrades.cfd(it) }?.let { rememberContract(it.pair, spec) }
        trade(id, when (levels) {
            Levels.STRATEGY -> "Следвам стратегията: стопът и целите са нейните."
            Levels.MIXED -> "Стопът следва стратегията (само към по-малък риск), целите са твоите."
            Levels.MINE -> "Сделката е обновена."
        }) { t ->
            MyTrades.edit(t, stop, tp1, tp2, lots, levels.follow, nowSeconds(), levels.stopFollow).let { if (spec != null && MyTrades.cfd(it)) it.copy(spec = spec) else it }
        }
    }

    /** Затворената от приложението сделка всъщност е отворена при брокера. */
    fun reopenTrade(id: String) = trades("Върнах я отворена. Сама няма да я затварям, докато не смениш стопа или целите.") { book ->
        val t = book.closed.firstOrNull { it.id == id }
        MyTrades.reopen(book, id, t?.let { tr -> _state.value.run?.signals?.firstOrNull { it.id == tr.signalId } })
    }

    fun fixTrade(id: String, price: Double, reason: String) = trades("Изходът е поправен.") { MyTrades.fix(it, id, price, reason, ::quote) }

    fun deleteTrade(id: String) = trades("Сделката е изтрита.") { MyTrades.delete(it, id) }

    /**
     * Бутонът под указанието „СЕГА“ за моя сделка или поръчка: „✅ Направих го“, „✅ Разбрах“, „Държа я“, „Оставям я“ — указанието е изпълнено;
     * „✅ Преместих го“ — и стопът в дневника отива на входа.
     */
    fun ackTrade(id: String, key: String, act: TradeGuide.Act) =
        trades(if (act == TradeGuide.Act.BREAKEVEN) "Записано: стопът е на входа — най-лошото вече е 0." else null) { book ->
            if (act == TradeGuide.Act.BREAKEVEN) MyTrades.breakeven(book, id, key) else MyTrades.ack(book, id, key)
        }

    // ---------------------------------------------------------------- моите поръчки при брокера

    /**
     * „✅ Сложих поръчката“ в една или няколко сметки: всяка поръчка (една или две — в двете посоки) със своя лот за всяка сметка
     * (по своя стоп; списъците са в един и същ ред на сметките).
     * Чака цената: стигне ли входа — става сделка в „Моите“; отмени ли я стратегията или изтече — казвам да я изтриеш.
     */
    fun placeOrders(signal: Signal, legs: List<Pair<OrderLeg, List<Entered>>>, note: String, levels: Levels) {
        if (legs.isEmpty() || legs.any { it.second.isEmpty() }) return
        val now = nowSeconds()
        val cur = _state.value.accounts.main?.currency ?: "USD"
        // По сметки, а във всяка — поръчките една след друга (всяка с лота си).
        val accounts = legs.first().second.size
        val list = (0 until accounts).flatMap { i ->
            legs.mapNotNull { (l, entries) -> entries.getOrNull(i)?.let { e ->
                MyTrades.place(signal, l.dir, l.type, l.entry, e.lots, l.stop, l.tp1, l.tp2, now, cur, note.trim(), e.account, e.suggested, e.riskPct, e.overrode,
                    levels.follow, levels.stopFollow)
            } }
        }
        val what = if (legs.size > 1) "двете поръчки" else "поръчката"
        val where = when {
            list.all { it.paper } -> " на хартия"
            accounts > 1 -> " в $accounts сметки"
            else -> ""
        }
        trades("Записах $what$where. Ще ти кажа, когато се изпълни" + (if (legs.size > 1) " — тогава изтрий другата." else ".")) { book ->
            list.fold(book) { b, o -> MyTrades.addOrder(b, o) }
        }
    }

    /** „✅ Изпълни се“ — поръчката стана сделка на price; другата поръчка по сигнала (в обратната посока) се маха. */
    fun fillOrder(id: String, price: Double) {
        val book = _state.value.trades
        val o = book.orders.firstOrNull { it.id == id } ?: return
        val two = MyTrades.siblings(book, o).isNotEmpty()
        val signal = _state.value.run?.signals?.firstOrNull { it.id == o.signalId }
        trades(if (two) "Записано: поръчката е сделка. Изтрий другата поръчка при брокера — тук я махнах." else "Записано: поръчката е сделка — следя я в „Моите“.") {
            MyTrades.fill(it, id, price, nowSeconds(), signal)
        }
    }

    /** „🗑 Изтрих я“ — поръчката е изтрита при брокера; тук се маха. */
    fun deleteOrder(id: String) = trades("Поръчката е махната. Ако сигналът още важи, е в „Сега“.") { MyTrades.deleteOrder(it, id) }

    /** „Сигнали“ на дадена част (now, mine, history) — от известие или бутон. */
    fun openSegment(key: String) = _state.update { it.copy(segment = key) }
    fun segmentShown() = _state.update { it.copy(segment = null) }

    /** Страница от Настройки (напр. „strategies“) — от „Сигнали“. */
    fun openSettingsPage(key: String) = _state.update { it.copy(settingsPage = key) }
    fun pageShown() = _state.update { it.copy(settingsPage = null) }

    fun autoClose(on: Boolean) = updateSettings { it.copy(autoClose = on) }

    // ---------------------------------------------------------------- моите сметки

    /** Записът на сметките чака текущия цикъл (той също ги обновява). */
    private fun accounts(done: String? = null, change: (AccountBook) -> AccountBook) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) { Cycle.LOCK.withLock { app.files.saveAccounts(change(app.files.accounts())) } }
            if (done != null) say(done)
        } catch (e: Throwable) {
            say("Сметки: " + (e.message ?: e.javaClass.simpleName))
        }
        load()
    }

    private fun account(id: String, done: String?, change: (PropAccount) -> PropAccount) =
        accounts(done) { b -> b.copy(accounts = b.accounts.map { if (it.id == id) change(it) else it }) }

    fun addAccount(a: PropAccount) = accounts("Сметката е добавена.") { it.copy(accounts = it.accounts + a) }
    fun saveAccount(a: PropAccount) = account(a.id, "Сметката е запазена.") { a }
    fun deleteAccount(id: String) = accounts("Сметката е изтрита (сделките остават в „Моите сделки“).") { b -> b.copy(accounts = b.accounts.filter { it.id != id }) }
    fun passPhase(id: String) = account(id, "Записано: мина фазата. Балансът започва отначало.") { Prop.passPhase(it, nowSeconds()) }
    fun scaleAccount(a: PropAccount, size: Double) = account(a.id, "Записано: новият размер е ${Prop.money(size, a.currency)}. Лотовете се смятат по него.") { Prop.scale(it, size, nowSeconds()) }
    fun payout(id: String, gross: Double, received: Double) = account(id, "Тегленето е записано.") { Prop.payout(it, gross, received, nowSeconds()) }
    fun syncAccount(id: String, balance: Double) = account(id, "Балансът е синхронизиран.") { Prop.sync(it, _state.value.trades, balance, nowSeconds()) }
    fun setDayFloor(id: String, floor: Double?) = account(id, if (floor == null) "Ръчното дъно е махнато." else "Днешното дъно е записано.") { Prop.setDayFloor(it, floor, nowSeconds()) }
    fun failAccount(id: String) = account(id, "Сметката е отбелязана като загубена.") { Prop.fail(it, nowSeconds()) }
    fun closeAccount(id: String) = account(id, "Сметката е приключена.") { Prop.close(it, nowSeconds()) }
    fun reopenAccount(id: String) = account(id, "Сметката е активна отново.") { Prop.reopen(it, nowSeconds()) }
    fun rulesChecked(id: String) = account(id, "Записано: правилата са проверени днес.") { it.copy(rulesCheckedAt = nowSeconds()) }

    /** Основната сметка: нейният лот е в изречението при сигнала, в известието и в гласа. */
    fun setMain(id: String) = accounts("Основна сметка: ${_state.value.accounts.get(id)?.name.orEmpty()} — лотът при сигналите е за нея.") { it.copy(mainId = id) }

    /** „Първи стъпки“ → „Сметки“ с формуляра за нова сметка от този вид. */
    fun startAdd(kind: String) = _state.update { it.copy(addKind = kind) }
    fun addShown() = _state.update { it.copy(addKind = null) }

    // ---------------------------------------------------------------- моите правила

    /** „Моите правила“: рискът, стоповете и паузата около новините — за всички сметки. Собственият риск на сметка остава. */
    fun saveRules(rules: MyRules, newsMinutes: Int) = viewModelScope.launch {
        withContext(Dispatchers.IO) { Settings.save(app.files.settings, app.files.settings().copy(rules = rules, rulesChosen = true, newsGuardMinutes = newsMinutes)) }
        say("Правилата са запазени — важат за всички сметки.")
        load()
    }

    /** „Първи стъпки“: начинаещ или опитен. Изборът важи за всички сметки — и за тези със собствен риск. */
    fun choosePreset(rules: MyRules) = viewModelScope.launch {
        try {
            withContext(Dispatchers.IO) {
                Cycle.LOCK.withLock {
                    Settings.save(app.files.settings, app.files.settings().copy(rules = rules, rulesChosen = true))
                    val b = app.files.accounts()
                    if (b.accounts.any { it.riskPct != null }) app.files.saveAccounts(b.copy(accounts = b.accounts.map { it.copy(riskPct = null) }))
                }
            }
            say("Избрано „${MyRules.name(rules)}“: риск ${Prop.pct(rules.riskPct)} на сделка във всички сметки. Промени в „Сметки“ → „Моите правила“.")
        } catch (e: Throwable) {
            say("Моите правила: " + (e.message ?: e.javaClass.simpleName))
        }
        load()
    }

    /** Всички сметки — по „Моите правила“ (без собствен риск). */
    fun clearOwnRisk() = accounts("Всички сметки са по „Моите правила“.") { b -> b.copy(accounts = b.accounts.map { it.copy(riskPct = null) }) }

    /**
     * Инструмент, избран в „🧮 Колко лота?“ или „＋ Добави сделка“: цената му и курсът за превръщане в сметките се теглят 24 часа.
     * Ако сега липсват (или са на повече от 30 мин) и има ключ за цени — обновява веднага, тихо, за да има вход и лот.
     */
    fun watchPair(pair: String) {
        val inst = Instruments.get(pair) ?: return
        val s = _state.value
        val currencies = s.accounts.active.map { it.currency }.toSet().ifEmpty { setOf("USD") }
        val now = nowSeconds()
        // Осемте основни се теглят винаги — следи се само ако нещо от нужното е извън тях.
        val needed = setOf(pair) + Risk.needs(pair, currencies, s.settings.contract(pair))
        if (needed.all { Instruments.get(it)?.core == true }) return
        // Индекс или петрол — цената е само от OANDA: без включен ключ за нея няма какво да се тегли веднага.
        val able = s.settings.prices(s.keyset()).any { PriceSources.supports(it, inst) }
        viewModelScope.launch {
            withContext(Dispatchers.IO) { Settings.save(app.files.settings, app.files.settings().watching(pair, now)) }
            fun stale(p: String) = s.prices.quotes[p]?.let { now - it.time > 1800 } ?: true
            // Веднъж на 5 минути за двойка — ако източникът я няма, не се тегли отново при всяко избиране.
            val tried = forced[pair]?.let { now - it < 300 } == true
            if (needed.any(::stale) && s.keyset().hasPrices && able && !tried) {
                forced[pair] = now
                if (_state.value.refreshing) again = true else refresh(force = true, quiet = true)
            } else load()
        }
    }

    /**
     * Договорът на индекс или петрол, въведен в „🧮 Колко лота?“ или „＋ Добави сделка“ — помни се (последният за инструмента),
     * за да не се пише всеки път. Без презареждане на всичко — само настройките.
     */
    fun rememberContract(pair: String, spec: ContractSpec) {
        if (Instruments.get(pair)?.cfd != true || !spec.valid || _state.value.settings.contracts[pair] == spec) return
        updateSettings { it.copy(contracts = it.contracts + (pair to spec)) }
    }

    /** Кога за последно е теглено веднага заради избран инструмент; и дали да се тегли пак след текущото обновяване. */
    private val forced = HashMap<String, Long>()
    @Volatile private var again = false

    /** Графиката на сигнала, по който е сделката (ако сигналът още е в списъка). */
    fun chartFor(t: MyTrade) {
        val s = _state.value.run?.signals.orEmpty().firstOrNull { it.id == t.signalId }
        if (s != null) openChart(s) else say("Сигналът вече не е в списъка — графиката не може да се отвори.")
    }
}

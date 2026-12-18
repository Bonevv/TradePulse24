package bg.tradepulse24.engine

import kotlinx.serialization.Serializable
import java.io.File

/**
 * Ключовете се пазят криптирани от приложението; тук само се подават. Никога не се записват в обикновени файлове.
 * extra — платените AI доставчици (openai, anthropic…) и услугите за данни (jblanked, fmp, finnhub, alphavantage).
 */
data class Keys(val tiingo: String = "", val twelve: String = "", val groq: String = "", val gemini: String = "", val extra: Map<String, String> = emptyMap()) {
    val hasPrices: Boolean get() = PriceSources.ALL.any { has(it) }

    fun get(name: String): String = when (name) {
        "tiingo" -> tiingo; "twelve" -> twelve; AiClient.GROQ -> groq; AiClient.GEMINI -> gemini
        else -> extra[name].orEmpty()
    }.trim()

    fun has(name: String) = get(name).isNotEmpty()

    /** Ключовете за AI по доставчик (само попълнените). */
    fun ai(): Map<String, String> = AiClient.ALL.associateWith { get(it) }.filterValues { it.isNotEmpty() }

    /** Безплатен AI (за превод на заглавия) и какъвто и да е AI (за въпроси, обяснения, обзор). */
    val hasFreeAi: Boolean get() = groq.isNotBlank() || gemini.isNotBlank()
    val hasAi: Boolean get() = ai().isNotEmpty()
}

@Serializable
data class Settings(
    /** Следени комбинации "стратегия-графика|инструмент". null = препоръчаните от честния тест. */
    val selected: Set<String>? = null,
    /** Версия 11: следени само „на хартия“ (за наблюдение, без истински пари): комбинация → кога е добавена. Виж Paper. */
    val paper: Map<String, Long> = emptyMap(),
    /** Стил на търговия: "day" (дневна), "swing" (суинг) или "all" (и двете). */
    val tradeStyle: String = "all",
    val notifySignals: Boolean = true,
    /** Главният ключ за всички гласови съобщения. */
    val voiceOn: Boolean = true,
    val speakSignals: Boolean = true,
    val speakNew: Boolean = true,
    val speakFills: Boolean = true,
    /** Приключени и отменени сделки — по подразбиране само известие, без глас. */
    val speakExits: Boolean = false,
    val speakStops: Boolean = false,
    val notifyEvents: Boolean = true,
    val speakEvents: Boolean = true,
    /** Колко минути преди важна новина да напомня. 0 = без напомняне. */
    val eventMinutes: Int = 15,
    /** "high" — само важните (червените); "medium" — и средните. */
    val eventImpact: String = "high",
    val speakResults: Boolean = true,
    /** Колко минути преди и след важна новина съветът за вход е „изчакай“. 0 = без пауза. */
    val newsGuardMinutes: Int = 15,
    /** AI обяснява сама важните новини преди и след излизането им (иска ключ за AI). Другите — с бутона „Обясни с AI“. */
    val aiExplain: Boolean = false,
    val headlineAi: Boolean = true,
    val speakHeadlines: Boolean = true,
    val briefAuto: Boolean = true,
    val briefHour: Int = 8,
    val briefSpeak: Boolean = false,
    val quietFrom: Int = 23,
    val quietTo: Int = 7,
    val speechRate: Float = 1.0f,
    val shortAnswers: Boolean = true,
    /** Чети отговорите на AI на глас и при писан въпрос (при гласов въпрос — винаги). */
    val speakAnswers: Boolean = false,
    val feeds: List<Feed> = Feeds.DEFAULT,
    /** Редът на AI доставчиците: първият с ключ отговаря, при лимит или грешка — следващият. */
    val aiOrder: List<String> = AiClient.DEFAULT_ORDER,
    val groqModel: String = "",
    val geminiModel: String = "",
    /** Ръчно зададени модели за платените доставчици (празно = автоматично / подразбиращият се). */
    val aiModels: Map<String, String> = emptyMap(),
    /** „Друг“ доставчик, съвместим с OpenAI: адрес (напр. https://…/v1). Ключът е в криптираното хранилище. */
    val customAiBase: String = "",
    /** Най-много платени AI заявки на ден (общо за всички платени доставчици). */
    val paidAiLimit: Int = 100,
    /** Редът на източниците на резултати в календара и изключените. */
    val resultOrder: List<String> = Results.DEFAULT_ORDER,
    val resultOff: Set<String> = emptySet(),
    /** Източниците на календара (CalendarSources). Платените се ползват само ако има ключ. */
    val calendarOn: Set<String> = CalendarSources.DEFAULT_ON,
    /** Редът на източниците на цени и изключените. Първият с ключ е основен, следващите — резерв. */
    val priceOrder: List<String> = PriceSources.DEFAULT_ORDER,
    val priceOff: Set<String> = emptySet(),
    /** OANDA: false = демо сметка (api-fxpractice), true = истинска сметка (api-fxtrade). */
    val oandaLive: Boolean = false,
    /** Старо (до версия 5): сметката от Настройки. При първото пускане става „Лична сметка“ в „Сметки“ (Migrate), а balance — 0. */
    val balance: Double = 0.0,
    val accountCurrency: String = "USD",
    val riskPct: Double = 1.0,
    /** „Моите правила“ (Сметки): рискът и стоповете за всички сметки; rulesChosen — избрал ли е потребителят как търгува. */
    val rules: MyRules = MyRules(),
    val rulesChosen: Boolean = false,
    /** При сигнала: само изречението (false) или и подробностите — цени, лот по сметки, тест, защо (true). */
    val showDetails: Boolean = false,
    /** Сделките от „Влязох“ се затварят сами в дневника при стоп, цел или изход на стратегията (иначе — само напомняне). */
    val autoClose: Boolean = true,
    /** Гласови напомняния за „Моите сметки“ (лимити, личен стоп, новини, теглене) и вечерният преглед. */
    val speakProp: Boolean = true,
    /** Хранилище в GitHub за обновления ("собственик/име"); празно = това, от което е компилирано. */
    val updateRepo: String = "",
    /**
     * Инструменти извън избраните стратегии, избрани наскоро в „🧮 Колко лота?“ или „＋ Добави сделка“ (двойка → кога):
     * цената им се тегли 24 часа, за да има вход и лот. Отворените сделки се следят и без това.
     */
    val watch: Map<String, Long> = emptyMap(),
    /**
     * Договорът при брокера за индексите и петрола (инструмент → размер и валута на печалбата), въведен последно —
     * за да не се пише всеки път. Един за всички сметки: ако брокерите ти се различават, смени го преди сделката.
     */
    val contracts: Map<String, ContractSpec> = emptyMap(),
    /**
     * Разходите при моя брокер по инструмент (спред и комисиона). Ако са над тези от стрес теста (двоен спред), шансът и очакваният
     * резултат се смятат с разликата (BrokerCosts). Празно — както в теста.
     */
    val broker: Map<String, BrokerCost> = emptyMap(),
    /** Часовете, в които мога да търгувам (София): очакваният резултат и препоръката за 15 мин. и 1 час са по тях (TradeHours). */
    val hours: TradeHours = TradeHours(),
) {
    /** Запомненият договор за CFD (null — двойка, метал или още не е въведен). */
    fun contract(pair: String): ContractSpec? = contracts[pair]?.takeIf { it.valid && Instruments.get(pair)?.cfd == true }

    /** Двойките, чиято цена се тегли заради „🧮 Колко лота?“ / „＋ Добави сделка“. */
    fun watched(now: Long): Set<String> = watch.filterValues { it >= now - WATCH_SECONDS }.keys.filter { Instruments.get(it) != null }.toSet()

    /** Отбелязва двойката като нужна сега; старите се махат. */
    fun watching(pair: String, now: Long): Settings = copy(watch = watch.filterValues { it >= now - WATCH_SECONDS } + (pair to now))

    fun speaks(e: SignalEvent): Boolean = voiceOn && speakSignals && when (e) {
        is SignalEvent.New -> speakNew
        is SignalEvent.Filled -> speakFills
        is SignalEvent.Closed, is SignalEvent.Cancelled -> speakExits
        is SignalEvent.StopMoved -> speakStops
    }

    /** Следените комбинации, само от избрания стил. */
    fun selection(catalog: Catalog): Set<String> =
        (selected ?: catalog.defaults(style = tradeStyle).toSet()).filter { catalog.styleOk(it.substringBefore('|'), tradeStyle) }.toSet()

    fun quiet(now: Long): Boolean {
        if (quietFrom == quietTo) return false
        val h = MarketTime.sofia(now).hour
        return if (quietFrom < quietTo) h in quietFrom until quietTo else h >= quietFrom || h < quietTo
    }

    fun impactOk(impact: String): Boolean = impact == "high" || (eventImpact == "medium" && impact == "medium")

    /** Общото напомняне преди новината ще дойде (то казва и как засяга моите сделки — отделно напомняне не трябва). */
    fun remindsEvent(e: CalendarEvent): Boolean = notifyEvents && eventMinutes > 0 && !e.tentative && e.currency in Instruments.CURRENCIES && impactOk(e.impact)

    /** Моделите по доставчик: ръчните + старите полета за Groq и Gemini. */
    fun models(): Map<String, String> = aiModels + mapOf(AiClient.GROQ to groqModel, AiClient.GEMINI to geminiModel)

    fun model(provider: String): String = models()[provider].orEmpty()

    /** Включените източници на резултати, по реда им. */
    fun results(): List<String> = Results.normalize(resultOrder).filter { it !in resultOff }

    /** Включените източници на календара, за които има нужния ключ. */
    fun calendars(keys: Keys): List<String> = CalendarSources.ALL.filter { it in calendarOn && (CalendarSources.KEY[it]?.let { k -> keys.has(k) } ?: true) }

    /** Източниците на цени по реда им: включени и с ключ. */
    fun prices(keys: Keys): List<String> = PriceSources.normalize(priceOrder).filter { it !in priceOff && keys.has(it) }

    /** Вида на всеки източник на заглавия (за реда на резултатите). */
    fun feedKinds(): Map<String, String> = feeds.associate { it.id to it.kind }

    companion object {
        /** Колко дълго се тегли цената на двойка, избрана в „🧮 Колко лота?“ / „＋ Добави сделка“. */
        const val WATCH_SECONDS = 24 * 3600L
        fun load(file: File): Settings = runCatching { JSON.decodeFromString(serializer(), file.readText()) }.getOrDefault(Settings())
            .let { s -> s.copy(feeds = Feeds.merge(s.feeds), aiOrder = AiClient.normalize(s.aiOrder), resultOrder = Results.normalize(s.resultOrder), priceOrder = PriceSources.normalize(s.priceOrder)) }
        fun save(file: File, settings: Settings) = writeAtomic(file, JSON.encodeToString(serializer(), settings))
    }
}

package bg.tradepulse24.app.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.app.Secrets
import bg.tradepulse24.engine.AiClient
import bg.tradepulse24.engine.CalendarSources
import bg.tradepulse24.engine.Claude
import bg.tradepulse24.engine.DataKeys
import bg.tradepulse24.engine.Feed
import bg.tradepulse24.engine.PriceSources
import bg.tradepulse24.engine.Results

/**
 * Пълното описание зад иконата „?“: какво е, цена, как се включва, какво да очакваш,
 * колко от този вид могат да работят заедно и с кое се препоръчва.
 */
internal data class Guide(
    val title: String,
    val cost: Cost?,
    val what: String,
    val price: String = "",
    val how: String = "",
    val expect: String = "",
    val many: String = "",
    val combo: String = "",
)

/** Малката икона „?“. Отваря прозорец само с текст. */
@Composable
internal fun HelpIcon(g: Guide?, modifier: Modifier = Modifier) {
    if (g == null) return
    var open by remember { mutableStateOf(false) }
    Box(modifier.padding(horizontal = 4.dp).size(26.dp).border(1.dp, Info.copy(alpha = 0.7f), CircleShape).clickable { open = true }
        .semantics { contentDescription = "Описание: ${g.title}" }, contentAlignment = Alignment.Center) {
        Text("?", color = Info, fontWeight = FontWeight.Bold, fontSize = 14.sp)
    }
    if (open) AlertDialog(
        onDismissRequest = { open = false },
        confirmButton = { TextButton(onClick = { open = false }) { Text("Разбрах") } },
        title = { Text(g.title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold) },
        containerColor = androidx.compose.material3.MaterialTheme.colorScheme.surfaceContainerHigh,
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState())) {
                g.cost?.let { Row(Modifier.padding(bottom = 6.dp)) { Pill(it.label, it.color) } }
                Part("Какво е", g.what)
                Part("Цена", g.price)
                Part("Как се включва", g.how)
                Part("Какво да очакваш", g.expect)
                Part("Колко могат да работят заедно", g.many)
                Part("С кое се препоръчва и защо", g.combo)
            }
        },
    )
}

@Composable
private fun Part(title: String, text: String) {
    if (text.isBlank()) return
    Text(title.uppercase(), color = Info, fontWeight = FontWeight.Bold, fontSize = 11.sp, letterSpacing = 0.8.sp, modifier = Modifier.padding(top = 12.dp, bottom = 2.dp))
    Text(text, fontSize = 14.sp, lineHeight = 20.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface)
}


/** Кутийка „Колко / Препоръка“ над всеки раздел с източници. */
@Composable
internal fun TipBox(many: String, best: String) {
    Column(Modifier.fillMaxWidth().padding(bottom = 6.dp).background(Info.copy(alpha = 0.08f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        TipLine("Колко", many)
        TipLine("Препоръка", best, Modifier.padding(top = 6.dp))
    }
}

@Composable
private fun TipLine(label: String, text: String, modifier: Modifier = Modifier) {
    Row(modifier) {
        Text(label, color = Info, fontWeight = FontWeight.Bold, fontSize = 12.sp, modifier = Modifier.width(78.dp))
        Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Важно съобщение в оцветена кутийка (предупреждение или сведение). */
@Composable
internal fun Notice(text: String, color: androidx.compose.ui.graphics.Color = Warn) {
    Row(Modifier.fillMaxWidth().padding(bottom = 6.dp).background(color.copy(alpha = 0.10f), RoundedCornerShape(12.dp)).padding(horizontal = 12.dp, vertical = 10.dp)) {
        Box(Modifier.padding(top = 5.dp).size(8.dp).background(color, CircleShape))
        Text(text, fontSize = 13.sp, lineHeight = 18.sp, color = androidx.compose.material3.MaterialTheme.colorScheme.onSurface, modifier = Modifier.padding(start = 10.dp))
    }
}

/**
 * Един ред за източник (цени, календар, AI, резултати): номер по ред, име, цена и състояние, „?“, ▲▼ и превключвател.
 * Състоянието минава на нов ред, ако не се събира до цената — нищо не се смачква.
 */
@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
internal fun SourceRow(
    title: String,
    cost: Cost?,
    status: String?,
    statusColor: androidx.compose.ui.graphics.Color,
    active: Boolean,
    guide: Guide?,
    rank: Int? = null,
    onUp: (() -> Unit)? = null,
    onDown: (() -> Unit)? = null,
    checked: Boolean? = null,
    onCheck: ((Boolean) -> Unit)? = null,
    note: String? = null,
    extra: @Composable (() -> Unit)? = null,
) {
    val scheme = androidx.compose.material3.MaterialTheme.colorScheme
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (rank != null) Box(Modifier.size(28.dp).background((if (active) Info else Muted).copy(alpha = if (active) 0.16f else 0.10f), CircleShape), contentAlignment = Alignment.Center) {
                Text("$rank", color = if (active) Info else Muted, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
            Column(Modifier.weight(1f).padding(start = if (rank != null) 12.dp else 0.dp)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = if (active) scheme.onSurface else Muted, maxLines = 2)
                androidx.compose.foundation.layout.FlowRow(Modifier.padding(top = 3.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    cost?.let { Pill(it.label, it.color) }
                    if (!status.isNullOrBlank()) Text(status, color = statusColor, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.align(Alignment.CenterVertically))
                }
                if (!note.isNullOrBlank()) Text(note, color = Muted, fontSize = 12.sp, lineHeight = 16.sp, modifier = Modifier.padding(top = 2.dp))
            }
            HelpIcon(guide)
            if (onUp != null || onDown != null) Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Arrow("▲", onUp)
                Arrow("▼", onDown)
            }
            if (checked != null && onCheck != null) androidx.compose.material3.Switch(checked, onCheck, Modifier.padding(start = 4.dp))
        }
        extra?.let { Column(Modifier.padding(start = if (rank != null) 40.dp else 0.dp)) { it() } }
    }
}

@Composable
private fun Arrow(text: String, onClick: (() -> Unit)?) {
    Box(Modifier.size(width = 34.dp, height = 24.dp).let { if (onClick != null) it.clickable(onClick = onClick) else it }
        .semantics { contentDescription = if (text == "▲") "нагоре" else "надолу" }, contentAlignment = Alignment.Center) {
        Text(text, fontSize = 12.sp, color = if (onClick != null) Info else Muted.copy(alpha = 0.35f))
    }
}

/** Заглавие на раздел с „?“ вдясно. */
@Composable
internal fun SectionHead(text: String, guide: Guide?) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        SectionTitle(text, Modifier.weight(1f))
        HelpIcon(guide, Modifier.padding(top = 8.dp))
    }
}

internal object Guides {
    // ------------------------------------------------------------------ раздели

    val KEYS = Guide("Ключове", null,
        "Ключ (API key) е паролата, с която приложението пита дадена услуга за данни от твое име. Без ключ услугата не отговаря.",
        "До всеки ключ пише дали е безплатен, частично безплатен или платен. „Цената не е потвърдена“ значи, че не успях да я проверя — виж в сайта на услугата.",
        "1. Натисни „Вземи ключ“ — отваря се страницата на услугата.\n2. Регистрирай се и копирай ключа.\n3. Постави го в полето и натисни „Запази“.\n4. „Провери“ прави истинска заявка и казва дали ключът работи и какво дава.",
        "Ключовете се пазят криптирани само в този телефон (Android Keystore). Не се записват в GitHub, в логовете или в чата. „Изтрий“ ги маха напълно.",
        "Нужен е поне един ключ за цени. Всичко останало е по желание — приложението работи и без тях, само с по-малко данни.",
        "Минимум, изцяло безплатно: Tiingo + Twelve Data (цени) и Groq + Gemini (AI). Това покрива сигналите, графиките, превода на заглавия и въпросите.")

    val PRICES = Guide("Цени и графики — източници", null,
        "Откъде идват 15-минутните свещи за осемте инструмента. От тях се смятат сигналите и се рисуват графиките. Часовите свещи се сглобяват от 15-минутните, дневните идват от Twelve Data (ако има ключ) или също се сглобяват.",
        "Безплатни: Tiingo, Twelve Data, OANDA (демо сметка). Платен: Polygon / Massive. Tiingo и Twelve Data имат и платени планове със същия ключ — само по-високи лимити.\n\nНе са вградени: TraderMade (безплатно само около 1000 заявки на месец — не стигат и за 2 дни) и cTrader / брокерски платформи (искат регистрирано приложение и вход в сметката).",
        "Въведи ключа в Ключове → Цени, после тук включи източника и го премести с ↑ ↓.",
        "Ползва се първият включен източник с ключ. Ако откаже, достигне лимит или не отговори, приложението минава към следващия и записва до кога първият е блокиран. До всеки източник пише откъде е последната цена.",
        "Колкото искаш, но наведнъж работи само един — останалите са резерв. Повече от 2–3 не е нужно.",
        "Препоръка: Tiingo (основен) + Twelve Data (резерв и дневни свещи) — и двата безплатни. Ако имаш демо сметка в OANDA, сложи я трета: цените са като у брокер и тя рядко е претоварена. Polygon — само ако вече плащаш за него.")

    val CALENDAR = Guide("Календар — източници", null,
        "Откъде идват икономическите новини (часове, прогнози, важност). ForexFactory дава безплатно само текущата седмица — от неделя до събота. Новата седмица се появява в неделя. Файл за следващата седмица вече няма (адресът дава 404), затова за дните след нея има отделни източници.",
        "Безплатни: ForexFactory, ONS, датите на централните банки. С платен ключ: FMP, Finnhub, Trading Economics.\n\nНе са вградени и защо:\n• JBlanked — дава резултати, но данните му са от ForexFactory/MQL5; не е проверено дали стига до следващата седмица.\n• FXStreet календар — само с договор.\n• BLS (САЩ) — отказва автоматични заявки.\n• Статистика Канада, Австралия, Нова Зеландия — нямат календар в машинно четим вид.\n• Канадската и Новозеландската банка — сайтовете им отказват автоматични заявки, затова датите им не са вградени.\n• Investing.com — няма официален API.",
        "Включи източниците с превключвателя. Платените искат ключ в Ключове → Данни; без ключ се пропускат.",
        "Тази седмица: всичко от ForexFactory. Следващите 3 седмици: решенията за лихвите на 6 банки, важните данни за Великобритания и — с платен ключ — пълният календар с прогнози. При всяка новина пише от кой източник е. До всеки източник пише кога е проверен и колко събития е дал.",
        "Всички могат да са включени едновременно. Повторенията се махат: в седмицата на ForexFactory остава само неговото; след нея при две еднакви събития остава по-пълното (платен източник → ONS → централни банки).",
        "Препоръка (безплатно): ForexFactory + Централни банки + ONS. Така винаги виждаш лихвените решения напред.\nЗа пълни следващи седмици с прогнози добави ЕДИН платен — FMP или Finnhub. Два платени не са нужни: дават едно и също.")

    val AI = Guide("AI доставчици", null,
        "AI превежда и оценява заглавията, отговаря на въпросите към Пулс, обяснява новините и прави сутрешния обзор.",
        "Groq и Gemini са безплатни (с дневен лимит). Mistral и OpenRouter са частично безплатни. OpenAI, Claude, DeepSeek и xAI са платени — плащаш според използването.",
        "Въведи ключ в Ключове. Тук подреди доставчиците с ↑ ↓ и (по желание) впиши модел.",
        "Въпроси, обяснения и обзор: отговаря първият с ключ. При грешка, отказ или лимит минава към следващия. Под отговора пише кой е отговорил и дали е платен.\nЗаглавията (много заявки) — винаги само Groq/Gemini, за да не харчат пари.",
        "Всички могат да имат ключ. Наведнъж отговаря един — другите са резерв. Платените заявки имат общ дневен лимит (по-долу).",
        "Препоръка: Groq + Gemini (безплатни, взаимен резерв). Ако искаш по-умни отговори — добави един платен най-горе: Claude или OpenAI за качество, DeepSeek за най-ниска цена. Лимитът от 50–100 платени заявки на ден пази от изненадваща сметка.")

    val RESULTS = Guide("Резултати от календара", null,
        "Безплатният календар казва кога излиза новината и прогнозата, но не и резултата. Резултатът се търси в 4 вида източници.",
        "Официалните статистики, заглавията и AI (с Groq/Gemini) са безплатни. JBlanked и FMP искат ключ — цената им не е потвърдена.",
        "Включи или изключи всеки ред с превключвателя и го подреди с ↑ ↓.",
        "До 3 часа след новината резултатът се попълва. Ако по-горен източник даде друго число, то заменя по-долното. При новината пише откъде е резултатът. Ако никой не го даде, пише „няма данни“.",
        "Всичките 4 могат да работят заедно — така е най-сигурно.",
        "Препоръка: редът по подразбиране — официални → услуга с ключ → заглавия → AI. AI е последен, защото е най-несигурен.")

    val FEEDS = Guide("Източници на заглавия", null,
        "RSS новините, които приложението чете на 30 минути (на 5 минути около важна новина). От тях идват заглавията, тонът към валутите и част от резултатите.",
        "Всички RSS са безплатни и без ключ. Finnhub и Alpha Vantage искат ключ с безплатен план.",
        "Включи източника с превключвателя. С ✎ сменяш адреса, ако се е променил. Най-долу можеш да добавиш свой RSS.",
        "До всеки източник пише OK и броя заглавия или грешката. AI превежда до 20 нови заглавия на проверка, затова твърде много източници само забавят превода.",
        "Няма ограничение, но 3–5 новинарски + централните банки + 1–2 статистики стигат.",
        "Препоръка: FXStreet + investingLive (централни банки) + Google News: Forex; всички централни банки; Статистика Канада. Finnhub — ако имаш ключ (дава и Forex новини, и проверка на календара).")

    // ------------------------------------------------------------------ цени

    private val TIINGO = Guide("Tiingo", Cost.FREE,
        "Американска услуга за пазарни данни. Дава 15-минутни свещи за валутите и златото.",
        "Безплатен план: 50 заявки на час и 1000 на ден — стига за 8 инструмента на 15 минути. Платените планове (по-високи лимити) са със същия ключ — цената виж в сайта.",
        "tiingo.com → регистрация → Account → API Token. Постави го в Ключове → Цени.",
        "Обновяване на 15 минути в работно време. При лимит приложението чака до следващия час и минава към резерва.",
        "Един ключ е достатъчен.",
        "Най-добре като основен, с Twelve Data като резерв.")

    private val TWELVE = Guide("Twelve Data", Cost.FREE,
        "Услуга за пазарни данни. Дава 15-минутни и дневни свещи.",
        "Безплатен план: 800 заявки на ден, 8 в минута. Платените планове са със същия ключ — цената виж в сайта.",
        "twelvedata.com → регистрация → API Keys. Постави го в Ключове → Цени.",
        "Заради лимита в минута приложението прави пауза от около 10 секунди между инструментите. Дневните свещи идват от тук на 3 часа.",
        "Един ключ е достатъчен.",
        "Резерв след Tiingo и източник на дневните свещи. Може и като единствен.")

    private val OANDA = Guide("OANDA (демо сметка)", Cost.FREE,
        "Брокер с публичен API (v20). Цените са средната цена (mid) от брокера — като в платформата му.",
        "Демо сметката е безплатна и не иска пари. С истинска сметка API също е без такса. В някои държави OANDA не приема клиенти — ще разбереш при регистрацията.",
        "1. oanda.com → отвори демо сметка (fxTrade Practice).\n2. Влез → Manage API Access → Generate — това е токенът.\n3. Постави го в Ключове → Цени → OANDA.\n4. Тук избери „демо“ или „истинска сметка“ — токенът на едната не работи на другата.\n5. „Провери“ тегли EUR/USD и показва последната цена.",
        "Свещи по 15 минути, до 5000 наведнъж (около 2 месеца история). Без дневен лимит на заявките за лично ползване.",
        "Един токен е достатъчен.",
        "Добър резерв след Tiingo и Twelve Data или основен източник, ако търгуваш при OANDA — тогава сигналите са по същите цени като у брокера.")

    private val POLYGON = Guide("Polygon / Massive", Cost.PAID,
        "Голяма американска услуга за пазарни данни (от 2025 г. под името Massive). Дава 15-минутни агрегати за валутите и златото.",
        "Безплатният им план дава данни само до края на предишния ден и 5 заявки в минута — не стига за сигнали. Нужен е платен план за валути — цената виж в сайта (тук не е потвърдена).",
        "polygon.io (massive.com) → Dashboard → API Keys. Постави го в Ключове → Цени → Polygon и го включи тук.",
        "Форматът е по документацията им, но не е проверен с истински ключ — „Провери“ ще покаже дали работи. Ако планът ти не включва тези данни, пише „не дава тези данни с този план“.",
        "Един ключ.",
        "Само ако вече плащаш за Polygon. За лично ползване безплатните (Tiingo, Twelve Data, OANDA) стигат.")

    // ------------------------------------------------------------------ календар

    private val FF = Guide("ForexFactory", Cost.FREE,
        "Най-използваният Forex календар. Приложението чете безплатния му файл (faireconomy).",
        "Безплатно, без ключ.",
        "Включен е по подразбиране.",
        "Цялата текуща седмица (неделя – събота) с час, важност, прогноза и предишна стойност. Резултатите обикновено липсват — те идват от раздел „Резултати“. Новата седмица се появява в неделя. Обновяване на час.",
        "Един.",
        "Основата на календара. Винаги го дръж включен. За следващите седмици добави централните банки и ONS (безплатни) или FMP/Finnhub (платени).")

    private val ONS = Guide("ONS — статистика на Великобритания", Cost.FREE,
        "Официалният календар на публикациите на британската статистика (Office for National Statistics), като RSS.",
        "Безплатно, без ключ.",
        "Включен е по подразбиране.",
        "За следващите 3 седмици: инфлация (CPI), месечен БВП, пазар на труда, продажби на дребно, PPI, производство, търговия, бюджет. С точен час, но без прогноза. Обновяване на 6 часа. В седмицата на ForexFactory не се показва (там вече са).",
        "Един.",
        "С ForexFactory и централните банки. Ако имаш FMP/Finnhub, те дават същото с прогноза и ONS остава само резерв.")

    private val BANKS = Guide("Централни банки — вградени дати", Cost.FREE,
        "Датите на решенията за лихвите, взети от официалните сайтове и вградени в приложението: ФЕД, ЕЦБ, Английската, Японската, Австралийската и Швейцарската банка.",
        "Безплатно. Не прави заявки — датите са в самото приложение.",
        "Включен е по подразбиране.",
        "Решенията за следващите 3 седмици, с час по София. Японската банка няма точен час — там пише „≈“ и няма напомняне. Датите стигат до края на 2027 г.; след това трябва обновление на приложението. Канадската и Новозеландската банка не са вградени (сайтовете им отказват автоматични заявки).",
        "Един.",
        "Винаги полезен — лихвените решения са най-важните новини. С ForexFactory и ONS.")

    private val FMP = Guide("FMP — икономически календар", Cost.CHECK,
        "Financial Modeling Prep. Пълен световен икономически календар с прогнози и резултати.",
        "Има безплатен план, но календарът може да е само в платения. Цената не е потвърдена — виж в сайта. „Провери“ до ключа казва дали календарът е достъпен с твоя план.",
        "Ключ в Ключове → Данни → FMP, после го включи тук. Същият ключ дава и резултати (раздел „Резултати“).",
        "Следващите 3 седмици за всички валути, с прогноза и важност. Обновяване на 6 часа.",
        "Един платен календар е достатъчен.",
        "С ForexFactory (тази седмица) и централните банки. Не е нужен заедно с Finnhub или Trading Economics.")

    private val FINNHUB_CAL = Guide("Finnhub — икономически календар", Cost.PAID,
        "Икономическият календар на Finnhub.",
        "Календарът е само в платения план. Безплатният ключ (за новини) не го отключва — „Провери“ ще покаже „не е достъпен“.",
        "Ключ в Ключове → Данни → Finnhub, после го включи тук.",
        "Следващите 3 седмици, с прогноза и важност. Без платен план източникът показва грешка и се пропуска — нищо друго не се чупи.",
        "Един платен календар е достатъчен.",
        "Ако вече плащаш за Finnhub. Иначе FMP е по-подходящ за лично ползване.")

    private val TE = Guide("Trading Economics", Cost.PAID,
        "Голям световен календар с прогнози на Trading Economics.",
        "Само платен. Безплатният „гост“ достъп е спрян (проверено: отговаря, че е прекратен). Абонаментът е предимно за фирми — цената виж в сайта.",
        "Ключ в Ключове → Данни → Trading Economics, после го включи тук.",
        "Следващите 3 седмици за САЩ, еврозоната, Германия, Великобритания, Япония, Австралия, Нова Зеландия, Канада и Швейцария.",
        "Един платен календар е достатъчен.",
        "Само ако вече имаш достъп. За лично ползване FMP е по-евтин вариант.")

    // ------------------------------------------------------------------ AI

    private fun ai(name: String, cost: Cost, what: String, price: String, how: String, model: String) = Guide(name, cost, what, price,
        how + "\nПостави ключа в Ключове, после в раздел AI го подреди с ↑ ↓.",
        "$model Отговаря на въпросите, обясненията и обзора по реда в раздел AI. " + (if (cost == Cost.FREE) "Ползва се и за превода на заглавията." else "Заглавията не се превеждат с него — само Groq/Gemini. Заявките се броят в дневния лимит."),
        "Всички AI могат да имат ключ едновременно — отговаря първият, другите са резерв.",
        if (cost == Cost.FREE) "Groq + Gemini заедно: ако единият стигне лимита, другият продължава." else "Един платен е достатъчен — сложи го най-горе, а Groq/Gemini под него като безплатен резерв.")

    private val AI_GUIDES = mapOf(
        AiClient.GROQ to ai("Groq", Cost.FREE, "Много бърза услуга за отворени модели (Llama, GPT-OSS).", "Безплатно, с дневен лимит на заявките. Без карта.",
            "console.groq.com → API Keys → Create. Ключът започва с gsk_.", "Моделът се избира автоматично (може и ръчно)."),
        AiClient.GEMINI to ai("Gemini", Cost.FREE, "Моделите на Google.", "Безплатно, с дневен лимит. При безплатния план Google може да ползва заявките за подобряване на продуктите си.",
            "aistudio.google.com → Get API key.", "Моделът се избира автоматично."),
        AiClient.OPENAI to ai("OpenAI (ChatGPT)", Cost.PAID, "Моделите на OpenAI.", "Само с предплатени кредити (карта). Плащаш според използването. Абонаментът ChatGPT Plus НЕ включва API.",
            "platform.openai.com → API keys → Create; зареди кредит в Billing.", "Автоматично: най-новият „mini“ модел (евтин)."),
        AiClient.CLAUDE to ai("Claude (Anthropic)", Cost.PAID, "Моделите Claude на Anthropic.", "Само с предплатени кредити. Плащаш според използването. Абонаментът claude.ai НЕ включва API.",
            "console.anthropic.com → API Keys → Create; зареди кредит в Billing.", "По подразбиране ${Claude.DEFAULT_MODEL} — най-способният и най-скъп; по-евтини: ${Claude.CHEAPER.joinToString(", ")}."),
        AiClient.MISTRAL to ai("Mistral", Cost.PARTLY, "Френски модели.", "Безплатен план „Experiment“ с ниски лимити (иска телефонен номер); над него — плащане според използването.",
            "console.mistral.ai → API Keys.", "По подразбиране mistral-small-latest."),
        AiClient.DEEPSEEK to ai("DeepSeek", Cost.PAID, "Китайски модели, много евтини.", "Предплащане — зареждаш сума. Най-ниската цена от платените.",
            "platform.deepseek.com → API keys; зареди сума.", "По подразбиране deepseek-chat."),
        AiClient.XAI to ai("xAI (Grok)", Cost.PAID, "Моделите Grok на xAI.", "Предплатени кредити. Плащаш според използването.",
            "console.x.ai → API Keys.", "Автоматично: най-новият бърз модел."),
        AiClient.OPENROUTER to ai("OpenRouter", Cost.PARTLY, "Един ключ за много модели от различни фирми.", "Ключът е безплатен. Безплатни са само моделите с „:free“ в името (с дневен лимит); другите искат кредити.",
            "openrouter.ai → Keys. За безплатно впиши модел с „:free“ в раздел AI.", "По подразбиране openrouter/auto — той е платен."),
        AiClient.CUSTOM to ai("Друг (съвместим с OpenAI)", Cost.DEPENDS, "Всяка услуга с адрес …/chat/completions (напр. собствен сървър, Together, Fireworks).", "Зависи от услугата.",
            "Впиши адреса и модела в раздел AI, ключа — в Ключове.", "Моделът е задължителен."),
    )

    // ------------------------------------------------------------------ резултати

    private val RESULT_GUIDES = mapOf(
        Results.OFFICIAL to Guide("Официални статистики", Cost.FREE, "Съобщенията на статистическите институти (StatCan и др.) от раздел Настройки → Заглавия.",
            "Безплатно.", "Включи официалните източници в Настройки → Заглавия.",
            "Най-сигурното число — първоизточник. Само за някои показатели и държави.", "", "Дръж го първи."),
        Results.API to Guide("Услуга с ключ (JBlanked / FMP)", Cost.CHECK, "Готови резултати по името на събитието.",
            "Цената на JBlanked и FMP не е потвърдена — „Провери“ до ключа показва какво дава твоят план.", "Ключ в Ключове → Данни.",
            "Пита се само когато има излязла новина без резултат.", "Стига един от двата.", "Втори след официалните."),
        Results.HEADLINES to Guide("Новинарски заглавия", Cost.FREE, "Заглавия като „… rose to 6.9% vs 6.8% expected“ от FXStreet и др.",
            "Безплатно.", "Включи новинарски източници.", "Числото се чете от заглавието по правила — бързо, но само ако заглавието го съдържа.", "", "Трети."),
        Results.AI to Guide("AI от заглавията", Cost.FREE, "Groq/Gemini четат заглавията и вадят числото.",
            "Безплатно (с ключ за Groq или Gemini).", "Нужен е ключ за Groq или Gemini.", "Най-несигурният — числото се проверява за правдоподобност.", "", "Последен."),
    )

    // ------------------------------------------------------------------ ключове за данни

    private val DATA_GUIDES = mapOf(
        DataKeys.JBLANKED to Guide("JBlanked", Cost.CHECK, "API с данните на ForexFactory/MQL5 — ползва се за резултатите на излезлите новини.",
            "Не успях да проверя цената — виж в сайта. „Провери“ показва дали ключът работи и колко резултата има днес.",
            "jblanked.com → News API → ключ. Постави го в Ключове → Данни.", "Пита се само когато има излязла новина без резултат.", "Един.", "С FMP не е нужен — двата дават едно и също."),
        DataKeys.FINNHUB to Guide("Finnhub", Cost.PARTLY, "Финансови данни. Безплатният ключ дава Forex новини; икономическият календар е платен.",
            "Безплатен план: 60 заявки в минута (новини). Календарът — само в платения.",
            "finnhub.io → Dashboard → API key. Включи го в Настройки → Заглавия и (ако плащаш) в Настройки → Календар.",
            "„Провери“ казва колко заглавия дава и дали календарът е достъпен.", "Един.", "Безплатно — като източник на новини към RSS-ите."),
        DataKeys.ALPHA_VANTAGE to Guide("Alpha Vantage", Cost.FREE, "Новини с оценка на тона (позитивен/негативен).",
            "Безплатен план: 25 заявки на ден — приложението пита най-много на 2 часа.",
            "alphavantage.co → Get free API key. Включи го в Настройки → Заглавия.", "До 50 заглавия наведнъж, с тон.", "Един.", "Допълнение към RSS новините."),
        DataKeys.TRADING_ECONOMICS to TE,
    )

    /** Описание по име на ключ, доставчик или източник. */
    fun forKey(name: String): Guide? = when (name) {
        Secrets.TIINGO -> TIINGO
        Secrets.TWELVE -> TWELVE
        DataKeys.OANDA -> OANDA
        DataKeys.POLYGON -> POLYGON
        DataKeys.FMP -> FMP
        else -> AI_GUIDES[name] ?: DATA_GUIDES[name]
    }

    fun price(id: String): Guide? = when (id) {
        PriceSources.TIINGO -> TIINGO; PriceSources.TWELVE -> TWELVE; PriceSources.OANDA -> OANDA; PriceSources.POLYGON -> POLYGON; else -> null
    }

    fun calendar(id: String): Guide? = when (id) {
        CalendarSources.FF -> FF; CalendarSources.ONS -> ONS; CalendarSources.BANKS -> BANKS
        CalendarSources.FMP -> FMP; CalendarSources.FINNHUB -> FINNHUB_CAL; CalendarSources.TE -> TE; else -> null
    }

    fun ai(id: String): Guide? = AI_GUIDES[id]
    fun result(id: String): Guide? = RESULT_GUIDES[id]

    // ------------------------------------------------------------------ заглавия

    private val FEED_NOTES = mapOf(
        "fxstreet" to "Голям Forex сайт. Бързи новини с числата на данните — добър източник и за резултатите.",
        "investinglive_cb" to "Бившият ForexLive — само новините за централните банки. Кратки и бързи.",
        "investinglive" to "Всички новини на investingLive. Много на брой — изключен е по подразбиране, за да не претоварва превода.",
        "google" to "Търсене в Google News за Forex и централни банки от последния ден. Много различни сайтове.",
        "gold" to "Google News за цената на златото.",
        "fed" to "Официалните съобщения на ФЕД — решения, речи, протоколи.",
        "ecb" to "Официалните съобщения на ЕЦБ.",
        "boe" to "Официалните новини на Английската централна банка.",
        "snb" to "Официалните новини на Швейцарската национална банка.",
        "rbnz" to "Официалните новини на Резервната банка на Нова Зеландия.",
        "boj" to "Новото на сайта на Японската банка (много технически съобщения).",
        "rba" to "Съобщенията за медиите на Австралийската банка.",
        "boc" to "Прессъобщенията на Канадската банка. Сайтът им често отказва автоматични заявки — може да показва грешка.",
        "statcan" to "The Daily на Статистика Канада — първоизточник за заетостта, инфлацията и др. в Канада.",
        "bls" to "Бюрото по трудова статистика на САЩ (заетост, инфлация). Сайтът им отказва автоматични заявки (проверено) — вероятно ще показва грешка 403.",
    )

    fun feed(f: Feed): Guide {
        val note = FEED_NOTES[f.id] ?: if (f.custom) "Твой източник, добавен ръчно." else f.name
        val cost = if (f.kind == "api") (if (f.id == DataKeys.FINNHUB) Cost.PARTLY else Cost.FREE) else Cost.FREE
        return when (f.kind) {
            "api" -> DATA_GUIDES[f.id]?.copy(title = f.name) ?: Guide(f.name, cost, note)
            "bank" -> Guide(f.name, cost, note, "Безплатно, без ключ.", "Включи с превключвателя.",
                "Решенията и речите идват като заглавия. Тонът към валутата се оценява от AI (ако има Groq/Gemini).",
                "Всички банки могат да са включени — пишат рядко.", "Включи банките на валутите, които търгуваш.")
            "official" -> Guide(f.name, cost, note, "Безплатно, без ключ.", "Включи с превключвателя.",
                "Резултатът се чете от текста на съобщението — само за някои показатели. Дава най-сигурния резултат в календара.",
                "Всички могат да са включени.", "Заедно с раздел „Резултати“: официални статистики най-горе.")
            else -> Guide(f.name, cost, note, "Безплатно, без ключ.", "Включи с превключвателя. С ✎ сменяш адреса, ако се е променил.",
                "Заглавията се превеждат и оценяват от AI. Около важна новина се проверяват на 5 минути.",
                "3–5 новинарски източника стигат — повече само забавят превода (до 20 заглавия на проверка).",
                "FXStreet + investingLive (централни банки) + Google News: Forex.")
        }
    }
}

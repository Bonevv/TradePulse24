package bg.tradepulse24.app.ui

import android.annotation.SuppressLint
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import bg.tradepulse24.app.BuildConfigInfo
import bg.tradepulse24.app.Secrets
import bg.tradepulse24.app.Voice
import bg.tradepulse24.engine.AiClient
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.MarketTime
import bg.tradepulse24.engine.Settings

private data class KeyInfo(val name: String, val title: String, val why: String, val url: String, val urlText: String)

private val KEYS = listOf(
    KeyInfo(Secrets.TIINGO, "Tiingo — цени (основен)", "Безплатно: 50 заявки на час, 1000 на ден. Стига за 8 инструмента на 15 минути.", "https://www.tiingo.com/account/api/token", "tiingo.com → Account → API Token"),
    KeyInfo(Secrets.TWELVE, "Twelve Data — цени (резерв + дневни свещи)", "Безплатно: 800 заявки на ден, 8 в минута.", "https://twelvedata.com/account/api-keys", "twelvedata.com → API Keys"),
    KeyInfo(Secrets.GROQ, "Groq — AI (основен)", "Безплатно, бърз. Ключът започва с gsk_.", "https://console.groq.com/keys", "console.groq.com → API Keys"),
    KeyInfo(Secrets.GEMINI, "Gemini — AI (резерв)", "Безплатно от Google AI Studio.", "https://aistudio.google.com/apikey", "aistudio.google.com → Get API key"),
)

@Composable
fun SettingsScreen(state: UiState, vm: MainViewModel) {
    val s = state.settings
    val context = LocalContext.current
    val voiceStatus by vm.voice.status.collectAsState()
    fun set(change: (Settings) -> Settings) = vm.updateSettings(change)
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(12.dp)) {
        Column(Modifier.widthIn(max = 760.dp).align(Alignment.CenterHorizontally)) {
            SectionTitle("Ключове (пазят се криптирани само в този телефон)")
            for (k in KEYS) KeyField(k, state.keys[k.name] == true, state.checking == k.name, vm) { runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(k.url))) } }

            SectionTitle("Глас")
            Panel {
                when (voiceStatus) {
                    Voice.Status.NO_BULGARIAN -> {
                        Hint("Няма изтеглен български глас. Отвори настройките за синтез на говор и изтегли „Български“ (Google Speech Services).", Warn)
                        TextButton(onClick = { runCatching { context.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } }) { Text("Настройки за глас →") }
                    }
                    Voice.Status.UNAVAILABLE -> Hint("Гласовият синтез не е наличен. Инсталирай „Speech Services by Google“ от Play Store.", Warn)
                    else -> {}
                }
                Toggle("Чети новите сигнали, входове и изходи", s.speakSignals) { v -> set { it.copy(speakSignals = v) } }
                Toggle("Напомняй на глас преди важни новини", s.speakEvents) { v -> set { it.copy(speakEvents = v) } }
                Toggle("Чети резултата от важните новини", s.speakResults) { v -> set { it.copy(speakResults = v) } }
                Toggle("Чети важните заглавия (оценени от AI)", s.speakHeadlines) { v -> set { it.copy(speakHeadlines = v) } }
                Toggle("Чети сутрешния обзор автоматично", s.briefSpeak) { v -> set { it.copy(briefSpeak = v) } }
                Toggle("Чети отговорите на Пулс", s.speakAnswers) { v -> set { it.copy(speakAnswers = v) } }
                var rate by rememberSaveable(s.speechRate) { mutableFloatStateOf(s.speechRate) }
                Text("Скорост на говора: ${num(rate.toDouble(), 1)}", fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                Slider(rate, { rate = it }, valueRange = 0.6f..1.6f, steps = 9, onValueChangeFinished = { set { it.copy(speechRate = rate) } })
                Text("Тихи часове (без глас, само известия): ${s.quietFrom}:00 – ${s.quietTo}:00", fontSize = 14.sp)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Hint("от"); Stepper(s.quietFrom, 0..23) { v -> set { it.copy(quietFrom = v) } }
                    Hint("до"); Stepper(s.quietTo, 0..23) { v -> set { it.copy(quietTo = v) } }
                }
                OutlinedButton(onClick = { vm.speak("Здравей! Това е TradePulse24. Нов сигнал за злато: покупка над 2650,5, стоп 2640, първа цел 2671.") }) { Text("🔊 Пробвай гласа") }
            }

            SectionTitle("Известия")
            Panel {
                Toggle("Известия за сигнали", s.notifySignals) { v -> set { it.copy(notifySignals = v) } }
                Toggle("Известия за новини (напомняния и резултати)", s.notifyEvents) { v -> set { it.copy(notifyEvents = v) } }
                Text("Напомняне преди новина", fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    for (m in listOf(0, 5, 10, 15, 30)) FilterChip(s.eventMinutes == m, { set { it.copy(eventMinutes = m) } }, label = { Text(if (m == 0) "без" else "$m мин") })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(s.eventImpact == "high", { set { it.copy(eventImpact = "high") } }, label = { Text("само важните") })
                    FilterChip(s.eventImpact == "medium", { set { it.copy(eventImpact = "medium") } }, label = { Text("и средните") })
                }
                BatteryHint()
            }

            SectionTitle("AI")
            Panel {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    FilterChip(s.aiOrder.firstOrNull() == AiClient.GROQ, { set { it.copy(aiOrder = listOf(AiClient.GROQ, AiClient.GEMINI)) } }, label = { Text("Първо Groq") })
                    FilterChip(s.aiOrder.firstOrNull() == AiClient.GEMINI, { set { it.copy(aiOrder = listOf(AiClient.GEMINI, AiClient.GROQ)) } }, label = { Text("Първо Gemini") })
                }
                Toggle("Кратки отговори (за глас)", s.shortAnswers) { v -> set { it.copy(shortAnswers = v) } }
                Toggle("Превеждай и оценявай заглавията с AI", s.headlineAi) { v -> set { it.copy(headlineAi = v) } }
                Toggle("Сутрешен обзор в делнични дни", s.briefAuto) { v -> set { it.copy(briefAuto = v) } }
                Row(verticalAlignment = Alignment.CenterVertically) { Hint("Час на обзора: "); Stepper(s.briefHour, 5..12) { v -> set { it.copy(briefHour = v) } } }
                ModelField("Модел Groq (празно = автоматично)", s.groqModel) { v -> set { it.copy(groqModel = v) } }
                ModelField("Модел Gemini (празно = автоматично)", s.geminiModel) { v -> set { it.copy(geminiModel = v) } }
            }

            SectionTitle("Източници на заглавия")
            Panel {
                for (f in s.feeds) {
                    val st = state.headlines.status[f.id]
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(f.name, fontSize = 14.sp)
                            if (st != null) Hint(if (st.ok) "OK · ${st.count} заглавия · ${MarketTime.label(st.at, state.now)}" else "Грешка: ${st.error}", if (st.ok) Muted else Warn)
                        }
                        Switch(f.enabled, { v -> set { cur -> cur.copy(feeds = cur.feeds.map { if (it.id == f.id) it.copy(enabled = v) else it }) } })
                    }
                }
            }

            SectionTitle("Данни")
            Panel {
                for (i in Instruments.ALL) Line(i.name, state.coverage[i.key]?.let { MarketTime.label(it + 900, state.now) } ?: "—")
                Hint("Последна 15-минутна свещ. Вградената история стига до края на октомври 2026; новото се дърпа с твоя ключ.")
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                Line("Версия", BuildConfigInfo.version(context))
                Line("Стратегии в каталога", "${vm.catalog.entries.size} · одобрени ${vm.catalog.approved.size}")
                Line("Каталог към", MarketTime.label(vm.catalog.dataEnd, state.now))
            }
            Spacer(Modifier.height(24.dp))
        }
    }
}

@Composable
private fun KeyField(k: KeyInfo, saved: Boolean, checking: Boolean, vm: MainViewModel, open: () -> Unit) {
    var value by rememberSaveable(k.name) { mutableStateOf("") }
    var show by rememberSaveable(k.name + "s") { mutableStateOf(false) }
    Panel(Modifier.padding(bottom = 8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(k.title, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Pill(if (saved) "запазен" else "липсва", if (saved) Buy else Muted)
        }
        Hint(k.why)
        TextButton(onClick = open) { Text("Вземи ключ: ${k.urlText} →", fontSize = 13.sp) }
        OutlinedTextField(value, { value = it.trim() }, Modifier.fillMaxWidth(), singleLine = true,
            placeholder = { Text(if (saved) "•••••••• (въведи нов, за да го смениш)" else "Постави ключа тук") },
            visualTransformation = if (show) VisualTransformation.None else PasswordVisualTransformation(),
            trailingIcon = { TextButton(onClick = { show = !show }) { Text(if (show) "скрий" else "покажи", fontSize = 12.sp) } })
        Row(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(onClick = { vm.saveKey(k.name, value); value = "" }, enabled = value.isNotBlank()) { Text("Запази") }
            if (checking) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 3.dp)
            else OutlinedButton(onClick = { vm.checkKey(k.name) }, enabled = saved) { Text("Провери") }
            if (saved) TextButton(onClick = { vm.saveKey(k.name, "") }) { Text("Изтрий", color = Sell) }
        }
    }
}

@Composable
private fun Toggle(text: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f), fontSize = 14.sp)
        Switch(value, onChange)
    }
}

@Composable
private fun Stepper(value: Int, range: IntRange, onChange: (Int) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { onChange(if (value - 1 < range.first) range.last else value - 1) }) { Text("−") }
        Text("$value:00", fontWeight = FontWeight.SemiBold)
        TextButton(onClick = { onChange(if (value + 1 > range.last) range.first else value + 1) }) { Text("+") }
    }
}

@Composable
private fun ModelField(label: String, value: String, onSave: (String) -> Unit) {
    var text by rememberSaveable(label, value) { mutableStateOf(value) }
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(top = 6.dp)) {
        OutlinedTextField(text, { text = it.trim() }, Modifier.weight(1f), label = { Text(label, fontSize = 12.sp) }, singleLine = true)
        TextButton(onClick = { onSave(text) }, enabled = text != value) { Text("OK") }
    }
}

@SuppressLint("BatteryLife")
@Composable
private fun BatteryHint() {
    val context = LocalContext.current
    val power = context.getSystemService(PowerManager::class.java)
    if (power != null && !power.isIgnoringBatteryOptimizations(context.packageName)) {
        Hint("Пестенето на батерията може да забавя фоновите проверки (особено на Samsung/Xiaomi). Разреши работа без ограничение:", Warn)
        TextButton(onClick = { runCatching { context.startActivity(Intent(AndroidSettings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + context.packageName))) } }) { Text("Без ограничение на батерията →") }
    }
}

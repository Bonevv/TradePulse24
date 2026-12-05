package bg.tradepulse24.app.ui

import android.app.Activity
import android.content.ActivityNotFoundException
import android.content.Intent
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AssistChip
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

private val QUICK = listOf(
    "Какво да следя днес?",
    "Обясни активните сигнали",
    "Кои новини днес засягат златото?",
    "Има ли риск от новини около отворените ми сделки?",
    "Какъв е тонът на последните заглавия за долара?",
)

@Composable
fun AskScreen(state: UiState, vm: MainViewModel) {
    var text by rememberSaveable { mutableStateOf("") }
    val speaking by vm.voice.speaking.collectAsState()
    val list = rememberLazyListState()
    val listen = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val said = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
            if (!said.isNullOrBlank()) vm.ask(said, spoken = true)
        }
    }
    fun startListening() {
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "bg-BG")
            .putExtra(RecognizerIntent.EXTRA_PROMPT, "Питай Пулс")
        try { vm.stopSpeaking(); listen.launch(intent) } catch (e: ActivityNotFoundException) { vm.say("Няма разпознаване на говор. Инсталирай „Google“ приложението или Gboard.") }
    }
    LaunchedEffect(state.chat.size, state.asking) { if (state.chat.isNotEmpty()) list.animateScrollToItem(state.chat.size + (if (state.asking) 1 else 0)) }

    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Пулс", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                val ready = state.settings.aiOrder.filter { state.keys[it] == true }.map { bg.tradepulse24.engine.AiClient.NAMES[it] ?: it }
                Hint(if (ready.isNotEmpty()) ready.first() + (if (ready.size > 1) ", резерв: " + ready.drop(1).joinToString() else "") + " · вижда сигналите, календара и заглавията"
                    else "Добави AI ключ в Настройки (Groq или Gemini са безплатни)", if (ready.isNotEmpty()) Muted else Warn)
            }
            Text("Глас", fontSize = 12.sp, color = Muted)
            Switch(checked = state.settings.speakAnswers, onCheckedChange = { v -> vm.updateSettings { it.copy(speakAnswers = v) } }, modifier = Modifier.padding(horizontal = 6.dp))
            if (state.chat.isNotEmpty()) TextButton(onClick = { vm.clearChat() }) { Text("Изчисти") }
        }
        LazyColumn(Modifier.weight(1f).fillMaxWidth(), state = list, contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                if (state.chat.isEmpty()) Panel {
                    Text("Питай с глас или с текст", fontWeight = FontWeight.SemiBold)
                    Hint("Натисни 🎤 и говори на български — отговорът ще бъде прочетен на глас. Пулс знае само това, което е в приложението; няма достъп до сметката ти и не търгува.")
                }
            }
            itemsIndexed(state.chat) { i, m -> Bubble(m.role == "user", m.content, onSpeak = { vm.speak(m.content) }, last = i == state.chat.lastIndex, info = state.chatInfo) }
            if (state.asking) item { Row(verticalAlignment = Alignment.CenterVertically) { CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp); Text("  Пулс мисли…", color = Muted) } }
            if (!state.asking && state.chatInfo != null && (state.chat.isEmpty() || state.chat.last().role == "user")) item { Hint("⚠ ${state.chatInfo}", Warn) }
        }
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()).padding(horizontal = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            for (q in QUICK) AssistChip(onClick = { vm.ask(q) }, label = { Text(q, fontSize = 12.sp) })
        }
        Row(Modifier.fillMaxWidth().padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
            FilledIconButton(onClick = { if (speaking) vm.stopSpeaking() else startListening() }, modifier = Modifier.size(52.dp)) { Text(if (speaking) "⏹" else "🎤", fontSize = 22.sp) }
            OutlinedTextField(text, { text = it }, Modifier.weight(1f).padding(horizontal = 8.dp), placeholder = { Text("Въпрос към Пулс…") }, maxLines = 4)
            IconButton(onClick = { vm.ask(text); text = "" }, enabled = text.isNotBlank() && !state.asking) { Icon(Icons.AutoMirrored.Filled.Send, "Изпрати") }
        }
    }
}

@Composable
private fun Bubble(mine: Boolean, text: String, onSpeak: () -> Unit, last: Boolean, info: String?) {
    Box(Modifier.fillMaxWidth(), contentAlignment = if (mine) Alignment.CenterEnd else Alignment.CenterStart) {
        Column(Modifier.widthIn(max = 620.dp).background(if (mine) MaterialTheme.colorScheme.primary.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surface, RoundedCornerShape(14.dp)).padding(12.dp)) {
            Text(text, fontSize = 15.sp, lineHeight = 21.sp)
            if (!mine) Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = onSpeak, contentPadding = PaddingValues(0.dp)) { Text("🔊 Прочети", fontSize = 12.sp) }
                Spacer(Modifier.weight(1f))
                if (last && info != null) Hint(info)
            }
        }
    }
}

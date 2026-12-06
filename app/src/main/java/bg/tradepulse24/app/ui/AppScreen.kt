package bg.tradepulse24.app.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.only
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountBox
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Face
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.flow.MutableStateFlow

enum class Tab(val label: String, val icon: ImageVector) {
    SIGNALS("Сигнали", Icons.Filled.Notifications),
    ACCOUNTS("Сметки", Icons.Filled.AccountBox),
    NEWS("Новини", Icons.Filled.DateRange),
    ASK("Пулс AI", Icons.Filled.Face),
    STRATEGIES("Стратегии", Icons.Filled.Star),
    SETTINGS("Настройки", Icons.Filled.Settings),
}

/** Телефон: долна лента. Таблет или хоризонтално: странична лента и съдържание в колони. */
@Composable
fun AppScreen(vm: MainViewModel, tabFlow: MutableStateFlow<Tab>) {
    val state by vm.state.collectAsState()
    val speaking by vm.voice.speaking.collectAsState()
    val stopButton: @Composable () -> Unit = {
        if (speaking) androidx.compose.material3.ExtendedFloatingActionButton(onClick = { vm.stopSpeaking() }, containerColor = Sell, contentColor = androidx.compose.ui.graphics.Color.White) {
            Text("⏹  Спри гласа", fontSize = 15.sp)
        }
    }
    val tab by tabFlow.collectAsState()
    val wide = LocalConfiguration.current.screenWidthDp >= 600
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) {
        state.message?.let { snackbar.showSnackbar(it); vm.say(null) }
    }
    val content: @Composable (Modifier) -> Unit = { modifier ->
        Box(modifier) {
            if (state.chartSignal != null) ChartScreen(state, vm)
            else when (tab) {
                Tab.SIGNALS -> SignalsScreen(state, vm, openSettings = { tabFlow.value = Tab.SETTINGS }, openAsk = { tabFlow.value = Tab.ASK }, openAccounts = { tabFlow.value = Tab.ACCOUNTS })
                Tab.ACCOUNTS -> AccountsScreen(state, vm)
                Tab.NEWS -> NewsScreen(state, vm)
                Tab.ASK -> AskScreen(state, vm)
                Tab.STRATEGIES -> StrategiesScreen(state, vm)
                Tab.SETTINGS -> SettingsScreen(state, vm)
            }
        }
    }
    if (wide) {
        Scaffold(snackbarHost = { SnackbarHost(snackbar) }, floatingActionButton = stopButton, contentWindowInsets = WindowInsets.safeDrawing) { padding ->
            Row(Modifier.fillMaxSize().padding(padding)) {
                NavigationRail(containerColor = MaterialTheme.colorScheme.surfaceContainerLow) {
                    for (t in Tab.entries) NavigationRailItem(selected = tab == t, onClick = { vm.closeChart(); tabFlow.value = t }, icon = { Icon(t.icon, t.label) }, label = { Text(t.label, fontSize = 11.sp) })
                }
                content(Modifier.weight(1f).fillMaxSize())
            }
        }
    } else {
        Scaffold(
            snackbarHost = { SnackbarHost(snackbar) },
            floatingActionButton = stopButton,
            contentWindowInsets = WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal),
            bottomBar = {
                NavigationBar {
                    for (t in Tab.entries) NavigationBarItem(selected = tab == t, onClick = { vm.closeChart(); tabFlow.value = t }, icon = { Icon(t.icon, t.label) }, label = { Text(t.label, fontSize = 10.sp, maxLines = 1) })
                }
            },
        ) { padding -> content(Modifier.fillMaxSize().padding(padding)) }
    }
}

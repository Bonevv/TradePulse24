package bg.tradepulse24.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import bg.tradepulse24.app.ui.AppScreen
import bg.tradepulse24.app.ui.MainViewModel
import bg.tradepulse24.app.ui.Tab
import bg.tradepulse24.app.ui.TpTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch

object BuildConfigInfo {
    fun version(context: Context): String = runCatching { context.packageManager.getPackageInfo(context.packageName, 0).versionName }.getOrNull() ?: "?"
}

class MainActivity : ComponentActivity() {
    private val tab = MutableStateFlow(Tab.SIGNALS)
    private val notifications = registerForActivityResult(ActivityResultContracts.RequestPermission()) { }

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val vm = ViewModelProvider(this)[MainViewModel::class.java]
        handle(intent)
        if (Build.VERSION.SDK_INT >= 33 && !Notifier.allowed(this)) notifications.launch(Manifest.permission.POST_NOTIFICATIONS)
        setContent { TpTheme { AppScreen(vm, tab) } }
        lifecycleScope.launch { repeatOnLifecycle(Lifecycle.State.STARTED) { vm.live() } }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handle(intent)
    }

    private fun handle(intent: Intent?) {
        when (intent?.getStringExtra(Notifier.EXTRA_TAB)) {
            "signals" -> tab.value = Tab.SIGNALS
            "accounts" -> tab.value = Tab.ACCOUNTS
            "news" -> tab.value = Tab.NEWS
            "settings" -> tab.value = Tab.SETTINGS
        }
    }
}

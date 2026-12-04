package bg.tradepulse24.app

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.FileProvider
import bg.tradepulse24.engine.UpdateInfo
import bg.tradepulse24.engine.UpdateState
import bg.tradepulse24.engine.Updates
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Обновяване от твоето GitHub хранилище: всяко компилиране в Actions прави издание v1.0.N с APK.
 * Приложението проверява на 6 часа, показва известие и при „Обнови“ сваля и отваря инсталатора на Android.
 */
object Updater {
    private const val EVERY = 6 * 3600L

    fun repo(app: TradePulseApp): String = app.files.settings().updateRepo.trim().ifBlank { BuildConfig.UPDATE_REPO }

    @Suppress("DEPRECATION")
    fun currentCode(context: Context): Int = runCatching {
        val info = context.packageManager.getPackageInfo(context.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) info.longVersionCode.toInt() else info.versionCode
    }.getOrDefault(0)

    fun available(context: Context, state: UpdateState): UpdateInfo? = state.latest?.takeIf { it.code > currentCode(context) }

    /** Проверка при GitHub. quiet: от фоновата работа — най-много веднъж на 6 часа и без грешки на екрана. */
    fun check(app: TradePulseApp, now: Long, quiet: Boolean): UpdateState {
        val old = app.files.update()
        val repo = repo(app)
        if (quiet && (now - old.checked < EVERY || !Updates.valid(repo))) return old
        val state = try {
            old.copy(checked = now, latest = Updates.check(app.http, repo, app.secrets.get(Secrets.GITHUB)), error = null)
        } catch (e: Throwable) {
            old.copy(checked = now, error = e.message ?: e.javaClass.simpleName)
        }
        val fresh = available(app, state)
        val out = if (fresh != null && state.notified != fresh.code) { notify(app, fresh); state.copy(notified = fresh.code) } else state
        app.files.saveUpdate(out)
        return out
    }

    private fun notify(context: Context, info: UpdateInfo) {
        if (!Notifier.allowed(context)) return
        val intent = Intent(context, MainActivity::class.java).putExtra(Notifier.EXTRA_TAB, "settings").addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(context, 7001, intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, Notifier.BRIEF)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("Нова версия: ${info.name}")
            .setContentText("Докосни → Настройки → Обновления → „Изтегли и инсталирай“.")
            .setAutoCancel(true)
            .setContentIntent(pending)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(7001, n) }
    }

    /**
     * Сваля APK-то в кеша. При частно хранилище тегли през API с токена; GitHub пренасочва към временен адрес
     * за файла и там токенът НЕ се праща.
     */
    fun download(app: TradePulseApp, info: UpdateInfo, progress: (Float) -> Unit): File {
        val token = app.secrets.get(Secrets.GITHUB)
        val dir = File(app.cacheDir, "updates").apply { mkdirs() }
        dir.listFiles()?.forEach { it.delete() }
        val target = File(dir, "TradePulse24-${info.code}.apk")
        val first = if (token.isNotBlank() && info.apiUrl.isNotBlank()) info.apiUrl else info.downloadUrl
        if (first.isBlank()) throw IOException("Няма адрес за сваляне.")
        var url = first
        var auth = token.isNotBlank() && first == info.apiUrl
        repeat(6) {
            val c = URL(url).openConnection() as HttpURLConnection
            try {
                c.instanceFollowRedirects = false
                c.connectTimeout = 20_000; c.readTimeout = 60_000
                c.setRequestProperty("User-Agent", "TradePulse24Mobile")
                c.setRequestProperty("Accept", "application/octet-stream")
                if (auth) { c.setRequestProperty("Authorization", "Bearer $token"); c.setRequestProperty("X-GitHub-Api-Version", "2022-11-28") }
                val code = c.responseCode
                if (code in 300..399) {
                    val next = c.getHeaderField("Location") ?: throw IOException("GitHub пренасочи без адрес.")
                    val nextUrl = URL(URL(url), next)
                    // Токенът се праща само до api.github.com.
                    auth = auth && nextUrl.host == URL(url).host
                    url = nextUrl.toString()
                    return@repeat
                }
                if (code != 200) throw IOException(when (code) {
                    401, 403 -> "GitHub отказа достъп ($code). Провери токена в Настройки → Обновления."
                    404 -> "Файлът не е намерен (404). При частно хранилище е нужен токен."
                    else -> "Сваляне: код $code"
                })
                val total = c.contentLengthLong.takeIf { it > 0 } ?: info.size
                var read = 0L
                c.inputStream.use { input ->
                    target.outputStream().use { out ->
                        val buf = ByteArray(64 * 1024)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n); read += n
                            if (total > 0) progress((read.toFloat() / total).coerceIn(0f, 1f))
                        }
                    }
                }
                if (read < 100_000) throw IOException("Свалянето е непълно.")
                return target
            } finally {
                c.disconnect()
            }
        }
        throw IOException("Твърде много пренасочвания.")
    }

    /** Android 8+: първия път иска разрешение „Инсталиране на неизвестни приложения“ за TradePulse24. */
    fun canInstall(context: Context): Boolean = Build.VERSION.SDK_INT < 26 || context.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(context: Context) {
        runCatching {
            context.startActivity(Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + context.packageName)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun install(context: Context, file: File) {
        val uri = FileProvider.getUriForFile(context, context.packageName + ".files", file)
        val intent = Intent(Intent.ACTION_VIEW).setDataAndType(uri, "application/vnd.android.package-archive")
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        context.startActivity(intent)
    }
}

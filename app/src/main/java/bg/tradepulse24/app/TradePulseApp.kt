package bg.tradepulse24.app

import android.Manifest
import android.app.AlarmManager
import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import bg.tradepulse24.engine.Announcement
import bg.tradepulse24.engine.AppFiles
import bg.tradepulse24.engine.Catalog
import bg.tradepulse24.engine.Cycle
import bg.tradepulse24.engine.BackBook
import bg.tradepulse24.engine.Backward
import bg.tradepulse24.engine.CycleReport
import bg.tradepulse24.engine.Forward
import bg.tradepulse24.engine.ForwardBook
import bg.tradepulse24.engine.Instruments
import bg.tradepulse24.engine.SharedEngine
import bg.tradepulse24.engine.Timing
import bg.tradepulse24.engine.UrlHttp
import kotlinx.coroutines.flow.MutableSharedFlow
import java.io.File
import java.util.concurrent.TimeUnit

class TradePulseApp : Application() {
    val files by lazy { AppFiles(File(filesDir, "tp")) }
    val secrets by lazy { Secrets(this) }
    /** Каталогът от теста в приложението — зарежда се веднъж. */
    private val baseCatalog by lazy { Catalog.load() }
    private class CheckView(val stamp: String, val book: ForwardBook, val back: BackBook, val catalog: Catalog)
    @Volatile private var checkView: CheckView? = null

    /**
     * Проверките от телефона — „от теста насам“ (forward.json) и назад (backward.json) — и моите разходи при брокера и часове (settings.json):
     * каталогът с тях се смята наново само когато някой от файловете се смени (или след промяна в Настройки — invalidate).
     */
    private fun checkView(): CheckView {
        val stamp = listOf(files.forward, files.backward, files.settings).joinToString(";") { "${it.lastModified()}:${it.length()}" }
        checkView?.let { if (it.stamp == stamp) return it }
        val book = Forward.forCatalog(files.forward(), baseCatalog)
        val back = Backward.forCatalog(files.backward(), baseCatalog)
        val quotes = files.store.state().quotes
        return CheckView(stamp, book, back, baseCatalog.forPhone(book, back, files.settings()) { quotes[it]?.price }).also { checkView = it }
    }

    /** След промяна в Настройки — каталогът се смята наново (времето на файла може да не се е сменило в същата секунда). */
    fun invalidate() { checkView = null }

    /** Каталогът с проверките и моите разходи и часове: шансът, препоръчаните и екранът „Стратегии“ са по него. */
    val catalog: Catalog get() = checkView().catalog
    val forwardBook: ForwardBook get() = checkView().book
    val backBook: BackBook get() = checkView().back
    val engine = SharedEngine()
    val voice by lazy { Voice(this) }
    val http = UrlHttp()
    /** Сигнал към екрана, че файловете са обновени. */
    val changed = MutableSharedFlow<Long>(extraBufferCapacity = 8)

    override fun onCreate() {
        super.onCreate()
        Notifier.channels(this)
        runCatching { Sync.schedule(this) }
        runCatching { Alarm.next(this) }
    }
}

val Context.tp: TradePulseApp get() = applicationContext as TradePulseApp

/** Часовникът на приложението. В тестовете за екраните се заковава — снимките са еднакви, когато и да вървят (и в събота). */
object AppClock { @Volatile var fixed: Long? = null }

fun nowSeconds(): Long = AppClock.fixed ?: (System.currentTimeMillis() / 1000)

object Runner {
    /** Цикъл + известия + глас. Ползва се и от фоновата работа, и от бутона „Обнови“; forwardNow — „Провери сега“ в „Стратегии“. */
    suspend fun cycle(app: TradePulseApp, force: Boolean, forwardNow: Boolean = false): CycleReport {
        val now = nowSeconds()
        val report = try {
            Cycle(app.files, app.http, app.secrets.keys(), app.catalog, app.engine).run(now, force, forwardNow)
        } finally {
            app.engine.release()
        }
        val settings = app.files.settings()
        for (a in report.announcements) if (a.notify) Notifier.post(app, a)
        app.changed.tryEmit(now)
        runCatching { Updater.check(app, now, quiet = true) }
        val spoken = report.announcements.filter { it.speak && it.speech.isNotBlank() }.take(6)
        if (settings.voiceOn && spoken.isNotEmpty()) {
            val mark = app.voice.stops
            Notifier.speaking(app, true)
            try {
                for (a in spoken) {
                    if (app.voice.stops != mark || !app.files.settings().voiceOn) break
                    app.voice.say(a.speech, settings.speechRate)
                }
            } finally {
                Notifier.speaking(app, false)
            }
        }
        Sync.scheduleReminder(app, now)
        runCatching { Alarm.next(app) }
        return report
    }
}

/** Бутоните „Спри“ и „Изключи гласа“ в известието, докато приложението говори. */
class VoiceReceiver : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.tp
        app.voice.stop()
        if (intent.action == OFF) {
            val settings = app.files.settings()
            bg.tradepulse24.engine.Settings.save(app.files.settings, settings.copy(voiceOn = false))
            app.changed.tryEmit(nowSeconds())
        }
        Notifier.speaking(context, false)
    }

    companion object {
        const val STOP = "bg.tradepulse24.STOP_VOICE"
        const val OFF = "bg.tradepulse24.VOICE_OFF"
    }
}

object Notifier {
    const val SIGNALS = "signals"
    const val TRADES = "trades"
    const val NEWS = "news"
    const val BRIEF = "brief"
    const val EXTRA_TAB = "tab"

    fun channels(context: Context) {
        val manager = context.getSystemService(NotificationManager::class.java)
        // Отделен канал за моите сделки и сметки (💼) — в Android им се слага различен звук и се виждат отделно от сигналите (📡).
        manager.createNotificationChannel(NotificationChannel(TRADES, "💼 Моите сделки и сметки", NotificationManager.IMPORTANCE_HIGH).apply {
            description = "Сделките от „Влязох“: стоп, цели, затваряне, нов стоп на стратегията, новини и сигнали, които ги засягат; лимитите на сметките"
        })
        manager.createNotificationChannel(NotificationChannel(SIGNALS, "📡 Сигнали на стратегиите", NotificationManager.IMPORTANCE_HIGH).apply { description = "Нови сигнали, входове, изходи и преместен стоп на стратегиите, по които нямаш сделка" })
        manager.createNotificationChannel(NotificationChannel(NEWS, "Новини", NotificationManager.IMPORTANCE_DEFAULT).apply { description = "Напомняния преди важни новини, резултати и важни заглавия" })
        manager.createNotificationChannel(NotificationChannel(BRIEF, "Обзор и прегледи", NotificationManager.IMPORTANCE_LOW).apply { description = "Сутрешен обзор, вечерен и седмичен преглед на сделките, промени в препоръчаните стратегии" })
    }

    private const val SPEAKING_ID = 7002

    /** Тихо известие „Говори…“ с бутони „Спри“ и „Изключи гласа“, докато се четат съобщенията. */
    fun speaking(context: Context, on: Boolean) {
        val manager = NotificationManagerCompat.from(context)
        if (!on) { manager.cancel(SPEAKING_ID); return }
        if (!allowed(context)) return
        fun action(name: String, code: Int) = PendingIntent.getBroadcast(context, code, Intent(context, VoiceReceiver::class.java).setAction(name), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, BRIEF)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle("TradePulse24 говори")
            .setContentText("Спри сега или изключи гласа (известията остават).")
            .setOngoing(true)
            .setSilent(true)
            .addAction(0, "Спри", action(VoiceReceiver.STOP, 7003))
            .addAction(0, "Изключи гласа", action(VoiceReceiver.OFF, 7004))
            .build()
        runCatching { manager.notify(SPEAKING_ID, n) }
    }

    fun allowed(context: Context): Boolean = Build.VERSION.SDK_INT < 33 ||
        ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun post(context: Context, a: Announcement) {
        if (!allowed(context)) return
        val channel = when {
            a.mine -> TRADES
            a.kind == "signal" -> SIGNALS
            a.kind == "brief" || a.kind == "review" || a.kind == "strategies" -> BRIEF
            else -> NEWS
        }
        // За моя сделка или поръчка — „Сигнали“ → „Моите“ (там е указанието какво да направиш); сметките — „Сметки“.
        val tab = when {
            a.kind == "prop" || a.kind == "review" -> "accounts"
            a.kind == "strategies" -> "strategies"
            a.about.isNotEmpty() || a.kind == "trade" -> "mine"
            a.kind == "signal" -> "signals"
            else -> "news"
        }
        val intent = Intent(context, MainActivity::class.java).putExtra(EXTRA_TAB, tab).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        val pending = PendingIntent.getActivity(context, a.key.hashCode(), intent, PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(context, channel)
            .setSmallIcon(R.drawable.ic_stat)
            .setContentTitle(a.title)
            .setContentText(a.body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(a.body))
            .setAutoCancel(true)
            .setContentIntent(pending)
            .setCategory(if (a.kind == "signal" || a.mine) NotificationCompat.CATEGORY_RECOMMENDATION else NotificationCompat.CATEGORY_EVENT)
            .setPriority(if (a.kind == "signal" || a.mine) NotificationCompat.PRIORITY_HIGH else NotificationCompat.PRIORITY_DEFAULT)
            .build()
        runCatching { NotificationManagerCompat.from(context).notify(a.key.hashCode(), n) }
    }
}

class SyncWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result = try {
        Runner.cycle(applicationContext.tp, inputData.getBoolean("force", false))
        Result.success()
    } catch (e: Throwable) {
        if (runAttemptCount < 2) Result.retry() else Result.failure()
    }

    /** Бързата работа (будилника и „Обнови“) на Android под 12 върви като услуга на преден план — с тихо известие. */
    override suspend fun getForegroundInfo(): ForegroundInfo = ForegroundInfo(7010,
        NotificationCompat.Builder(applicationContext, Notifier.BRIEF).setSmallIcon(R.drawable.ic_stat).setContentTitle("TradePulse24")
            .setContentText("Проверява цените и сигналите…").setSilent(true).build())
}

/**
 * Будилникът точно след затварянето на свещта (Timing): Android го пуска и когато телефонът е в покой с изгасен екран.
 * Той пуска бърза работа (цикъла); 15-минутната фонова работа остава резерв, ако будилникът не може да се постави.
 */
class CycleAlarm : android.content.BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val app = context.tp
        // Следващият — веднага, за да не спре веригата, ако цикълът се провали; след цикъла се поставя наново (напр. нов опит за закъсняла свещ).
        runCatching { Alarm.next(app) }
        runCatching { Sync.alarm(app) }
    }
}

object Alarm {
    private const val CODE = 7101

    /** Може ли точен час (на Android 12+ — разрешението за точни будилници; на 13+ го има при инсталиране). */
    fun exact(context: Context): Boolean = Build.VERSION.SDK_INT < 31 || context.getSystemService(AlarmManager::class.java)?.canScheduleExactAlarms() == true

    /** Поставя будилника за следващата проверка (Timing.wake) — сменя предишния. */
    fun next(app: TradePulseApp, now: Long = nowSeconds()) {
        val manager = app.getSystemService(AlarmManager::class.java) ?: return
        val at = Timing.wake(app.files.store.state(), now) * 1000
        val pending = PendingIntent.getBroadcast(app, CODE, Intent(app, CycleAlarm::class.java), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val exact = exact(app) && runCatching { manager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending) }.isSuccess
        if (!exact) manager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, pending)
    }
}

object Sync {
    private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

    /** Резервът на будилника: на 15 минути (минимумът на Android). При пестене на батерията системата може да ги отлага. */
    fun schedule(context: Context) {
        val request = PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(network).build()
        WorkManager.getInstance(context).enqueueUniquePeriodicWork("cycle", ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    /** От будилника: веднага (бърза работа, и в покой); ако цикъл вече върви или чака — не се пуска втори. */
    fun alarm(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(network)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build()
        WorkManager.getInstance(context).enqueueUniqueWork("alarm", ExistingWorkPolicy.KEEP, request)
    }

    fun now(context: Context) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(network).setInputData(workDataOf("force" to true))
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST).build()
        WorkManager.getInstance(context).enqueueUniqueWork("now", ExistingWorkPolicy.KEEP, request)
    }

    /** Отделно събуждане точно за напомнянето преди следващата важна новина. */
    fun scheduleReminder(app: TradePulseApp, now: Long) {
        val settings = app.files.settings()
        val events = app.files.calendar().events.filter { it.currency in Instruments.CURRENCIES && it.time - now < 26 * 3600 }
        val manager = WorkManager.getInstance(app)
        if (settings.eventMinutes > 0 && settings.notifyEvents) {
            events.firstOrNull { e -> settings.impactOk(e.impact) && e.time - settings.eventMinutes * 60 > now + 60 }?.let { next ->
                val delay = next.time - settings.eventMinutes * 60 - now
                manager.enqueueUniqueWork("reminder", ExistingWorkPolicy.REPLACE,
                    OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(network).setInitialDelay(delay, TimeUnit.SECONDS).build())
            }
        }
        // 4 минути след важна новина: заглавието с резултата вече е излязло и още е в RSS — хващаме го веднага.
        events.firstOrNull { e -> (e.impact == "high" || e.impact == "medium") && !e.released && e.time + 240 > now + 30 }?.let { next ->
            manager.enqueueUniqueWork("result", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(network).setInitialDelay(next.time + 240 - now, TimeUnit.SECONDS).build())
        }
    }
}

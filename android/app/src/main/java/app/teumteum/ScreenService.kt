package app.teumteum

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.hardware.display.DisplayManager
import android.media.AudioAttributes
import android.media.AudioManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import android.view.Display

/**
 * 화면이 꺼지고 켜지는 순간을 듣는다. 안드로이드는 이 신호를 실행 중인 앱에만 주기 때문에
 * 계속 떠 있는 서비스가 필요하다. 신호가 올 때만 일하므로 평소에는 아무것도 하지 않는다.
 */
class ScreenService : Service() {
    private val handler = Handler(Looper.getMainLooper())

    /**
     * 켜졌는데 준비된 카드가 없으면 띄운다. 그 사이 사용자가 닫은 카드는 다시 부르지 않는다.
     * 준비된 카드가 있는데 안 보인다면 알람이나 카메라처럼 다른 화면이 일부러 그 위에 뜬 것이므로 끼어들지 않는다.
     */
    private fun ensureCard(context: Context) {
        val justClosed = SystemClock.elapsedRealtime() - CardActivity.closedAt < 3000
        if (!CardActivity.isAlive && !justClosed) showCard(context)
    }

    private var awake = true
    private var wokeAt = 0L

    /**
     * 화면이 정말 켜졌는지 꺼졌는지 보고, 바뀌었을 때만 움직인다.
     * 같은 변화를 두 신호가 알려 줘도 한 번만 처리하고, 뒤늦게 온 "꺼짐" 신호가 쓰는 도중에 카드를 띄우지도 않는다.
     */
    private fun sync() {
        val now = getSystemService(PowerManager::class.java).isInteractive
        if (now == awake) return
        awake = now
        // 매번 띄울 때는 화면이 꺼진 사이 미리 준비해 둔다. 켜는 순간 기다림 없이 보인다.
        if (now) woke() else if (Prefs(this).intervalMinutes == 0) showCard(this)
    }

    private fun woke() {
        wokeAt = SystemClock.elapsedRealtime()
        handler.removeCallbacksAndMessages(null)
        handler.postDelayed({ ensureCard(this) }, 300)
    }

    /** 화면 상태를 곧바로 알려 준다. 아래 방송 신호와 달리 다른 앱이 바빠도 밀리지 않는다. */
    private val display = object : DisplayManager.DisplayListener {
        override fun onDisplayChanged(id: Int) { if (id == Display.DEFAULT_DISPLAY) sync() }
        override fun onDisplayAdded(id: Int) = Unit
        override fun onDisplayRemoved(id: Int) = Unit
    }

    /** 방송 신호는 수십 곳에 차례로 전달되어 몇 초씩 늦을 때가 있으므로 예비로만 쓴다. */
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            sync()
            // 꺼졌다 켜진 것을 통째로 놓쳤다면 여기서 챙긴다. 방금 처리한 켜짐이 늦게 온 것이면 넘어간다.
            val missed = SystemClock.elapsedRealtime() - wokeAt > 15_000
            if (intent.action == Intent.ACTION_SCREEN_ON && awake && missed) woke()
        }
    }

    override fun onCreate() {
        super.onCreate()
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, getString(R.string.channel), NotificationManager.IMPORTANCE_MIN))
        val open = PendingIntent.getActivity(this, 0, Intent(this, SettingsActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_mark)
            .setContentTitle(getString(R.string.running))
            .setContentIntent(open)
            .build()
        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(1, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE)
        } else {
            startForeground(1, notification)
        }
        awake = getSystemService(PowerManager::class.java).isInteractive
        wokeAt = SystemClock.elapsedRealtime()
        getSystemService(DisplayManager::class.java).registerDisplayListener(display, handler)
        registerReceiver(receiver, IntentFilter(Intent.ACTION_SCREEN_OFF).apply {
            addAction(Intent.ACTION_SCREEN_ON)
            priority = IntentFilter.SYSTEM_HIGH_PRIORITY - 1
        })
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int) = START_STICKY

    override fun onDestroy() {
        handler.removeCallbacksAndMessages(null)
        getSystemService(DisplayManager::class.java).unregisterDisplayListener(display)
        unregisterReceiver(receiver)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    companion object {
        private const val CHANNEL = "screen"

        fun canShow(context: Context) = Settings.canDrawOverlays(context)

        /** 설정과 권한에 맞춰 서비스를 켜거나 끈다. */
        fun refresh(context: Context) {
            val intent = Intent(context, ScreenService::class.java)
            if (Prefs(context).enabled && canShow(context)) {
                // 배터리 제한이 걸린 상태에서는 시작이 거절될 수 있다. 다음에 앱을 열 때 다시 시도한다.
                runCatching { context.startForegroundService(intent) }.onFailure { Log.w("teumteum", "서비스 시작 실패", it) }
            } else {
                context.stopService(intent)
            }
        }

        private val URGENT = setOf(
            AudioAttributes.USAGE_ALARM, AudioAttributes.USAGE_NOTIFICATION_RINGTONE,
            AudioAttributes.USAGE_VOICE_COMMUNICATION, AudioAttributes.USAGE_VOICE_COMMUNICATION_SIGNALLING)

        /** 통화 중이거나 알람, 전화벨이 울리는 중인지. 이럴 때는 카드를 띄우지 않는다. */
        fun busy(context: Context): Boolean {
            val audio = context.getSystemService(AudioManager::class.java)
            return audio.mode != AudioManager.MODE_NORMAL ||
                audio.activePlaybackConfigurations.any { it.audioAttributes.usage in URGENT }
        }

        fun showCard(context: Context) {
            val prefs = Prefs(context)
            if (!prefs.enabled || !canShow(context) || busy(context) || !prefs.isDue(System.currentTimeMillis())) return
            context.startActivity(CardActivity.intent(context))
        }
    }
}

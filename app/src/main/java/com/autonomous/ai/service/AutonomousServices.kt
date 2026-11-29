package com.autonomous.ai.service

import android.Manifest
import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.RemoteInput
import android.app.Service
import android.app.job.JobInfo
import android.app.job.JobParameters
import android.app.job.JobScheduler
import android.app.job.JobService
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import android.widget.Button
import android.widget.LinearLayout
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.autonomous.ai.CloudSuperBrainEngine
import com.autonomous.ai.MainActivity
import com.autonomous.ai.SelfHealingGuardEngine
import com.autonomous.ai.engine.AudioRadarEngine
import com.autonomous.ai.engine.AutoHudEngine
import com.autonomous.ai.engine.HudButton
import com.autonomous.ai.engine.TacticalCombatEngine
import com.autonomous.ai.engine.VisionEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlin.random.Random

class MultiTouchEngine : AccessibilityService() {
    companion object {
        @Volatile
        var instance: MultiTouchEngine? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        try {
            val core = Intent(this, ImmortalBackgroundEngine::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(core) else startService(core)
        } catch (_: Throwable) { }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        try {
            val pkg = event?.packageName?.toString()
            if (!pkg.isNullOrBlank()) {
                SelfHealingGuardEngine.activeForegroundApp.value = pkg
            }
            val root = rootInActiveWindow ?: return
            val dismissWords = listOf("Skip", "Close", "SKIP", "CLOSE", "Not now", "बाद में")
            for (word in dismissWords) {
                val found = root.findAccessibilityNodeInfosByText(word)
                if (!found.isNullOrEmpty()) {
                    found.first().performAction(AccessibilityNodeInfo.ACTION_CLICK)
                    return
                }
            }
        } catch (_: Throwable) { }
    }

    fun tapButton(button: HudButton) {
        try {
            val pt = AutoHudEngine.getPoint(this, button)
            val jitterX = Random.nextInt(-3, 4).toFloat()
            val jitterY = Random.nextInt(-3, 4).toFloat()
            val path = Path().apply { moveTo(pt.x + jitterX, pt.y + jitterY) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, Random.nextLong(18L, 38L))
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        } catch (_: Throwable) { }
    }

    fun tapPercent(xRatio: Float, yRatio: Float) {
        try {
            val dm = resources.displayMetrics
            val path = Path().apply { moveTo(dm.widthPixels * xRatio, dm.heightPixels * yRatio) }
            val stroke = GestureDescription.StrokeDescription(path, 0L, 28L)
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        } catch (_: Throwable) { }
    }

    fun performDragHeadshot(dragHeightRatio: Float, durationMs: Long) {
        try {
            val firePt = AutoHudEngine.getPoint(this, HudButton.FIRE)
            val dm = resources.displayMetrics
            val jx = Random.nextInt(-3, 4).toFloat()
            val path = Path().apply {
                moveTo(firePt.x + jx, firePt.y)
                lineTo(firePt.x + jx, (firePt.y - dm.heightPixels * dragHeightRatio).coerceAtLeast(40f))
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        } catch (_: Throwable) { }
    }

    fun dragJoystick(dxRatio: Float, dyRatio: Float, durationMs: Long) {
        try {
            val joyPt = AutoHudEngine.getPoint(this, HudButton.JOYSTICK)
            val dm = resources.displayMetrics
            val path = Path().apply {
                moveTo(joyPt.x, joyPt.y)
                lineTo(joyPt.x + dm.widthPixels * dxRatio, joyPt.y + dm.heightPixels * dyRatio)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        } catch (_: Throwable) { }
    }

    fun swipeCamera(dxRatio: Float, dyRatio: Float, durationMs: Long) {
        try {
            val dm = resources.displayMetrics
            val startX = dm.widthPixels * 0.58f
            val startY = dm.heightPixels * 0.42f
            val path = Path().apply {
                moveTo(startX, startY)
                lineTo(startX + dm.widthPixels * dxRatio, startY + dm.heightPixels * dyRatio)
            }
            val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
            dispatchGesture(GestureDescription.Builder().addStroke(stroke).build(), null, null)
        } catch (_: Throwable) { }
    }

    override fun onInterrupt() {
        instance = null
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
    }
}

class NotificationReplyService : NotificationListenerService() {
    override fun onNotificationPosted(sbn: StatusBarNotification?) {
        try {
            val pkg = sbn?.packageName ?: return
            if (pkg != "com.whatsapp" && pkg != "com.instagram.android") return

            val extras = sbn.notification?.extras ?: return
            val sender = extras.getString("android.title") ?: return
            val text = extras.getCharSequence("android.text")?.toString() ?: return

            val actions = sbn.notification?.actions ?: return
            for (action in actions) {
                val remoteInputs = action.remoteInputs ?: continue
                if (remoteInputs.isNotEmpty()) {
                    CoroutineScope(Dispatchers.IO).launch {
                        val reply = CloudSuperBrainEngine.generateSmartChatReply(
                            applicationContext, sender, "$sender: $text"
                        )
                        if (reply.isNotBlank()) {
                            val intent = Intent()
                            val bundle = Bundle()
                            for (ri in remoteInputs) {
                                bundle.putCharSequence(ri.resultKey, reply)
                            }
                            RemoteInput.addResultsToIntent(remoteInputs, intent, bundle)
                            try {
                                action.actionIntent.send(applicationContext, 0, intent)
                            } catch (_: Throwable) { }
                        }
                    }
                    break
                }
            }
        } catch (_: Throwable) { }
    }
}
class FloatingOrbService : Service() {
    private var wm: WindowManager? = null
    private var orbView: View? = null
    private var anchorView: View? = null
    private var expanded = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        if (!Settings.canDrawOverlays(this)) {
            stopSelf()
            return
        }
        try {
            wm = getSystemService(WINDOW_SERVICE) as WindowManager
            val overlayType = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
            else @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

            anchorView = View(this).apply { setBackgroundColor(Color.TRANSPARENT) }
            val anchorParams = WindowManager.LayoutParams(
                1, 1, overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
                PixelFormat.TRANSLUCENT
            ).apply { gravity = Gravity.TOP or Gravity.START }
            wm?.addView(anchorView, anchorParams)

            val container = LinearLayout(this).apply {
                orientation = LinearLayout.HORIZONTAL
                gravity = Gravity.CENTER_VERTICAL
            }

            val dot = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(Color.parseColor("#00E676"))
                    setStroke(3, Color.WHITE)
                }
            }
            val stopBtn = Button(this).apply {
                text = "STOP"
                setBackgroundColor(Color.parseColor("#D50000"))
                setTextColor(Color.WHITE)
                visibility = View.GONE
                setOnClickListener {
                    TacticalCombatEngine.stop()
                    AudioRadarEngine.stop()
                    VisionEngine.stop()
                    stopSelf()
                }
            }

            dot.setOnClickListener {
                expanded = !expanded
                stopBtn.visibility = if (expanded) View.VISIBLE else View.GONE
            }

            container.addView(dot, LinearLayout.LayoutParams(44, 44))
            container.addView(stopBtn, LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT
            ).apply { leftMargin = 12 })

            orbView = container
            val params = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                overlayType,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE,
                PixelFormat.TRANSLUCENT
            ).apply {
                gravity = Gravity.CENTER_VERTICAL or Gravity.START
                x = 8
            }
            wm?.addView(orbView, params)
        } catch (_: Throwable) { }
    }

    override fun onDestroy() {
        try { orbView?.let { wm?.removeView(it) } } catch (_: Throwable) { }
        try { anchorView?.let { wm?.removeView(it) } } catch (_: Throwable) { }
        super.onDestroy()
    }
}

class ImmortalBackgroundEngine : Service() {
    private var wakeLock: PowerManager.WakeLock? = null
    private var mediaSession: MediaSession? = null
    private var silentTrack: AudioTrack? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        startForegroundSafe(false)
        startYouTubeStyleMediaKeepAlive()
        acquireWakeLock()
        scheduleWatchdogHeartbeat(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val withProjection = intent?.getBooleanExtra("WITH_PROJECTION", false) ?: false
        startForegroundSafe(withProjection)
        if (Settings.canDrawOverlays(this)) {
            try {
                startService(Intent(this, FloatingOrbService::class.java))
            } catch (_: Throwable) { }
        }
        return START_STICKY
    }

    private fun startYouTubeStyleMediaKeepAlive() {
        try {
            mediaSession = MediaSession(this, "ProAutonomousMediaSession").apply {
                setPlaybackState(
                    PlaybackState.Builder()
                        .setState(PlaybackState.STATE_PLAYING, 0L, 1.0f)
                        .build()
                )
                isActive = true
            }
            val bufSize = AudioTrack.getMinBufferSize(8000, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_16BIT).coerceAtLeast(1024)
            silentTrack = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(8000)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(bufSize)
                .setTransferMode(AudioTrack.MODE_STATIC)
                .build().apply {
                    write(ByteArray(bufSize), 0, bufSize)
                    setVolume(0.0f)
                    setLoopPoints(0, bufSize / 2, -1)
                    play()
                }
        } catch (_: Throwable) { }
    }

    private fun startForegroundSafe(withProjection: Boolean) {
        try {
            val channelId = "pro_ai_immortal_channel"
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                val chan = NotificationChannel(channelId, "Pro AI Autonomous Engine", NotificationManager.IMPORTANCE_LOW)
                getSystemService(NotificationManager::class.java)?.createNotificationChannel(chan)
            }
            val openAppIntent = PendingIntent.getActivity(
                this, 0, Intent(this, MainActivity::class.java),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            val notif = NotificationCompat.Builder(this, channelId)
                .setContentTitle("Pro AI GameBot Active")
                .setContentText("YouTube-Shield & All 34 Pro Rules Running")
                .setSmallIcon(android.R.drawable.ic_media_play)
                .setContentIntent(openAppIntent)
                .setOngoing(true)
                .build()

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
                var fgsType = ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK
                if (withProjection) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION
                }
                val hasMic = ContextCompat.checkSelfPermission(this, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED
                if (hasMic) {
                    fgsType = fgsType or ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE
                }
                startForeground(101, notif, fgsType)
            } else {
                startForeground(101, notif)
            }
        } catch (_: Throwable) { }
    }

    private fun acquireWakeLock() {
        try {
            val pm = getSystemService(POWER_SERVICE) as PowerManager
            wakeLock = pm.newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "ProAI::ImmortalLock").apply {
                if (!isHeld) acquire(6 * 60 * 60 * 1000L)
            }
        } catch (_: Throwable) { }
    }

    override fun onTaskRemoved(rootIntent: Intent?) {
        scheduleWatchdogHeartbeat(applicationContext)
        super.onTaskRemoved(rootIntent)
    }

    override fun onDestroy() {
        try { silentTrack?.stop(); silentTrack?.release() } catch (_: Throwable) { }
        try { mediaSession?.release() } catch (_: Throwable) { }
        scheduleWatchdogHeartbeat(applicationContext)
        super.onDestroy()
    }

    companion object {
        fun scheduleWatchdogHeartbeat(context: Context) {
            try {
                val am = context.getSystemService(Context.ALARM_SERVICE) as AlarmManager
                val intent = Intent(context, BootAndWatchdogReceiver::class.java).apply {
                    action = "com.autonomous.ai.REVIVE_ENGINE"
                }
                val pi = PendingIntent.getBroadcast(
                    context, 777, intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
                )
                am.setExactAndAllowWhileIdle(AlarmManager.ELAPSED_REALTIME_WAKEUP, SystemClock.elapsedRealtime() + 2000L, pi)

                val js = context.getSystemService(Context.JOB_SCHEDULER_SERVICE) as JobScheduler
                val job = JobInfo.Builder(888, ComponentName(context, ImmortalJobService::class.java))
                    .setPersisted(true)
                    .setPeriodic(15 * 60 * 1000L)
                    .build()
                js.schedule(job)
            } catch (_: Throwable) { }
        }
    }
}

class WatchdogService : Service() {
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        try {
            val core = Intent(this, ImmortalBackgroundEngine::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(core) else startService(core)
        } catch (_: Throwable) { }
        return START_STICKY
    }
}

class ImmortalJobService : JobService() {
    override fun onStartJob(params: JobParameters?): Boolean {
        try {
            val core = Intent(this, ImmortalBackgroundEngine::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(core) else startService(core)
        } catch (_: Throwable) { }
        return false
    }
    override fun onStopJob(params: JobParameters?): Boolean = true
}

class BootAndWatchdogReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        try {
            val core = Intent(context, ImmortalBackgroundEngine::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) context.startForegroundService(core)
            else context.startService(core)
        } catch (_: Throwable) { }
        ImmortalBackgroundEngine.scheduleWatchdogHeartbeat(context)
    }
}

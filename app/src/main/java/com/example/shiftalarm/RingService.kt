package com.example.shiftalarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.os.VibratorManager
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** 알람 소리·진동을 내고 전체화면 알람을 띄운다. 30초가 지나면 스스로 멈춘다. */
class RingService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable { finishRinging() }
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var isTest = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finishRinging()
            return START_NOT_STICKY
        }

        isTest = intent?.getBooleanExtra(EXTRA_TEST, false) == true
        val label = intent?.getStringExtra(EXTRA_LABEL) ?: "알람"
        val timeText = intent?.getStringExtra(EXTRA_TIME).orEmpty()
        val ringMs = intent?.getLongExtra(EXTRA_RING_MS, RING_MS)?.takeIf { it > 0 } ?: RING_MS

        isRinging = true
        endsAt = System.currentTimeMillis() + ringMs

        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification(label, timeText, ringMs))
        startSound()
        startVibration()
        if (isTest) TestAlarm.onRingStart(this)

        // 알림 팝업 대신 큰 끄기 화면을 바로 띄운다.
        // 휴대폰을 쓰는 중에도 뜨려면 "다른 앱 위에 표시" 권한이 필요하다. 없으면 알림 쪽 전체화면으로 대신한다.
        runCatching { startActivity(AlarmActivity.intent(this, label, timeText)) }

        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, ringMs)   // 정해진 시간 뒤 자동 종료 (기본 30초)
        return START_NOT_STICKY
    }

    /** 소리·진동을 멈추고 알림을 지운 뒤 서비스를 끝낸다. */
    private fun finishRinging() {
        handler.removeCallbacks(autoStop)
        stopSound()
        stopVibration()
        if (isTest) TestAlarm.onRingEnd(this)
        isTest = false
        isRinging = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun startSound() {
        stopSound()
        runCatching {
            player = MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_ALARM)
                        .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                        .build()
                )
                setDataSource(
                    this@RingService,
                    RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM),
                )
                isLooping = true
                prepare()
                start()
            }
        }
    }

    private fun stopSound() {
        player?.let { p ->
            runCatching {
                if (p.isPlaying) p.stop()
                p.release()
            }
        }
        player = null
    }

    private fun startVibration() {
        stopVibration()
        val v = if (Build.VERSION.SDK_INT >= 31) {
            getSystemService(VibratorManager::class.java)?.defaultVibrator
        } else {
            legacyVibrator()
        }
        vibrator = v
        // 0.8초 진동, 0.6초 쉼을 반복
        runCatching { v?.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 800, 600), 0)) }
    }

    @Suppress("DEPRECATION")
    private fun legacyVibrator(): Vibrator? =
        getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator

    private fun stopVibration() {
        runCatching { vibrator?.cancel() }
        vibrator = null
    }

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "근무 알람", NotificationManager.IMPORTANCE_HIGH,
        ).apply {
            setSound(null, null)    // 소리는 MediaPlayer로 직접 낸다 (겹치지 않게)
            enableVibration(false)  // 진동도 직접 낸다
        }
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(label: String, timeText: String, ringMs: Long): Notification {
        val fullScreen = PendingIntent.getActivity(
            this,
            0,
            AlarmActivity.intent(this, label, timeText),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopIntent = PendingIntent.getService(
            this,
            0,
            Intent(this, RingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        val autoText = "${ringMs / 1000}초 뒤 자동으로 꺼집니다"
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("교대 알람 · $label")
            .setContentText(if (timeText.isEmpty()) autoText else "$timeText · $autoText")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
            .addAction(0, "끄기", stopIntent)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStop)
        stopSound()
        stopVibration()
        isRinging = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.example.shiftalarm.STOP"
        const val EXTRA_LABEL = "label"
        const val EXTRA_TIME = "time"
        const val EXTRA_TEST = "test"
        const val EXTRA_RING_MS = "ringMs"
        const val RING_MS = 30_000L            // 자동 종료까지 30초
        private const val CHANNEL_ID = "shift_alarm_v2"  // 소리 없는 채널 (기존 채널 설정은 바꿀 수 없어 새 ID)
        private const val NOTIFICATION_ID = 1001

        /** 지금 울리는 중인지. 전체화면 알람 화면이 스스로 닫힐 때 쓴다. */
        @Volatile var isRinging = false
        /** 자동 종료 예정 시각 */
        @Volatile var endsAt = 0L

        fun intentFor(
            context: Context,
            label: String,
            timeText: String,
            test: Boolean,
            ringMs: Long = RING_MS,
        ): Intent =
            Intent(context, RingService::class.java)
                .putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_TIME, timeText)
                .putExtra(EXTRA_TEST, test)
                .putExtra(EXTRA_RING_MS, ringMs)

        fun start(context: Context, label: String, timeText: String, test: Boolean) {
            ContextCompat.startForegroundService(context, intentFor(context, label, timeText, test))
        }

        /** 울림을 바로 멈춘다 (소리·진동·알림). */
        fun stop(context: Context) {
            runCatching {
                context.startService(Intent(context, RingService::class.java).setAction(ACTION_STOP))
            }
        }
    }
}

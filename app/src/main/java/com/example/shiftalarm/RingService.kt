package com.example.shiftalarm

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.media.AudioAttributes
import android.media.AudioManager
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

/**
 * 알람 소리·진동을 내고 전체화면 알람을 띄운다. 30초가 지나면 스스로 멈춘다.
 * 아무도 끄지 않고 멈췄으면 5분 뒤 다시 울린다 (최대 3번, 테스트 알람 제외).
 */
class RingService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private enum class End { USER_STOP, USER_SNOOZE, TIMEOUT }

    private val autoStop = Runnable { finishRinging(End.TIMEOUT) }
    private var player: MediaPlayer? = null
    private var vibrator: Vibrator? = null
    private var isTest = false
    private var label = "알람"
    private var timeText = ""
    private var snoozeCount = 0
    private var sound = ""

    // 알람 볼륨 보호: 울리는 동안만 알람 볼륨을 최소 60%로 올리고, 끝나면 원래대로 되돌린다
    private var savedVolume = -1
    private var raisedVolume = -1
    // 소리는 40%에서 시작해 10초에 걸쳐 100%까지 커진다
    private var rampStep = 0
    private val ramp = object : Runnable {
        override fun run() {
            rampStep++
            val v = (0.4f + 0.06f * rampStep).coerceAtMost(1f)
            runCatching { player?.setVolume(v, v) }
            if (v < 1f) handler.postDelayed(this, 1000L)
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            finishRinging(End.USER_STOP)
            return START_NOT_STICKY
        }
        if (intent?.action == ACTION_SNOOZE) {
            finishRinging(End.USER_SNOOZE)
            return START_NOT_STICKY
        }

        isTest = intent?.getBooleanExtra(EXTRA_TEST, false) == true
        label = intent?.getStringExtra(EXTRA_LABEL) ?: "알람"
        timeText = intent?.getStringExtra(EXTRA_TIME).orEmpty()
        snoozeCount = intent?.getIntExtra(Snooze.EXTRA_COUNT, 0) ?: 0
        sound = intent?.getStringExtra(EXTRA_SOUND).orEmpty()
        val ringMs = intent?.getLongExtra(EXTRA_RING_MS, RING_MS)?.takeIf { it > 0 } ?: RING_MS

        isRinging = true
        endsAt = System.currentTimeMillis() + ringMs
        currentIsTest = isTest
        currentSnooze = snoozeCount
        Snooze.dismiss(this)   // "곧 다시 울려요" 알림은 지금 울리니 지운다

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

    /** 소리·진동을 멈추고 알림을 지운 뒤 서비스를 끝낸다. 끝난 이유에 따라 다시 울림을 건다. */
    private fun finishRinging(end: End) {
        handler.removeCallbacks(autoStop)
        stopSound()
        stopVibration()
        val wasRinging = isRinging
        when (end) {
            End.USER_STOP -> Snooze.cancel(this)
            End.USER_SNOOZE -> if (wasRinging && !isTest) {
                Snooze.schedule(this, label, timeText, sound, snoozeCount + 1, auto = false)
            }
            End.TIMEOUT -> if (!isTest && snoozeCount < Snooze.MAX_AUTO) {
                // 아무도 끄지 않았다 = 못 듣고 자는 중일 수 있다 → 5분 뒤 다시
                Snooze.schedule(this, label, timeText, sound, snoozeCount + 1, auto = true)
            }
        }
        restoreVolume()
        if (isTest) TestAlarm.onRingEnd(this)
        isTest = false
        isRinging = false
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    /** 고른 알람음으로 울린다. 파일이 지워졌거나 열리지 않으면 휴대폰 기본 알람음으로 울린다. */
    private fun raiseVolume() {
        if (savedVolume >= 0) return
        runCatching {
            val am = getSystemService(AudioManager::class.java)
            val max = am.getStreamMaxVolume(AudioManager.STREAM_ALARM)
            val now = am.getStreamVolume(AudioManager.STREAM_ALARM)
            val min = (max * 0.6f).toInt().coerceAtLeast(1)
            if (now < min) {
                am.setStreamVolume(AudioManager.STREAM_ALARM, min, 0)
                savedVolume = now
                raisedVolume = min
            }
        }
    }

    private fun restoreVolume() {
        if (savedVolume < 0) return
        runCatching {
            val am = getSystemService(AudioManager::class.java)
            // 울리는 중에 사용자가 직접 볼륨을 바꿨으면 그대로 둔다
            if (am.getStreamVolume(AudioManager.STREAM_ALARM) == raisedVolume) {
                am.setStreamVolume(AudioManager.STREAM_ALARM, savedVolume, 0)
            }
        }
        savedVolume = -1
        raisedVolume = -1
    }

    private fun startSound() {
        stopSound()
        raiseVolume()
        val chosen = sound.takeIf { it.isNotBlank() }?.let { runCatching { android.net.Uri.parse(it) }.getOrNull() }
        val fallback = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_ALARM)
            ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE)
        for (uri in listOfNotNull(chosen, fallback)) {
            val ok = runCatching {
                player = MediaPlayer().apply {
                    setAudioAttributes(
                        AudioAttributes.Builder()
                            .setUsage(AudioAttributes.USAGE_ALARM)
                            .setContentType(AudioAttributes.CONTENT_TYPE_SONIFICATION)
                            .build()
                    )
                    setDataSource(this@RingService, uri)
                    isLooping = true
                    prepare()
                    setVolume(0.4f, 0.4f)
                    start()
                }
            }.isSuccess
            if (ok) {
                rampStep = 0
                handler.removeCallbacks(ramp)
                handler.postDelayed(ramp, 1000L)
                return
            }
            stopSound()
        }
    }

    private fun stopSound() {
        handler.removeCallbacks(ramp)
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
            .setContentTitle("죽림다저스알람 · $label")
            .setContentText(if (timeText.isEmpty()) autoText else "$timeText · $autoText")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .setContentIntent(fullScreen)
            .setFullScreenIntent(fullScreen, true)
            .addAction(0, "끄기", stopIntent)
            .apply {
                if (!isTest) {
                    val snoozeIntent = PendingIntent.getService(
                        this@RingService,
                        1,
                        Intent(this@RingService, RingService::class.java).setAction(ACTION_SNOOZE),
                        PendingIntent.FLAG_IMMUTABLE,
                    )
                    addAction(0, "5분 뒤 다시", snoozeIntent)
                }
            }
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStop)
        stopSound()
        restoreVolume()
        stopVibration()
        isRinging = false
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.example.shiftalarm.STOP"
        const val ACTION_SNOOZE = "com.example.shiftalarm.SNOOZE"
        const val EXTRA_LABEL = "label"
        const val EXTRA_TIME = "time"
        const val EXTRA_TEST = "test"
        const val EXTRA_RING_MS = "ringMs"
        const val EXTRA_SOUND = "sound"
        const val RING_MS = 30_000L            // 자동 종료까지 30초
        private const val CHANNEL_ID = "shift_alarm_v2"  // 소리 없는 채널 (기존 채널 설정은 바꿀 수 없어 새 ID)
        private const val NOTIFICATION_ID = 1001

        /** 지금 울리는 중인지. 전체화면 알람 화면이 스스로 닫힐 때 쓴다. */
        @Volatile var isRinging = false
        /** 자동 종료 예정 시각 */
        @Volatile var endsAt = 0L
        /** 지금 울리는 알람이 테스트인지, 몇 번째 다시 울림인지 (알람 화면 표시용) */
        @Volatile var currentIsTest = false
        @Volatile var currentSnooze = 0

        fun intentFor(
            context: Context,
            label: String,
            timeText: String,
            test: Boolean,
            ringMs: Long = RING_MS,
            sound: String = "",
        ): Intent =
            Intent(context, RingService::class.java)
                .putExtra(EXTRA_SOUND, sound)
                .putExtra(EXTRA_LABEL, label)
                .putExtra(EXTRA_TIME, timeText)
                .putExtra(EXTRA_TEST, test)
                .putExtra(EXTRA_RING_MS, ringMs)

        fun start(context: Context, label: String, timeText: String, test: Boolean, sound: String = "") {
            ContextCompat.startForegroundService(context, intentFor(context, label, timeText, test, sound = sound))
        }

        /** 지금 울림을 멈추고 5분 뒤 다시 울리게 한다. */
        fun snooze(context: Context) {
            runCatching {
                context.startService(Intent(context, RingService::class.java).setAction(ACTION_SNOOZE))
            }
        }

        /** 울림을 바로 멈춘다 (소리·진동·알림). 남은 다시 울림도 취소한다. */
        fun stop(context: Context) {
            runCatching {
                context.startService(Intent(context, RingService::class.java).setAction(ACTION_STOP))
            }
        }
    }
}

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
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat

/** 알람 소리를 내고, 정해진 시간이 지나면 스스로 멈춘다. */
class RingService : Service() {

    private val handler = Handler(Looper.getMainLooper())
    private val autoStop = Runnable { stopSelf() }
    private var player: MediaPlayer? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }

        val type = runCatching {
            ShiftType.valueOf(intent?.getStringExtra(EXTRA_TYPE) ?: "")
        }.getOrDefault(ShiftType.DAY)

        createChannel()
        startForeground(NOTIFICATION_ID, buildNotification(type))
        startSound()

        handler.removeCallbacks(autoStop)
        handler.postDelayed(autoStop, RING_MS)   // 정해진 시간이 지나면 자동 종료
        return START_NOT_STICKY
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

    private fun createChannel() {
        val channel = NotificationChannel(
            CHANNEL_ID, "근무 알람", NotificationManager.IMPORTANCE_HIGH,
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
    }

    private fun buildNotification(type: ShiftType): Notification {
        val title = when (type) {
            ShiftType.DAY -> "주간 근무 알람"
            ShiftType.NIGHT -> "야간 근무 알람"
            ShiftType.OFF -> "알람"
        }
        val stopIntent = PendingIntent.getService(
            this,
            0,
            Intent(this, RingService::class.java).setAction(ACTION_STOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(title)
            .setContentText("${RING_MS / 60_000}분 뒤 자동으로 꺼집니다")
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setOngoing(true)
            .addAction(0, "끄기", stopIntent)
            .build()
    }

    override fun onDestroy() {
        handler.removeCallbacks(autoStop)
        stopSound()
        super.onDestroy()
    }

    companion object {
        const val ACTION_STOP = "com.example.shiftalarm.STOP"
        const val EXTRA_TYPE = "type"
        const val RING_MS = 60_000L            // 자동 종료까지 1분
        private const val CHANNEL_ID = "shift_alarm"
        private const val NOTIFICATION_ID = 1001

        fun start(context: Context, type: ShiftType) {
            ContextCompat.startForegroundService(
                context,
                Intent(context, RingService::class.java).putExtra(EXTRA_TYPE, type.name),
            )
        }
    }
}

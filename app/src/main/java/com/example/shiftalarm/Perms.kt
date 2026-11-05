package com.example.shiftalarm

import android.app.Activity
import android.app.NotificationManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.core.app.NotificationManagerCompat

/** 권한·설정 상태 확인과, 빠진 설정 화면 열기 */
object Perms {
    fun calendar(context: Context) = ShiftCalendar.hasPermission(context)

    fun notifications(context: Context) =
        NotificationManagerCompat.from(context).areNotificationsEnabled()

    fun battery(context: Context) =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    fun overlay(context: Context) = Settings.canDrawOverlays(context)

    fun fullScreen(context: Context) =
        Build.VERSION.SDK_INT < 34 ||
            context.getSystemService(NotificationManager::class.java).canUseFullScreenIntent()

    /** 알람이 울릴 때 큰 끄기 화면을 띄우는 데 필요한 것 */
    fun alarmScreen(context: Context) = overlay(context) && fullScreen(context)

    fun allGood(context: Context) =
        calendar(context) && notifications(context) && alarmScreen(context) && battery(context)

    /** 큰 알람 화면·배터리 설정 중 아직 안 된 것 하나를 연다. */
    fun openNextSetting(activity: Activity) {
        val pkg = Uri.parse("package:${activity.packageName}")
        val intent = when {
            !overlay(activity) -> Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, pkg)
            Build.VERSION.SDK_INT >= 34 && !fullScreen(activity) ->
                Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT, pkg)
            // 앱 목록 대신 "이 앱 허용할까요?" 창을 바로 띄운다
            !battery(activity) -> Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
            else -> {
                Toast.makeText(activity, "필요한 설정이 모두 되어 있어요", Toast.LENGTH_SHORT).show()
                return
            }
        }
        runCatching { activity.startActivity(intent) }.recoverCatching {
            // 배터리 허용 창을 못 띄우는 기기면 배터리 최적화 목록으로
            if (intent.action != Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS) throw it
            activity.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
        }.onFailure {
            // 기기에서 해당 화면을 못 열면 앱 정보 화면으로
            runCatching { activity.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)) }
        }
    }
}

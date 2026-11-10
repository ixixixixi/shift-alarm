package com.example.shiftalarm

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** 재부팅하면 시스템 알람이 모두 사라지므로 달력 기준으로 다시 맞춘다. */
class BootReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED) return

        AlarmStore.clear(context)       // 저장 목록도 비워야 전부 다시 등록된다
        ShiftSyncWorker.runNow(context)
        ShiftSyncWorker.enqueuePeriodic(context)
        ShiftSyncWorker.watchCalendar(context)
    }
}

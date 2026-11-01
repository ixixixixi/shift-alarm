package com.example.shiftalarm

import java.time.LocalTime

enum class ShiftType(val alarmTime: LocalTime?) {
    DAY(LocalTime.of(5, 30)),
    NIGHT(LocalTime.of(17, 30)),
    OFF(null);

    companion object {
        /** 캘린더 제목(DAY / NIGHT / OFF, 대소문자·앞뒤 공백 무시)을 근무 타입으로 바꾼다. 해당 없으면 null. */
        fun parse(title: String?): ShiftType? =
            when (title?.trim()?.uppercase()) {
                "DAY" -> DAY
                "NIGHT" -> NIGHT
                "OFF" -> OFF
                else -> null
            }
    }
}

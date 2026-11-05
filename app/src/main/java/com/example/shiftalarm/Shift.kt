package com.example.shiftalarm

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/** 근무 종류. rank가 클수록 같은 날 우선한다 (OFF > DAY > NIGHT). */
enum class ShiftType(val rank: Int) {
    DAY(2),
    NIGHT(1),
    OFF(3);

    companion object {
        /**
         * 캘린더 제목에 DAY / NIGHT / OFF 가 들어 있으면 그 근무로 본다. 대소문자 무시.
         * 예: "DAY 대근", "DAY 추가근무" → DAY, "NIGHT 대근" → NIGHT.
         * 한 제목에 여러 단어가 있으면 OFF > DAY > NIGHT 순으로 고른다. 해당 없으면 null.
         */
        fun fromTitle(title: String?): ShiftType? {
            val t = title?.uppercase() ?: return null
            return when {
                OFF_WORD.containsMatchIn(t) -> OFF
                DAY_WORD.containsMatchIn(t) -> DAY
                NIGHT_WORD.containsMatchIn(t) -> NIGHT
                else -> null
            }
        }

        // 앞뒤가 영문자가 아닐 때만 단어로 본다.
        // "DAY 대근", "DAY대근", "(NIGHT)" 은 인식하고 BIRTHDAY, HOLIDAY, MIDNIGHT, OFFICE 는 무시한다.
        private val OFF_WORD = Regex("(?<![A-Z])OFF(?![A-Z])")
        private val DAY_WORD = Regex("(?<![A-Z])DAY(?![A-Z])")
        private val NIGHT_WORD = Regex("(?<![A-Z])NIGHT(?![A-Z])")
    }
}

/** 하루치 근무: 종류와 캘린더 제목 원문(예: "DAY 대근"). */
data class DayShift(val type: ShiftType, val title: String)

/** 05:30 형식 */
fun LocalTime.hm(): String = String.format("%02d:%02d", hour, minute)

/** 11/06 형식 */
fun LocalDate.md(): String = String.format("%02d/%02d", monthValue, dayOfMonth)

/** 밀리초 시각을 기기 시간대 기준 문자열로. 기본은 HH:mm */
fun Long.clock(pattern: String = "HH:mm"): String =
    Instant.ofEpochMilli(this)
        .atZone(ZoneId.systemDefault())
        .toLocalDateTime()   // 날짜까지 남겨야 "MM/dd HH:mm" 같은 형식도 쓸 수 있다
        .format(DateTimeFormatter.ofPattern(pattern))

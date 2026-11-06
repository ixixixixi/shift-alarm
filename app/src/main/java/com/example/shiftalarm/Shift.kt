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
         * 캘린더 제목을 근무 종류로 바꾼다. 해당 없으면 null.
         * - 영어: DAY / NIGHT / OFF (대소문자 무시). 앞뒤가 영문자가 아닐 때만 단어로 본다.
         *   "DAY 대근", "day대근", "(NIGHT)" 은 인식, BIRTHDAY·HOLIDAY·MIDNIGHT·OFFICE 는 무시.
         * - 한글: 주간 / 야간 / 휴일 / 휴무, 한 글자 주 / 야 / 휴, 소리 나는 대로 쓴 데이 / 나이트 / 오프.
         *   띄어쓰기로 나눈 한 단어가 정확히 그 말이거나, 뒤에 대근·근무·추가근무·특근만 붙었을 때,
         *   그리고 제목의 나머지 단어도 모두 근무 말이나 그런 꼬리말일 때만 인식.
         *   "주간 대근", "야간근무", "휴" 는 인식, "주간회의", "주간 회의", "이번 주", "야근" 은 무시.
         * - 휴가: 제목 어디에든 "휴가"가 있으면 OFF (그날 DAY/NIGHT 일정이 있어도 알람 없음).
         * 한 제목에 여러 개가 있으면 OFF > DAY > NIGHT 순으로 고른다.
         */
        fun fromTitle(title: String?): ShiftType? {
            if (title.isNullOrBlank()) return null
            val found = mutableSetOf<ShiftType>()

            // "휴가"가 들어 있으면 그날은 쉬는 날 (여름 휴가, 휴가(제주), 가족휴가 모두)
            if ("휴가" in title) found += OFF

            val t = title.uppercase()
            if (OFF_WORD.containsMatchIn(t)) found += OFF
            if (DAY_WORD.containsMatchIn(t)) found += DAY
            if (NIGHT_WORD.containsMatchIn(t)) found += NIGHT

            // 한글은 제목의 다른 단어가 모두 근무 말이나 대근·근무 같은 꼬리말일 때만 인식한다.
            // ("주간 대근"은 인식, "이번 주", "주간 회의"는 무시)
            val tokens = title.split(SEPARATORS).filter { it.isNotBlank() }
            val korean = tokens.map { koreanWord(it) }
            val othersOk = tokens.indices.all { i ->
                korean[i] != null || tokens[i] in SUFFIXES || isEnglishShift(tokens[i])
            }
            if (othersOk) korean.filterNotNull().forEach { found += it }

            return found.maxByOrNull { it.rank }
        }

        private fun isEnglishShift(token: String): Boolean {
            val t = token.uppercase()
            return OFF_WORD.containsMatchIn(t) || DAY_WORD.containsMatchIn(t) || NIGHT_WORD.containsMatchIn(t)
        }

        private fun koreanWord(token: String): ShiftType? {
            for ((word, type) in KOREAN) {
                if (token == word) return type
                if (token.startsWith(word) && token.removePrefix(word) in SUFFIXES) return type
            }
            return null
        }

        private val OFF_WORD = Regex("(?<![A-Z])OFF(?![A-Z])")
        private val DAY_WORD = Regex("(?<![A-Z])DAY(?![A-Z])")
        private val NIGHT_WORD = Regex("(?<![A-Z])NIGHT(?![A-Z])")

        // 긴 말을 먼저 본다 ("휴일"이 "휴"보다 먼저)
        private val KOREAN = listOf(
            "나이트" to NIGHT, "데이" to DAY, "오프" to OFF,
            "휴일" to OFF, "휴무" to OFF, "주간" to DAY, "야간" to NIGHT,
            "휴" to OFF, "주" to DAY, "야" to NIGHT,
        )
        private val SUFFIXES = setOf("대근", "근무", "추가근무", "추가", "특근")
        private val SEPARATORS = Regex("[\\s/·,.()\\[\\]{}<>~:;|+_-]+")
    }
}

/** 하루치 근무: 종류와 캘린더 제목 원문(예: "DAY 대근"). */
data class DayShift(val type: ShiftType, val title: String, val recurring: Boolean = false)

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

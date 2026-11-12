package com.example.shiftalarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/** 일상 알람 다음 울림 시각 · 반복 표시 검사 */
class DailyAlarmTest {
    // 2026-11-11 (수) 12:00
    private val now = LocalDateTime.of(2026, 11, 11, 12, 0)

    @Test fun onceLaterToday() {
        val a = DailyAlarm(1, LocalTime.of(17, 31))
        assertEquals(LocalDateTime.of(2026, 11, 11, 17, 31), a.nextAt(now))
        assertEquals("11월 11일 (수)", a.repeatText(now))
    }

    @Test fun oncePassedGoesTomorrow() {
        val a = DailyAlarm(1, LocalTime.of(6, 0))
        assertEquals(LocalDateTime.of(2026, 11, 12, 6, 0), a.nextAt(now))
        assertEquals("11월 12일 (목)", a.repeatText(now))
    }

    @Test fun everyday() {
        val a = DailyAlarm(1, LocalTime.of(11, 0), DayOfWeek.values().toSet())
        assertEquals(LocalDateTime.of(2026, 11, 12, 11, 0), a.nextAt(now))
        assertEquals("매일", a.repeatText(now))
    }

    @Test fun weekdaysSkipWeekend() {
        val a = DailyAlarm(1, LocalTime.of(6, 0), DailyAlarm.WEEKDAYS)
        val fri = LocalDateTime.of(2026, 11, 13, 7, 0)   // 금요일 아침, 이미 지남 → 다음 월요일
        assertEquals(LocalDateTime.of(2026, 11, 16, 6, 0), a.nextAt(fri))
        assertEquals("평일", a.repeatText(now))
    }

    @Test fun customDays() {
        val a = DailyAlarm(1, LocalTime.of(6, 0), setOf(DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.FRIDAY))
        assertEquals("월 · 금 · 일", a.repeatText(now))
        assertEquals(LocalDateTime.of(2026, 11, 13, 6, 0), a.nextAt(now))   // 수 → 금
    }

    @Test fun datedOnce() {
        val a = DailyAlarm(1, LocalTime.of(6, 30), date = LocalDate.of(2026, 11, 20))
        assertEquals(LocalDateTime.of(2026, 11, 20, 6, 30), a.nextAt(now))
        assertEquals("11월 20일 (금)", a.repeatText(now))
        assertFalse(a.isExpired(now))
    }

    @Test fun datedExpired() {
        val a = DailyAlarm(1, LocalTime.of(6, 0), date = LocalDate.of(2026, 11, 11))
        assertTrue(a.isExpired(now))   // 오늘 06:00은 지금(12:00) 기준 지났다
        val later = DailyAlarm(1, LocalTime.of(17, 0), date = LocalDate.of(2026, 11, 11))
        assertFalse(later.isExpired(now))
    }

    @Test fun sameDayLaterRepeating() {
        val a = DailyAlarm(1, LocalTime.of(13, 0), setOf(DayOfWeek.WEDNESDAY))
        assertEquals(LocalDateTime.of(2026, 11, 11, 13, 0), a.nextAt(now))
        val after = LocalDateTime.of(2026, 11, 11, 13, 0, 1)                // 울린 직후 → 다음 주 수요일
        assertEquals(LocalDateTime.of(2026, 11, 18, 13, 0), a.nextAt(after))
    }
}

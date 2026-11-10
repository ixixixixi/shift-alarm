package com.example.shiftalarm

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** 근무 제목 인식과 기상 알람 규칙 검사. GitHub Actions 빌드 때마다 돌아간다. */
class ShiftRulesTest {

    private fun t(title: String) = ShiftType.fromTitle(title)

    @Test fun englishWords() {
        assertEquals(ShiftType.DAY, t("DAY"))
        assertEquals(ShiftType.NIGHT, t("NIGHT"))
        assertEquals(ShiftType.OFF, t("OFF"))
        assertEquals(ShiftType.DAY, t("day"))
        assertEquals(ShiftType.DAY, t("DAY 대근"))
        assertEquals(ShiftType.DAY, t("day대근"))
        assertEquals(ShiftType.NIGHT, t("(NIGHT)"))
        assertEquals(ShiftType.NIGHT, t("NIGHT 대근"))
    }

    @Test fun englishLookalikesIgnored() {
        assertNull(t("BIRTHDAY"))
        assertNull(t("HOLIDAY"))
        assertNull(t("MIDNIGHT"))
        assertNull(t("OFFICE"))
    }

    @Test fun koreanWords() {
        assertEquals(ShiftType.DAY, t("주간"))
        assertEquals(ShiftType.NIGHT, t("야간"))
        assertEquals(ShiftType.OFF, t("휴무"))
        assertEquals(ShiftType.OFF, t("휴일"))
        assertEquals(ShiftType.DAY, t("주"))
        assertEquals(ShiftType.NIGHT, t("야"))
        assertEquals(ShiftType.OFF, t("휴"))
        assertEquals(ShiftType.DAY, t("데이"))
        assertEquals(ShiftType.NIGHT, t("나이트"))
        assertEquals(ShiftType.OFF, t("오프"))
        assertEquals(ShiftType.DAY, t("주간 대근"))
        assertEquals(ShiftType.NIGHT, t("야간근무"))
    }

    @Test fun koreanLookalikesIgnored() {
        assertNull(t("주간회의"))
        assertNull(t("주간 회의"))
        assertNull(t("이번 주"))
        assertNull(t("야근"))
        assertNull(t(""))
    }

    @Test fun vacationIsOff() {
        assertEquals(ShiftType.OFF, t("여름 휴가"))
        assertEquals(ShiftType.OFF, t("DAY 휴가"))
    }

    private fun s(type: ShiftType, title: String = type.name) = DayShift(type, title)

    @Test fun wakeBetweenNights() {
        assertEquals(WakeAlarm.Kind.BETWEEN, WakeAlarm.kindFor(s(ShiftType.NIGHT), s(ShiftType.NIGHT)))
    }

    @Test fun wakeAfterLastNight() {
        assertEquals(WakeAlarm.Kind.AFTER, WakeAlarm.kindFor(s(ShiftType.NIGHT), s(ShiftType.OFF)))
        assertEquals(WakeAlarm.Kind.AFTER, WakeAlarm.kindFor(s(ShiftType.NIGHT), null))   // 다음 날 일정 없음
    }

    @Test fun noWake() {
        assertNull(WakeAlarm.kindFor(s(ShiftType.NIGHT), s(ShiftType.DAY)))   // 바로 주간 근무
        assertNull(WakeAlarm.kindFor(s(ShiftType.DAY), s(ShiftType.OFF)))
        assertNull(WakeAlarm.kindFor(s(ShiftType.OFF), s(ShiftType.OFF)))
        assertNull(WakeAlarm.kindFor(null, s(ShiftType.OFF)))
    }

    @Test fun noWakeAfterSubstituteNight() {
        assertNull(WakeAlarm.kindFor(s(ShiftType.NIGHT, "NIGHT 대근"), s(ShiftType.NIGHT)))
        assertNull(WakeAlarm.kindFor(s(ShiftType.NIGHT, "야간 대근"), s(ShiftType.OFF)))
    }

    /** 11/13 NIGHT 대근 · 11/14 NIGHT · 11/15 NIGHT · 11/16 OFF → 기상 알람은 15일, 16일만 */
    @Test fun realScheduleNovember() {
        val days = listOf(
            s(ShiftType.NIGHT, "NIGHT 대근"),
            s(ShiftType.NIGHT),
            s(ShiftType.NIGHT),
            s(ShiftType.OFF),
        )
        val wakes = (1 until days.size).map { WakeAlarm.kindFor(days[it - 1], days[it]) }
        assertEquals(listOf(null, WakeAlarm.Kind.BETWEEN, WakeAlarm.Kind.AFTER), wakes)
    }
}

package app.shinsatsunote.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderTest {
    private val zone = ZoneId.of("Asia/Tokyo")

    @Test
    fun appSettingsDefaultsForReminders() {
        val s = AppSettings()
        assertFalse(s.remindSleepOn)
        assertEquals(8 * 60, s.remindSleepMin)
        assertFalse(s.remindCondOn)
        assertEquals(21 * 60, s.remindCondMin)
    }

    @Test
    fun shouldNotifyOnlyWhenEnabledAndNotRecordedToday() {
        assertTrue(shouldNotify(enabled = true, recordedToday = false))
        assertFalse(shouldNotify(enabled = true, recordedToday = true))
        assertFalse(shouldNotify(enabled = false, recordedToday = false))
        assertFalse(shouldNotify(enabled = false, recordedToday = true))
    }

    @Test
    fun nextTriggerIsTodayWhenFuture() {
        val now = ZonedDateTime.of(2026, 11, 27, 7, 30, 0, 0, zone)
        val ms = nextTriggerMillis(now, 8 * 60)
        val got = Instant.ofEpochMilli(ms).atZone(zone)
        assertEquals(ZonedDateTime.of(2026, 11, 27, 8, 0, 0, 0, zone), got)
    }

    @Test
    fun nextTriggerIsTomorrowWhenPassedOrEqual() {
        val equalNow = ZonedDateTime.of(2026, 11, 27, 8, 0, 0, 0, zone)
        val passedNow = ZonedDateTime.of(2026, 11, 27, 8, 1, 0, 0, zone)
        val expected = ZonedDateTime.of(2026, 11, 28, 8, 0, 0, 0, zone)

        assertEquals(expected, Instant.ofEpochMilli(nextTriggerMillis(equalNow, 8 * 60)).atZone(zone))
        assertEquals(expected, Instant.ofEpochMilli(nextTriggerMillis(passedNow, 8 * 60)).atZone(zone))
    }

    @Test
    fun nextTriggerForcesNextDayWhenRequested() {
        val now = ZonedDateTime.of(2026, 11, 27, 7, 58, 0, 0, zone)
        val ms = nextTriggerMillis(now, 8 * 60, forceNextDay = true)
        val got = Instant.ofEpochMilli(ms).atZone(zone)
        assertEquals(ZonedDateTime.of(2026, 11, 28, 8, 0, 0, 0, zone), got)
    }
}

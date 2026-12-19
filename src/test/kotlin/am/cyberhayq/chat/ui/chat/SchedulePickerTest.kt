package am.cyberhayq.chat.ui.chat

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.ZoneOffset
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The picker's time rules: Telegram's bounds, Signal's default and DST fixes. */
class SchedulePickerTest {
    private val berlin = ZoneId.of("Europe/Berlin")

    private fun utcDay(date: String) = LocalDate.parse(date).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    private fun at(local: String, zone: ZoneId) = LocalDateTime.parse(local).atZone(zone).toInstant().toEpochMilli()

    private fun localDate(epoch: Long, zone: ZoneId) = Instant.ofEpochMilli(epoch).atZone(zone).toLocalDate().toString()

    @Test
    fun pickedDayIsThatDayInUtcMinusFiveAndPlusTwelve() {
        // the picker gives UTC midnight; a late evening west of UTC and an early morning east of it stay on that day
        val minusFive = ZoneId.of("America/Bogota")
        val plusTwelve = ZoneId.of("Pacific/Fiji")
        val day = utcDay("2027-06-15")
        assertEquals("2027-06-15", localDate(ScheduleTime.resolve(day, 22, 30, minusFive), minusFive))
        assertEquals("2027-06-15", localDate(ScheduleTime.resolve(day, 0, 30, plusTwelve), plusTwelve))
        // and the picker is preset to the local day, not the UTC one
        assertEquals(day, ScheduleTime.dateMillis(at("2027-06-15T23:30", minusFive), minusFive))
        assertEquals(day, ScheduleTime.dateMillis(at("2027-06-15T00:30", plusTwelve), plusTwelve))
    }

    @Test
    fun timeInDstGapMovesLater() {
        // 2027-03-28 02:30 does not exist in Berlin: 03:30 CEST
        assertEquals(at("2027-03-28T03:30", berlin), ScheduleTime.resolve(utcDay("2027-03-28"), 2, 30, berlin))
        assertEquals(Instant.parse("2027-03-28T01:30:00Z").toEpochMilli(), ScheduleTime.resolve(utcDay("2027-03-28"), 2, 30, berlin))
    }

    @Test
    fun ambiguousTimeTakesEarlierOffset() {
        // 2027-10-31 02:30 happens twice in Berlin: the first one, at +02:00
        assertEquals(Instant.parse("2027-10-31T00:30:00Z").toEpochMilli(), ScheduleTime.resolve(utcDay("2027-10-31"), 2, 30, berlin))
    }

    @Test
    fun selectableFromTodayToAYearAhead() {
        val now = at("2027-01-10T12:00", berlin)
        assertFalse(ScheduleTime.selectable(utcDay("2027-01-09"), now, berlin))
        assertTrue(ScheduleTime.selectable(utcDay("2027-01-10"), now, berlin))
        assertTrue(ScheduleTime.selectable(utcDay("2028-01-10"), now, berlin))
        assertFalse(ScheduleTime.selectable(utcDay("2028-01-11"), now, berlin))
    }

    @Test
    fun lastValidMinuteAcceptedLaterSetToMaximum() {
        val now = at("2027-01-10T12:00:20", berlin)
        val pick = SchedulePick(now, "chat")
        val max = at("2028-01-10T12:00", berlin)
        assertEquals(max, ScheduleTime.confirm(pick, utcDay("2028-01-10"), 12, 0, now, berlin))
        assertEquals(max, ScheduleTime.confirm(pick, utcDay("2028-01-10"), 12, 1, now, berlin))
        assertEquals(max, ScheduleTime.confirm(pick, utcDay("2028-01-10"), 23, 59, now, berlin))
        assertEquals(at("2028-01-10T11:59", berlin), ScheduleTime.confirm(pick, utcDay("2028-01-10"), 11, 59, now, berlin))
    }

    @Test
    fun lessThanAMinuteAheadRefused() {
        val now = at("2027-01-10T11:59:30", berlin)
        val pick = SchedulePick(now, "chat")
        // now + 30 s
        assertNull(ScheduleTime.confirm(pick, utcDay("2027-01-10"), 12, 0, now, berlin))
        assertNull(ScheduleTime.confirm(pick, utcDay("2027-01-10"), 11, 0, now, berlin))
        assertEquals(at("2027-01-10T12:01", berlin), ScheduleTime.confirm(pick, utcDay("2027-01-10"), 12, 1, now, berlin))
    }

    @Test
    fun defaultIsNextFullHourAMinuteAway() {
        assertEquals(at("2027-01-11T00:00", berlin), ScheduleTime.default(at("2027-01-10T23:59", berlin), berlin))
        assertEquals(at("2027-01-11T00:00", berlin), ScheduleTime.default(at("2027-01-10T23:30", berlin), berlin))
        assertEquals(at("2027-01-10T11:00", berlin), ScheduleTime.default(at("2027-01-10T10:00", berlin), berlin))
        assertEquals(at("2027-01-10T11:00", berlin), ScheduleTime.default(at("2027-01-10T10:59", berlin), berlin))
        assertEquals(at("2027-01-10T12:00", berlin), ScheduleTime.default(at("2027-01-10T10:59:01", berlin), berlin))
    }

    @Test
    fun unchangedChangeTimeKeepsDueAcrossDst() {
        // the second 02:30 of the fall-back night, at +01:00; resolving it again would give the first one
        val due = Instant.parse("2027-10-31T01:30:00Z").toEpochMilli()
        val now = at("2027-10-20T12:00", berlin)
        val pick = SchedulePick(due, "chat", uuid = "row", state = 0, reason = 0)
        assertEquals(due, ScheduleTime.confirm(pick, ScheduleTime.dateMillis(due, berlin), 2, 30, now, berlin))
        // a changed choice resolves as a new one
        assertEquals(at("2027-10-31T02:31", berlin), ScheduleTime.confirm(pick, ScheduleTime.dateMillis(due, berlin), 2, 31, now, berlin))
        // a new message has no stored instant to keep
        assertEquals(Instant.parse("2027-10-31T00:30:00Z").toEpochMilli(), ScheduleTime.confirm(SchedulePick(due, "chat"), utcDay("2027-10-31"), 2, 30, now, berlin))
    }
}

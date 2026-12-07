package com.nuvio.app.features.family

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class FamilyScreenTimeAndPinTest {
    private fun moment(date: String, dayIndex: Int, hh: Int, mm: Int = 0) = LocalMoment(0, date, dayIndex, hh * 60 + mm)

    private val schoolDays = ViewingSchedule(
        enabled = true,
        days = List(7) { i -> if (i < 5) DayAllowance(minutes = 60) else DayAllowance(minutes = 120) },
        bedtimeMinute = 20 * 60,
        morningMinute = 7 * 60,
        finishEpisodeGraceMinutes = 10,
    )

    @Test fun allowanceCountsDownAndWarns() {
        val s = ScreenTimeEngine.status(schoolDays, moment("2026-12-07", 0, 16), UsageTotals(todaySeconds = 46 * 60))
        assertTrue(s.allowed); assertEquals(14 * 60L, s.remainingSeconds); assertEquals(TimeWarning.FifteenMinutes, s.warning)
        val one = ScreenTimeEngine.status(schoolDays, moment("2026-12-07", 0, 16), UsageTotals(todaySeconds = 59 * 60 + 10))
        assertEquals(TimeWarning.OneMinute, one.warning)
        val out = ScreenTimeEngine.status(schoolDays, moment("2026-12-07", 0, 16), UsageTotals(todaySeconds = 60 * 60))
        assertFalse(out.allowed); assertEquals(ReasonCode.AllowanceExhausted, out.reason)
    }

    @Test fun weekendAllowanceAndParentGrant() {
        assertTrue(ScreenTimeEngine.status(schoolDays, moment("2026-12-12", 5, 16), UsageTotals(todaySeconds = 90 * 60)).allowed)
        assertTrue(ScreenTimeEngine.status(schoolDays, moment("2026-12-07", 0, 16), UsageTotals(todaySeconds = 60 * 60, grantedMinutesToday = 15)).allowed)
    }

    @Test fun bedtimeAndMorning() {
        val late = ScreenTimeEngine.status(schoolDays, moment("2026-12-07", 0, 20, 5), UsageTotals())
        assertEquals(ReasonCode.Bedtime, late.reason); assertEquals(7 * 60, late.nextAvailableMinute)
        assertEquals(ReasonCode.BeforeMorning, ScreenTimeEngine.status(schoolDays, moment("2026-12-07", 0, 6, 30), UsageTotals()).reason)
        // remaining time is capped by bedtime
        val s = ScreenTimeEngine.status(schoolDays, moment("2026-12-12", 5, 19, 50), UsageTotals())
        assertEquals(10 * 60L, s.remainingSeconds)
    }

    @Test fun viewingWindows() {
        val s = ViewingSchedule(enabled = true, days = List(7) { DayAllowance(windows = listOf(ViewingWindow(7 * 60, 8 * 60), ViewingWindow(16 * 60, 19 * 60))) })
        assertFalse(ScreenTimeEngine.status(s, moment("2026-12-07", 0, 12), UsageTotals()).allowed)
        assertEquals(16 * 60, ScreenTimeEngine.status(s, moment("2026-12-07", 0, 12), UsageTotals()).nextAvailableMinute)
        assertTrue(ScreenTimeEngine.status(s, moment("2026-12-07", 0, 17), UsageTotals()).allowed)
    }

    @Test fun graceOnlyOncePerDay() {
        val out = ScreenTimeEngine.status(schoolDays, moment("2026-12-07", 0, 16), UsageTotals(todaySeconds = 3600), playingEpisode = true)
        assertEquals(600L, out.graceSeconds)
        val used = ScreenTimeEngine.status(schoolDays, moment("2026-12-07", 0, 16), UsageTotals(todaySeconds = 3600, graceUsedSeconds = 600), playingEpisode = true)
        assertEquals(0L, used.graceSeconds)
    }

    @Test fun pauseAndDowntimeBeatEverything() {
        val noLimits = ViewingSchedule()
        assertEquals(ReasonCode.ParentPaused, ScreenTimeEngine.status(noLimits, LocalMoment(1000, "2026-12-07", 0, 600), UsageTotals(pausedIndefinitely = true)).reason)
        assertEquals(ReasonCode.Downtime, ScreenTimeEngine.status(noLimits, LocalMoment(1000, "2026-12-07", 0, 600), UsageTotals(downtimeUntilMs = 5000)).reason)
        assertTrue(ScreenTimeEngine.status(noLimits, LocalMoment(6000, "2026-12-07", 0, 600), UsageTotals(downtimeUntilMs = 5000)).allowed)
    }

    @Test fun continuousLimitAndEpisodes() {
        val s = ViewingSchedule(enabled = true, maxContinuousMinutes = 45, breakMinutes = 10, maxConsecutiveEpisodes = 3)
        assertEquals(ReasonCode.BreakNeeded, ScreenTimeEngine.status(s, moment("2026-12-07", 0, 15), UsageTotals(continuousSeconds = 45 * 60)).reason)
        assertEquals(ReasonCode.EpisodeLimit, ScreenTimeEngine.status(s, moment("2026-12-07", 0, 15), UsageTotals(consecutiveEpisodes = 3), playingEpisode = true).reason)
        assertTrue(ScreenTimeEngine.status(s, moment("2026-12-07", 0, 15), UsageTotals(consecutiveEpisodes = 3), playingEpisode = false).allowed)
    }

    @Test fun unlimitedWhenScheduleOff() {
        val s = ScreenTimeEngine.status(ViewingSchedule(enabled = false), moment("2026-12-07", 0, 23), UsageTotals(todaySeconds = 99_999))
        assertTrue(s.allowed); assertNull(s.remainingSeconds)
    }

    @Test fun householdTimeZoneAndDaylightSaving() {
        // 2026-03-08 07:30 UTC is 03:30 EDT (just after the spring-forward change) in Toronto, a Sunday.
        val m = LocalMoment.of(1_772_955_000_000L, "America/Toronto")
        assertEquals("2026-03-08", m.date); assertEquals(6, m.dayIndex); assertEquals(3 * 60 + 30, m.minuteOfDay)
        assertEquals("2026-12-07", LocalMoment.weekStart("2026-12-10"))
    }

    @Test fun trustedClockIgnoresDeviceClockChanges() {
        var system = 1_000_000L
        var mono = 0L
        val clock = TrustedClock({ system }, { mono })
        clock.sync(5_000_000L)
        mono += 60_000; system -= 86_400_000 // the child turns the clock back a day
        assertEquals(5_060_000L, clock.nowMs())
        assertTrue(clock.deviceClockSuspicious())
        val offline = TrustedClock({ 100L }, { 0L })
        offline.restore(9_000L)
        assertEquals(9_000L, offline.nowMs()) // never runs backwards past the last trusted time
    }

    // ------------------------------------------------------------------------------------------------ PIN

    @Test fun sha256AndHmacMatchPublishedVectors() {
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", Sha256.digest("abc".encodeToByteArray()).toHex())
        assertEquals("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855", Sha256.digest(ByteArray(0)).toHex())
        assertEquals(
            "248d6a61d20638b8e5c026930c3e6039a33ce45964ff2167f6ecedd419db06c1",
            Sha256.digest("abcdbcdecdefdefgefghfghighijhijkijkljklmklmnlmnomnopnopq".encodeToByteArray()).toHex(),
        )
        assertEquals(
            "5bdcc146bf60754e6a042426089575c75a003f089d2739839dec58b964ec3843",
            Sha256.hmac("Jefe".encodeToByteArray(), "what do ya want for nothing?".encodeToByteArray()).toHex(),
        )
    }

    @Test fun pbkdf2MatchesRfc7914() {
        val out = Pbkdf2.sha256("passwd".encodeToByteArray(), "salt".encodeToByteArray(), 1, 64).toHex()
        assertEquals("55ac046e56e3089fec1691c22544b605f94185216dde0465e68b9d57c20dacbc49ca9cccf179b645991664b39d77ef317c71b845b1e30bd509112041d3a19783", out)
    }

    @Test fun pinVerifiesAndLocksOut() {
        val v = ParentalPin.create("2580", ByteArray(16) { it.toByte() })
        assertTrue(ParentalPin.verify("2580", v))
        assertFalse(ParentalPin.verify("2581", v))
        assertEquals("Choose a less obvious PIN", ParentalPin.validate("1234"))
        assertEquals(null, ParentalPin.validate("2580"))
        var st = PinAttemptState()
        repeat(4) { st = ParentalPin.afterAttempt(st, false, 0) }
        assertFalse(ParentalPin.isLocked(st, 0))
        st = ParentalPin.afterAttempt(st, false, 0)
        assertTrue(ParentalPin.isLocked(st, 30_000)); assertFalse(ParentalPin.isLocked(st, 61_000))
        st = ParentalPin.afterAttempt(st, true, 70_000)
        assertEquals(0, st.failures)
    }
}

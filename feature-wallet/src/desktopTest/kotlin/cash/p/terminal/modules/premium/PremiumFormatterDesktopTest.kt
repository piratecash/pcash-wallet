package cash.p.terminal.modules.premium

import java.util.Locale
import java.util.TimeZone
import kotlin.test.AfterTest
import kotlin.test.BeforeTest
import kotlin.test.Test
import kotlin.test.assertTrue
import kotlin.time.Instant

class PremiumFormatterDesktopTest {

    private val formatter = previewPremiumFormatter()
    private val systemZone = TimeZone.getDefault()
    private val systemLocale = Locale.getDefault()

    @BeforeTest
    fun setUp() = Locale.setDefault(Locale.US)

    @AfterTest
    fun tearDown() {
        TimeZone.setDefault(systemZone)
        Locale.setDefault(systemLocale)
    }

    @Test
    fun dailyRateTime_localDayAlreadyNext_showsUtcMidnightInLocalTime() {
        TimeZone.setDefault(TimeZone.getTimeZone("Asia/Yekaterinburg")) // UTC+5, no DST
        // 19:30 UTC is already 00:30 of the next local day.
        val time = formatter.dailyRateTime(Instant.parse("2026-12-10T19:30:00Z"))

        assertTrue(time.startsWith("05:00") || time.startsWith("5:00"), time)
    }

    @Test
    fun rateMoment_westOfUtc_showsPreviousLocalDay() {
        TimeZone.setDefault(TimeZone.getTimeZone("Etc/GMT+5")) // UTC-5, no DST
        val moment = formatter.rateMoment(Instant.parse("2026-12-10T00:00:00Z"))

        assertTrue("Dec 9" in moment && ("19:00" in moment || "7:00 PM" in moment), moment)
    }
}

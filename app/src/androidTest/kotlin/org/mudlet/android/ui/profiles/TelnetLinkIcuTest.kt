package org.mudlet.android.ui.profiles

import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

/**
 * A `telnet://` link's Unicode host through the device's own ICU (android.icu), which the JVM tests replace with ICU4J:
 * only cases whose result is the same in every ICU from Android 9's on.
 */
@RunWith(AndroidJUnit4::class)
class TelnetLinkIcuTest {
    @Before
    fun useTheDevicesIcu() {
        TelnetLink.uts46Override = null
    }

    private fun host(text: String) = TelnetLink.parse(text)?.host

    @Test
    fun keepsWhatTransitionalProcessingWouldChange() {
        assertEquals("xn--strae-oqa.de", host("telnet://straße.de"))
        assertEquals("xn--3xa.example", host("telnet://ς.example"))
        assertEquals("xn--bcher-kva.example", host("telnet://bücher.example"))
    }

    @Test
    fun takesAnUnderscoreAsDesktopsQtDoes() {
        assertEquals("under_score.xn--bcher-kva.example", host("telnet://under_score.bücher.example"))
        assertEquals("a_b.xn--bcher-kva.example", host("telnet://a\uFF3Fb.bücher.example"))
        assertNull(host("telnet://a!b.bücher.example"))
    }

    @Test
    fun refusesAJoinerWhereItJoinsNothing() {
        assertNull(host("telnet://a\u200Db.example"))
    }

    @Test
    fun refusesALabelTooLongForIcuWithoutThrowing() {
        assertNull(host("telnet://" + "é".repeat(1001) + ".example"))
    }
}

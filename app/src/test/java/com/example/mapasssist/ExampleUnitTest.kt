package com.example.mapasssist

import com.example.mapasssist.data.DncDate
import org.junit.Test

import org.junit.Assert.*

/**
 * Example local unit test, which will execute on the development machine (host).
 *
 * See [testing documentation](http://d.android.com/tools/testing).
 */
class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun spreadsheetDatesKeepBothDigitsAndRoundTrip() {
        assertEquals("\t08.20", DncDate.forSpreadsheet("8/20"))
        assertEquals("08/20", DncDate.normalize("\t08.20"))
        assertEquals("08/20", DncDate.normalize("8.2"))
    }
}

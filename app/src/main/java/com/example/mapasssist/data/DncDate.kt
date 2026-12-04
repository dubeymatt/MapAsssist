package com.example.mapasssist.data

import java.util.Locale

/** The one canonical representation for DNC dates: always MM/YY. */
object DncDate {
    private val DATE = Regex("^\\s*(0?[1-9]|1[0-2])\\s*[/.-]\\s*(\\d{1,4})\\s*$")

    /**
     * Also repairs a date such as 8.2, which Excel can create from 08.20.
     * A one-digit year is therefore treated as the missing final zero, not as
     * a different date.
     */
    fun normalize(value: String): String {
        val source = unwrapSpreadsheetValue(value)
        val match = DATE.matchEntire(source) ?: return source
        val month = match.groupValues[1].toInt()
        val sourceYear = match.groupValues[2]
        val year = when (sourceYear.length) {
            1 -> "${sourceYear}0"
            else -> sourceYear.takeLast(2)
        }
        return String.format(Locale.US, "%02d/%s", month, year)
    }

    fun isValid(value: String): Boolean = DATE.matches(unwrapSpreadsheetValue(value))

    /**
     * CSV has no cell-format metadata.  Excel therefore interprets 08.20 as a
     * number and displays it as 8.2.  A leading tab is Excel's portable
     * text marker: it is not displayed, but preserves the leading and trailing
     * zeroes.  [normalize] trims it again when the file is imported.
     */
    fun forSpreadsheet(value: String): String {
        val normalized = normalize(value)
        return if (DATE.matches(normalized)) "\t${normalized.replace('/', '.')}" else normalized
    }

    private fun unwrapSpreadsheetValue(value: String): String {
        val trimmed = value.trim()
        return if (trimmed.startsWith("=\"") && trimmed.endsWith("\"") && trimmed.length >= 4) {
            trimmed.substring(2, trimmed.length - 1)
        } else trimmed
    }
}

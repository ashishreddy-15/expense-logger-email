package dev.expenselogger.email.data

import java.io.StringWriter
import org.junit.Assert.*
import org.junit.Test

class CsvExportTest {
    @Test fun quotesFieldsAndBlocksSpreadsheetFormulas() {
        val writer = StringWriter()
        CsvExport.writeTo(writer, listOf("payee", "note"), listOf(listOf("SAMPLE, SHOP", "He said \"yes\"\nnext"), listOf("  =2+2", "@SUM(A1)")))
        assertEquals("\"payee\",\"note\"\r\n\"SAMPLE, SHOP\",\"He said \"\"yes\"\"\nnext\"\r\n\"'  =2+2\",\"'@SUM(A1)\"\r\n", writer.toString())
        assertEquals("\"'\t=2+2\"", CsvExport.escape("\t=2+2"))
        assertEquals("\"-400.0\"", CsvExport.escape("-400.0")) // refunds remain numeric
        assertEquals("\"'-400+2\"", CsvExport.escape("-400+2"))
    }
}

package dev.expenselogger.email

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.assertTrue
import org.junit.Assert.assertEquals
import org.junit.Test

/** AGENTS.md §4 applies to screens, sheets and notifications, including string resources. */
class PlainLanguageTest {
    private val banned = Regex("\\b(?:pace|share|flexible|commitment|scan|tick|day-to-day)\\b", RegexOption.IGNORE_CASE)
    // Tokenize comments too so quoted examples in comments are never mistaken for visible text.
    private val tokens = Regex("\"\"\"[\\s\\S]*?\"\"\"|\"(?:\\\\.|[^\"\\\\])*\"|//[^\\n]*|/\\*[\\s\\S]*?\\*/")

    @Test fun appStringsUsePlainLanguage() {
        val root = File("src/main/java/dev/expenselogger/email")
        val dirs = listOf("ui", "data/reminders", "data/notif").map { File(root, it) }
        dirs.forEach { assertTrue("Missing source directory: $it", it.isDirectory) }
        val violations = mutableListOf<String>()
        dirs.flatMap { it.walkTopDown().filter { f -> f.extension == "kt" }.toList() }.forEach { file ->
            val source = file.readText()
            tokens.findAll(source).filter { it.value.startsWith('"') }.forEach { token ->
                banned.findAll(token.value).forEach {
                    violations += "${file.path}:${source.take(token.range.first).count { c -> c == '\n' } + 1}: ${it.value}"
                }
            }
        }
        File("src/main/res").walkTopDown().filter { it.name.endsWith(".xml") && it.parentFile?.name?.startsWith("values") == true }.forEach { file ->
            val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(file)
            listOf("string", "plurals", "string-array").forEach { tag ->
                val nodes = doc.getElementsByTagName(tag)
                for (i in 0 until nodes.length) banned.findAll(nodes.item(i).textContent).forEach {
                    violations += "${file.path}: ${it.value}"
                }
            }
        }
        assertTrue("Banned user-facing wording:\n${violations.joinToString("\n")}", violations.isEmpty())
    }

    @Test fun bansWholeWordsRegardlessOfCase() {
        listOf("Pace", "share", "flexible", "commitment", "SCAN", "tick", "Day-to-day").forEach {
            assertTrue("Must reject $it", banned.containsMatchIn(it))
        }
        assertEquals(false, banned.containsMatchIn("Space · ticket · scanning"))
    }
}

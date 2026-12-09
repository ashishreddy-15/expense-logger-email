package dev.expenselogger.email.ui
import java.io.File
import org.junit.Test
import org.junit.Assert.assertTrue
class UiWordingTest {
 @Test fun visibleStringsUsePlainWords() {
  val banned = Regex("\\b(pace|share|flexible|commitment|scan|tick|day-to-day)\\b", RegexOption.IGNORE_CASE)
  val literals = Regex("\"([^\"\\\\]|\\\\.)*\"")
  val violations = File("src/main/java/dev/expenselogger/email/ui").walkTopDown().filter { it.extension == "kt" }.flatMap { file ->
   file.readLines().mapIndexedNotNull { i, line ->
    if (line.trim().startsWith("*") || line.trim().startsWith("//")) null
    else literals.findAll(line.substringBefore("//")).map { it.value }.filter { banned.containsMatchIn(it) }.toList().takeIf { it.isNotEmpty() }?.let { "${file.name}:${i+1}: $it" }
   }
  }.toList()
  assertTrue(violations.joinToString("\n"), violations.isEmpty())
 }
}

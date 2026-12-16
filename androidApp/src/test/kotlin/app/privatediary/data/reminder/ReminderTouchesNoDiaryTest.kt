package app.privatediary.data.reminder

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * SPEC 2.4, 4.12: the code that runs after a restart knows only the time of the reminder. Its sources may name nothing
 * else of this app: no database, no keyfile, no crypto, no session.
 */
class ReminderTouchesNoDiaryTest {
    private val root = File("src/main/kotlin/app/privatediary")
    private val allowed = setOf(
        "app.privatediary.MainActivity", // the tap opens it
        "app.privatediary.R",
        "app.privatediary.domain.ReminderPlan",
        "app.privatediary.domain.ReminderTimes",
        "app.privatediary.domain.Reminders",
    )
    private val name = Regex("""app\.privatediary\.[A-Za-z_.]*[A-Za-z_]""")

    @Test
    fun `the reminder names nothing else of the app`() {
        val files = File(root, "data/reminder").listFiles().orEmpty().toList() + File(root, "domain/Reminder.kt")
        assertTrue(files.size >= 6, "the scan found only ${files.map { it.name }}")
        val others = files.flatMap { file ->
            file.readLines().filterNot { it.startsWith("package ") }
                .flatMap { line -> name.findAll(line).map { it.value } }
                .filter { it !in allowed }
                .map { "${file.name}: $it" }
        }
        assertEquals(emptyList(), others)
    }

    /** Classes of the same package need no import: `domain/Reminder.kt` sits beside the unlock and the backups. */
    @Test
    fun `the rules use no neighbour from their package`() {
        val own = setOf("ReminderTime", "ReminderTimes", "ReminderPlan", "Reminders")
        val declared = Regex("""(?:class|interface|object)\s+([A-Z]\w+)""")
        val neighbours = File(root, "domain").walkTopDown().filter { it.extension == "kt" && it.name != "Reminder.kt" }
            .flatMap { file -> declared.findAll(file.readText()).map { it.groupValues[1] } }.toSet() - own
        assertTrue(neighbours.size > 10, "the scan found no neighbours")
        val code = File(root, "domain/Reminder.kt").readLines().filterNot { it.trim().startsWith("*") }
            .joinToString("\n")
        assertEquals(emptyList(), neighbours.filter { Regex("\\b$it\\b").containsMatchIn(code) })
    }
}

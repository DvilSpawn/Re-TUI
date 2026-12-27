package ohi.andre.consolelauncher.commands.main.raw

import ohi.andre.consolelauncher.SourceFiles
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** A contact name can't be found without contacts access, so exec never runs: the not-found path has to ask. */
class ContactPermissionTest {
    @Test fun callAndSmsAskBeforeSayingTheContactIsNotFound() {
        val sms = SourceFiles.repo("app/src/fdroid/java/ohi/andre/consolelauncher/commands/main/raw/sms.kt")
        for (file in listOf(SourceFiles.kotlin("call.kt"), sms)) {
            val notFound = file.readText().substringAfter("override fun onArgNotFound")
            val check = notFound.indexOf("Manifest.permission.READ_CONTACTS")
            val ask = notFound.indexOf("return exec(pack)")
            val message = notFound.indexOf("R.string.output_numbernotfound")
            assertTrue("${file.name} must ask for contacts access first", check in 0 until ask && ask < message)
        }
    }

    @Test fun contactsOptionsAskBeforeSayingTheContactIsNotFound() {
        val handlers = SourceFiles.kotlin("cntcts.kt").readText().split("override fun onArgNotFound").drop(1)
            .map { it.substringBefore("}") }.filter { "R.string.output_numbernotfound" in it }
        assertEquals(3, handlers.size)
        assertTrue(handlers.all { "askForContacts(pack) ?:" in it })
    }
}

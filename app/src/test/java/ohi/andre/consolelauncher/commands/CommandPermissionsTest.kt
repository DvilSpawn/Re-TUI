package ohi.andre.consolelauncher.commands

import ohi.andre.consolelauncher.commands.PermissionOutcome.ALLOWED
import ohi.andre.consolelauncher.commands.PermissionOutcome.ASK_AGAIN
import ohi.andre.consolelauncher.commands.PermissionOutcome.CANCELLED
import ohi.andre.consolelauncher.commands.PermissionOutcome.LAST_REFUSAL
import ohi.andre.consolelauncher.commands.PermissionOutcome.NO_QUESTION
import ohi.andre.consolelauncher.commands.PermissionOutcome.UNCLEAR
import org.junit.Assert.assertEquals
import org.junit.Test

class CommandPermissionsTest {
    private val allowed = AskedPermission("contacts", granted = true)
    private val refusedOnce = AskedPermission("contacts", granted = false, askableAfter = true)
    private val refusedTwice = AskedPermission("contacts", granted = false, askableBefore = true)
    /** Refused for good, or closed with Back the first time: Android says the same. */
    private val silent = AskedPermission("contacts", granted = false)
    private val phone = AskedPermission("phone", granted = false)

    private fun check(outcome: PermissionOutcome, name: String?, tookMs: Long, vararg asked: AskedPermission) =
        assertEquals(outcome to name, permissionOutcome(asked.toList(), tookMs))

    @Test fun nothingBackIsACancelledQuestionNotARefusal() = check(CANCELLED, null, 100)

    @Test fun everythingHasToBeAllowed() {
        check(ALLOWED, null, 3_000, allowed)
        check(ALLOWED, null, 3_000, allowed, phone.copy(granted = true))
        check(ASK_AGAIN, "phone", 3_000, allowed, phone.copy(askableAfter = true))
    }

    @Test fun aRefusalSaysWhetherAndroidAsksAgain() {
        check(ASK_AGAIN, "contacts", 3_000, refusedOnce)
        check(ASK_AGAIN, "contacts", 3_000, refusedOnce.copy(askableBefore = true))
        check(LAST_REFUSAL, "contacts", 3_000, refusedTwice)
        // However fast the answer was, a question was there to refuse.
        check(LAST_REFUSAL, "contacts", 100, refusedTwice)
    }

    @Test fun onlyAnAnswerNobodyCouldGiveMeansThereWasNoQuestion() {
        check(NO_QUESTION, "contacts", 250, silent)
        check(UNCLEAR, "contacts", 1_500, silent)
        // Seen refused for good before: a slow start still counts, reading a new question does not.
        check(NO_QUESTION, "contacts", 1_500, silent.copy(refusedForGood = true))
        check(UNCLEAR, "contacts", 4_000, silent.copy(refusedForGood = true))
    }

    @Test fun mixedAnswersNameThePermissionThatCanStillBeAsked() {
        check(ASK_AGAIN, "phone", 3_000, silent.copy(refusedForGood = true), phone.copy(askableAfter = true))
        check(ASK_AGAIN, "phone", 3_000, refusedTwice, phone.copy(askableAfter = true))
        check(LAST_REFUSAL, "phone", 3_000, silent, phone.copy(askableBefore = true))
        check(NO_QUESTION, "phone", 250, allowed, phone)
        check(NO_QUESTION, "contacts", 250, silent, phone)
    }
}

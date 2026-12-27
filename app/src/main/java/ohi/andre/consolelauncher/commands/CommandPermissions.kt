package ohi.andre.consolelauncher.commands

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.pm.PackageManager
import android.os.SystemClock
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import ohi.andre.consolelauncher.LauncherActivity
import ohi.andre.consolelauncher.R
import ohi.andre.consolelauncher.commands.main.MainPack

internal enum class PermissionOutcome { CANCELLED, ALLOWED, ASK_AGAIN, LAST_REFUSAL, NO_QUESTION, UNCLEAR }

/** [askableBefore] and [askableAfter]: refused, but Android will still ask (shouldShowRequestPermissionRationale). */
internal data class AskedPermission(
    val name: String,
    val granted: Boolean,
    val askableBefore: Boolean = false,
    val askableAfter: Boolean = false,
    val refusedForGood: Boolean = false
)

/** With no question to show Android answers by itself, sooner than anyone can read a question and close it. */
private const val UNREAD_MS = 800L
/** The same for a permission seen refused for good, where only a slow start of Android's own screen is in doubt. */
private const val UNREAD_REFUSED_MS = 2_000L

/**
 * What came of a question, and the permission to name. Android reports the same for a refusal, a question closed with
 * Back and one it no longer shows. Only a refusal it will ask about again sets the rationale, and the last refusal
 * clears it; when it was clear all along, [tookMs] tells whether there was a question on screen at all.
 */
internal fun permissionOutcome(asked: List<AskedPermission>, tookMs: Long): Pair<PermissionOutcome, String?> {
    if (asked.isEmpty()) return PermissionOutcome.CANCELLED to null
    val refused = asked.filter { !it.granted }
    if (refused.isEmpty()) return PermissionOutcome.ALLOWED to null
    refused.firstOrNull { it.askableAfter }?.let { return PermissionOutcome.ASK_AGAIN to it.name }
    refused.firstOrNull { it.askableBefore }?.let { return PermissionOutcome.LAST_REFUSAL to it.name }
    refused.firstOrNull { tookMs < if (it.refusedForGood) UNREAD_REFUSED_MS else UNREAD_MS }
        ?.let { return PermissionOutcome.NO_QUESTION to it.name }
    return PermissionOutcome.UNCLEAR to refused.first().name
}

/** Asks for the permissions a command needs, and words what to do once they are answered. */
internal object CommandPermissions {
    private const val PREFS = "command_permissions"

    private class Question(
        val command: String, val input: String, val permissions: List<String>,
        val missing: Set<String>, val askable: Set<String>, val at: Long
    )

    /** [dialog] is set when only the app's settings can still allow it. */
    class Answer(val input: String, val text: String, val dialog: String?)

    // Both outlive the activity: it is rebuilt when access is allowed.
    @Volatile private var question: Question? = null
    private var answer: Answer? = null

    val hasAnswer: Boolean get() = answer != null
    fun takeAnswer(): Answer? = answer.also { answer = null }

    /** Returns what the command prints while the question is open. */
    fun ask(pack: ExecutePack, command: String, vararg permissions: String): String {
        val activity = pack.context as Activity
        question = Question(command, (pack as? MainPack)?.lastCommand ?: command, permissions.toList(),
            permissions.filter { ContextCompat.checkSelfPermission(activity, it) != PackageManager.PERMISSION_GRANTED }.toSet(),
            permissions.filter { ActivityCompat.shouldShowRequestPermissionRationale(activity, it) }.toSet(),
            SystemClock.elapsedRealtime())
        ActivityCompat.requestPermissions(activity, permissions, LauncherActivity.COMMAND_REQUEST_PERMISSION)
        return activity.getString(R.string.output_waitingpermission)
    }

    /** Keeps the answer to show; true when something was allowed and the launcher has to load it. Null: not asked here. */
    fun settle(activity: Activity, permissions: Array<String>, results: IntArray): Boolean? {
        val question = question?.takeIf { permissions.isEmpty() || it.permissions == permissions.toList() } ?: return null
        val refusedForGood = activity.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val asked = permissions.mapIndexed { index, name ->
            AskedPermission(name, results.getOrNull(index) == PackageManager.PERMISSION_GRANTED, name in question.askable,
                ActivityCompat.shouldShowRequestPermissionRationale(activity, name), refusedForGood.getBoolean(name, false))
        }
        val (outcome, permission) = permissionOutcome(asked, SystemClock.elapsedRealtime() - question.at)
        if (outcome == PermissionOutcome.CANCELLED) return false
        this.question = null
        refusedForGood.edit().apply {
            asked.forEach {
                if (it.granted || it.askableAfter) remove(it.name) else if (it.askableBefore) putBoolean(it.name, true)
            }
        }.apply()

        val (access, target) = when (permission) {
            Manifest.permission.CALL_PHONE -> R.string.permission_phone to R.string.permission_your_phone
            Manifest.permission.CAMERA -> R.string.permission_camera to R.string.permission_your_camera
            else -> R.string.permission_contacts to R.string.permission_your_contacts
        }
        val text = when (outcome) {
            PermissionOutcome.ALLOWED -> R.string.permission_allowed
            PermissionOutcome.ASK_AGAIN -> R.string.permission_refused
            PermissionOutcome.UNCLEAR -> R.string.permission_not_allowed
            else -> R.string.permission_refused_for_good
        }
        answer = Answer(question.input, activity.getString(text, activity.getString(access)),
            if (outcome == PermissionOutcome.NO_QUESTION)
                activity.getString(R.string.permission_needed_message, question.command, activity.getString(target)) else null)
        return asked.any { it.granted && it.name in question.missing }
    }
}

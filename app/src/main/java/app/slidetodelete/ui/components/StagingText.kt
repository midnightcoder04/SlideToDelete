package app.slidetodelete.ui.components

import android.content.res.Resources
import androidx.annotation.PluralsRes
import app.slidetodelete.R
import app.slidetodelete.data.protect.StageOutcome
import java.text.NumberFormat

/**
 * The snackbar text after a staging action: "[base] (N protected items skipped)". When nothing could be staged
 * because everything picked is protected, says so instead (a single protected item gets its own sentence).
 */
fun stagedMessage(resources: Resources, @PluralsRes base: Int, outcome: StageOutcome): String {
    val nf = NumberFormat.getIntegerInstance()
    val skipped = outcome.protectedSkipped
    if (outcome.staged == 0 && skipped > 0) {
        return resources.getQuantityString(R.plurals.protected_none_staged, skipped, nf.format(skipped))
    }
    val text = resources.getQuantityString(base, outcome.staged, nf.format(outcome.staged))
    if (skipped == 0) return text
    return resources.getString(
        R.string.protected_staged_with_skips,
        text,
        resources.getQuantityString(R.plurals.protected_skipped, skipped, nf.format(skipped)),
    )
}

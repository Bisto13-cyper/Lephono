package com.lephono.bisto.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.CallerReputation
import com.lephono.bisto.data.ReputationLookup

/**
 * 1.9.28 item 8 UI: the reputation label for an unknown caller, from
 * the owner's own history/blocklist only (core/CallerReputation).
 * Saved contacts and no-history numbers render nothing.
 */

/** Localised short label, or null when nothing should be shown. */
@Composable
fun reputationLabelText(assessment: CallerReputation.Assessment): String? =
    when (assessment.label) {
        CallerReputation.Label.BLOCKED ->
            stringResource(R.string.i28c_rep_blocked)
        CallerReputation.Label.LIKELY_NUISANCE ->
            stringResource(R.string.i28c_rep_nuisance)
        CallerReputation.Label.SUSPICIOUS ->
            stringResource(R.string.i28c_rep_suspicious)
        CallerReputation.Label.FAMILIAR ->
            stringResource(R.string.i28c_rep_familiar)
        CallerReputation.Label.REGULAR ->
            stringResource(R.string.i28c_rep_regular)
        CallerReputation.Label.CONTACT,
        CallerReputation.Label.UNKNOWN -> null
    }

/** Localised "why" line for one reason, with its count. */
@Composable
fun reputationReasonText(reason: CallerReputation.Reason, count: Int): String =
    when (reason) {
        CallerReputation.Reason.BLOCKED_BY_YOU ->
            stringResource(R.string.i28c_rep_reason_blocked)
        CallerReputation.Reason.YOU_CALLED_THEM ->
            stringResource(R.string.i28c_rep_reason_you_called, count)
        CallerReputation.Reason.YOU_TALKED ->
            stringResource(R.string.i28c_rep_reason_talked, count)
        CallerReputation.Reason.THEY_LEFT_VOICEMAIL ->
            stringResource(R.string.i28c_rep_reason_voicemail, count)
        CallerReputation.Reason.MISSED_CALLS ->
            stringResource(R.string.i28c_rep_reason_missed, count)
        CallerReputation.Reason.YOU_REJECTED ->
            stringResource(R.string.i28c_rep_reason_rejected, count)
        CallerReputation.Reason.VERY_SHORT_CALLS ->
            stringResource(R.string.i28c_rep_reason_short, count)
        CallerReputation.Reason.CALL_BURST ->
            stringResource(R.string.i28c_rep_reason_burst, count)
        CallerReputation.Reason.NEVER_ANSWERED ->
            stringResource(R.string.i28c_rep_reason_never, count)
        CallerReputation.Reason.NO_HISTORY ->
            stringResource(R.string.i28c_rep_reason_none)
    }

private fun labelColour(label: CallerReputation.Label): Color = when (label) {
    CallerReputation.Label.BLOCKED,
    CallerReputation.Label.LIKELY_NUISANCE -> Color(0xFFD32F2F)
    CallerReputation.Label.SUSPICIOUS -> Color(0xFFF59E0B)
    CallerReputation.Label.FAMILIAR,
    CallerReputation.Label.REGULAR -> Color(0xFF2E7D32)
    else -> Color(0xFF9AA2AE)
}

/**
 * Chip for the in-call screen (dark background): dot + label + score.
 * Looks the number up once per number; [isContact] suppresses it.
 */
@Composable
fun ReputationChip(number: String, isContact: Boolean, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val assessment = remember(number, isContact) {
        if (isContact || number.isBlank()) null
        else try {
            ReputationLookup.assess(context, number, isContact = false)
        } catch (t: Throwable) {
            null
        }
    } ?: return
    val label = reputationLabelText(assessment) ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = modifier
            .background(Color.White.copy(alpha = 0.16f), RoundedCornerShape(50))
            .padding(horizontal = 12.dp, vertical = 5.dp)
    ) {
        Box(
            Modifier
                .size(10.dp)
                .background(labelColour(assessment.label), CircleShape)
        )
        Spacer(Modifier.width(7.dp))
        Text(
            text = stringResource(
                R.string.i28c_rep_chip, label, assessment.score
            ),
            style = MaterialTheme.typography.labelLarge,
            color = Color.White
        )
    }
}

/**
 * Compact label for a history row (theme colours, no chip background).
 * [assessment] is computed by the caller (assessAll for a whole list).
 */
@Composable
fun ReputationRowLabel(assessment: CallerReputation.Assessment) {
    val label = reputationLabelText(assessment) ?: return
    Text(
        text = stringResource(R.string.i28c_rep_chip, label, assessment.score),
        style = MaterialTheme.typography.labelSmall,
        color = labelColour(assessment.label)
    )
}

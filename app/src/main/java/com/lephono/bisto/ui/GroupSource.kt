package com.lephono.bisto.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.Group
import com.lephono.bisto.core.GroupSource

/** Short source name for the badge: Google / Device / SIM / Lephono / account. */
@Composable
fun groupSourceLabel(group: Group): String = when (group.source) {
    GroupSource.GOOGLE -> stringResource(R.string.l19_group_source_google)
    GroupSource.DEVICE -> stringResource(R.string.l19_group_source_device)
    GroupSource.SIM -> stringResource(R.string.l19_group_source_sim)
    GroupSource.LEPHONO -> stringResource(R.string.l19_group_source_lephono)
    GroupSource.OTHER -> group.accountName?.takeIf { it.isNotBlank() }
        ?: group.accountType?.takeIf { it.isNotBlank() }
        ?: stringResource(R.string.l19_group_source_other)
}

/**
 * Where the group is saved, in words: the Google account address, this
 * device, the SIM, Lephono itself, or another account's name + type.
 */
@Composable
fun groupSavedWhere(group: Group): String {
    val name = group.accountName?.takeIf { it.isNotBlank() }
    val type = group.accountType?.takeIf { it.isNotBlank() }
    return when (group.source) {
        GroupSource.GOOGLE ->
            if (name != null) stringResource(R.string.l19_group_saved_google, name)
            else stringResource(R.string.l19_group_saved_google_plain)
        GroupSource.DEVICE -> stringResource(R.string.l19_group_saved_device)
        GroupSource.SIM -> stringResource(R.string.l19_group_saved_sim)
        GroupSource.LEPHONO -> stringResource(R.string.l19_group_saved_lephono)
        GroupSource.OTHER -> when {
            name != null && type != null ->
                stringResource(R.string.l19_group_saved_other, name, type)
            name != null -> stringResource(R.string.l19_group_saved_other_name, name)
            type != null -> stringResource(R.string.l19_group_saved_other_name, type)
            else -> stringResource(R.string.l19_group_source_other)
        }
    }
}

/** Small pill naming a group's origin account/store (group list + detail). */
@Composable
fun GroupSourceBadge(group: Group, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.secondaryContainer)
            .padding(horizontal = 8.dp, vertical = 2.dp)
    ) {
        Text(
            text = groupSourceLabel(group),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSecondaryContainer,
            maxLines = 1
        )
    }
}

package com.lephono.bisto.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lephono.bisto.R
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.RelationPath
import com.lephono.bisto.core.TreeBuilder
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.data.TreeStore
import com.lephono.bisto.ui.screens.treeRelationLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Item 14 (1.9.28): Relationship Path Finder. Pick two contacts; the
 * shortest chain between them is shown hop by hop with each hop's
 * relation label and which system it came from (Graph or Tree —
 * read together here, still stored separately). Hidden contacts
 * stay out of the picker unless hidden contacts are unlocked, and
 * paths never route through a hidden contact the owner cannot see.
 */
@Composable
fun RelationPathDialog(
    contacts: List<Contact>,
    initialFrom: Contact? = null,
    onOpenContact: (Long) -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    var from by remember { mutableStateOf(initialFrom) }
    var to by remember { mutableStateOf<Contact?>(null) }
    var picking by remember { mutableStateOf(0) } // 1 = from, 2 = to
    var result by remember { mutableStateOf<RelationPath.Result?>(null) }
    var searching by remember { mutableStateOf(false) }

    val visible = remember(contacts) {
        val hidden = ContactMeta.hiddenKeys(context)
        val unlocked = ContactMeta.hiddenUnlocked(context)
        if (unlocked) contacts
        else contacts.filter { it.lookupKey !in hidden }
    }
    val byKey = remember(visible) { visible.associateBy { it.lookupKey } }

    LaunchedEffect(from, to) {
        val start = from
        val end = to
        result = null
        if (start == null || end == null) return@LaunchedEffect
        searching = true
        result = withContext(Dispatchers.IO) {
            val visibleKeys = byKey.keys
            val graphEdges = RelationPath.fromGraph(
                ContactMeta.relationEdges(context)
            )
            val workspace = TreeStore.load(
                context, context.getString(R.string.family_tree_title)
            )
            val treeEdges = RelationPath.fromTree(workspace)
            // Never route through (or to) a contact the owner
            // cannot currently see.
            val edges = (graphEdges + treeEdges).filter {
                it.fromKey in visibleKeys && it.toKey in visibleKeys
            }
            RelationPath.find(edges, start.lookupKey, end.lookupKey)
        }
        searching = false
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.i28d_path_title)) },
        text = {
            Column(
                Modifier
                    .heightIn(max = 520.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    stringResource(R.string.i28d_path_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.size(12.dp))
                OutlinedButton(
                    onClick = { picking = 1 },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        stringResource(
                            R.string.i28d_path_from,
                            from?.name ?: stringResource(R.string.i28d_path_pick)
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.size(8.dp))
                OutlinedButton(
                    onClick = { picking = 2 },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        stringResource(
                            R.string.i28d_path_to,
                            to?.name ?: stringResource(R.string.i28d_path_pick)
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.size(14.dp))
                when {
                    from == null || to == null -> Text(
                        stringResource(R.string.i28d_path_choose_both),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    searching -> Text(
                        stringResource(R.string.i28d_path_searching),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    else -> when (val found = result) {
                        null -> Unit
                        is RelationPath.Result.Same -> Text(
                            stringResource(R.string.i28d_path_same),
                            style = MaterialTheme.typography.bodyMedium
                        )
                        RelationPath.Result.NoPath -> Text(
                            stringResource(R.string.i28d_path_none),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.error
                        )
                        is RelationPath.Result.Found -> {
                            Text(
                                stringResource(
                                    R.string.i28d_path_hops, found.hops
                                ),
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.primary
                            )
                            Spacer(Modifier.size(8.dp))
                            found.keys.forEachIndexed { index, key ->
                                val contact = byKey[key]
                                Row(
                                    verticalAlignment =
                                        Alignment.CenterVertically,
                                    modifier = Modifier.fillMaxWidth()
                                ) {
                                    Text(
                                        (index + 1).toString() + ".",
                                        style = MaterialTheme.typography
                                            .bodyMedium,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant
                                    )
                                    Spacer(Modifier.size(8.dp))
                                    TextButton(
                                        onClick = {
                                            contact?.let {
                                                onOpenContact(it.id)
                                            }
                                        },
                                        enabled = contact != null
                                    ) {
                                        Text(
                                            contact?.name ?: key,
                                            style = MaterialTheme.typography
                                                .bodyLarge,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis
                                        )
                                    }
                                }
                                val step = found.steps.getOrNull(index)
                                if (step != null) {
                                    Text(
                                        "↓ " + stepLabel(step) + " · " +
                                            stringResource(
                                                if (step.source ==
                                                    RelationPath.Source.GRAPH
                                                ) {
                                                    R.string.i28d_path_via_graph
                                                } else {
                                                    R.string.i28d_path_via_tree
                                                }
                                            ),
                                        style = MaterialTheme.typography
                                            .bodySmall,
                                        color = MaterialTheme.colorScheme
                                            .onSurfaceVariant,
                                        modifier = Modifier.padding(
                                            start = 28.dp, top = 2.dp,
                                            bottom = 2.dp
                                        )
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )

    if (picking != 0) {
        ContactPickerDialog(
            contacts = visible,
            title = stringResource(
                if (picking == 1) {
                    R.string.i28d_path_pick_from
                } else {
                    R.string.i28d_path_pick_to
                }
            ),
            onPick = { contact ->
                if (picking == 1) from = contact else to = contact
                picking = 0
            },
            onDismiss = { picking = 0 }
        )
    }
}

/** Localised wording for one hop, by the system it came from. */
@Composable
private fun stepLabel(step: RelationPath.Step): String =
    if (step.source == RelationPath.Source.TREE) {
        if (step.label.isNotBlank()) {
            step.label
        } else {
            treeRelationLabel(
                TreeBuilder.RelationDef(id = step.kind, builtin = true)
            )
        }
    } else {
        relationKindLabel(step.kind, step.label)
    }

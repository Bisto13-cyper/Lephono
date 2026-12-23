package com.lephono.bisto.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.lephono.bisto.AppModel
import com.lephono.bisto.R
import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.FamilyTree
import com.lephono.bisto.data.ActivityLogStore
import com.lephono.bisto.data.FamilyTreeStore
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.ContactPickerDialog
import com.lephono.bisto.ui.PhotoAvatar
import com.lephono.bisto.ui.lephonoActionIcon
import kotlin.math.roundToInt

/** Localised wording for a family kind. */
@Composable
fun familyKindLabel(kind: String): String = when (kind) {
    FamilyTree.GRANDFATHER -> stringResource(R.string.family_kind_grandfather)
    FamilyTree.GRANDMOTHER -> stringResource(R.string.family_kind_grandmother)
    FamilyTree.GRANDPARENT -> stringResource(R.string.family_kind_grandparent)
    FamilyTree.GRANDSON -> stringResource(R.string.family_kind_grandson)
    FamilyTree.GRANDDAUGHTER -> stringResource(R.string.family_kind_granddaughter)
    FamilyTree.GRANDCHILD -> stringResource(R.string.family_kind_grandchild)
    FamilyTree.UNCLE -> stringResource(R.string.family_kind_uncle)
    FamilyTree.AUNT -> stringResource(R.string.family_kind_aunt)
    FamilyTree.UNCLE_AUNT -> stringResource(R.string.family_kind_uncle_aunt)
    FamilyTree.NEPHEW -> stringResource(R.string.family_kind_nephew)
    FamilyTree.NIECE -> stringResource(R.string.family_kind_niece)
    FamilyTree.NEPHEW_NIECE -> stringResource(R.string.family_kind_nephew_niece)
    FamilyTree.COUSIN -> stringResource(R.string.family_kind_cousin)
    else -> relationKindLabel(kind)
}

/**
 * Family Tree: an independent hierarchical screen (own store, own edges —
 * separate from the relationship graph). Ancestors sit in rows above the
 * root, descendants below, spouses/siblings beside each other. Members
 * are contact references: each contact appears at most once, removing a
 * member never deletes the contact, and every relationship is stored with
 * its inverse so it reads correctly from either side.
 */
@Composable
fun FamilyTreeScreen(
    model: AppModel,
    onBack: () -> Unit,
    onOpenContact: (Long) -> Unit = {}
) {
    val context = LocalContext.current
    val contacts = model.contacts.collectAsState().value
    val byKey = remember(contacts) { contacts.associateBy { it.lookupKey } }
    var state by remember { mutableStateOf(FamilyTreeStore.load(context)) }
    var focusedKey by remember { mutableStateOf<String?>(null) }
    var infoKey by remember { mutableStateOf<String?>(null) }
    // Add flow: anchor -> kind -> contact.
    var addAnchor by remember { mutableStateOf<String?>(null) }
    var addKind by remember { mutableStateOf<String?>(null) }
    var pickingRoot by remember { mutableStateOf(false) }
    var editingPair by remember { mutableStateOf<Pair<String, String>?>(null) }
    var problem by remember { mutableStateOf<FamilyTree.Problem?>(null) }
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var fittedFor by remember { mutableStateOf<Set<String>>(emptySet()) }

    fun persist(next: FamilyTree.State) {
        state = next
        FamilyTreeStore.save(context, next)
    }
    fun memberOf(contact: Contact) = FamilyTree.Member(
        lookupKey = contact.lookupKey,
        name = contact.name,
        number = contact.primary?.number ?: ""
    )
    fun record(title: String, subtitle: String = "") {
        ActivityLogStore.record(
            context, ActivityLog.FAMILY_TREE, title, subtitle = subtitle,
            route = ActivityLog.ROUTE_FAMILY_TREE
        )
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp, top = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(
                    lephonoActionIcon("back"),
                    contentDescription = stringResource(R.string.back)
                )
            }
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.family_tree_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    stringResource(R.string.family_tree_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }

        if (state.members.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(32.dp)
                ) {
                    Text(
                        stringResource(R.string.family_tree_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.size(16.dp))
                    androidx.compose.material3.Button(
                        onClick = { pickingRoot = true }
                    ) {
                        Text(stringResource(R.string.family_tree_choose_root))
                    }
                }
            }
        } else {
            Box(Modifier.weight(1f).fillMaxWidth()) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val density = LocalDensity.current
                    val widthPx = with(density) { maxWidth.toPx() }
                    val heightPx = with(density) { maxHeight.toPx() }
                    val centre = Offset(widthPx / 2f, heightPx / 2f)
                    val unitPx = with(density) { 1.dp.toPx() }
                    val layout = remember(state) { FamilyTree.layout(state) }
                    val generations = remember(state) {
                        FamilyTree.generations(state)
                    }

                    fun screenPos(key: String): Offset? {
                        val p = layout[key] ?: return null
                        return centre + pan + Offset(
                            p.x * scale * unitPx, p.y * scale * unitPx
                        )
                    }
                    fun fit() {
                        if (layout.isEmpty()) return
                        val minX = layout.values.minOf { it.x }
                        val maxX = layout.values.maxOf { it.x }
                        val minY = layout.values.minOf { it.y }
                        val maxY = layout.values.maxOf { it.y }
                        val spanX = maxOf(maxX - minX, 1f)
                        val spanY = maxOf(maxY - minY, 1f)
                        scale = minOf(
                            (maxWidth.value - 150f).coerceAtLeast(90f) / spanX,
                            (maxHeight.value - 190f).coerceAtLeast(90f) / spanY
                        ).coerceIn(0.25f, 1.4f)
                        pan = Offset(
                            -(minX + maxX) / 2f * scale * unitPx,
                            -(minY + maxY) / 2f * scale * unitPx
                        )
                    }
                    LaunchedEffect(state.members.keys, maxWidth, maxHeight) {
                        if (fittedFor != state.members.keys) {
                            fittedFor = state.members.keys
                            fit()
                        }
                    }

                    val lineColour = MaterialTheme.colorScheme.primary
                    val faintColour = MaterialTheme.colorScheme.outline
                    Box(
                        Modifier.fillMaxSize().pointerInput(Unit) {
                            detectTransformGestures {
                                    centroid, panChange, zoomChange, _ ->
                                if (zoomChange != 1f) {
                                    val old = scale
                                    val next = (old * zoomChange)
                                        .coerceIn(0.25f, 3f)
                                    val ratio = next / old
                                    pan = centroid - centre -
                                        (centroid - centre - pan) * ratio
                                    scale = next
                                }
                                pan += panChange
                            }
                        }
                    ) {
                        Canvas(Modifier.fillMaxSize()) {
                            val drawn = HashSet<Set<String>>()
                            for (edge in state.edges) {
                                if (!drawn.add(setOf(edge.fromKey, edge.toKey))) {
                                    continue
                                }
                                val a = screenPos(edge.fromKey) ?: continue
                                val b = screenPos(edge.toKey) ?: continue
                                val genA = generations[edge.fromKey] ?: 0
                                val genB = generations[edge.toKey] ?: 0
                                val stroke = Stroke(
                                    width = 2f * unitPx,
                                    pathEffect = if (
                                        FamilyTree.isSpouseKind(edge.kind) ||
                                        genA == genB
                                    ) {
                                        null
                                    } else if (
                                        kotlin.math.abs(genA - genB) > 1
                                    ) {
                                        PathEffect.dashPathEffect(
                                            floatArrayOf(8f * unitPx, 8f * unitPx)
                                        )
                                    } else {
                                        null
                                    }
                                )
                                val colour = if (genA == genB) {
                                    faintColour
                                } else {
                                    lineColour.copy(alpha = 0.7f)
                                }
                                if (genA == genB) {
                                    drawLine(colour, a, b, strokeWidth = 2f * unitPx)
                                } else {
                                    // Elbow connector: down from the upper
                                    // member, across, down into the lower.
                                    val upper = if (genA < genB) a else b
                                    val lower = if (genA < genB) b else a
                                    val midY = (upper.y + lower.y) / 2f
                                    drawPath(
                                        Path().apply {
                                            moveTo(upper.x, upper.y + 30f * unitPx)
                                            lineTo(upper.x, midY)
                                            lineTo(lower.x, midY)
                                            lineTo(lower.x, lower.y - 30f * unitPx)
                                        },
                                        colour,
                                        style = stroke
                                    )
                                }
                            }
                        }
                        for ((key, member) in state.members) {
                            val pos = screenPos(key) ?: continue
                            val contact = byKey[key]
                            val displayName = contact?.name ?: member.name
                            val isRoot = key == state.rootKey
                            val focused = key == focusedKey
                            val relationToRoot = if (isRoot) {
                                stringResource(R.string.family_tree_root)
                            } else {
                                state.edgeBetween(state.rootKey, key)?.let {
                                    familyKindLabel(it.kind)
                                } ?: ""
                            }
                            Column(
                                horizontalAlignment = Alignment.CenterHorizontally,
                                modifier = Modifier
                                    .offset {
                                        IntOffset(
                                            (pos.x - 62f * unitPx).roundToInt(),
                                            (pos.y - 34f * unitPx).roundToInt()
                                        )
                                    }
                                    .width(124.dp)
                                    .clickable {
                                        focusedKey = key
                                        infoKey = key
                                    }
                            ) {
                                Box(
                                    Modifier
                                        .size(60.dp)
                                        .clip(CircleShape)
                                        .background(
                                            if (isRoot) {
                                                MaterialTheme.colorScheme.primary
                                            } else {
                                                ContactColours[
                                                    Math.floorMod(
                                                        displayName.hashCode(),
                                                        ContactColours.size
                                                    )
                                                ]
                                            }
                                        ),
                                    contentAlignment = Alignment.Center
                                ) {
                                    if (contact?.photoUri != null) {
                                        PhotoAvatar(
                                            photoUri = contact.photoUri,
                                            initials = contact.initials,
                                            colour = MaterialTheme.colorScheme
                                                .surfaceVariant,
                                            size = 60
                                        )
                                    } else {
                                        Text(
                                            displayName.trim().split(" ")
                                                .filter { it.isNotEmpty() }
                                                .take(2)
                                                .joinToString("") { it.take(1) }
                                                .uppercase().ifBlank { "?" },
                                            style = MaterialTheme.typography
                                                .titleMedium,
                                            color = MaterialTheme.colorScheme
                                                .onPrimary
                                        )
                                    }
                                }
                                Surface(
                                    color = if (focused || isRoot) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                            .copy(alpha = 0.94f)
                                    },
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Column(
                                        horizontalAlignment =
                                            Alignment.CenterHorizontally,
                                        modifier = Modifier.padding(
                                            horizontal = 6.dp, vertical = 2.dp
                                        )
                                    ) {
                                        Text(
                                            displayName,
                                            style = MaterialTheme.typography
                                                .labelMedium,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                            textAlign = TextAlign.Center
                                        )
                                        if (relationToRoot.isNotBlank()) {
                                            Text(
                                                relationToRoot,
                                                style = MaterialTheme.typography
                                                    .labelSmall,
                                                color = MaterialTheme.colorScheme
                                                    .onSurfaceVariant,
                                                maxLines = 1
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Row(
                        Modifier.align(Alignment.BottomCenter)
                            .padding(bottom = 10.dp, end = 76.dp)
                            .horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        FilterChip(
                            selected = false,
                            onClick = { fit() },
                            label = { Text(stringResource(R.string.rg_reset_view)) }
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                scale = (scale * 1.3f).coerceAtMost(3f)
                            },
                            label = { Text(stringResource(R.string.rg_zoom_in)) }
                        )
                        FilterChip(
                            selected = false,
                            onClick = {
                                scale = (scale / 1.3f).coerceAtLeast(0.25f)
                            },
                            label = { Text(stringResource(R.string.rg_zoom_out)) }
                        )
                    }
                }
                FloatingActionButton(
                    onClick = {
                        addAnchor = focusedKey ?: state.rootKey
                        addKind = null
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(20.dp)
                ) {
                    Icon(
                        lephonoActionIcon("add"),
                        contentDescription = stringResource(
                            R.string.family_tree_add_member
                        )
                    )
                }
            }
        }
    }

    if (pickingRoot) {
        ContactPickerDialog(
            contacts = contacts,
            title = stringResource(R.string.family_tree_choose_root),
            onPick = { contact ->
                pickingRoot = false
                if (contact != null) {
                    persist(FamilyTree.setRoot(state, memberOf(contact)))
                    focusedKey = contact.lookupKey
                    record(contact.name, context.getString(R.string.family_tree_root))
                }
            },
            onDismiss = { pickingRoot = false }
        )
    }

    // Add step 1: relationship kind relative to the anchor.
    val anchor = addAnchor
    if (anchor != null && addKind == null) {
        val anchorName = byKey[anchor]?.name ?: state.member(anchor)?.name ?: ""
        AlertDialog(
            onDismissRequest = { addAnchor = null },
            title = {
                Text(
                    stringResource(
                        R.string.family_tree_add_relative_of, anchorName
                    )
                )
            },
            text = {
                Column(
                    Modifier.verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    FamilyTree.KINDS.forEach { kind ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable { addKind = kind }
                                .padding(vertical = 10.dp)
                        ) {
                            Text(
                                familyKindLabel(kind),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { addAnchor = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // Add step 2: pick the contact (existing members are reused, never
    // duplicated; only the anchor themselves is excluded).
    val kind = addKind
    if (anchor != null && kind != null) {
        ContactPickerDialog(
            contacts = contacts,
            title = stringResource(
                R.string.family_tree_pick_member,
                familyKindLabel(kind)
            ),
            excludeKeys = setOf(anchor),
            onPick = { contact ->
                addAnchor = null
                addKind = null
                if (contact != null) {
                    when (val result = FamilyTree.addRelative(
                        state, anchor, memberOf(contact), kind
                    )) {
                        is FamilyTree.Result.Ok -> {
                            persist(result.state)
                            focusedKey = contact.lookupKey
                            record(
                                contact.name,
                                context.getString(R.string.family_tree_title)
                            )
                        }
                        is FamilyTree.Result.Failed -> problem = result.problem
                    }
                }
            },
            onDismiss = { addAnchor = null; addKind = null }
        )
    }

    // Member sheet.
    infoKey?.let { key ->
        val member = state.member(key)
        if (member == null) {
            infoKey = null
        } else {
            val contact = byKey[key]
            val displayName = contact?.name ?: member.name
            AlertDialog(
                onDismissRequest = { infoKey = null },
                title = { Text(displayName) },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        val number = contact?.primary?.number ?: member.number
                        if (number.isNotBlank()) {
                            Text(
                                number,
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            Spacer(Modifier.size(8.dp))
                        }
                        state.edgesFrom(key).forEach { edge ->
                            val other = state.member(edge.toKey)
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        infoKey = null
                                        editingPair = key to edge.toKey
                                    }
                                    .padding(vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(
                                    byKey[edge.toKey]?.name ?: other?.name ?: "",
                                    Modifier.weight(1f)
                                )
                                Text(familyKindLabel(edge.kind))
                            }
                        }
                        Spacer(Modifier.size(8.dp))
                        TextButton(onClick = {
                            infoKey = null
                            addAnchor = key
                            addKind = null
                        }) {
                            Text(stringResource(R.string.family_tree_add_member))
                        }
                        if (key != state.rootKey) {
                            TextButton(onClick = {
                                persist(state.copy(rootKey = key))
                                infoKey = null
                            }) {
                                Text(stringResource(R.string.family_tree_make_root))
                            }
                        }
                        TextButton(onClick = {
                            persist(FamilyTree.removeMember(state, key))
                            record(
                                displayName,
                                context.getString(R.string.delete)
                            )
                            infoKey = null
                        }) {
                            Text(stringResource(R.string.family_tree_remove_member))
                        }
                    }
                },
                confirmButton = {
                    if (contact != null) {
                        TextButton(onClick = {
                            infoKey = null
                            onOpenContact(contact.id)
                        }) { Text(stringResource(R.string.rg_open_details)) }
                    }
                },
                dismissButton = {
                    TextButton(onClick = { infoKey = null }) {
                        Text(stringResource(R.string.close))
                    }
                }
            )
        }
    }

    // Edit one relationship kind (inverse half follows automatically).
    editingPair?.let { (fromKey, toKey) ->
        val current = state.edgeBetween(fromKey, toKey)
        AlertDialog(
            onDismissRequest = { editingPair = null },
            title = { Text(stringResource(R.string.family_tree_edit_relation)) },
            text = {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    FamilyTree.KINDS.forEach { option ->
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable {
                                    when (val result = FamilyTree.editRelation(
                                        state, fromKey, toKey, option
                                    )) {
                                        is FamilyTree.Result.Ok -> {
                                            persist(result.state)
                                            editingPair = null
                                        }
                                        is FamilyTree.Result.Failed ->
                                            problem = result.problem
                                    }
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                (if (option == current?.kind) "✓ " else "") +
                                    familyKindLabel(option),
                                style = MaterialTheme.typography.bodyLarge
                            )
                        }
                    }
                    TextButton(onClick = {
                        when (val result = FamilyTree.removeRelation(
                            state, fromKey, toKey
                        )) {
                            is FamilyTree.Result.Ok -> {
                                persist(result.state)
                                editingPair = null
                            }
                            is FamilyTree.Result.Failed ->
                                problem = result.problem
                        }
                    }) {
                        Text(stringResource(R.string.family_tree_remove_relation))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { editingPair = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    problem?.let { p ->
        AlertDialog(
            onDismissRequest = { problem = null },
            title = { Text(stringResource(R.string.family_tree_title)) },
            text = {
                Text(
                    stringResource(
                        when (p) {
                            FamilyTree.Problem.SELF -> R.string.rg_self
                            FamilyTree.Problem.DUPLICATE ->
                                R.string.family_tree_duplicate
                            FamilyTree.Problem.CONTRADICTORY ->
                                R.string.family_tree_contradictory
                            FamilyTree.Problem.NOT_FOUND ->
                                R.string.family_tree_duplicate
                            FamilyTree.Problem.UNKNOWN_ANCHOR ->
                                R.string.family_tree_contradictory
                        }
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = { problem = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
}

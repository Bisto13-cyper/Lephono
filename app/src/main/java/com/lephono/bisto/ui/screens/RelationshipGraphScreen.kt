package com.lephono.bisto.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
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
import com.lephono.bisto.core.Contact
import com.lephono.bisto.core.Relations
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.platform.Dialer
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import com.lephono.bisto.ui.lephonoActionIcon

/** Localised wording for a relation kind (custom keeps the user's label). */
@Composable
fun relationKindLabel(kind: String, label: String = ""): String =
    when (kind) {
        Relations.WIFE -> stringResource(R.string.rg_kind_wife)
        Relations.HUSBAND -> stringResource(R.string.rg_kind_husband)
        Relations.SPOUSE -> stringResource(R.string.c18_relation_spouse)
        Relations.FATHER -> stringResource(R.string.rg_kind_father)
        Relations.MOTHER -> stringResource(R.string.rg_kind_mother)
        Relations.PARENT -> stringResource(R.string.rg_kind_parent)
        Relations.SON -> stringResource(R.string.rg_kind_son)
        Relations.DAUGHTER -> stringResource(R.string.rg_kind_daughter)
        Relations.CHILD -> stringResource(R.string.rg_kind_child)
        Relations.BROTHER -> stringResource(R.string.rg_kind_brother)
        Relations.SISTER -> stringResource(R.string.rg_kind_sister)
        Relations.SIBLING -> stringResource(R.string.rg_kind_sibling)
        Relations.FAMILY -> stringResource(R.string.c18_relation_family)
        Relations.FRIEND -> stringResource(R.string.rg_kind_friend)
        Relations.COLLEAGUE -> stringResource(R.string.c18_relation_colleague)
        else -> label.ifBlank { stringResource(R.string.c18_relation_custom) }
    }

private const val MAX_NODES = 80

/**
 * Batch 4 (spec §6): interactive directed relationship graph. Nodes are the
 * contacts that take part in a stored relation (capped, most-connected
 * first; search can focus anyone), arrows carry the direction-specific
 * label, nodes drag freely, the canvas pans/zooms, and relationships are
 * created/edited/deleted here through the same ContactMeta store the
 * contact detail screen uses — one relation system, no second copy.
 */
@Composable
fun RelationshipGraphScreen(
    model: AppModel,
    onOpenContact: (Long) -> Unit,
    onCallNumber: (String) -> Unit = {}
) {
    val context = LocalContext.current
    val contacts = model.contacts.collectAsState().value
    val styles = model.styles.collectAsState().value
    var tick by remember { mutableStateOf(0) }
    val edgesBySource = remember(tick, contacts) {
        ContactMeta.relationEdges(context)
    }
    val allEdges = remember(edgesBySource) { edgesBySource.values.flatten() }
    val hiddenKeys = remember(tick) { ContactMeta.hiddenKeys(context) }
    val hiddenUnlocked = remember(tick) { ContactMeta.hiddenUnlocked(context) }
    val visibleContacts = remember(contacts, hiddenKeys, hiddenUnlocked) {
        if (hiddenUnlocked) contacts
        else contacts.filter { it.lookupKey !in hiddenKeys }
    }
    val byKey = remember(visibleContacts) {
        visibleContacts.associateBy { it.lookupKey }
    }

    var focusedKey by remember { mutableStateOf<String?>(null) }
    var focusTick by remember { mutableStateOf(0) }
    var extraKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
    val involved = remember(allEdges, byKey) {
        Relations.involvedKeys(edgesBySource).filter { it in byKey }
    }
    val degree = remember(allEdges) {
        val counts = HashMap<String, Int>()
        for (e in allEdges) {
            counts[e.fromKey] = (counts[e.fromKey] ?: 0) + 1
            counts[e.toKey] = (counts[e.toKey] ?: 0) + 1
        }
        counts
    }
    val nodeKeys = remember(involved, degree, extraKeys, byKey) {
        val ranked = involved.sortedWith(
            compareByDescending<String> { degree[it] ?: 0 }
                .thenBy { byKey[it]?.name?.lowercase() ?: it }
        )
        (ranked.take(MAX_NODES) + extraKeys.filter { it in byKey })
            .distinct()
    }
    val nodeSet = remember(nodeKeys) { nodeKeys.toSet() }
    val shownEdges = remember(allEdges, nodeSet) {
        allEdges.filter { it.fromKey in nodeSet && it.toKey in nodeSet }
    }

    val positions = remember { mutableStateMapOf<String, Relations.Point>() }
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    LaunchedEffect(nodeKeys, shownEdges) {
        val missing = nodeKeys.filter { it !in positions }
        if (missing.isNotEmpty()) {
            if (positions.isEmpty()) {
                positions.putAll(Relations.forceLayout(nodeKeys, shownEdges))
            } else {
                val ring = Relations.circularLayout(nodeKeys)
                for (key in missing) ring[key]?.let { positions[key] = it }
            }
        }
        positions.keys.retainAll(nodeSet)
    }

    var query by remember { mutableStateOf("") }
    var infoKey by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Relations.Edge?>(null) }
    var creatingFrom by remember { mutableStateOf<Contact?>(null) }
    var creating by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<Relations.Problem?>(null) }

    fun report(result: Relations.Result): Boolean = when (result) {
        is Relations.Result.Ok -> { tick++; true }
        is Relations.Result.Failed -> { problem = result.problem; false }
    }

    Column(Modifier.fillMaxSize()) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f)) {
                Text(
                    stringResource(R.string.rg_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    stringResource(R.string.rg_arrow_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            Button(onClick = { creatingFrom = null; creating = true }) {
                Icon(lephonoActionIcon("add"), contentDescription = null)
                Spacer(Modifier.width(4.dp))
                Text(stringResource(R.string.rg_add_relation))
            }
        }
        if (involved.size > MAX_NODES) {
            Text(
                stringResource(R.string.rg_capped, MAX_NODES, involved.size),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 16.dp)
            )
        }
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            label = { Text(stringResource(R.string.rg_search_hint)) },
            leadingIcon = { Icon(lephonoActionIcon("search"), contentDescription = null) },
            trailingIcon = {
                if (query.isNotEmpty()) {
                    IconButton(onClick = { query = "" }) {
                        Icon(lephonoActionIcon("close"), contentDescription = null)
                    }
                }
            },
            singleLine = true,
            modifier = Modifier.fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 6.dp)
        )
        if (query.isNotBlank()) {
            val results = visibleContacts.filter {
                it.name.contains(query.trim(), ignoreCase = true) ||
                    it.numbers.any { row -> row.number.contains(query.trim()) }
            }.take(6)
            Column(Modifier.padding(horizontal = 16.dp)) {
                results.forEach { candidate ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            extraKeys = extraKeys + candidate.lookupKey
                            focusedKey = candidate.lookupKey
                            focusTick++
                            query = ""
                        }.padding(vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(candidate.name, Modifier.weight(1f))
                        candidate.primary?.let {
                            Text(
                                it.number,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (nodeKeys.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.rg_empty),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.padding(32.dp)
                )
            }
        } else {
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                val density = LocalDensity.current
                val widthPx = with(density) { maxWidth.toPx() }
                val heightPx = with(density) { maxHeight.toPx() }
                val centre = Offset(widthPx / 2f, heightPx / 2f)
                val unitPx = with(density) { 1.dp.toPx() }

                fun screenPos(key: String): Offset? {
                    val p = positions[key] ?: return null
                    return centre + pan + Offset(
                        p.x * scale * unitPx, p.y * scale * unitPx
                    )
                }

                // Centre on search-focus only (not on every drag of the
                // focused node). A just-added node gets its position from
                // the layout effect, so wait briefly for it to appear.
                LaunchedEffect(focusTick) {
                    if (focusTick == 0) return@LaunchedEffect
                    val key = focusedKey ?: return@LaunchedEffect
                    var p = positions[key]
                    var tries = 0
                    while (p == null && tries < 20) {
                        kotlinx.coroutines.delay(50)
                        p = positions[key]
                        tries++
                    }
                    val point = p ?: return@LaunchedEffect
                    if (scale < 1f) scale = 1f
                    pan = Offset(
                        -point.x * scale * unitPx, -point.y * scale * unitPx
                    )
                }

                val arrowColour = MaterialTheme.colorScheme.primary
                val labelColour = MaterialTheme.colorScheme.onSurfaceVariant
                Box(
                    Modifier.fillMaxSize().pointerInput(Unit) {
                        detectTransformGestures { _, panChange, zoomChange, _ ->
                            scale = (scale * zoomChange).coerceIn(0.25f, 3f)
                            pan += panChange
                        }
                    }
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val pairKeys = shownEdges
                            .map { it.fromKey to it.toKey }.toSet()
                        for (edge in shownEdges) {
                            val a = screenPos(edge.fromKey) ?: continue
                            val b = screenPos(edge.toKey) ?: continue
                            val angle = atan2(b.y - a.y, b.x - a.x)
                            // Reciprocal pairs bow apart so both arrows and
                            // both labels stay readable.
                            val bow = if ((edge.toKey to edge.fromKey) in pairKeys) {
                                16f * unitPx * scale
                            } else 0f
                            val perp = Offset(-sin(angle), cos(angle)) * bow
                            val nodeR = 30f * unitPx
                            val start = a + Offset(cos(angle), sin(angle)) * nodeR + perp
                            val end = b - Offset(cos(angle), sin(angle)) * nodeR + perp
                            drawLine(arrowColour, start, end, strokeWidth = 2f * unitPx)
                            val head = 9f * unitPx
                            val left = end + Offset(
                                cos(angle + 2.75f), sin(angle + 2.75f)
                            ) * head
                            val right = end + Offset(
                                cos(angle - 2.75f), sin(angle - 2.75f)
                            ) * head
                            drawPath(
                                Path().apply {
                                    moveTo(end.x, end.y)
                                    lineTo(left.x, left.y)
                                    lineTo(right.x, right.y)
                                    close()
                                },
                                arrowColour
                            )
                        }
                    }
                    // Tappable arrow labels at each arrow's midpoint.
                    val pairKeys = shownEdges.map { it.fromKey to it.toKey }.toSet()
                    for (edge in shownEdges) {
                        val a = screenPos(edge.fromKey) ?: continue
                        val b = screenPos(edge.toKey) ?: continue
                        val angle = atan2(b.y - a.y, b.x - a.x)
                        val bow = if ((edge.toKey to edge.fromKey) in pairKeys) {
                            16f * unitPx * scale
                        } else 0f
                        val mid = (a + b) / 2f +
                            Offset(-sin(angle), cos(angle)) * bow
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant,
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (mid.x - 34f * unitPx).roundToInt(),
                                        (mid.y - 12f * unitPx).roundToInt()
                                    )
                                }
                                .clickable { editing = edge }
                        ) {
                            Text(
                                relationKindLabel(edge.kind, edge.label),
                                style = MaterialTheme.typography.labelSmall,
                                color = labelColour,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(
                                    horizontal = 6.dp, vertical = 2.dp
                                )
                            )
                        }
                    }
                    // Nodes: drag to move, tap for info/actions.
                    for (key in nodeKeys) {
                        val contact = byKey[key] ?: continue
                        val pos = screenPos(key) ?: continue
                        val focused = key == focusedKey
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (pos.x - 42f * unitPx).roundToInt(),
                                        (pos.y - 34f * unitPx).roundToInt()
                                    )
                                }
                                .width(84.dp)
                                .pointerInput(key, scale) {
                                    detectDragGestures { change, drag ->
                                        change.consume()
                                        val current = positions[key]
                                            ?: Relations.Point(0f, 0f)
                                        positions[key] = Relations.Point(
                                            current.x + drag.x / (scale * unitPx),
                                            current.y + drag.y / (scale * unitPx)
                                        )
                                    }
                                }
                                .clickable {
                                    focusedKey = key
                                    infoKey = key
                                }
                        ) {
                            Box(
                                Modifier.size(56.dp).clip(CircleShape)
                                    .background(
                                        colourFor(contact, styles)
                                    ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    contact.initials,
                                    style = MaterialTheme.typography.titleMedium,
                                    color = MaterialTheme.colorScheme.onPrimary
                                )
                            }
                            Surface(
                                color = if (focused) {
                                    MaterialTheme.colorScheme.primaryContainer
                                } else {
                                    MaterialTheme.colorScheme.surface
                                },
                                shape = RoundedCornerShape(6.dp)
                            ) {
                                Text(
                                    contact.name,
                                    style = MaterialTheme.typography.labelSmall,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    textAlign = TextAlign.Center,
                                    modifier = Modifier.padding(
                                        horizontal = 4.dp, vertical = 1.dp
                                    )
                                )
                            }
                        }
                    }
                }
                // View controls.
                Row(
                    Modifier.align(Alignment.BottomCenter)
                        .padding(bottom = 10.dp)
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    FilterChip(
                        selected = false,
                        onClick = {
                            positions.clear()
                            positions.putAll(
                                Relations.forceLayout(nodeKeys, shownEdges)
                            )
                        },
                        label = { Text(stringResource(R.string.rg_auto_layout)) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = { scale = (scale * 1.25f).coerceAtMost(3f) },
                        label = { Text(stringResource(R.string.rg_zoom_in)) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = { scale = (scale / 1.25f).coerceAtLeast(0.25f) },
                        label = { Text(stringResource(R.string.rg_zoom_out)) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = { scale = 1f; pan = Offset.Zero; focusedKey = null },
                        label = { Text(stringResource(R.string.rg_reset_view)) }
                    )
                }
            }
        }
    }

    // Node info sheet: relationships, open details, call, add relation.
    infoKey?.let { key ->
        val contact = byKey[key]
        if (contact == null) {
            infoKey = null
        } else {
            val outgoing = edgesBySource[key].orEmpty()
            val incoming = allEdges.filter { it.toKey == key }
            AlertDialog(
                onDismissRequest = { infoKey = null },
                title = { Text(contact.name) },
                text = {
                    Column(
                        Modifier.verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            contact.primary?.number
                                ?: stringResource(R.string.rg_no_number),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.size(10.dp))
                        Text(
                            stringResource(R.string.rg_relations_of),
                            style = MaterialTheme.typography.labelLarge
                        )
                        if (outgoing.isEmpty() && incoming.isEmpty()) {
                            Text(
                                stringResource(R.string.c18_no_relations),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        outgoing.forEach { edge ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable { infoKey = null; editing = edge }
                                    .padding(vertical = 6.dp)
                            ) {
                                Text(
                                    "→ ${byKey[edge.toKey]?.name ?: edge.toName}",
                                    Modifier.weight(1f)
                                )
                                Text(relationKindLabel(edge.kind, edge.label))
                            }
                        }
                        incoming.forEach { edge ->
                            if (outgoing.none { it.toKey == edge.fromKey }) {
                                Row(
                                    Modifier.fillMaxWidth()
                                        .clickable {
                                            infoKey = null; editing = edge
                                        }
                                        .padding(vertical = 6.dp)
                                ) {
                                    Text(
                                        "← ${byKey[edge.fromKey]?.name ?: edge.fromKey}",
                                        Modifier.weight(1f)
                                    )
                                    // Role of the other person relative to
                                    // this contact = inverse of the stored
                                    // direction.
                                    Text(
                                        relationKindLabel(
                                            Relations.inverseKind(edge.kind),
                                            edge.inverseLabel
                                        )
                                    )
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Row {
                        TextButton(onClick = {
                            infoKey = null
                            onOpenContact(contact.id)
                        }) { Text(stringResource(R.string.rg_open_details)) }
                        TextButton(
                            enabled = contact.primary != null,
                            onClick = {
                                contact.primary?.let {
                                    onCallNumber(it.number)
                                }
                                infoKey = null
                            }
                        ) {
                            Icon(lephonoActionIcon("call"), contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.rg_call))
                        }
                    }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = {
                            infoKey = null
                            creatingFrom = contact
                            creating = true
                        }) { Text(stringResource(R.string.rg_add_relation)) }
                        TextButton(onClick = { infoKey = null }) {
                            Text(stringResource(R.string.close))
                        }
                    }
                }
            )
        }
    }

    if (creating) {
        RelationEditorDialog(
            contacts = visibleContacts,
            initialFrom = creatingFrom,
            initialTo = null,
            initialEdge = null,
            onDismiss = { creating = false },
            onSave = { from, to, kind, label, mode, inverseLabel ->
                val ok = report(
                    ContactMeta.addRelation(
                        context,
                        Relations.Edge(
                            from.lookupKey, to.lookupKey, to.name,
                            kind, label, mode, inverseLabel
                        ),
                        from.name
                    )
                )
                if (ok) creating = false
            },
            onDelete = null
        )
    }

    editing?.let { edge ->
        val from = byKey[edge.fromKey]
        val to = byKey[edge.toKey]
        if (from == null || to == null) {
            editing = null
        } else {
            RelationEditorDialog(
                contacts = visibleContacts,
                initialFrom = from,
                initialTo = to,
                initialEdge = edge,
                onDismiss = { editing = null },
                onSave = { newFrom, newTo, kind, label, mode, inverseLabel ->
                    val ok = report(
                        ContactMeta.editRelation(
                            context, edge,
                            Relations.Edge(
                                newFrom.lookupKey, newTo.lookupKey, newTo.name,
                                kind, label, mode, inverseLabel, edge.pairId
                            ),
                            newFrom.name
                        )
                    )
                    if (ok) editing = null
                },
                onDelete = {
                    if (report(ContactMeta.removeRelation(context, edge))) {
                        editing = null
                    }
                }
            )
        }
    }

    problem?.let { p ->
        AlertDialog(
            onDismissRequest = { problem = null },
            title = { Text(stringResource(R.string.rg_title)) },
            text = {
                Text(
                    stringResource(
                        when (p) {
                            Relations.Problem.SELF -> R.string.rg_self
                            Relations.Problem.DUPLICATE -> R.string.rg_duplicate
                            Relations.Problem.CONTRADICTORY ->
                                R.string.rg_contradictory
                            Relations.Problem.NOT_FOUND -> R.string.rg_duplicate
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

/**
 * Create/edit one directed relationship: pick both contacts, the kind
 * (built-in or custom wording), and how the reverse direction behaves —
 * one-way, reciprocal with the automatic inverse label, or custom wording
 * for each direction.
 */
@Composable
private fun RelationEditorDialog(
    contacts: List<Contact>,
    initialFrom: Contact?,
    initialTo: Contact?,
    initialEdge: Relations.Edge?,
    onDismiss: () -> Unit,
    onSave: (
        from: Contact, to: Contact, kind: String, label: String,
        mode: String, inverseLabel: String
    ) -> Unit,
    onDelete: (() -> Unit)?
) {
    var from by remember { mutableStateOf(initialFrom) }
    var to by remember { mutableStateOf(initialTo) }
    var kind by remember {
        mutableStateOf(initialEdge?.kind ?: Relations.FAMILY)
    }
    var label by remember { mutableStateOf(initialEdge?.label ?: "") }
    var mode by remember {
        mutableStateOf(initialEdge?.mode ?: Relations.MODE_RECIPROCAL)
    }
    var inverseLabel by remember {
        mutableStateOf(initialEdge?.inverseLabel ?: "")
    }
    var fromQuery by remember { mutableStateOf("") }
    var toQuery by remember { mutableStateOf("") }

    @Composable
    fun picker(
        titleRes: Int,
        picked: Contact?,
        query: String,
        onQuery: (String) -> Unit,
        onPick: (Contact?) -> Unit
    ) {
        Text(
            stringResource(titleRes),
            style = MaterialTheme.typography.labelLarge,
            modifier = Modifier.padding(top = 10.dp)
        )
        if (picked != null) {
            Row(
                Modifier.fillMaxWidth().padding(vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(picked.name, Modifier.weight(1f))
                IconButton(onClick = { onPick(null) }) {
                    Icon(lephonoActionIcon("close"), contentDescription = null)
                }
            }
        } else {
            OutlinedTextField(
                value = query,
                onValueChange = onQuery,
                label = { Text(stringResource(R.string.c18_pick_contact)) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
            val results = contacts.filter {
                query.isBlank() ||
                    it.name.contains(query.trim(), ignoreCase = true)
            }.take(6)
            Column(Modifier.heightIn(max = 220.dp)
                .verticalScroll(rememberScrollState())) {
                results.forEach { candidate ->
                    Row(
                        Modifier.fillMaxWidth()
                            .clickable { onPick(candidate) }
                            .padding(vertical = 8.dp)
                    ) {
                        Text(candidate.name, Modifier.weight(1f))
                        candidate.primary?.let {
                            Text(
                                it.number,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                stringResource(
                    if (initialEdge == null) R.string.rg_add_relation
                    else R.string.rg_edit_relation
                )
            )
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                picker(R.string.rg_from, from, fromQuery,
                    { fromQuery = it }) { from = it }
                picker(R.string.rg_to, to, toQuery,
                    { toQuery = it }) { to = it }

                Text(
                    stringResource(R.string.rg_kind),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 10.dp)
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Relations.KINDS.forEach { k ->
                        FilterChip(
                            selected = kind == k,
                            onClick = { kind = k },
                            label = { Text(relationKindLabel(k)) }
                        )
                    }
                }
                if (kind == Relations.CUSTOM ||
                    mode == Relations.MODE_CUSTOM_RECIPROCAL
                ) {
                    OutlinedTextField(
                        value = label,
                        onValueChange = { label = it },
                        label = { Text(stringResource(R.string.rg_label_forward)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                            .padding(vertical = 6.dp)
                    )
                }
                Text(
                    stringResource(R.string.rg_mode),
                    style = MaterialTheme.typography.labelLarge,
                    modifier = Modifier.padding(top = 10.dp)
                )
                Row(
                    Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf(
                        Relations.MODE_ONEWAY to R.string.rg_mode_oneway,
                        Relations.MODE_RECIPROCAL to R.string.rg_mode_reciprocal,
                        Relations.MODE_CUSTOM_RECIPROCAL to R.string.rg_mode_custom
                    ).forEach { (m, res) ->
                        FilterChip(
                            selected = mode == m,
                            onClick = { mode = m },
                            label = { Text(stringResource(res)) }
                        )
                    }
                }
                if (mode == Relations.MODE_CUSTOM_RECIPROCAL ||
                    (mode == Relations.MODE_RECIPROCAL &&
                        kind == Relations.CUSTOM)
                ) {
                    OutlinedTextField(
                        value = inverseLabel,
                        onValueChange = { inverseLabel = it },
                        label = { Text(stringResource(R.string.rg_label_reverse)) },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth()
                            .padding(vertical = 6.dp)
                    )
                }
                if (mode != Relations.MODE_ONEWAY) {
                    val reverseText = if (
                        mode == Relations.MODE_CUSTOM_RECIPROCAL
                    ) {
                        inverseLabel.ifBlank { label }
                    } else {
                        relationKindLabel(
                            Relations.inverseKind(kind),
                            inverseLabel.ifBlank { label }
                        )
                    }
                    Text(
                        stringResource(R.string.rg_reverse_preview, reverseText),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                if (onDelete != null) {
                    TextButton(onClick = onDelete) {
                        Icon(lephonoActionIcon("delete"), contentDescription = null)
                        Spacer(Modifier.width(4.dp))
                        Text(stringResource(R.string.rg_delete_relation))
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = from != null && to != null &&
                    from!!.lookupKey != to!!.lookupKey &&
                    (kind != Relations.CUSTOM || label.isNotBlank()) &&
                    (mode != Relations.MODE_CUSTOM_RECIPROCAL ||
                        (label.isNotBlank() && inverseLabel.isNotBlank())),
                onClick = {
                    onSave(
                        from!!, to!!,
                        if (mode == Relations.MODE_CUSTOM_RECIPROCAL) {
                            Relations.CUSTOM
                        } else kind,
                        label.trim(), mode, inverseLabel.trim()
                    )
                }
            ) { Text(stringResource(R.string.rg_save_relation)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.close))
            }
        }
    )
}

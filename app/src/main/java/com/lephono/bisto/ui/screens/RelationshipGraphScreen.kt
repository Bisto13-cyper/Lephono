package com.lephono.bisto.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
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
import androidx.compose.runtime.key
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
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
import com.lephono.bisto.core.ActivityLog
import com.lephono.bisto.data.ActivityLogStore
import com.lephono.bisto.data.ContactMeta
import com.lephono.bisto.platform.Dialer
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt
import com.lephono.bisto.ui.GraphTreeExportDialog
import com.lephono.bisto.ui.RelationPathDialog
import com.lephono.bisto.ui.lephonoActionIcon
import com.lephono.bisto.ui.relationKindLabel

private const val MAX_NODES = 80

/** Undo/redo snapshot: stored edges plus node positions at that moment. */
private data class GraphSnapshot(
    val edges: Map<String, List<Relations.Edge>>,
    val positions: Map<String, Relations.Point>
)

/** Exact pre-focus view, restored by the focus top bar's X. */
private data class GraphViewSnapshot(
    val positions: Map<String, Relations.Point>,
    val scale: Float,
    val pan: Offset,
    val extraKeys: Set<String>,
    val focusedKey: String?,
    val query: String
)

/** One curved edge's screen geometry, shared by canvas and labels. */
private data class GraphEdgeGeom(
    val edge: Relations.Edge,
    val start: Offset,
    val control: Offset,
    val end: Offset,
    val mid: Offset,
    val angle: Float
)

/**
 * Batch 4 (spec §6): interactive directed relationship graph. Nodes are the
 * contacts that take part in a stored relation (capped, most-connected
 * first; search can focus anyone), arrows carry the direction-specific
 * label, nodes drag freely, the canvas pans/zooms, and relationships are
 * created/edited/deleted here through the same ContactMeta store the
 * contact detail screen uses — one relation system, no second copy.
 *
 * Batch A: tapping a person (or Search & Focus) enters focus mode — that
 * person and their direct relations only — with a top bar naming them and
 * an X that restores the exact pre-focus view (positions, pan, zoom).
 * Relation create/edit/delete, node drags and auto-layout are undoable;
 * pan/zoom keep working in and out of focus.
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
    var focusModeKey by remember { mutableStateOf<String?>(null) }
    var preFocus by remember { mutableStateOf<GraphViewSnapshot?>(null) }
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
    val baseNodeKeys = remember(involved, degree, extraKeys, byKey) {
        val ranked = involved.sortedWith(
            compareByDescending<String> { degree[it] ?: 0 }
                .thenBy { byKey[it]?.name?.lowercase() ?: it }
        )
        (ranked.take(MAX_NODES) + extraKeys.filter { it in byKey })
            .distinct()
    }
    // Focus mode: the person + direct relations only, uncapped.
    val focus = remember(focusModeKey, allEdges, byKey) {
        focusModeKey?.let { Relations.focus(allEdges, it, byKey.keys) }
    }
    val nodeKeys = focus?.nodeKeys ?: baseNodeKeys
    val nodeSet = remember(nodeKeys) { nodeKeys.toSet() }
    val shownEdges = remember(allEdges, nodeSet, focus) {
        focus?.edges
            ?: allEdges.filter { it.fromKey in nodeSet && it.toKey in nodeSet }
    }

    val positions = remember { mutableStateMapOf<String, Relations.Point>() }
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var fittedFor by remember { mutableStateOf<Set<String>>(emptySet()) }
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
    // Items 14/15: path finder + export entry points.
    var pathOpen by remember { mutableStateOf(false) }
    var exportOpen by remember { mutableStateOf(false) }

    // ---- Undo/redo + focus mode (Batch A) --------------------------------
    val history = remember { Relations.History<GraphSnapshot>() }
    var historyTick by remember { mutableStateOf(0) }

    fun snapshotGraph(): GraphSnapshot = GraphSnapshot(
        edges = edgesBySource.mapValues { it.value.toList() },
        positions = positions.toMap()
    )

    fun pushHistory() {
        history.push(snapshotGraph())
        historyTick++
    }

    fun restoreGraph(snapshot: GraphSnapshot) {
        ContactMeta.restoreRelationEdges(context, snapshot.edges)
        positions.clear()
        positions.putAll(snapshot.positions)
        tick++
        historyTick++
    }

    fun undoGraph() {
        history.undo(snapshotGraph())?.let { restoreGraph(it) }
    }

    fun redoGraph() {
        history.redo(snapshotGraph())?.let { restoreGraph(it) }
    }

    /** Run a relation edit, recording the pre-edit state only on success. */
    fun applyGraphEdit(op: () -> Relations.Result): Boolean {
        val before = snapshotGraph()
        return when (val result = op()) {
            is Relations.Result.Ok -> {
                history.push(before)
                historyTick++
                tick++
                true
            }
            is Relations.Result.Failed -> {
                problem = result.problem
                false
            }
        }
    }

    fun enterFocus(key: String) {
        if (focusModeKey == null) {
            // First focus only: switching person inside focus keeps the
            // original pre-focus view for the X to restore exactly.
            preFocus = GraphViewSnapshot(
                positions = positions.toMap(),
                scale = scale,
                pan = pan,
                extraKeys = extraKeys,
                focusedKey = focusedKey,
                query = query
            )
        }
        focusModeKey = key
        focusedKey = key
        infoKey = null
        query = ""
    }

    fun exitFocus() {
        val snapshot = preFocus
        focusModeKey = null
        preFocus = null
        if (snapshot == null) {
            focusedKey = null
            return
        }
        positions.clear()
        positions.putAll(snapshot.positions)
        scale = snapshot.scale
        pan = snapshot.pan
        extraKeys = snapshot.extraKeys
        focusedKey = snapshot.focusedKey
        query = snapshot.query
        // Mark the restored node set as already fitted so the fit effect
        // cannot override the exact pan/zoom being restored.
        val ranked = involved.sortedWith(
            compareByDescending<String> { degree[it] ?: 0 }
                .thenBy { byKey[it]?.name?.lowercase() ?: it }
        )
        fittedFor = (ranked.take(MAX_NODES) +
            snapshot.extraKeys.filter { it in byKey }).distinct().toSet()
    }

    // Focused person deleted/hidden while focused: leave focus cleanly.
    LaunchedEffect(focusModeKey, byKey) {
        val key = focusModeKey
        if (key != null && contacts.isNotEmpty() && key !in byKey) {
            exitFocus()
        }
    }

    Column(Modifier.fillMaxSize()) {
        val focusContact = focusModeKey?.let { byKey[it] }
        if (focusContact != null) {
            Surface(
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp),
                shape = RoundedCornerShape(12.dp)
            ) {
                Row(
                    Modifier.fillMaxWidth()
                        .padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            focusContact.name,
                            style = MaterialTheme.typography.titleMedium,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            stringResource(
                                R.string.rg_direct_relations,
                                ((focus?.nodeKeys?.size ?: 1) - 1)
                                    .coerceAtLeast(0)
                            ) + " · " + stringResource(R.string.rg_focus_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme
                                .onPrimaryContainer,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    IconButton(onClick = { exitFocus() }) {
                        Icon(
                            lephonoActionIcon("close"),
                            contentDescription = stringResource(
                                R.string.rg_exit_focus
                            )
                        )
                    }
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            // historyTick read so chip enabled state recomposes on change.
            val canUndo = historyTick >= 0 && history.canUndo
            val canRedo = historyTick >= 0 && history.canRedo
            FilterChip(
                selected = false,
                enabled = canUndo,
                onClick = { undoGraph() },
                label = { Text(stringResource(R.string.undo)) }
            )
            FilterChip(
                selected = false,
                enabled = canRedo,
                onClick = { redoGraph() },
                label = { Text(stringResource(R.string.rg_redo)) }
            )
            FilterChip(
                selected = false,
                onClick = { pathOpen = true },
                label = { Text(stringResource(R.string.i28d_path_title)) }
            )
            FilterChip(
                selected = false,
                enabled = nodeKeys.isNotEmpty(),
                onClick = { exportOpen = true },
                label = { Text(stringResource(R.string.i28d_export_title)) }
            )
        }
        if (focusModeKey == null && involved.size > MAX_NODES) {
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
                            enterFocus(candidate.lookupKey)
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
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(
                            stringResource(R.string.rg_focus),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
            }
        }

        if (nodeKeys.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(
                    stringResource(R.string.graph_empty_hint),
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
                val widthDp = maxWidth.value
                val heightDp = maxHeight.value
                val centre = Offset(widthPx / 2f, heightPx / 2f)
                val unitPx = with(density) { 1.dp.toPx() }
                val lod = Relations.lodFor(scale, nodeKeys.size)
                val nodeDp = Relations.nodeSizeDp(scale)
                val nodeR = nodeDp / 2f * unitPx

                fun screenPos(key: String): Offset? {
                    val p = positions[key] ?: return null
                    return centre + pan + Offset(
                        p.x * scale * unitPx, p.y * scale * unitPx
                    )
                }
                fun inViewport(pos: Offset, margin: Float = 110f): Boolean {
                    val m = margin * unitPx
                    return pos.x in -m..(widthPx + m) &&
                        pos.y in -m..(heightPx + m)
                }
                fun clampPan(candidate: Offset): Offset {
                    // Never lose the graph entirely off-screen.
                    val limitX = widthPx * 0.9f
                    val limitY = heightPx * 0.9f
                    return Offset(
                        candidate.x.coerceIn(-limitX, limitX),
                        candidate.y.coerceIn(-limitY, limitY)
                    )
                }
                fun fitToView() {
                    val view = Relations.fitViewport(
                        positions.values.toList(), widthDp, heightDp
                    )
                    scale = view.scale
                    pan = Offset(view.panX * unitPx, view.panY * unitPx)
                }
                fun zoomAbout(factor: Float, anchor: Offset) {
                    val old = scale
                    val next = (old * factor).coerceIn(0.2f, 3.5f)
                    if (next == old) return
                    // Keep the graph point under the anchor fixed.
                    val ratio = next / old
                    pan = clampPan(
                        anchor - centre - (anchor - centre - pan) * ratio
                    )
                    scale = next
                }

                // First layout for a new node set fits the whole graph in
                // view instead of opening zoomed into its centre.
                LaunchedEffect(nodeSet, positions.size, widthDp, heightDp) {
                    if (positions.isNotEmpty() &&
                        positions.keys.containsAll(nodeSet) &&
                        fittedFor != nodeSet
                    ) {
                        fittedFor = nodeSet
                        fitToView()
                    }
                }

                val arrowColour = MaterialTheme.colorScheme.primary
                val labelColour = MaterialTheme.colorScheme.onSurfaceVariant
                val pairKeys = shownEdges.map { it.fromKey to it.toKey }.toSet()

                // Edge geometry shared by the canvas and the labels:
                // reciprocal pairs bow apart as quadratic curves so both
                // arrows and both labels stay readable; long edges bow
                // slightly too instead of crossing node labels dead-on.
                val geoms = shownEdges.mapNotNull { edge ->
                    val a = screenPos(edge.fromKey) ?: return@mapNotNull null
                    val b = screenPos(edge.toKey) ?: return@mapNotNull null
                    if (!inViewport(a, 220f) && !inViewport(b, 220f)) {
                        return@mapNotNull null
                    }
                    val angle = atan2(b.y - a.y, b.x - a.x)
                    val dist = sqrt(
                        (b.x - a.x) * (b.x - a.x) + (b.y - a.y) * (b.y - a.y)
                    )
                    val reciprocal = (edge.toKey to edge.fromKey) in pairKeys
                    val bow = when {
                        reciprocal -> (dist * 0.16f)
                            .coerceIn(18f * unitPx, 64f * unitPx)
                        dist > 340f * unitPx -> dist * 0.06f
                        else -> 0f
                    }
                    val perp = Offset(-sin(angle), cos(angle))
                    val dir = Offset(cos(angle), sin(angle))
                    val start = a + dir * (nodeR + 3f * unitPx)
                    val end = b - dir * (nodeR + 5f * unitPx)
                    val control = (start + end) / 2f + perp * bow * 2f
                    val mid = (start + control * 2f + end) / 4f
                    GraphEdgeGeom(edge, start, control, end, mid, angle)
                }

                Box(
                    Modifier.fillMaxSize().pointerInput(widthPx, heightPx) {
                        detectTransformGestures { centroid, panChange, zoomChange, _ ->
                            if (zoomChange != 1f) {
                                zoomAbout(zoomChange, centroid)
                            }
                            pan = clampPan(pan + panChange)
                        }
                    }
                ) {
                    Canvas(Modifier.fillMaxSize()) {
                        val stroke = (1.6f + scale * 0.7f)
                            .coerceIn(1.4f, 3.4f) * unitPx
                        for (geom in geoms) {
                            val focusedEdge = geom.edge.fromKey == focusedKey ||
                                geom.edge.toKey == focusedKey
                            val colour = if (focusedEdge) {
                                arrowColour
                            } else {
                                arrowColour.copy(alpha = 0.55f)
                            }
                            drawPath(
                                Path().apply {
                                    moveTo(geom.start.x, geom.start.y)
                                    quadraticBezierTo(
                                        geom.control.x, geom.control.y,
                                        geom.end.x, geom.end.y
                                    )
                                },
                                colour,
                                style = androidx.compose.ui.graphics.drawscope.Stroke(
                                    width = if (focusedEdge) stroke * 1.5f else stroke,
                                    cap = androidx.compose.ui.graphics.StrokeCap.Round
                                )
                            )
                            if (lod != Relations.Lod.OVERVIEW || focusedEdge) {
                                // Arrowhead along the curve's end tangent.
                                val tangent = atan2(
                                    geom.end.y - geom.control.y,
                                    geom.end.x - geom.control.x
                                )
                                val head = (7f + scale * 2.5f)
                                    .coerceIn(7f, 13f) * unitPx
                                val left = geom.end + Offset(
                                    cos(tangent + 2.75f), sin(tangent + 2.75f)
                                ) * head
                                val right = geom.end + Offset(
                                    cos(tangent - 2.75f), sin(tangent - 2.75f)
                                ) * head
                                drawPath(
                                    Path().apply {
                                        moveTo(geom.end.x, geom.end.y)
                                        lineTo(left.x, left.y)
                                        lineTo(right.x, right.y)
                                        close()
                                    },
                                    colour
                                )
                            }
                        }
                    }
                    // Edge labels: hidden in overview (except the focused
                    // node's), de-overlapped, viewport-culled, still tappable.
                    val labelGeoms = geoms.filter { geom ->
                        val focusedEdge = geom.edge.fromKey == focusedKey ||
                            geom.edge.toKey == focusedKey
                        inViewport(geom.mid, 60f) &&
                            (lod != Relations.Lod.OVERVIEW || focusedEdge)
                    }
                    val labelCentres = remember(labelGeoms, scale, pan) {
                        Relations.placeLabels(
                            labelGeoms.map {
                                Relations.Point(
                                    it.mid.x / unitPx, it.mid.y / unitPx
                                ) to it.angle
                            }
                        )
                    }
                    labelGeoms.forEachIndexed { index, geom ->
                        val centreDp = labelCentres.getOrNull(index)
                            ?: return@forEachIndexed
                        val labelX = centreDp.x * unitPx
                        val labelY = centreDp.y * unitPx
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceVariant
                                .copy(alpha = 0.94f),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (labelX - 38f * unitPx).roundToInt(),
                                        (labelY - 12f * unitPx).roundToInt()
                                    )
                                }
                                .width(76.dp)
                                .clickable { editing = geom.edge }
                        ) {
                            Text(
                                relationKindLabel(geom.edge.kind, geom.edge.label),
                                style = MaterialTheme.typography.labelSmall,
                                color = labelColour,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                textAlign = TextAlign.Center,
                                modifier = Modifier.padding(
                                    horizontal = 6.dp, vertical = 2.dp
                                )
                            )
                        }
                    }
                    // Nodes: drag to move, tap for info/actions. Names are
                    // LOD-gated so an overview stays a clean map.
                    for (key in nodeKeys) {
                        val contact = byKey[key] ?: continue
                        val pos = screenPos(key) ?: continue
                        val focused = key == focusedKey
                        if (!inViewport(pos) && !focused) continue
                        val showName = focusModeKey != null || when (lod) {
                            Relations.Lod.OVERVIEW -> focused
                            Relations.Lod.NORMAL ->
                                focused || (degree[key] ?: 0) >= 2 ||
                                    nodeKeys.size <= 18
                            Relations.Lod.DETAIL -> true
                        }
                        // Keyed by contact so node identity (and its
                        // photo load) follows the person when the node
                        // set changes, instead of whichever node happens
                        // to land in this composition slot.
                        key(key) {
                        Column(
                            horizontalAlignment = Alignment.CenterHorizontally,
                            modifier = Modifier
                                .offset {
                                    IntOffset(
                                        (pos.x - 48f * unitPx).roundToInt(),
                                        (pos.y - nodeR).roundToInt()
                                    )
                                }
                                .width(96.dp)
                                .pointerInput(key, scale) {
                                    detectDragGestures(
                                        onDragStart = { pushHistory() }
                                    ) { change, drag ->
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
                                    if (key == focusModeKey) {
                                        // Already focused: details/actions.
                                        infoKey = key
                                    } else {
                                        enterFocus(key)
                                    }
                                }
                        ) {
                            GraphNodeAvatar(
                                contact = contact,
                                colour = colourFor(contact, styles),
                                sizeDp = nodeDp,
                                focused = focused
                            )
                            if (showName) {
                                Surface(
                                    color = if (focused) {
                                        MaterialTheme.colorScheme.primaryContainer
                                    } else {
                                        MaterialTheme.colorScheme.surface
                                            .copy(alpha = 0.92f)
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
                            pushHistory()
                            nodeKeys.forEach { positions.remove(it) }
                            positions.putAll(
                                Relations.forceLayout(nodeKeys, shownEdges)
                            )
                            fitToView()
                        },
                        label = { Text(stringResource(R.string.rg_auto_layout)) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = { zoomAbout(1.3f, centre) },
                        label = { Text(stringResource(R.string.rg_zoom_in)) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = { zoomAbout(1f / 1.3f, centre) },
                        label = { Text(stringResource(R.string.rg_zoom_out)) }
                    )
                    FilterChip(
                        selected = false,
                        onClick = {
                            if (focusModeKey == null) focusedKey = null
                            fitToView()
                        },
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
                val ok = applyGraphEdit {
                    ContactMeta.addRelation(
                        context,
                        Relations.Edge(
                            from.lookupKey, to.lookupKey, to.name,
                            kind, label, mode, inverseLabel
                        ),
                        from.name
                    )
                }
                if (ok) {
                    creating = false
                    ActivityLogStore.record(
                        context, ActivityLog.RELATIONSHIP,
                        from.name + " \u2192 " + to.name,
                        route = ActivityLog.ROUTE_CONTACT,
                        arg = from.lookupKey, contactId = from.id,
                        number = from.primary?.number ?: ""
                    )
                }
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
                    val ok = applyGraphEdit {
                        ContactMeta.editRelation(
                            context, edge,
                            Relations.Edge(
                                newFrom.lookupKey, newTo.lookupKey, newTo.name,
                                kind, label, mode, inverseLabel, edge.pairId
                            ),
                            newFrom.name
                        )
                    }
                    if (ok) {
                        editing = null
                        ActivityLogStore.record(
                            context, ActivityLog.RELATIONSHIP,
                            newFrom.name + " \u2192 " + newTo.name,
                            route = ActivityLog.ROUTE_CONTACT,
                            arg = newFrom.lookupKey, contactId = newFrom.id,
                            number = newFrom.primary?.number ?: ""
                        )
                    }
                },
                onDelete = {
                    if (applyGraphEdit {
                            ContactMeta.removeRelation(context, edge)
                        }
                    ) {
                        editing = null
                    }
                }
            )
        }
    }

    if (pathOpen) {
        RelationPathDialog(
            contacts = visibleContacts,
            initialFrom = focusModeKey?.let { byKey[it] },
            onOpenContact = { contactId ->
                pathOpen = false
                onOpenContact(contactId)
            },
            onDismiss = { pathOpen = false }
        )
    }

    if (exportOpen) {
        val exportNodes = nodeKeys.mapNotNull { key ->
            val contact = byKey[key] ?: return@mapNotNull null
            val position = positions[key] ?: return@mapNotNull null
            com.lephono.bisto.core.GraphExport.Node(
                id = key,
                title = contact.name,
                x = position.x,
                y = position.y
            )
        }
        val exportIds = exportNodes.map { it.id }.toSet()
        val exportEdges = shownEdges
            .filter { it.fromKey in exportIds && it.toKey in exportIds }
            .map { edge ->
                com.lephono.bisto.core.GraphExport.Edge(
                    fromId = edge.fromKey,
                    toId = edge.toKey,
                    label = relationKindLabel(edge.kind, edge.label),
                    directed = true
                )
            }
        GraphTreeExportDialog(
            scene = com.lephono.bisto.core.GraphExport.Scene(
                title = stringResource(R.string.i28d_export_graph_title),
                nodes = exportNodes,
                edges = exportEdges
            ),
            onDismiss = { exportOpen = false }
        )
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
 * One graph node face (1.9.23 item 3): the contact photo, loaded async
 * through the shared PhotoLoader cache, over the initials circle. The
 * initials are always composed underneath, so they are the fallback
 * while the photo loads and when it is missing/unreadable — and the box
 * is a fixed size either way, so a photo arriving never moves the node
 * or its neighbours. A changed photoUri restarts the load and clears
 * the old bitmap first, so a node never shows the previous photo.
 */
@Composable
private fun GraphNodeAvatar(
    contact: Contact,
    colour: androidx.compose.ui.graphics.Color,
    sizeDp: Float,
    focused: Boolean
) {
    val context = LocalContext.current
    var bitmap by remember(contact.photoUri) {
        mutableStateOf<android.graphics.Bitmap?>(null)
    }
    LaunchedEffect(contact.photoUri) {
        bitmap = if (contact.photoUri.isNullOrBlank()) {
            null
        } else {
            com.lephono.bisto.data.PhotoLoader.load(context, contact.photoUri)
        }
    }
    Box(
        Modifier.size(sizeDp.dp).clip(CircleShape)
            .background(colour)
            .then(
                if (focused) {
                    Modifier.border(
                        2.dp, MaterialTheme.colorScheme.primary, CircleShape
                    )
                } else {
                    Modifier
                }
            ),
        contentAlignment = Alignment.Center
    ) {
        Text(
            contact.initials,
            style = if (sizeDp < 44f) {
                MaterialTheme.typography.labelLarge
            } else {
                MaterialTheme.typography.titleMedium
            },
            color = MaterialTheme.colorScheme.onPrimary,
            maxLines = 1,
            softWrap = false
        )
        bitmap?.let { bmp ->
            Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = stringResource(
                    R.string.ft3_node_photo, contact.name
                ),
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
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

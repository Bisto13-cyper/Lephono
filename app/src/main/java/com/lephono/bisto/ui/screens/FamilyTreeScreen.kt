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
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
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
import com.lephono.bisto.core.TreeBuilder
import com.lephono.bisto.data.ActivityLogStore
import com.lephono.bisto.data.ContactsWriter
import com.lephono.bisto.data.TreeStore
import com.lephono.bisto.ui.ContactColours
import com.lephono.bisto.ui.ContactPickerDialog
import com.lephono.bisto.ui.PhotoAvatar
import com.lephono.bisto.ui.lephonoActionIcon
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.UUID
import kotlin.math.roundToInt

/** Localised wording for a family kind (legacy graph surfaces). */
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

/** Localised wording for a Tree Builder relation definition. */
@Composable
fun treeRelationLabel(def: TreeBuilder.RelationDef?): String {
    if (def == null) return ""
    if (def.customName.isNotBlank()) return def.customName
    return when (def.id) {
        TreeBuilder.SELF -> stringResource(R.string.tb_root_self)
        "spouse" -> stringResource(R.string.tb_kind_spouse)
        "partner" -> stringResource(R.string.tb_kind_partner)
        "manager" -> stringResource(R.string.tb_kind_manager)
        "employee" -> stringResource(R.string.tb_kind_employee)
        "member" -> stringResource(R.string.tb_kind_member)
        FamilyTree.GRANDFATHER, FamilyTree.GRANDMOTHER,
        FamilyTree.GRANDPARENT, FamilyTree.GRANDSON,
        FamilyTree.GRANDDAUGHTER, FamilyTree.GRANDCHILD,
        FamilyTree.UNCLE, FamilyTree.AUNT, FamilyTree.UNCLE_AUNT,
        FamilyTree.NEPHEW, FamilyTree.NIECE, FamilyTree.NEPHEW_NIECE,
        FamilyTree.COUSIN -> familyKindLabel(def.id)
        else -> relationKindLabel(def.id)
    }
}

private data class AddRequest(
    val anchorId: String,
    val slot: TreeBuilder.Slot,
    val relationId: String? = null,
    val sourceChosen: Boolean = false,
    val creatingContact: Boolean = false
)

/**
 * General Tree Builder (Batch B), replacing the old single Family Tree
 * screen: several named trees switched with previous/next arrows, each
 * rooted at self, built from independent nodes (the same contact may be
 * reused as many nodes). A node has unlimited children below and at
 * most one typed side node on each side, each side node nesting its
 * own subtree horizontally. Every edit autosaves; undo/redo, collapse,
 * search and branch reorder are built in. Relation types and their
 * repeatable flags live in Settings > Contacts > Tree > Relationship
 * Manager and are enforced by [TreeBuilder].
 */
@Composable
fun FamilyTreeScreen(
    model: AppModel,
    onBack: () -> Unit,
    onOpenContact: (Long) -> Unit = {},
    onCall: (String) -> Unit = {},
    onMessage: (String, String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val contacts = model.contacts.collectAsState().value
    val byKey = remember(contacts) { contacts.associateBy { it.lookupKey } }
    var history by remember {
        mutableStateOf(
            TreeBuilder.History(
                present = TreeStore.load(
                    context, context.getString(R.string.family_tree_title)
                )
            )
        )
    }
    val workspace = history.present
    val tree = workspace.activeTree
    val relationLabels = workspace.relationships.associate { def ->
        def.id to treeRelationLabel(def)
    } + (TreeBuilder.SELF to stringResource(R.string.tb_root_self))

    var selectedId by remember { mutableStateOf<String?>(null) }
    var infoId by remember { mutableStateOf<String?>(null) }
    var addRequest by remember { mutableStateOf<AddRequest?>(null) }
    var editRelationNodeId by remember { mutableStateOf<String?>(null) }
    var removeNodeId by remember { mutableStateOf<String?>(null) }
    var problemText by remember { mutableStateOf<String?>(null) }
    var searchOpen by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    var newTreeName by remember { mutableStateOf<String?>(null) }
    var newTreeRootStage by remember { mutableStateOf(false) }
    var newTreeCreating by remember { mutableStateOf(false) }
    var rootPickerOpen by remember { mutableStateOf(false) }
    var renameTree by remember { mutableStateOf(false) }
    var deleteTree by remember { mutableStateOf(false) }
    var scale by remember { mutableFloatStateOf(1f) }
    var pan by remember { mutableStateOf(Offset.Zero) }
    var fittedFor by remember { mutableStateOf("") }
    var centreNodeId by remember { mutableStateOf<String?>(null) }

    fun commit(next: TreeBuilder.Workspace, undoable: Boolean = true) {
        history = if (undoable) history.push(next)
        else history.copy(present = next)
        TreeStore.save(context, next)
    }
    fun apply(result: TreeBuilder.Result, onOk: (String) -> Unit = {}) {
        when (result) {
            is TreeBuilder.Result.Ok -> {
                commit(result.workspace)
                onOk(result.nodeId)
            }
            is TreeBuilder.Result.Failed -> {
                problemText = when (result.problem) {
                    TreeBuilder.Problem.SIDE_OCCUPIED ->
                        context.getString(R.string.tb_problem_side)
                    TreeBuilder.Problem.NON_REPEATABLE -> context.getString(
                        R.string.tb_problem_once,
                        relationLabels[result.detail] ?: result.detail
                    )
                    else -> context.getString(R.string.tb_problem_generic)
                }
            }
        }
    }
    fun record(title: String) {
        ActivityLogStore.record(
            context, ActivityLog.FAMILY_TREE, title,
            route = ActivityLog.ROUTE_FAMILY_TREE
        )
    }
    fun nodeOf(contact: Contact, relationId: String) = TreeBuilder.Node(
        id = UUID.randomUUID().toString(),
        contactKey = contact.lookupKey,
        name = contact.name,
        number = contact.primary?.number ?: "",
        relationId = relationId
    )
    fun finishAdd(node: TreeBuilder.Node) {
        val request = addRequest ?: return
        val currentTree = tree ?: return
        addRequest = null
        apply(
            TreeBuilder.addNode(
                workspace, currentTree.id, request.anchorId, request.slot, node
            )
        ) { nodeId ->
            selectedId = nodeId
            record(node.name)
        }
    }
    fun finishNewTree(root: TreeBuilder.Node) {
        val name = newTreeName ?: return
        newTreeName = null
        newTreeRootStage = false
        newTreeCreating = false
        apply(
            TreeBuilder.createTree(
                workspace, UUID.randomUUID().toString(), name, root
            )
        ) { nodeId ->
            selectedId = nodeId
            fittedFor = ""
            record(name)
        }
    }
    fun createContactThen(name: String, number: String, then: (TreeBuilder.Node) -> Unit) {
        scope.launch {
            val created = withContext(Dispatchers.IO) {
                val parts = name.trim().split(Regex("\\s+"))
                    .filter { it.isNotEmpty() }
                ContactsWriter.addFull(
                    context,
                    ContactsWriter.NewContact(
                        givenName = parts.firstOrNull() ?: name.trim(),
                        familyName = parts.drop(1).joinToString(" "),
                        phones = number.trim().takeIf { it.isNotEmpty() }
                            ?.let { listOf(ContactsWriter.PhoneEntry(it)) }
                            ?: emptyList()
                    )
                )
            }
            if (created == null) {
                problemText = context.getString(R.string.tb_contact_create_failed)
                addRequest = null
                newTreeCreating = false
            } else {
                model.refreshContacts()
                then(
                    TreeBuilder.Node(
                        id = UUID.randomUUID().toString(),
                        contactKey = created.lookupKey
                            ?: created.contactId?.let { "contact:$it" } ?: "",
                        name = name.trim(),
                        number = number.trim(),
                        relationId = addRequest?.relationId ?: TreeBuilder.SELF
                    )
                )
            }
        }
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
                    stringResource(R.string.tb_title),
                    style = MaterialTheme.typography.titleMedium
                )
                Text(
                    stringResource(R.string.tb_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            IconButton(
                onClick = {
                    history = history.undo()
                    TreeStore.save(context, history.present)
                },
                enabled = history.canUndo
            ) {
                Icon(
                    lephonoActionIcon("history"),
                    contentDescription = stringResource(R.string.tb_undo)
                )
            }
            IconButton(
                onClick = {
                    history = history.redo()
                    TreeStore.save(context, history.present)
                },
                enabled = history.canRedo
            ) {
                Icon(
                    lephonoActionIcon("history"),
                    contentDescription = stringResource(R.string.tb_redo),
                    modifier = Modifier.rotate(180f)
                )
            }
        }

        if (tree == null) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier.padding(32.dp)
                ) {
                    Text(
                        stringResource(R.string.tb_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Spacer(Modifier.size(16.dp))
                    Button(onClick = { newTreeName = "" }) {
                        Text(stringResource(R.string.tb_create_first))
                    }
                }
            }
        } else {
            // Tree switcher: previous / name / next, wrapping around.
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(
                    onClick = {
                        commit(TreeBuilder.stepActive(workspace, -1), undoable = false)
                        selectedId = null
                        fittedFor = ""
                    },
                    enabled = workspace.trees.size > 1
                ) {
                    Icon(
                        lephonoActionIcon("back"),
                        contentDescription = stringResource(R.string.tb_prev_tree)
                    )
                }
                Column(
                    Modifier.weight(1f).clickable { renameTree = true },
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        tree.name.ifBlank { stringResource(R.string.tb_title) },
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        stringResource(R.string.tb_nodes_count, tree.nodes.size),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                IconButton(
                    onClick = {
                        commit(TreeBuilder.stepActive(workspace, 1), undoable = false)
                        selectedId = null
                        fittedFor = ""
                    },
                    enabled = workspace.trees.size > 1
                ) {
                    Icon(
                        lephonoActionIcon("back"),
                        contentDescription = stringResource(R.string.tb_next_tree),
                        modifier = Modifier.rotate(180f)
                    )
                }
            }
            Row(
                Modifier.fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = 12.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                FilterChip(
                    selected = false,
                    onClick = { newTreeName = "" },
                    label = { Text(stringResource(R.string.tb_new_tree)) }
                )
                FilterChip(
                    selected = searchOpen,
                    onClick = { searchOpen = !searchOpen },
                    label = { Text(stringResource(R.string.tb_search_hint)) }
                )
                FilterChip(
                    selected = false,
                    onClick = {
                        apply(TreeBuilder.setAllCollapsed(workspace, tree.id, true))
                    },
                    label = { Text(stringResource(R.string.tb_collapse_all)) }
                )
                FilterChip(
                    selected = false,
                    onClick = {
                        apply(TreeBuilder.setAllCollapsed(workspace, tree.id, false))
                    },
                    label = { Text(stringResource(R.string.tb_expand_all)) }
                )
                FilterChip(
                    selected = false,
                    onClick = { deleteTree = true },
                    label = { Text(stringResource(R.string.tb_delete_tree)) }
                )
            }
            if (searchOpen) {
                OutlinedTextField(
                    value = searchQuery,
                    onValueChange = { searchQuery = it },
                    label = { Text(stringResource(R.string.tb_search_hint)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp)
                )
                val results = remember(tree, searchQuery, relationLabels) {
                    TreeBuilder.search(tree, searchQuery) { id ->
                        relationLabels[id] ?: id
                    }
                }
                if (searchQuery.isNotBlank()) {
                    Column(
                        Modifier.fillMaxWidth()
                            .heightIn(max = 220.dp)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 12.dp)
                    ) {
                        if (results.isEmpty()) {
                            Text(
                                stringResource(R.string.tb_search_none),
                                modifier = Modifier.padding(vertical = 10.dp),
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        results.forEach { node ->
                            Row(
                                Modifier.fillMaxWidth()
                                    .clickable {
                                        commit(
                                            TreeBuilder.expandAncestors(
                                                workspace, tree.id, node.id
                                            ),
                                            undoable = false
                                        )
                                        selectedId = node.id
                                        centreNodeId = node.id
                                        searchOpen = false
                                        searchQuery = ""
                                    }
                                    .padding(vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Text(node.name, Modifier.weight(1f))
                                Text(
                                    relationLabels[node.relationId] ?: "",
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            }

            Box(Modifier.weight(1f).fillMaxWidth()) {
                BoxWithConstraints(Modifier.fillMaxSize()) {
                    val density = LocalDensity.current
                    val widthPx = with(density) { maxWidth.toPx() }
                    val heightPx = with(density) { maxHeight.toPx() }
                    val centre = Offset(widthPx / 2f, heightPx / 2f)
                    val unitPx = with(density) { 1.dp.toPx() }
                    val layout = remember(tree) { TreeBuilder.layout(tree) }
                    fun screenPos(nodeId: String): Offset? {
                        val p = layout[nodeId] ?: return null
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
                        scale = minOf(
                            (maxWidth.value - 150f).coerceAtLeast(90f) /
                                maxOf(maxX - minX, 1f),
                            (maxHeight.value - 190f).coerceAtLeast(90f) /
                                maxOf(maxY - minY, 1f)
                        ).coerceIn(0.2f, 1.4f)
                        pan = Offset(
                            -(minX + maxX) / 2f * scale * unitPx,
                            -(minY + maxY) / 2f * scale * unitPx
                        )
                    }
                    LaunchedEffect(tree.id, tree.nodes.keys, maxWidth, maxHeight) {
                        val key = tree.id + ":" + tree.nodes.keys.hashCode()
                        if (fittedFor != key) {
                            fittedFor = key
                            fit()
                        }
                    }
                    LaunchedEffect(centreNodeId, layout) {
                        val nodeId = centreNodeId ?: return@LaunchedEffect
                        val p = layout[nodeId] ?: return@LaunchedEffect
                        pan = Offset(
                            -p.x * scale * unitPx, -p.y * scale * unitPx
                        )
                        centreNodeId = null
                    }
                    val lineColour = MaterialTheme.colorScheme.primary
                    val sideColour = MaterialTheme.colorScheme.tertiary
                    Box(
                        Modifier.fillMaxSize().pointerInput(Unit) {
                            detectTransformGestures {
                                    centroid, panChange, zoomChange, _ ->
                                if (zoomChange != 1f) {
                                    val old = scale
                                    val next = (old * zoomChange)
                                        .coerceIn(0.2f, 3f)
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
                            for (node in tree.nodes.values) {
                                if (node.id !in layout) continue
                                val a = screenPos(node.id) ?: continue
                                if (!node.collapsed) {
                                    for (childId in node.children) {
                                        val b = screenPos(childId) ?: continue
                                        val midY = (a.y + b.y) / 2f
                                        drawPath(
                                            Path().apply {
                                                moveTo(a.x, a.y + 34f * unitPx)
                                                lineTo(a.x, midY)
                                                lineTo(b.x, midY)
                                                lineTo(b.x, b.y - 34f * unitPx)
                                            },
                                            lineColour.copy(alpha = 0.7f),
                                            style = Stroke(width = 2f * unitPx)
                                        )
                                    }
                                    for (sideId in listOfNotNull(
                                        node.leftId, node.rightId
                                    )) {
                                        val b = screenPos(sideId) ?: continue
                                        drawLine(
                                            sideColour,
                                            Offset(
                                                a.x + if (b.x > a.x) {
                                                    62f * unitPx
                                                } else {
                                                    -62f * unitPx
                                                },
                                                a.y
                                            ),
                                            Offset(
                                                b.x + if (b.x > a.x) {
                                                    -62f * unitPx
                                                } else {
                                                    62f * unitPx
                                                },
                                                b.y
                                            ),
                                            strokeWidth = 2.5f * unitPx
                                        )
                                    }
                                }
                            }
                        }
                        for ((nodeId, node) in tree.nodes) {
                            val pos = screenPos(nodeId) ?: continue
                            val contact = byKey[node.contactKey]
                            val displayName = contact?.name ?: node.name
                            val isRoot = nodeId == tree.rootId
                            val selected = nodeId == selectedId
                            val hidden = if (node.collapsed) {
                                TreeBuilder.subtreeIds(tree, nodeId).size - 1
                            } else {
                                0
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
                                        selectedId = nodeId
                                        infoId = nodeId
                                    }
                            ) {
                                Box(
                                    Modifier.size(60.dp)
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
                                    color = if (selected || isRoot) {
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
                                        Text(
                                            (relationLabels[node.relationId] ?: "") +
                                                if (hidden > 0) {
                                                    " · " + stringResource(
                                                        R.string.tb_hidden_count,
                                                        hidden
                                                    )
                                                } else {
                                                    ""
                                                },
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
                                scale = (scale / 1.3f).coerceAtLeast(0.2f)
                            },
                            label = { Text(stringResource(R.string.rg_zoom_out)) }
                        )
                    }
                }
                FloatingActionButton(
                    onClick = {
                        addRequest = AddRequest(
                            anchorId = selectedId?.takeIf { it in tree.nodes }
                                ?: tree.rootId,
                            slot = TreeBuilder.Slot.CHILD
                        )
                    },
                    modifier = Modifier.align(Alignment.BottomEnd).padding(20.dp)
                ) {
                    Icon(
                        lephonoActionIcon("add"),
                        contentDescription = stringResource(R.string.tb_add_node)
                    )
                }
            }
        }
    }

    // ---- New tree: name, then root=self (existing or newly created) ----
    val pendingTreeName = newTreeName
    if (pendingTreeName != null && !newTreeRootStage && !newTreeCreating) {
        var name by remember(pendingTreeName) { mutableStateOf(pendingTreeName) }
        AlertDialog(
            onDismissRequest = { newTreeName = null },
            title = { Text(stringResource(R.string.tb_new_tree)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.tb_tree_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        newTreeName = name.trim()
                        newTreeRootStage = true
                    },
                    enabled = name.isNotBlank()
                ) { Text(stringResource(R.string.tb_choose_self)) }
            },
            dismissButton = {
                TextButton(onClick = { newTreeName = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    if (pendingTreeName != null && newTreeRootStage && !newTreeCreating) {
        AlertDialog(
            onDismissRequest = {
                newTreeName = null
                newTreeRootStage = false
            },
            title = { Text(stringResource(R.string.tb_choose_self)) },
            text = {
                Column {
                    TextButton(onClick = {
                        newTreeRootStage = false
                        rootPickerOpen = true
                    }) {
                        Text(stringResource(R.string.tb_pick_contact))
                    }
                    TextButton(onClick = { newTreeCreating = true }) {
                        Text(stringResource(R.string.tb_create_contact))
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = {
                    newTreeName = null
                    newTreeRootStage = false
                }) { Text(stringResource(R.string.cancel)) }
            }
        )
    }
    if (rootPickerOpen && pendingTreeName != null) {
        ContactPickerDialog(
            contacts = contacts,
            title = stringResource(R.string.tb_choose_self),
            onPick = { contact ->
                rootPickerOpen = false
                if (contact != null) {
                    finishNewTree(nodeOf(contact, TreeBuilder.SELF))
                }
            },
            onDismiss = { rootPickerOpen = false }
        )
    }
    if (pendingTreeName != null && newTreeCreating) {
        CreateContactDialog(
            onCreate = { name, number ->
                createContactThen(name, number) { node ->
                    finishNewTree(node.copy(relationId = TreeBuilder.SELF))
                }
            },
            onDismiss = {
                newTreeCreating = false
                newTreeName = null
                newTreeRootStage = false
            }
        )
    }
    if (renameTree && tree != null) {
        var name by remember(tree.id) { mutableStateOf(tree.name) }
        AlertDialog(
            onDismissRequest = { renameTree = false },
            title = { Text(stringResource(R.string.tb_rename_tree)) },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.tb_tree_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        renameTree = false
                        apply(TreeBuilder.renameTree(workspace, tree.id, name))
                    },
                    enabled = name.isNotBlank()
                ) { Text(stringResource(R.string.save)) }
            },
            dismissButton = {
                TextButton(onClick = { renameTree = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    if (deleteTree && tree != null) {
        AlertDialog(
            onDismissRequest = { deleteTree = false },
            title = { Text(stringResource(R.string.tb_delete_tree)) },
            text = {
                Text(stringResource(R.string.tb_delete_tree_body, tree.name))
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteTree = false
                    selectedId = null
                    fittedFor = ""
                    apply(TreeBuilder.deleteTree(workspace, tree.id))
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTree = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    // ---- Add node: relation (enforced) -> existing or new contact ----
    val request = addRequest
    if (request != null && tree != null && request.relationId == null) {
        val anchorName = tree.nodes[request.anchorId]?.name ?: ""
        AlertDialog(
            onDismissRequest = { addRequest = null },
            title = {
                Text(stringResource(R.string.tb_choose_relation, anchorName))
            },
            text = {
                Column(
                    Modifier.heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    workspace.relationships.forEach { def ->
                        val allowed = TreeBuilder.relationAllowed(
                            workspace, tree, request.anchorId, def.id
                        )
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = allowed) {
                                    addRequest = request.copy(relationId = def.id)
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                relationLabels[def.id] ?: def.id,
                                Modifier.weight(1f),
                                color = if (allowed) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            if (!def.repeatable) {
                                Text(
                                    stringResource(R.string.tb_relation_once),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { addRequest = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    if (request != null && request.relationId != null &&
        !request.sourceChosen && !request.creatingContact
    ) {
        AlertDialog(
            onDismissRequest = { addRequest = null },
            title = { Text(stringResource(R.string.tb_add_node)) },
            text = {
                Column {
                    TextButton(onClick = {
                        addRequest = request.copy(sourceChosen = true)
                    }) { Text(stringResource(R.string.tb_pick_contact)) }
                    TextButton(onClick = {
                        addRequest = request.copy(creatingContact = true)
                    }) { Text(stringResource(R.string.tb_create_contact)) }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { addRequest = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    if (request != null && request.relationId != null && request.sourceChosen) {
        ContactPickerDialog(
            contacts = contacts,
            title = stringResource(R.string.tb_pick_contact),
            // No exclusions: the same contact may be reused as a new
            // independent node, even beside itself.
            onPick = { contact ->
                if (contact != null) {
                    finishAdd(nodeOf(contact, request.relationId))
                } else {
                    addRequest = null
                }
            },
            onDismiss = { addRequest = null }
        )
    }
    if (request != null && request.creatingContact) {
        CreateContactDialog(
            onCreate = { name, number ->
                createContactThen(name, number) { node -> finishAdd(node) }
            },
            onDismiss = { addRequest = null }
        )
    }

    // ---- Node sheet: contact actions + branch actions ----
    val infoNode = infoId?.let { tree?.nodes?.get(it) }
    if (infoId != null && tree != null) {
        if (infoNode == null) {
            infoId = null
        } else {
            val contact = byKey[infoNode.contactKey]
            val displayName = contact?.name ?: infoNode.name
            val number = contact?.primary?.number ?: infoNode.number
            val isRoot = infoNode.id == tree.rootId
            val parent = TreeBuilder.parentOf(tree, infoNode.id)
            AlertDialog(
                onDismissRequest = { infoId = null },
                title = { Text(displayName) },
                text = {
                    Column(
                        Modifier.heightIn(max = 520.dp)
                            .verticalScroll(rememberScrollState())
                    ) {
                        Text(
                            (relationLabels[infoNode.relationId] ?: "") +
                                if (number.isNotBlank()) " · $number" else "",
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.size(8.dp))
                        if (number.isNotBlank()) {
                            TextButton(onClick = {
                                infoId = null
                                onCall(number)
                            }) { Text(stringResource(R.string.tb_call)) }
                            TextButton(onClick = {
                                infoId = null
                                onMessage(displayName, number)
                            }) { Text(stringResource(R.string.tb_message)) }
                        }
                        if (contact != null) {
                            TextButton(onClick = {
                                infoId = null
                                onOpenContact(contact.id)
                            }) { Text(stringResource(R.string.tb_open_contact)) }
                        }
                        HorizontalDivider()
                        TextButton(onClick = {
                            infoId = null
                            addRequest = AddRequest(
                                infoNode.id, TreeBuilder.Slot.CHILD
                            )
                        }) { Text(stringResource(R.string.tb_add_child)) }
                        TextButton(
                            onClick = {
                                infoId = null
                                addRequest = AddRequest(
                                    infoNode.id, TreeBuilder.Slot.LEFT
                                )
                            },
                            enabled = infoNode.leftId == null
                        ) { Text(stringResource(R.string.tb_add_left)) }
                        TextButton(
                            onClick = {
                                infoId = null
                                addRequest = AddRequest(
                                    infoNode.id, TreeBuilder.Slot.RIGHT
                                )
                            },
                            enabled = infoNode.rightId == null
                        ) { Text(stringResource(R.string.tb_add_right)) }
                        if (!isRoot) {
                            TextButton(onClick = {
                                infoId = null
                                editRelationNodeId = infoNode.id
                            }) {
                                Text(stringResource(R.string.tb_edit_relation))
                            }
                        }
                        if (infoNode.attached.isNotEmpty()) {
                            TextButton(onClick = {
                                infoId = null
                                apply(
                                    TreeBuilder.setCollapsed(
                                        workspace, tree.id, infoNode.id,
                                        !infoNode.collapsed
                                    )
                                )
                            }) {
                                Text(
                                    stringResource(
                                        if (infoNode.collapsed) {
                                            R.string.tb_expand
                                        } else {
                                            R.string.tb_collapse
                                        }
                                    )
                                )
                            }
                        }
                        if (parent != null) {
                            if (parent.second == TreeBuilder.Slot.CHILD) {
                                Row {
                                    TextButton(onClick = {
                                        apply(
                                            TreeBuilder.moveBranch(
                                                workspace, tree.id,
                                                infoNode.id, -1
                                            )
                                        )
                                    }) {
                                        Text(
                                            stringResource(R.string.tb_move_left)
                                        )
                                    }
                                    TextButton(onClick = {
                                        apply(
                                            TreeBuilder.moveBranch(
                                                workspace, tree.id,
                                                infoNode.id, 1
                                            )
                                        )
                                    }) {
                                        Text(
                                            stringResource(R.string.tb_move_right)
                                        )
                                    }
                                }
                            } else {
                                TextButton(onClick = {
                                    apply(
                                        TreeBuilder.moveBranch(
                                            workspace, tree.id, infoNode.id, 1
                                        )
                                    )
                                }) {
                                    Text(stringResource(R.string.tb_swap_side))
                                }
                            }
                        }
                        if (!isRoot) {
                            TextButton(onClick = {
                                infoId = null
                                removeNodeId = infoNode.id
                            }) {
                                Text(stringResource(R.string.tb_remove_node))
                            }
                        }
                    }
                },
                confirmButton = {},
                dismissButton = {
                    TextButton(onClick = { infoId = null }) {
                        Text(stringResource(R.string.close))
                    }
                }
            )
        }
    }

    // ---- Edit relation (enforced) ----
    val editNode = editRelationNodeId?.let { tree?.nodes?.get(it) }
    if (editRelationNodeId != null && tree != null && editNode != null) {
        val anchorId = TreeBuilder.parentOf(tree, editNode.id)?.first
        AlertDialog(
            onDismissRequest = { editRelationNodeId = null },
            title = { Text(stringResource(R.string.tb_edit_relation)) },
            text = {
                Column(
                    Modifier.heightIn(max = 460.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    workspace.relationships.forEach { def ->
                        val allowed = anchorId == null ||
                            TreeBuilder.relationAllowed(
                                workspace, tree, anchorId, def.id,
                                exceptNodeId = editNode.id
                            )
                        Row(
                            Modifier.fillMaxWidth()
                                .clickable(enabled = allowed) {
                                    editRelationNodeId = null
                                    apply(
                                        TreeBuilder.editRelation(
                                            workspace, tree.id,
                                            editNode.id, def.id
                                        )
                                    )
                                }
                                .padding(vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                (if (def.id == editNode.relationId) "✓ " else "") +
                                    (relationLabels[def.id] ?: def.id),
                                Modifier.weight(1f),
                                color = if (allowed) {
                                    MaterialTheme.colorScheme.onSurface
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                            if (!def.repeatable) {
                                Text(
                                    stringResource(R.string.tb_relation_once),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme
                                        .onSurfaceVariant
                                )
                            }
                        }
                    }
                }
            },
            confirmButton = {},
            dismissButton = {
                TextButton(onClick = { editRelationNodeId = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    val removeNode = removeNodeId?.let { tree?.nodes?.get(it) }
    if (removeNodeId != null && tree != null && removeNode != null) {
        AlertDialog(
            onDismissRequest = { removeNodeId = null },
            title = { Text(stringResource(R.string.tb_remove_node)) },
            text = {
                Text(
                    stringResource(
                        R.string.tb_remove_node_body, removeNode.name
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    removeNodeId = null
                    if (selectedId == removeNode.id) selectedId = null
                    apply(
                        TreeBuilder.removeNode(workspace, tree.id, removeNode.id)
                    )
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { removeNodeId = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }

    problemText?.let { text ->
        AlertDialog(
            onDismissRequest = { problemText = null },
            title = { Text(stringResource(R.string.tb_title)) },
            text = { Text(text) },
            confirmButton = {
                TextButton(onClick = { problemText = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
}

@Composable
private fun CreateContactDialog(
    onCreate: (String, String) -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember { mutableStateOf("") }
    var number by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.tb_create_contact)) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.tb_contact_name)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = number,
                    onValueChange = { number = it },
                    label = { Text(stringResource(R.string.tb_contact_number)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onCreate(name, number) },
                enabled = name.isNotBlank()
            ) { Text(stringResource(R.string.tb_create_and_add)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

/**
 * Settings > Contacts > Tree > Relationship Manager: default and custom
 * relation types with their repeatable flag. Used custom relations are
 * blocked from deletion; built-ins can change flag but not be deleted.
 * Edits autosave into the same workspace the Tree Builder reads.
 */
@Composable
fun RelationshipManagerScreen() {
    val context = LocalContext.current
    var workspace by remember {
        mutableStateOf(
            TreeStore.load(context, context.getString(R.string.family_tree_title))
        )
    }
    val labels = workspace.relationships.associate { def ->
        def.id to treeRelationLabel(def)
    }
    var editing by remember { mutableStateOf<TreeBuilder.RelationDef?>(null) }
    var adding by remember { mutableStateOf(false) }
    var deleteCandidate by remember { mutableStateOf<TreeBuilder.RelationDef?>(null) }
    var problemText by remember { mutableStateOf<String?>(null) }

    fun commit(next: TreeBuilder.Workspace) {
        workspace = next
        TreeStore.save(context, next)
    }
    fun apply(result: TreeBuilder.Result): Boolean = when (result) {
        is TreeBuilder.Result.Ok -> {
            commit(result.workspace)
            true
        }
        is TreeBuilder.Result.Failed -> {
            problemText = when (result.problem) {
                TreeBuilder.Problem.RELATION_IN_USE -> context.getString(
                    R.string.tb_rel_delete_blocked,
                    result.detail.toIntOrNull() ?: 0
                )
                TreeBuilder.Problem.NON_REPEATABLE ->
                    context.getString(R.string.tb_rel_cannot_once)
                TreeBuilder.Problem.BUILTIN ->
                    context.getString(R.string.tb_rel_builtin_note)
                TreeBuilder.Problem.DUPLICATE_ID ->
                    context.getString(R.string.tb_rel_duplicate)
                else -> context.getString(R.string.tb_problem_generic)
            }
            false
        }
    }
    fun nameTaken(name: String, exceptId: String?): Boolean =
        workspace.relationships.any { def ->
            def.id != exceptId &&
                (labels[def.id] ?: def.id).equals(name.trim(), ignoreCase = true)
        }

    Column(
        Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Text(
            stringResource(R.string.tb_rel_manager_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.size(8.dp))
        Button(onClick = { adding = true }) {
            Text(stringResource(R.string.tb_rel_add))
        }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.tb_rel_defaults),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        workspace.relationships.filter { it.builtin }.forEach { def ->
            RelationRow(
                label = labels[def.id] ?: def.id,
                repeatable = def.repeatable,
                used = TreeBuilder.usageCount(workspace, def.id),
                onClick = { editing = def }
            )
        }
        val customs = workspace.relationships.filter { !it.builtin }
        if (customs.isNotEmpty()) {
            Spacer(Modifier.size(8.dp))
            Text(
                stringResource(R.string.tb_rel_custom),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            customs.forEach { def ->
                RelationRow(
                    label = labels[def.id] ?: def.id,
                    repeatable = def.repeatable,
                    used = TreeBuilder.usageCount(workspace, def.id),
                    onClick = { editing = def }
                )
            }
        }
        Spacer(Modifier.size(8.dp))
        Text(
            stringResource(R.string.tb_rel_builtin_note),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }

    if (adding) {
        RelationEditDialog(
            title = stringResource(R.string.tb_rel_add),
            initialName = "",
            initialRepeatable = true,
            nameEditable = true,
            showDelete = false,
            onSave = { name, repeatable ->
                if (nameTaken(name, null)) {
                    problemText = context.getString(R.string.tb_rel_duplicate)
                } else if (
                    apply(
                        TreeBuilder.addRelationship(
                            workspace,
                            "custom:" + UUID.randomUUID().toString(),
                            name, repeatable
                        )
                    )
                ) {
                    adding = false
                }
            },
            onDelete = {},
            onDismiss = { adding = false }
        )
    }
    editing?.let { def ->
        RelationEditDialog(
            title = stringResource(R.string.tb_rel_edit),
            initialName = labels[def.id] ?: def.id,
            initialRepeatable = def.repeatable,
            nameEditable = !def.builtin,
            showDelete = !def.builtin,
            onSave = { name, repeatable ->
                if (!def.builtin && nameTaken(name, def.id)) {
                    problemText = context.getString(R.string.tb_rel_duplicate)
                } else if (
                    apply(
                        TreeBuilder.updateRelationship(
                            workspace, def.id,
                            if (def.builtin) null else name, repeatable
                        )
                    )
                ) {
                    editing = null
                }
            },
            onDelete = {
                val used = TreeBuilder.usageCount(workspace, def.id)
                editing = null
                if (used > 0) {
                    problemText = context.getString(
                        R.string.tb_rel_delete_blocked, used
                    )
                } else {
                    deleteCandidate = def
                }
            },
            onDismiss = { editing = null }
        )
    }
    deleteCandidate?.let { def ->
        AlertDialog(
            onDismissRequest = { deleteCandidate = null },
            title = { Text(stringResource(R.string.delete)) },
            text = {
                Text(
                    stringResource(
                        R.string.tb_rel_delete_body,
                        labels[def.id] ?: def.id
                    )
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    deleteCandidate = null
                    apply(TreeBuilder.deleteRelationship(workspace, def.id))
                }) { Text(stringResource(R.string.delete)) }
            },
            dismissButton = {
                TextButton(onClick = { deleteCandidate = null }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
    problemText?.let { text ->
        AlertDialog(
            onDismissRequest = { problemText = null },
            title = { Text(stringResource(R.string.tb_rel_manager)) },
            text = { Text(text) },
            confirmButton = {
                TextButton(onClick = { problemText = null }) {
                    Text(stringResource(R.string.close))
                }
            }
        )
    }
}

@Composable
private fun RelationRow(
    label: String,
    repeatable: Boolean,
    used: Int,
    onClick: () -> Unit
) {
    Row(
        Modifier.fillMaxWidth().clickable { onClick() }
            .padding(vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(
                stringResource(R.string.tb_rel_used, used),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            stringResource(
                if (repeatable) R.string.tb_rel_repeatable
                else R.string.tb_rel_once_only
            ),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
    HorizontalDivider()
}

@Composable
private fun RelationEditDialog(
    title: String,
    initialName: String,
    initialRepeatable: Boolean,
    nameEditable: Boolean,
    showDelete: Boolean,
    onSave: (String, Boolean) -> Unit,
    onDelete: () -> Unit,
    onDismiss: () -> Unit
) {
    var name by remember(initialName) { mutableStateOf(initialName) }
    var repeatable by remember(initialRepeatable) {
        mutableStateOf(initialRepeatable)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text(stringResource(R.string.tb_rel_name)) },
                    singleLine = true,
                    enabled = nameEditable,
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(stringResource(R.string.tb_rel_repeatable))
                        Text(
                            stringResource(R.string.tb_rel_repeatable_body),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = repeatable,
                        onCheckedChange = { repeatable = it }
                    )
                }
                if (showDelete) {
                    TextButton(onClick = onDelete) {
                        Text(
                            stringResource(R.string.delete),
                            color = MaterialTheme.colorScheme.error
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, repeatable) },
                enabled = name.isNotBlank()
            ) { Text(stringResource(R.string.save)) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) {
                Text(stringResource(R.string.cancel))
            }
        }
    )
}

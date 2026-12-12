package com.dinsplayer.app.features.playlist

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.verticalScroll
import com.dinsplayer.app.features.mobile.DpadTextInputGuard
import com.dinsplayer.app.features.mobile.rememberIsWideNav
import com.dinsplayer.app.features.mobile.tvFocusRing
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.PlaylistAdd
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.zIndex
import kotlinx.coroutines.delay
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.dinsplayer.app.data.db.AppDatabase
import com.dinsplayer.app.data.models.Playlist
import com.dinsplayer.app.data.models.PlaylistType
import com.dinsplayer.app.ui.theme.*
import com.dinsplayer.app.core.network.FallbackDns
import com.dinsplayer.app.core.network.PlaylistProtection
import com.dinsplayer.app.core.network.UserAgents
import kotlinx.coroutines.launch

@Composable
fun PlaylistScreen(
    importRequest: PlaylistImportRequest? = null,
    onImportConsumed: () -> Unit = {},
    onPlaylistSelected: (Long) -> Unit = {},
) {
    val context = LocalContext.current
    val dao = remember { AppDatabase.get(context).playlistDao() }
    val scope = rememberCoroutineScope()

    val playlistsState by dao.observeAll().collectAsState(initial = null)
    val playlists = playlistsState ?: emptyList()
    val latestPlaylists by rememberUpdatedState(playlists)
    val protectedKeys by PlaylistProtection.protectedKeys.collectAsState()
    var showAddChoiceDialog by remember { mutableStateOf(false) }
    var showWebServerDialog by remember { mutableStateOf(false) }
    var showAddDialog by remember { mutableStateOf(false) }
    var playlistToEdit by remember { mutableStateOf<Playlist?>(null) }
    // Copied out of the Activity state so the form keeps its file after the request is cleared.
    var dialogImportRequest by remember { mutableStateOf<PlaylistImportRequest?>(null) }

    LaunchedEffect(importRequest?.id) {
        if (importRequest != null) {
            playlistToEdit = null
            dialogImportRequest = importRequest
            showAddDialog = true
            onImportConsumed()
        }
    }
    var playlistToDelete by remember { mutableStateOf<Playlist?>(null) }
    var showSearch by remember { mutableStateOf(false) }
    var searchQuery by remember { mutableStateOf("") }
    // Guard against double-fire from D-pad KEYDOWN+KEYUP both triggering onClick
    var isSaving by remember { mutableStateOf(false) }

    val isLandscape = rememberIsWideNav()
    var isAddTriggered by remember { mutableStateOf(false) }
    val isAddActive = isAddTriggered || showAddChoiceDialog || showWebServerDialog || (showAddDialog && playlistToEdit == null)
    val addIconRotation by animateFloatAsState(
        targetValue = if (isAddActive) 135f else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "addIconRotation"
    )
    val triggerAddPlaylist: () -> Unit = {
        if (!isAddTriggered && !showAddChoiceDialog && !showAddDialog && !showWebServerDialog) {
            isAddTriggered = true
            scope.launch {
                delay(85L)
                playlistToEdit = null
                showAddChoiceDialog = true
                isAddTriggered = false
            }
        }
    }

    val listState = rememberLazyListState()
    val haptic = LocalHapticFeedback.current
    var localPlaylists by remember { mutableStateOf(playlists) }
    var draggingPlaylistId by remember { mutableStateOf<Long?>(null) }
    var draggingOffsetY by remember { mutableFloatStateOf(0f) }
    var tvReorderingId by remember { mutableStateOf<Long?>(null) }
    // Flag: user sudah mengubah urutan, tahan sinkronisasi dari DB sampai DB meng-emit urutan baru.
    var reorderDirty by remember { mutableStateOf(false) }
    var pendingOrderedIds by remember { mutableStateOf<List<Long>?>(null) }
    var lastDragSwappedIndex by remember { mutableIntStateOf(-1) }
    var edgeScrollJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }

    LaunchedEffect(playlists, draggingPlaylistId, tvReorderingId, reorderDirty, pendingOrderedIds) {
        val targetOrder = pendingOrderedIds
        if (reorderDirty && targetOrder != null && draggingPlaylistId == null && tvReorderingId == null) {
            if (playlists.map { it.id } == targetOrder) {
                reorderDirty = false
                pendingOrderedIds = null
                localPlaylists = playlists
            }
            return@LaunchedEffect
        }
        if (draggingPlaylistId == null && tvReorderingId == null && !reorderDirty) {
            localPlaylists = playlists
        }
    }

    // Safety release in case Room emits an identical list (e.g. item dragged back to start).
    LaunchedEffect(reorderDirty, pendingOrderedIds) {
        if (reorderDirty && pendingOrderedIds != null) {
            delay(1500L)
            if (draggingPlaylistId == null && tvReorderingId == null) {
                reorderDirty = false
                pendingOrderedIds = null
            }
        }
    }

    val displayedPlaylists = if (draggingPlaylistId != null || tvReorderingId != null || reorderDirty) {
        localPlaylists
    } else {
        playlists
    }

    // filteredPlaylists untuk tampilan UI — di-recompute setiap kali displayedPlaylists / searchQuery berubah
    val filteredPlaylists = remember(displayedPlaylists, searchQuery) {
        if (searchQuery.isBlank()) displayedPlaylists
        else displayedPlaylists.filter {
            it.name.contains(searchQuery, ignoreCase = true) ||
            it.source.contains(searchQuery, ignoreCase = true) ||
            it.serverUrl.contains(searchQuery, ignoreCase = true)
        }
    }

    // FIX: Fungsi ini selalu membaca displayedPlaylists dan searchQuery LANGSUNG dari MutableState
    // pada saat dipanggil — bukan dari filteredPlaylists yang stale di closure pointerInput.
    fun currentFiltered(): List<Playlist> {
        val snap = displayedPlaylists
        val q    = searchQuery
        return if (q.isBlank()) snap
               else snap.filter {
                   it.name.contains(q, ignoreCase = true) ||
                   it.source.contains(q, ignoreCase = true) ||
                   it.serverUrl.contains(q, ignoreCase = true)
               }
    }

    fun moveVisiblePlaylist(id: Long, delta: Int): Int? {
        val fresh      = currentFiltered()           // fresh setiap kali dipanggil
        val currentIdx = fresh.indexOfFirst { it.id == id }
        if (currentIdx < 0) return null
        val targetIdx  = (currentIdx + delta).coerceIn(0, fresh.lastIndex)
        if (targetIdx  == currentIdx) return null
        val movedFiltered = movePlaylistItem(fresh.map { it.id }, currentIdx, targetIdx)
        val snap          = displayedPlaylists
        val mergedAllIds  = mergeFilteredOrder(snap.map { it.id }, movedFiltered)
        val byId          = snap.associateBy { it.id }
        localPlaylists    = mergedAllIds.mapNotNull { byId[it] }
        reorderDirty      = true
        return targetIdx
    }

    fun commitPlaylistOrder() {
        val orderedIds = localPlaylists.map { it.id }
        pendingOrderedIds = orderedIds
        scope.launch {
            dao.persistOrder(orderedIds)
        }
    }

    BackHandler(enabled = tvReorderingId != null) {
        tvReorderingId = null
        commitPlaylistOrder()
    }

    BackHandler(enabled = showSearch) {
        searchQuery = ""
        showSearch = false
    }

    DisposableEffect(Unit) {
        onDispose {
            if (tvReorderingId != null || reorderDirty) {
                val orderedIds = localPlaylists.map { it.id }
                kotlinx.coroutines.CoroutineScope(kotlinx.coroutines.Dispatchers.IO).launch {
                    runCatching { dao.persistOrder(orderedIds) }
                }
            }
        }
    }

    if (playlistToDelete != null) {
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { playlistToDelete = null },
            title = { Text(com.dinsplayer.app.core.i18n.S.confirmDeleteTitle) },
            text = { Text("${com.dinsplayer.app.core.i18n.S.confirmDeletePlaylistPrefix} '${playlistToDelete?.name}'?") },
            confirmButton = {
                TextButton(onClick = {
                    playlistToDelete?.let { p ->
                        scope.launch {
                            dao.delete(p)
                            if (p.isActive) {
                                val remaining = playlists.filter { it.id != p.id }
                                if (remaining.isNotEmpty()) {
                                    dao.setActiveExclusive(remaining.first().id)
                                }
                            }
                        }
                    }
                    playlistToDelete = null
                }) {
                    Text(com.dinsplayer.app.core.i18n.S.delete, color = ColorError)
                }
            },
            dismissButton = {
                TextButton(onClick = { playlistToDelete = null }) {
                    Text(com.dinsplayer.app.core.i18n.S.cancel)
                }
            },
            containerColor = BgDialog,
            titleContentColor = TextPrimary,
            textContentColor = TextSecondary
        )
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
            // Header
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                if (showSearch) {
                    val focusRequester = remember { androidx.compose.ui.focus.FocusRequester() }
                    DpadTextInputGuard { _, readOnly, interactionSource, guardModifier, finishEditing ->
                        OutlinedTextField(
                            value = searchQuery,
                            onValueChange = { searchQuery = it },
                            readOnly = readOnly,
                            interactionSource = interactionSource,
                            modifier = Modifier
                                .weight(1f)
                                .focusRequester(focusRequester)
                                .tvFocusRing(RoundedCornerShape(10.dp))
                                .then(guardModifier),
                            placeholder = { Text(com.dinsplayer.app.core.i18n.S.searchPlaylists, color = TextMuted) },
                            singleLine = true,
                            keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                            keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = { finishEditing() }),
                            textStyle = LocalTextStyle.current.copy(color = TextPrimary),
                            colors = OutlinedTextFieldDefaults.colors(
                                unfocusedBorderColor = Color.Transparent,
                                focusedBorderColor = Color.Transparent,
                                unfocusedContainerColor = BgElevated,
                                focusedContainerColor = BgElevated,
                            ),
                            shape = RoundedCornerShape(10.dp),
                            leadingIcon = { Icon(Icons.Filled.Search, null, tint = TextSecondary) }
                        )
                    }
                    IconButton(
                        onClick = { showSearch = false; searchQuery = "" },
                        modifier = Modifier.tvFocusRing(CircleShape),
                    ) {
                        Icon(Icons.Filled.Close, contentDescription = com.dinsplayer.app.core.i18n.S.close, tint = TextSecondary)
                    }
                    LaunchedEffect(Unit) { runCatching { focusRequester.requestFocus() } }
                } else {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(com.dinsplayer.app.core.i18n.S.playlistTitle, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = TextPrimary))
                        Text(
                            text = playlists.firstOrNull { it.isActive }?.name?.let { com.dinsplayer.app.core.i18n.S.fmtActivePlaylist(it) } ?: com.dinsplayer.app.core.i18n.S.noActivePlaylist,
                            style = MaterialTheme.typography.bodySmall.copy(color = AccentBlue),
                            maxLines = 1, overflow = TextOverflow.Ellipsis
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        if (isLandscape) {
                            var isAddHeaderFocused by remember { mutableStateOf(false) }
                            val headerAddInteraction = remember { MutableInteractionSource() }
                            val isHeaderAddPressed by headerAddInteraction.collectIsPressedAsState()
                            val headerAddScale by animateFloatAsState(
                                targetValue = when {
                                    isHeaderAddPressed -> 0.84f
                                    isAddTriggered -> 1.18f
                                    else -> 1f
                                },
                                animationSpec = spring(
                                    dampingRatio = Spring.DampingRatioMediumBouncy,
                                    stiffness = Spring.StiffnessMedium
                                ),
                                label = "headerAddScale"
                            )
                            IconButton(
                                onClick = triggerAddPlaylist,
                                interactionSource = headerAddInteraction,
                                modifier = Modifier
                                    .size(40.dp)
                                    .graphicsLayer {
                                        scaleX = headerAddScale
                                        scaleY = headerAddScale
                                    }
                                    .onFocusChanged { isAddHeaderFocused = it.isFocused || it.hasFocus }
                                    .border(
                                        width = if (isAddHeaderFocused) 2.5.dp else 0.dp,
                                        color = if (isAddHeaderFocused) Color.White else Color.Transparent,
                                        shape = CircleShape
                                    )
                                    .background(
                                        if (isAddHeaderFocused) Color.White.copy(alpha = 0.25f) else Color.Transparent,
                                        CircleShape
                                    )
                            ) {
                                Icon(
                                    Icons.Filled.Add,
                                    contentDescription = "Tambah Playlist",
                                    tint = if (isAddHeaderFocused) Color.White else TextSecondary,
                                    modifier = Modifier.graphicsLayer { rotationZ = addIconRotation }
                                )
                            }
                        }
                        if (playlists.isNotEmpty()) {
                            var isSearchFocused by remember { mutableStateOf(false) }
                            IconButton(
                                onClick = { showSearch = true },
                                modifier = Modifier
                                    .onFocusChanged { isSearchFocused = it.isFocused || it.hasFocus }
                                    .border(
                                        width = if (isSearchFocused) 2.5.dp else 0.dp,
                                        color = if (isSearchFocused) Color.White else Color.Transparent,
                                        shape = CircleShape
                                    ),
                            ) {
                                Icon(Icons.Filled.Search, contentDescription = "Cari", tint = if (isSearchFocused) Color.White else TextSecondary)
                            }
                        }
                    }
                }
            }

            if (playlistsState == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = AccentBlue)
                }
            } else if (playlists.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.AutoMirrored.Filled.PlaylistAdd, contentDescription = null, tint = TextMuted, modifier = Modifier.size(56.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(com.dinsplayer.app.core.i18n.S.noPlaylistsYet, style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary))
                        Spacer(Modifier.height(16.dp))
                        var isEmptyBtnFocused by remember { mutableStateOf(false) }
                        Button(
                            onClick = triggerAddPlaylist,
                            modifier = Modifier
                                .onFocusChanged { isEmptyBtnFocused = it.isFocused || it.hasFocus }
                                .border(
                                    width = if (isEmptyBtnFocused) 3.dp else 1.dp,
                                    color = if (isEmptyBtnFocused) Color.White else AccentBlue,
                                    shape = RoundedCornerShape(12.dp)
                                ),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (isEmptyBtnFocused) Color(0xFF2563EB) else AccentBlue
                            ),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Icon(Icons.Filled.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(com.dinsplayer.app.core.i18n.S.addPlaylist, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            } else if (filteredPlaylists.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(com.dinsplayer.app.core.i18n.S.playlistNotFound, style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary))
                }
            } else {
                LazyColumn(
                    state = listState,
                    contentPadding = PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 8.dp,
                        bottom = if (isLandscape) 12.dp else 88.dp
                    ),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    itemsIndexed(filteredPlaylists, key = { _, item -> item.id }) { index, playlist ->
                        val isDragging = draggingPlaylistId == playlist.id
                        val isTvReordering = tvReorderingId == playlist.id
                        val currentMoveUp: () -> Unit = {
                            moveVisiblePlaylist(playlist.id, -1)?.let { newIdx ->
                                scope.launch { listState.animateScrollToItem(newIdx) }
                            }
                        }
                        val currentMoveDown: () -> Unit = {
                            moveVisiblePlaylist(playlist.id, +1)?.let { newIdx ->
                                scope.launch { listState.animateScrollToItem(newIdx) }
                            }
                        }
                        val cardWrapperModifier = Modifier
                            .then(if (!isDragging) Modifier.animateItem() else Modifier)
                            .zIndex(if (isDragging || isTvReordering) 1f else 0f)
                            .graphicsLayer {
                                translationY = if (isDragging) draggingOffsetY else 0f
                                scaleX = if (isDragging) 1.02f else 1f
                                scaleY = if (isDragging) 1.02f else 1f
                            }
                            .then(
                                if (!isLandscape && filteredPlaylists.size > 1) {
                                    // Key hanya playlist.id — perubahan urutan tidak restart gesture
                                    Modifier.pointerInput(playlist.id) {
                                        detectDragGesturesAfterLongPress(
                                            onDragStart = {
                                                haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                                draggingPlaylistId = playlist.id
                                                draggingOffsetY = 0f
                                                lastDragSwappedIndex = -1
                                            },
                                            onDrag = { change, dragAmount ->
                                                change.consume()
                                                draggingOffsetY += dragAmount.y
                                                val visible = listState.layoutInfo.visibleItemsInfo
                                                val currentInfo = visible.firstOrNull { it.key == playlist.id }
                                                    ?: return@detectDragGesturesAfterLongPress
                                                if (currentInfo.index == lastDragSwappedIndex) {
                                                    return@detectDragGesturesAfterLongPress
                                                }
                                                lastDragSwappedIndex = -1
                                                val draggedCenter = currentInfo.offset + currentInfo.size / 2f + draggingOffsetY
                                                val visiblePos = visible.indexOf(currentInfo)
                                                val above = visible.getOrNull(visiblePos - 1)
                                                val below = visible.getOrNull(visiblePos + 1)
                                                if (above != null && draggedCenter < above.offset + above.size / 2f) {
                                                    if (moveVisiblePlaylist(playlist.id, -1) != null) {
                                                        // Snap offset ke selisih posisi baru agar item tidak melompat
                                                        draggingOffsetY += (currentInfo.offset - above.offset).toFloat()
                                                        lastDragSwappedIndex = currentInfo.index
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                } else if (below != null && draggedCenter > below.offset + below.size / 2f) {
                                                    if (moveVisiblePlaylist(playlist.id, +1) != null) {
                                                        draggingOffsetY -= (below.offset - currentInfo.offset).toFloat()
                                                        lastDragSwappedIndex = currentInfo.index
                                                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                                                    }
                                                }
                                                val viewportTop = listState.layoutInfo.viewportStartOffset.toFloat()
                                                val viewportBottom = listState.layoutInfo.viewportEndOffset.toFloat()
                                                val scrollDelta = when {
                                                    currentInfo.offset + draggingOffsetY < viewportTop + 72f -> -18f
                                                    currentInfo.offset + currentInfo.size + draggingOffsetY > viewportBottom - 72f -> 18f
                                                    else -> 0f
                                                }
                                                if (scrollDelta != 0f && edgeScrollJob?.isActive != true) {
                                                    edgeScrollJob = scope.launch {
                                                        listState.scrollBy(scrollDelta)
                                                        delay(16L)
                                                    }
                                                }
                                            },
                                            onDragEnd = {
                                                edgeScrollJob?.cancel()
                                                edgeScrollJob = null
                                                lastDragSwappedIndex = -1
                                                draggingPlaylistId = null
                                                draggingOffsetY = 0f
                                                commitPlaylistOrder()
                                            },
                                            onDragCancel = {
                                                // Batalkan drag: kembalikan urutan dari snapshot terbaru DB
                                                edgeScrollJob?.cancel()
                                                edgeScrollJob = null
                                                lastDragSwappedIndex = -1
                                                draggingPlaylistId = null
                                                draggingOffsetY = 0f
                                                reorderDirty = false
                                                pendingOrderedIds = null
                                                localPlaylists = latestPlaylists
                                            }
                                        )
                                    }
                                } else {
                                    Modifier
                                }
                            )

                        Box(modifier = cardWrapperModifier) {
                            val isCardProtected = PlaylistProtection.playlistKey(playlist)?.let { it in protectedKeys } == true
                            PlaylistCard(
                                playlist = playlist,
                                isProtected = isCardProtected,
                                isDragging = isDragging,
                                canReorder = filteredPlaylists.size > 1,
                                isTvReordering = isTvReordering,
                                canMoveUp = index > 0,
                                canMoveDown = index < filteredPlaylists.lastIndex,
                                onStartTvReorder = {
                                    tvReorderingId = playlist.id
                                    scope.launch { listState.animateScrollToItem(index) }
                                },
                                onFinishTvReorder = {
                                    tvReorderingId = null
                                    commitPlaylistOrder()
                                },
                                onMoveUp = currentMoveUp,
                                onMoveDown = currentMoveDown,
                                onDelete = { playlistToDelete = playlist },
                                onEdit = { playlistToEdit = playlist; showAddDialog = true },
                                onToggle = { scope.launch { dao.setActiveExclusive(playlist.id) } },
                                onOpen = { if (playlist.isActive) onPlaylistSelected(playlist.id) }
                            )
                        }
                    }
                }
            }
        }

        // FAB — bottom-left in portrait mode only
        if (!isLandscape) {
            var isFabFocused by remember { mutableStateOf(false) }
            val fabInteraction = remember { MutableInteractionSource() }
            val isFabPressed by fabInteraction.collectIsPressedAsState()
            val fabScale by animateFloatAsState(
                targetValue = when {
                    isFabPressed -> 0.86f
                    isAddTriggered -> 1.15f
                    else -> 1f
                },
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMedium
                ),
                label = "fabScale"
            )
            FloatingActionButton(
                onClick  = triggerAddPlaylist,
                interactionSource = fabInteraction,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(start = 20.dp, bottom = 20.dp)
                    .graphicsLayer {
                        scaleX = fabScale
                        scaleY = fabScale
                    }
                    .onFocusChanged { isFabFocused = it.isFocused || it.hasFocus }
                    .border(
                        width = if (isFabFocused) 3.5.dp else 0.dp,
                        color = if (isFabFocused) Color.White else Color.Transparent,
                        shape = CircleShape
                    ),
                containerColor = if (isFabFocused) Color(0xFF2563EB) else AccentBlue,
                contentColor   = Color.White,
                shape          = CircleShape,
            ) {
                Icon(
                    Icons.Filled.Add,
                    contentDescription = "Tambah playlist",
                    modifier = Modifier
                        .size(28.dp)
                        .graphicsLayer { rotationZ = addIconRotation }
                )
            }
        }
    }

    if (showAddChoiceDialog) {
        AddPlaylistChoiceDialog(
            onDismiss = { showAddChoiceDialog = false },
            onSelectManual = {
                showAddChoiceDialog = false
                playlistToEdit = null
                showAddDialog = true
            },
            onSelectWebServer = {
                showAddChoiceDialog = false
                showWebServerDialog = true
            }
        )
    }

    if (showWebServerDialog) {
        WebServerPlaylistDialog(
            context = context,
            existingPlaylists = playlists,
            onDismiss = { showWebServerDialog = false },
            onAddPlaylist = { newPlaylist ->
                scope.launch {
                    val shouldBeActive = playlists.isEmpty() || newPlaylist.isActive
                    val nextTopOrder = (playlists.minOfOrNull { it.sortOrder } ?: 0) - 1
                    val candidate = newPlaylist.copy(isActive = shouldBeActive, sortOrder = nextTopOrder)
                    if (shouldBeActive) {
                        dao.insertAndActivate(candidate)
                    } else {
                        dao.insert(candidate)
                    }
                }
            }
        )
    }

    if (showAddDialog) {
        // key() forces the dialog to fully remount — and reset all its remember state —
        // whenever the playlist being edited or incoming import request changes.
        key(playlistToEdit?.id, dialogImportRequest?.id) {
            AddPlaylistDialog(
                playlistToEdit = playlistToEdit,
                existingPlaylists = playlists,
                initialImportUri = dialogImportRequest?.uri,
                isSaving = isSaving,
                onDismiss = {
                    if (!isSaving) {
                        showAddDialog = false
                        playlistToEdit = null
                        isSaving = false
                        dialogImportRequest = null
                    }
                },
                onAdd     = { newPlaylist ->
                    if (isSaving) return@AddPlaylistDialog
                    isSaving = true

                    scope.launch {
                        try {
                            if (newPlaylist.id > 0L) {
                                // Mode edit: id sudah disematkan oleh dialog
                                dao.update(newPlaylist)
                            } else {
                                // Mode tambah baru
                                val shouldBeActive = playlists.isEmpty() || newPlaylist.isActive
                                val nextTopOrder = (playlists.minOfOrNull { it.sortOrder } ?: 0) - 1
                                val candidate = newPlaylist.copy(isActive = shouldBeActive, sortOrder = nextTopOrder)
                                if (shouldBeActive) {
                                    dao.insertAndActivate(candidate)
                                } else {
                                    dao.insert(candidate)
                                }
                            }
                            showAddDialog = false
                            playlistToEdit = null
                            dialogImportRequest = null
                        } catch (e: Exception) {
                            android.widget.Toast.makeText(
                                context,
                                "Gagal menyimpan: ${e.message}",
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                        } finally {
                            isSaving = false
                        }
                    }
                }
            )
        }
    }
}


private const val MAX_PLAYLIST_BYTES = 20L * 1024 * 1024

@Composable
private fun PlaylistCard(
    playlist: Playlist,
    isProtected: Boolean = false,
    isDragging: Boolean,
    canReorder: Boolean,
    isTvReordering: Boolean,
    canMoveUp: Boolean,
    canMoveDown: Boolean,
    onStartTvReorder: () -> Unit,
    onFinishTvReorder: () -> Unit,
    onMoveUp: () -> Unit,
    onMoveDown: () -> Unit,
    onDelete: () -> Unit,
    onEdit: () -> Unit,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    val wideNav = rememberIsWideNav()
    val reorderDoneFocusRequester = remember { FocusRequester() }

    LaunchedEffect(isTvReordering) {
        if (isTvReordering) {
            delay(40L)
            runCatching { reorderDoneFocusRequester.requestFocus() }
        }
    }

    val cardModifier = Modifier
        .fillMaxWidth()
        .clip(RoundedCornerShape(14.dp))
        .background(if (isDragging || isTvReordering) BgSurface else BgElevated)
        .border(
            width = if (isDragging || isTvReordering) 2.dp else 1.dp,
            color = when {
                isDragging || isTvReordering -> ElectricBlue
                playlist.isActive -> AccentBlue.copy(alpha = 0.35f)
                else -> DividerColor
            },
            shape = RoundedCornerShape(14.dp)
        )
        .then(
            // Parent and children were both D-pad targets. Spatial focus then chose between the
            // card and action buttons, skipping actions unpredictably. TV gets leaf targets only.
            if (wideNav) Modifier else Modifier
                .tvFocusRing(RoundedCornerShape(14.dp))
                .clickable(enabled = playlist.isActive && !isDragging) { onOpen() }
        )
        .padding(
            horizontal = if (wideNav) 14.dp else 12.dp,
            vertical = if (wideNav) 14.dp else 10.dp
        )

    Row(
        modifier = cardModifier,
        verticalAlignment = Alignment.CenterVertically
    ) {
        if (!wideNav && canReorder) {
            Icon(
                imageVector = Icons.Filled.DragIndicator,
                contentDescription = null,
                tint = if (isDragging) ElectricBlue else TextMuted.copy(alpha = 0.65f),
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
        }

        // Type badge
        Box(
            modifier = Modifier
                .size(if (wideNav) 44.dp else 38.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(AccentBlueFaint),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = when (playlist.type) {
                    PlaylistType.M3U_URL  -> Icons.Filled.Link
                    PlaylistType.M3U_FILE -> Icons.Filled.FolderOpen
                    PlaylistType.XTREAM   -> Icons.Filled.Tv
                },
                contentDescription = null,
                tint   = AccentBlue,
                modifier = Modifier.size(if (wideNav) 22.dp else 19.dp)
            )
        }

        Spacer(Modifier.width(12.dp))

        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text  = playlist.name,
                    style = MaterialTheme.typography.titleSmall.copy(color = TextPrimary, fontWeight = FontWeight.SemiBold),
                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false)
                )
                if (playlist.isActive) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = ColorSuccess.copy(alpha = 0.15f)
                    ) {
                        Text(com.dinsplayer.app.core.i18n.S.active, style = MaterialTheme.typography.labelSmall.copy(color = ColorSuccess), modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp))
                    }
                }
                if (isProtected) {
                    Spacer(Modifier.width(6.dp))
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = CinemaGold.copy(alpha = 0.16f)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Lock,
                                contentDescription = null,
                                tint = CinemaGold,
                                modifier = Modifier.size(11.dp)
                            )
                            Spacer(Modifier.width(3.dp))
                            Text(
                                text = "VVIP",
                                style = MaterialTheme.typography.labelSmall.copy(color = CinemaGold, fontWeight = FontWeight.Bold)
                            )
                        }
                    }
                }
            }
            if (wideNav || srcNotBlank(playlist)) {
                Spacer(Modifier.height(2.dp))
            }
            if (wideNav) {
                Text(
                    text = if (isTvReordering) com.dinsplayer.app.core.i18n.S.reorderHintTv else playlist.type.name,
                    style = MaterialTheme.typography.bodySmall.copy(
                        color = if (isTvReordering) ElectricBlue else TextSecondary
                    ),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            val rawSrc = playlist.source.ifBlank { playlist.serverUrl }
            val displaySrc = if (isProtected && rawSrc.isNotBlank()) "Sumber VVIP dilindungi" else rawSrc
            if (displaySrc.isNotBlank()) {
                Text(
                    text = if (!wideNav) "${playlist.type.name} - $displaySrc" else displaySrc,
                    style = MaterialTheme.typography.labelSmall.copy(color = TextMuted),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            } else if (!wideNav) {
                Text(
                    text = playlist.type.name,
                    style = MaterialTheme.typography.labelSmall.copy(color = TextSecondary)
                )
            }
        }

        if (wideNav) {
            if (isTvReordering) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.onPreviewKeyEvent { event ->
                        if (event.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                        when (event.key) {
                            Key.DirectionUp -> {
                                onMoveUp()
                                true
                            }
                            Key.DirectionDown -> {
                                onMoveDown()
                                true
                            }
                            Key.Back, Key.Escape -> {
                                onFinishTvReorder()
                                true
                            }
                            else -> false
                        }
                    }
                ) {
                    var upFocused by remember { mutableStateOf(false) }
                    LaunchedEffect(canMoveUp) {
                        if (!canMoveUp && upFocused) {
                            runCatching { reorderDoneFocusRequester.requestFocus() }
                        }
                    }
                    OutlinedButton(
                        onClick = onMoveUp,
                        enabled = canMoveUp,
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .onFocusChanged { upFocused = it.isFocused || it.hasFocus },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            if (upFocused) 2.5.dp else 1.dp,
                            if (upFocused) Color.White else DividerColor
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (upFocused) Color.White.copy(alpha = 0.15f) else Color.Transparent
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Filled.KeyboardArrowUp, contentDescription = null, modifier = Modifier.size(18.dp))
                    }

                    var downFocused by remember { mutableStateOf(false) }
                    LaunchedEffect(canMoveDown) {
                        if (!canMoveDown && downFocused) {
                            runCatching { reorderDoneFocusRequester.requestFocus() }
                        }
                    }
                    OutlinedButton(
                        onClick = onMoveDown,
                        enabled = canMoveDown,
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .onFocusChanged { downFocused = it.isFocused || it.hasFocus },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            if (downFocused) 2.5.dp else 1.dp,
                            if (downFocused) Color.White else DividerColor
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (downFocused) Color.White.copy(alpha = 0.15f) else Color.Transparent
                        ),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, modifier = Modifier.size(18.dp))
                    }

                    var doneFocused by remember { mutableStateOf(false) }
                    Button(
                        onClick = onFinishTvReorder,
                        modifier = Modifier
                            .heightIn(min = 44.dp)
                            .focusRequester(reorderDoneFocusRequester)
                            .onFocusChanged { doneFocused = it.isFocused || it.hasFocus }
                            .border(
                                width = if (doneFocused) 2.5.dp else 0.dp,
                                color = if (doneFocused) Color.White else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            ),
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentBlue),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(com.dinsplayer.app.core.i18n.S.save, fontWeight = FontWeight.SemiBold)
                    }
                }
            } else {
                // TV needs adjacent, labelled targets.
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (playlist.isActive) {
                        var isBukaFocused by remember { mutableStateOf(false) }
                        OutlinedButton(
                            onClick = onOpen,
                            modifier = Modifier.onFocusChanged { isBukaFocused = it.isFocused || it.hasFocus },
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                if (isBukaFocused) 2.5.dp else 1.dp,
                                if (isBukaFocused) Color.White else AccentBlue
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isBukaFocused) Color.White.copy(alpha = 0.15f) else Color.Transparent
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Icon(Icons.Filled.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(com.dinsplayer.app.core.i18n.S.open)
                        }
                    }
                    var isToggleFocused by remember { mutableStateOf(false) }
                    OutlinedButton(
                        onClick = onToggle,
                        modifier = Modifier.onFocusChanged { isToggleFocused = it.isFocused || it.hasFocus },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            if (isToggleFocused) 2.5.dp else 1.dp,
                            if (isToggleFocused) Color.White else if (playlist.isActive) AccentBlue else DividerColor,
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (isToggleFocused) Color.White.copy(alpha = 0.15f) else Color.Transparent
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(
                            if (playlist.isActive) Icons.Filled.CheckCircle else Icons.Filled.RadioButtonUnchecked,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (playlist.isActive) com.dinsplayer.app.core.i18n.S.active else com.dinsplayer.app.core.i18n.S.playlistActivate)
                    }
                    if (canReorder) {
                        var isReorderFocused by remember { mutableStateOf(false) }
                        OutlinedButton(
                            onClick = onStartTvReorder,
                            modifier = Modifier.onFocusChanged { isReorderFocused = it.isFocused || it.hasFocus },
                            shape = RoundedCornerShape(10.dp),
                            border = androidx.compose.foundation.BorderStroke(
                                if (isReorderFocused) 2.5.dp else 1.dp,
                                if (isReorderFocused) Color.White else DividerColor
                            ),
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = if (isReorderFocused) Color.White.copy(alpha = 0.15f) else Color.Transparent
                            ),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                        ) {
                            Icon(Icons.Filled.SwapVert, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(com.dinsplayer.app.core.i18n.S.reorderPlaylist)
                        }
                    }
                    var isEditFocused by remember { mutableStateOf(false) }
                    OutlinedButton(
                        onClick = onEdit,
                        modifier = Modifier.onFocusChanged { isEditFocused = it.isFocused || it.hasFocus },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            if (isEditFocused) 2.5.dp else 1.dp,
                            if (isEditFocused) Color.White else DividerColor
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            containerColor = if (isEditFocused) Color.White.copy(alpha = 0.15f) else Color.Transparent
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Filled.Edit, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(com.dinsplayer.app.core.i18n.S.edit)
                    }
                    var isDeleteFocused by remember { mutableStateOf(false) }
                    OutlinedButton(
                        onClick = onDelete,
                        modifier = Modifier.onFocusChanged { isDeleteFocused = it.isFocused || it.hasFocus },
                        shape = RoundedCornerShape(10.dp),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = ColorError,
                            containerColor = if (isDeleteFocused) ColorError.copy(alpha = 0.15f) else Color.Transparent
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            if (isDeleteFocused) 2.5.dp else 1.dp,
                            if (isDeleteFocused) Color.White else ColorError.copy(alpha = 0.6f)
                        ),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Icon(Icons.Filled.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(com.dinsplayer.app.core.i18n.S.delete)
                    }
                }
            }
        } else {
            var showOverflowMenu by remember { mutableStateOf(false) }
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onToggle, modifier = Modifier.size(44.dp)) {
                    Icon(
                        imageVector = if (playlist.isActive) Icons.Filled.ToggleOn else Icons.Filled.ToggleOff,
                        contentDescription = if (playlist.isActive) com.dinsplayer.app.core.i18n.S.active else com.dinsplayer.app.core.i18n.S.playlistActivate,
                        tint = if (playlist.isActive) AccentBlue else TextMuted,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Box {
                    val editMenuFocusRequester = remember { FocusRequester() }
                    LaunchedEffect(showOverflowMenu) {
                        if (showOverflowMenu) {
                            delay(50L)
                            runCatching { editMenuFocusRequester.requestFocus() }
                        }
                    }

                    IconButton(
                        onClick = { showOverflowMenu = true },
                        modifier = Modifier.size(44.dp).tvFocusRing(CircleShape)
                    ) {
                        Icon(
                            imageVector = Icons.Filled.MoreVert,
                            contentDescription = com.dinsplayer.app.core.i18n.S.moreOptions,
                            tint = TextSecondary,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showOverflowMenu,
                        onDismissRequest = { showOverflowMenu = false },
                        containerColor = BgDialog
                    ) {
                        var isEditFocused by remember { mutableStateOf(false) }
                        var isDeleteFocused by remember { mutableStateOf(false) }

                        DropdownMenuItem(
                            modifier = Modifier
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isEditFocused) AccentBlue.copy(alpha = 0.28f) else Color.Transparent)
                                .border(
                                    width = if (isEditFocused) 2.5.dp else 0.dp,
                                    color = if (isEditFocused) Color.White else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .focusRequester(editMenuFocusRequester)
                                .onFocusChanged { isEditFocused = it.isFocused || it.hasFocus },
                            text = {
                                Text(
                                    com.dinsplayer.app.core.i18n.S.edit,
                                    color = if (isEditFocused) Color.White else TextPrimary,
                                    fontWeight = if (isEditFocused) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Edit,
                                    contentDescription = null,
                                    tint = if (isEditFocused) Color.White else TextSecondary,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onEdit()
                            }
                        )
                        DropdownMenuItem(
                            modifier = Modifier
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isDeleteFocused) ColorError.copy(alpha = 0.22f) else Color.Transparent)
                                .border(
                                    width = if (isDeleteFocused) 2.5.dp else 0.dp,
                                    color = if (isDeleteFocused) Color.White else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .onFocusChanged { isDeleteFocused = it.isFocused || it.hasFocus },
                            text = {
                                Text(
                                    com.dinsplayer.app.core.i18n.S.delete,
                                    color = if (isDeleteFocused) Color.White else ColorError,
                                    fontWeight = if (isDeleteFocused) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Delete,
                                    contentDescription = null,
                                    tint = if (isDeleteFocused) Color.White else ColorError,
                                    modifier = Modifier.size(18.dp)
                                )
                            },
                            onClick = {
                                showOverflowMenu = false
                                onDelete()
                            }
                        )
                    }
                }
            }
        }
    }
}

private fun srcNotBlank(playlist: Playlist): Boolean =
    playlist.source.isNotBlank() || playlist.serverUrl.isNotBlank()

@Composable
private fun AddPlaylistDialog(
    playlistToEdit: Playlist?,
    existingPlaylists: List<Playlist>,
    initialImportUri: android.net.Uri? = null,
    isSaving: Boolean = false,
    onDismiss: () -> Unit,
    onAdd: (Playlist) -> Unit,
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var selectedType by remember { mutableIntStateOf(if (playlistToEdit?.type == PlaylistType.XTREAM) 1 else 0) }
    var name by remember { mutableStateOf(playlistToEdit?.name ?: "") }
    var urlOrRaw by remember { mutableStateOf(playlistToEdit?.source ?: "") }
    var username by remember { mutableStateOf(playlistToEdit?.username ?: "") }
    var password by remember { mutableStateOf(playlistToEdit?.password ?: "") }
    var serverUrl by remember { mutableStateOf(playlistToEdit?.serverUrl ?: "") }
    var showPassword by remember { mutableStateOf(false) }
    var customHeaders by remember { mutableStateOf(playlistToEdit?.customHeaders ?: "") }
    var showCustomHeaders by remember { mutableStateOf((playlistToEdit?.customHeaders ?: "").isNotBlank()) }

    val uaPresets = listOf("DinsPlayer/1.0 (Android; Linux; U; ExoPlayer) Chrome/129.0.0.0 Safari/537.36", "TiviMate/4.7.0", "VLC/3.0.18 LibVLC/3.0.18", "Mozilla/5.0 (Windows NT 10.0; Win64; x64)")
    val existingUa = playlistToEdit?.userAgent?.takeIf { it.isNotBlank() && it != "EMPTY_UA" }
    var selectedUaPreset by remember { mutableStateOf<String?>(existingUa?.takeIf { uaPresets.contains(it) }) }
    var customUaText by remember { mutableStateOf(existingUa?.takeIf { !uaPresets.contains(it) } ?: "") }
    var showCustomUa by remember { mutableStateOf(existingUa != null && !uaPresets.contains(existingUa)) }

    val currentUserAgent by remember {
        derivedStateOf {
            when {
                showCustomUa -> customUaText
                selectedUaPreset != null -> selectedUaPreset!!
                else -> ""
            }
        }
    }

    var isTesting by remember { mutableStateOf(false) }
    var testResult by remember { mutableStateOf<Boolean?>(null) }
    var testMessage by remember { mutableStateOf("") }
    var duplicateError by remember { mutableStateOf("") }
    val protectedKeysSnapshot by PlaylistProtection.protectedKeys.collectAsState()
    var isPremiumProtected by remember {
        mutableStateOf(playlistToEdit?.let { PlaylistProtection.isProtected(it) } == true)
    }
    LaunchedEffect(selectedType, urlOrRaw, serverUrl, username, currentUserAgent, protectedKeysSnapshot) {
        isPremiumProtected = UserAgents.isPremium(currentUserAgent) ||
            (selectedType == 0 && PlaylistProtection.isProtectedM3uUrl(urlOrRaw)) ||
            (selectedType == 1 && PlaylistProtection.isProtectedXtream(serverUrl, username))
    }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
    val clipboardManager = androidx.compose.ui.platform.LocalClipboardManager.current
    val scrollState = rememberScrollState()
    val isWideNav = rememberIsWideNav()
    val nameFocusRequester = remember { FocusRequester() }
    val urlFocusRequester = remember { FocusRequester() }
    val serverUrlFocusRequester = remember { FocusRequester() }
    val usernameFocusRequester = remember { FocusRequester() }

    fun readSampleUpTo64Kb(reader: java.io.Reader): String {
        val buf = CharArray(65_536)
        var total = 0
        while (total < buf.size) {
            val n = reader.read(buf, total, buf.size - total)
            if (n < 0) break
            total += n
        }
        return String(buf, 0, total)
    }

    fun importFromUri(uri: android.net.Uri?) {
        // A link shared from another app is a remote playlist, not a file to copy.
        if (uri != null && (uri.scheme.equals("http", ignoreCase = true) || uri.scheme.equals("https", ignoreCase = true))) {
            urlOrRaw = uri.toString()
            testResult = null
            duplicateError = ""
            if (name.isBlank()) name = uri.host?.removePrefix("www.").orEmpty()
            return
        }
        if (uri != null) {
            coroutineScope.launch(kotlinx.coroutines.Dispatchers.IO) {
                var createdDestFile: java.io.File? = null
                try {
                    val playlistsDir = java.io.File(context.filesDir, "playlists").apply { if (!exists()) mkdirs() }
                    var displayName: String? = null
                    try {
                        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                            val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                            if (cursor.moveToFirst() && nameIdx != -1) {
                                displayName = cursor.getString(nameIdx)
                            }
                        }
                    } catch (_: Exception) { }
                    if (displayName == null && uri.scheme.equals("file", ignoreCase = true)) {
                        displayName = uri.lastPathSegment
                    }

                    val rawBase = displayName?.substringBeforeLast(".")?.ifBlank { null } ?: "local_playlist"
                    val baseName = rawBase.replace(Regex("[^a-zA-Z0-9._-]"), "_").trimStart('.').ifBlank { "local_playlist" }
                    val rawExt = displayName?.substringAfterLast(".", "m3u") ?: "m3u"
                    val ext = rawExt.replace(Regex("[^a-zA-Z0-9_-]"), "").ifBlank { "m3u" }
                    val destFile = java.io.File(playlistsDir, "${baseName}_${System.currentTimeMillis()}.$ext")
                    if (destFile.canonicalFile.parentFile != playlistsDir.canonicalFile) {
                        throw java.io.IOException("Nama file tidak valid")
                    }
                    createdDestFile = destFile

                    val stream = context.contentResolver.openInputStream(uri)
                        ?: throw java.io.IOException("Gagal membuka file sumber")
                    stream.use { input ->
                        destFile.outputStream().use { output ->
                            // Anything can arrive as octet-stream, including a video. Cap the copy
                            // so a wrong file cannot fill internal storage.
                            val buffer = ByteArray(8 * 1024)
                            var total = 0L
                            while (true) {
                                val read = input.read(buffer)
                                if (read < 0) break
                                total += read
                                if (total > MAX_PLAYLIST_BYTES) {
                                    throw java.io.IOException("ukuran file melebihi 20 MB, ini bukan file playlist")
                                }
                                output.write(buffer, 0, read)
                            }
                        }
                    }

                    val sampleText = destFile.bufferedReader(Charsets.UTF_8).use { readSampleUpTo64Kb(it) }
                    val isM3u = com.dinsplayer.app.core.network.WebPlaylistExtractor.isPlaylistContent(sampleText) ||
                        sampleText.contains("#EXTM3U", ignoreCase = true) ||
                        sampleText.contains("#EXTINF:", ignoreCase = true)

                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        urlOrRaw = destFile.absolutePath
                        duplicateError = ""
                        if (name.isBlank() && displayName != null) {
                            name = displayName!!.substringBeforeLast(".").replace("_", " ").trim()
                        }
                        testResult = isM3u
                        testMessage = if (isM3u) {
                            "✅ File '${displayName ?: destFile.name}' berhasil dimuat (${destFile.length() / 1024} KB)"
                        } else {
                            "⚠️ File '${displayName ?: destFile.name}' dimuat (${destFile.length() / 1024} KB), tapi pastikan berisi format M3U"
                        }
                    }
                } catch (e: Exception) {
                    createdDestFile?.delete()
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Main) {
                        testResult = false
                        testMessage = "Gagal memproses file: ${e.message}"
                    }
                }
            }
        }
    }

    val filePickerLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.GetContent()
    ) { uri -> importFromUri(uri) }

    // A file opened from another app arrives here already chosen.
    LaunchedEffect(initialImportUri) { importFromUri(initialImportUri) }

    fun handlePaste() {
        clipboardManager.getText()?.text?.let {
            urlOrRaw = it
            testResult = null
            duplicateError = ""
        }
    }

    fun handleTest() {
        if (selectedType == 0 && urlOrRaw.isBlank()) {
            testResult = false
            testMessage = "Silakan masukkan URL atau file M3U terlebih dahulu"
            return
        }
        if (selectedType == 1 && (serverUrl.isBlank() || username.isBlank())) {
            testResult = false
            testMessage = "Silakan isi URL Server dan Username terlebih dahulu"
            return
        }
        
        isTesting = true
        testResult = null
        coroutineScope.launch {
            try {
                if (selectedType == 1) { // Xtream
                    val ua = currentUserAgent.takeIf { it.isNotBlank() && it != "EMPTY_UA" }
                    val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        PlaylistProtection.probeXtream(
                            serverUrl = serverUrl,
                            username = username,
                            password = password,
                            preferredUa = ua,
                            context = context,
                        )
                    }
                    isPremiumProtected = res.isPremiumOnly
                    testResult = res.ok
                    testMessage = res.message
                    isTesting = false
                    return@launch
                }
                
                // M3U logic: Local file, URI, or Raw Text
                val trimmedSource = urlOrRaw.trim()
                if (trimmedSource.startsWith("content://", ignoreCase = true) ||
                    trimmedSource.startsWith("file://", ignoreCase = true) ||
                    trimmedSource.startsWith("/")
                ) {
                    val testPair = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        try {
                            val sample = if (trimmedSource.startsWith("content://", ignoreCase = true)) {
                                val uri = android.net.Uri.parse(trimmedSource)
                                context.contentResolver.openInputStream(uri)?.use { stream ->
                                    stream.bufferedReader(Charsets.UTF_8).use { readSampleUpTo64Kb(it) }
                                } ?: ""
                            } else {
                                val localPath = if (trimmedSource.startsWith("file://", ignoreCase = true)) {
                                    android.net.Uri.parse(trimmedSource).path ?: trimmedSource.substring(7)
                                } else {
                                    trimmedSource
                                }
                                val file = java.io.File(localPath)
                                if (!file.exists()) return@withContext Pair(false, "File tidak ditemukan di perangkat")
                                file.bufferedReader(Charsets.UTF_8).use { readSampleUpTo64Kb(it) }
                            }
                            val isM3u = com.dinsplayer.app.core.network.WebPlaylistExtractor.isPlaylistContent(sample) ||
                                sample.contains("#EXTM3U", ignoreCase = true) ||
                                sample.contains("#EXTINF:", ignoreCase = true)
                            if (isM3u) {
                                Pair(true, "File M3U valid dan siap digunakan")
                            } else {
                                Pair(false, "Format file bukan M3U standard (#EXTM3U/#EXTINF tidak ditemukan)")
                            }
                        } catch (e: Exception) {
                            Pair(false, "Gagal membaca file: ${e.message?.take(60)}")
                        }
                    }
                    testResult = testPair.first
                    testMessage = testPair.second
                    isTesting = false
                    return@launch
                }
                if (!trimmedSource.startsWith("http://", ignoreCase = true) &&
                    !trimmedSource.startsWith("https://", ignoreCase = true)
                ) {
                    val isM3u = com.dinsplayer.app.core.network.WebPlaylistExtractor.isPlaylistContent(trimmedSource) ||
                        trimmedSource.contains("#EXTM3U", ignoreCase = true) ||
                        trimmedSource.contains("#EXTINF:", ignoreCase = true)
                    testResult = isM3u
                    testMessage = if (isM3u) "Isi raw M3U valid" else "Format raw M3U tidak valid"
                    isTesting = false
                    return@launch
                }
                val ua = currentUserAgent.takeIf { it.isNotBlank() && it != "EMPTY_UA" }
                val res = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    PlaylistProtection.probeM3uUrl(
                        url = trimmedSource,
                        preferredUa = ua,
                        context = context,
                    )
                }
                isPremiumProtected = res.isPremiumOnly
                testResult = res.ok
                testMessage = res.message
            } catch (e: Exception) {
                testResult = false
                testMessage = "❌ Error: ${e.message?.take(60)}"
            } finally {
                isTesting = false
            }
        }
    }

    var isDownloading by remember { mutableStateOf(false) }
    var downloadStatus by remember { mutableStateOf("") }
    var downloadResult by remember { mutableStateOf<Boolean?>(null) }
    var downloadResultMessage by remember { mutableStateOf("") }

    LaunchedEffect(urlOrRaw, name, selectedType) {
        if (!isDownloading) {
            downloadResult = null
            downloadResultMessage = ""
        }
    }

    fun handleDownloadToDevice() {
        if (isDownloading || isSaving) return
        if (name.isBlank() || urlOrRaw.isBlank()) {
            android.widget.Toast.makeText(context, "Nama dan Link/Isi M3U wajib diisi!", android.widget.Toast.LENGTH_SHORT).show()
            return
        }
        if (isPremiumProtected || UserAgents.isPremium(currentUserAgent)) {
            isPremiumProtected = true
            downloadResult = false
            downloadResultMessage = PlaylistProtection.BLOCKED_DOWNLOAD_MESSAGE
            android.widget.Toast.makeText(context, PlaylistProtection.BLOCKED_DOWNLOAD_MESSAGE, android.widget.Toast.LENGTH_LONG).show()
            return
        }
        downloadResult = null
        downloadResultMessage = ""
        isDownloading = true
        coroutineScope.launch {
            try {
                val trimmedSource = urlOrRaw.trim()
                val isUrl = trimmedSource.startsWith("http://", ignoreCase = true) ||
                    trimmedSource.startsWith("https://", ignoreCase = true)
                downloadStatus = if (isUrl) "Mengunduh playlist..." else "Membaca isi playlist..."
                val contentToSave = if (isUrl) {
                    val downloadRes = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        PlaylistProtection.fetchM3uForDeviceDownload(
                            url = trimmedSource,
                            preferredUa = currentUserAgent,
                            context = context,
                        )
                    }
                    when (downloadRes) {
                        is PlaylistProtection.SafeDownloadResult.Allowed -> downloadRes.content
                        is PlaylistProtection.SafeDownloadResult.BlockedPremiumOnly -> {
                            isPremiumProtected = true
                            downloadResult = false
                            downloadResultMessage = PlaylistProtection.BLOCKED_DOWNLOAD_MESSAGE
                            android.widget.Toast.makeText(
                                context,
                                PlaylistProtection.BLOCKED_DOWNLOAD_MESSAGE,
                                android.widget.Toast.LENGTH_LONG,
                            ).show()
                            return@launch
                        }
                        is PlaylistProtection.SafeDownloadResult.Failed -> throw Exception(downloadRes.reason)
                    }
                } else if (trimmedSource.startsWith("/") ||
                    trimmedSource.startsWith("file://", ignoreCase = true) ||
                    trimmedSource.startsWith("content://", ignoreCase = true)
                ) {
                    kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                        val stream = if (trimmedSource.startsWith("content://", ignoreCase = true)) {
                            context.contentResolver.openInputStream(android.net.Uri.parse(trimmedSource))
                                ?: throw Exception("Gagal membaca isi file lokal")
                        } else {
                            val localPath = if (trimmedSource.startsWith("file://", ignoreCase = true)) {
                                android.net.Uri.parse(trimmedSource).path ?: trimmedSource.substring(7)
                            } else {
                                trimmedSource
                            }
                            java.io.File(localPath).inputStream()
                        }
                        com.dinsplayer.app.core.network.LimitedInputStream(
                            stream,
                            com.dinsplayer.app.core.network.BoundedIo.MAX_PLAYLIST_BYTES,
                        ).bufferedReader(Charsets.UTF_8).use { it.readText() }
                    }
                } else {
                    trimmedSource
                }

                downloadStatus = "Menyimpan file M3U ke perangkat..."
                val savedPath = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    PlaylistDownloads.saveM3u(context, name, contentToSave)
                }

                downloadResult = true
                downloadResultMessage = "Berhasil disimpan di $savedPath"
                android.widget.Toast.makeText(context, "Berhasil disimpan di $savedPath", android.widget.Toast.LENGTH_LONG).show()
            } catch (e: Exception) {
                downloadResult = false
                downloadResultMessage = "Gagal menyimpan: ${e.message}"
                android.widget.Toast.makeText(context, "Gagal menyimpan: ${e.message}", android.widget.Toast.LENGTH_LONG).show()
            } finally {
                isDownloading = false
                downloadStatus = ""
            }
        }
    }

    val firstFocusRequester = remember { FocusRequester() }

    LaunchedEffect(Unit) {
        for (delayMs in listOf(50L, 150L, 300L)) {
            delay(delayMs)
            try {
                firstFocusRequester.requestFocus()
                break
            } catch (_: Exception) {}
        }
    }

    var dialogEntered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) {
        dialogEntered = true
    }
    val dialogScale by animateFloatAsState(
        targetValue = if (dialogEntered) 1f else 0.88f,
        animationSpec = spring(
            dampingRatio = 0.78f,
            stiffness = Spring.StiffnessMedium
        ),
        label = "dialogScale"
    )
    val dialogAlpha by animateFloatAsState(
        targetValue = if (dialogEntered) 1f else 0f,
        animationSpec = tween(durationMillis = 180, easing = LinearOutSlowInEasing),
        label = "dialogAlpha"
    )
    val dialogTranslateY by animateFloatAsState(
        targetValue = if (dialogEntered) 0f else 24f,
        animationSpec = tween(durationMillis = 200, easing = FastOutSlowInEasing),
        label = "dialogTranslateY"
    )

    val isBusy = isDownloading || isSaving

    // decorFitsSystemWindows = false: the dialog owns a separate window, so the activity's
    // adjustResize never reaches it. With decor fitting on, WindowInsets.ime reads 0 inside the
    // dialog and imePadding does nothing; the keyboard then covers the Simpan/Batal row.
    Dialog(
        onDismissRequest = { if (!isBusy) onDismiss() },
        properties = androidx.compose.ui.window.DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
            dismissOnBackPress = !isBusy,
            dismissOnClickOutside = !isBusy,
        ),
    ) {
        Surface(
            shape = RoundedCornerShape(20.dp),
            color = BgDialog,
            modifier = Modifier
                .fillMaxWidth(0.9f)
                .padding(vertical = 16.dp)
                // decorFitsSystemWindows = false hands the insets to us, and safeDrawing carries
                // ime, nav bar, status bar, and cutout in one. The keyboard shrinks the viewport
                // instead of covering the buttons.
                .windowInsetsPadding(WindowInsets.safeDrawing)
                .graphicsLayer {
                    scaleX = dialogScale
                    scaleY = dialogScale
                    alpha = dialogAlpha
                    translationY = dialogTranslateY
                }
        ) {
            // Xtream mode stacks three fields, the UA block, and the test result: taller than a
            // 640dp screen, and taller still with the keyboard up. LiveTV/player use the same shape.
            // The column must scroll or the bottom is simply cut off.
            Column(
                modifier = Modifier
                    .verticalScroll(scrollState)
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                Text(
                    if (playlistToEdit != null) "Edit Playlist" else "Tambah Playlist", 
                    style = MaterialTheme.typography.titleMedium.copy(color = TextPrimary, fontWeight = FontWeight.Bold)
                )

                // Mode Toggle
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color.White.copy(alpha = 0.06f), RoundedCornerShape(12.dp))
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp)
                ) {
                    listOf("URL / M3U", "Xtream Codes").forEachIndexed { index, label ->
                        val modeColor = AccentBlue
                        var isToggleFocused by remember { mutableStateOf(false) }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .then(if (index == 0) Modifier.focusRequester(firstFocusRequester) else Modifier)
                                .onFocusChanged { isToggleFocused = it.isFocused || it.hasFocus }
                                .border(
                                    width = if (isToggleFocused) 2.5.dp else 1.dp,
                                    color = if (isToggleFocused) Color.White else if (selectedType == index) modeColor else Color.Transparent,
                                    shape = RoundedCornerShape(9.dp)
                                )
                                .clip(RoundedCornerShape(9.dp))
                                .background(
                                    if (isToggleFocused) Color.White.copy(alpha = 0.22f)
                                    else if (selectedType == index) modeColor.copy(alpha = 0.2f)
                                    else Color.Transparent
                                )
                                .clickable { selectedType = index; duplicateError = "" }
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Icon(
                                    if (index == 0) Icons.AutoMirrored.Filled.List else Icons.Default.Tv,
                                    contentDescription = null,
                                    tint = if (isToggleFocused) Color.White else if (selectedType == index) modeColor else Color.White.copy(alpha = 0.4f),
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    label,
                                    color = if (isToggleFocused) Color.White else if (selectedType == index) modeColor else Color.White.copy(alpha = 0.4f),
                                    fontSize = 13.sp,
                                    fontWeight = if (selectedType == index || isToggleFocused) FontWeight.SemiBold else FontWeight.Normal
                                )
                            }
                        }
                    }
                }

                SlimTextField(
                    value = name, onValueChange = { name = it; duplicateError = "" },
                    placeholder = "Nama Alias",
                    isError = duplicateError.isNotBlank() && name.isBlank(),
                    modifier = Modifier.focusRequester(nameFocusRequester),
                    keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Next)
                )

                if (selectedType == 0) {
                    SlimTextField(
                        value = urlOrRaw, onValueChange = { urlOrRaw = it; testResult = null; duplicateError = "" },
                        placeholder = "URL atau Isi Raw M3U",
                        isError = duplicateError.isNotBlank() && urlOrRaw.isBlank(),
                        modifier = Modifier.focusRequester(urlFocusRequester),
                        minLines = 1, maxLines = 3,
                        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { focusManager.clearFocus() }),
                        trailingIcon = {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                IconButton(onClick = { filePickerLauncher.launch("*/*") }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.Folder, contentDescription = "Pilih File", tint = AccentBlue, modifier = Modifier.size(16.dp))
                                }
                                Spacer(modifier = Modifier.width(4.dp))
                                IconButton(onClick = { handlePaste() }, modifier = Modifier.size(24.dp)) {
                                    Icon(Icons.Default.Edit, contentDescription = "Paste", tint = AccentBlue, modifier = Modifier.size(16.dp))
                                }
                            }
                        }
                    )
                } else {
                    SlimTextField(
                        value = serverUrl, onValueChange = { serverUrl = it; testResult = null; duplicateError = "" },
                        placeholder = "URL Server Xtream (contoh: http://domain.com:8080)",
                        isError = duplicateError.isNotBlank() && (serverUrl.isBlank() || !serverUrl.startsWith("http")),
                        modifier = Modifier.focusRequester(serverUrlFocusRequester),
                        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Next)
                    )
                    SlimTextField(
                        value = username, onValueChange = { username = it; testResult = null; duplicateError = "" },
                        placeholder = "Username",
                        isError = duplicateError.isNotBlank() && username.isBlank(),
                        modifier = Modifier.focusRequester(usernameFocusRequester),
                        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Next)
                    )
                    SlimTextField(
                        value = password, onValueChange = { password = it; testResult = null },
                        placeholder = "Password",
                        isPassword = true, showPassword = showPassword,
                        onTogglePassword = { showPassword = !showPassword },
                        keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { focusManager.clearFocus() })
                    )
                }

                // Pesan validasi / duplikat inline
                if (duplicateError.isNotBlank()) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(ColorError.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            Icons.Default.Warning,
                            contentDescription = null,
                            tint = ColorError,
                            modifier = Modifier.size(16.dp)
                        )
                        Text(
                            duplicateError,
                            color = ColorError,
                            fontSize = 12.sp,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }

                UaSelector(
                    presets = uaPresets, selectedPreset = selectedUaPreset, showCustom = showCustomUa,
                    customText = customUaText, accentColor = AccentBlue,
                    onPresetSelected = { selectedUaPreset = it; showCustomUa = false },
                    onCustomSelected = { selectedUaPreset = null; showCustomUa = true },
                    onDefaultSelected = { selectedUaPreset = null; showCustomUa = false },
                    onCustomTextChange = { customUaText = it }, focusManager = focusManager
                )

                // Custom Headers accordion
                var isHeadersHeaderFocused by remember { mutableStateOf(false) }
                androidx.compose.material3.Surface(
                    color = Color.White.copy(alpha = 0.06f),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .defaultMinSize(minHeight = 46.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(
                                    if (isHeadersHeaderFocused) Color.White.copy(alpha = 0.20f)
                                    else Color.Transparent
                                )
                                .border(
                                    width = if (isHeadersHeaderFocused) 2.5.dp else 1.dp,
                                    color = if (isHeadersHeaderFocused) Color.White else Color.White.copy(alpha = 0.14f),
                                    shape = RoundedCornerShape(12.dp)
                                )
                                .onFocusChanged { isHeadersHeaderFocused = it.isFocused || it.hasFocus }
                                .clickable { showCustomHeaders = !showCustomHeaders }
                                .padding(horizontal = 14.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                Icon(
                                    Icons.Default.Code,
                                    contentDescription = null,
                                    tint = when {
                                        isHeadersHeaderFocused -> Color.White
                                        customHeaders.isNotBlank() -> AccentBlue
                                        else -> TextSecondary
                                    },
                                    modifier = Modifier.size(16.dp)
                                )
                                Text(
                                    "Custom Headers",
                                    color = when {
                                        isHeadersHeaderFocused -> Color.White
                                        customHeaders.isNotBlank() -> AccentBlue
                                        else -> TextSecondary
                                    },
                                    fontSize = 13.sp,
                                    fontWeight = if (isHeadersHeaderFocused) FontWeight.SemiBold else FontWeight.Normal,
                                )
                                if (customHeaders.isNotBlank()) {
                                    val lineCount = customHeaders.lines().count { it.contains(":") }
                                    androidx.compose.material3.Badge(
                                        containerColor = AccentBlue.copy(alpha = 0.2f)
                                    ) {
                                        Text("$lineCount", color = AccentBlue, fontSize = 10.sp)
                                    }
                                }
                            }
                            Icon(
                                if (showCustomHeaders) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                                contentDescription = null,
                                tint = if (isHeadersHeaderFocused) Color.White else TextSecondary,
                                modifier = Modifier.size(18.dp)
                            )
                        }

                        androidx.compose.animation.AnimatedVisibility(
                            visible = showCustomHeaders,
                            enter = androidx.compose.animation.expandVertically(),
                            exit = androidx.compose.animation.shrinkVertically()
                        ) {
                            Column(modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 8.dp, bottom = 14.dp)) {
                                Text(
                                    "Satu header per baris, format: Nama: Nilai",
                                    color = TextSecondary,
                                    fontSize = 11.sp,
                                    modifier = Modifier.padding(bottom = 8.dp)
                                )
                                var isHeadersFieldFocused by remember { mutableStateOf(false) }
                                DpadTextInputGuard { isEditing, readOnly, interactionSource, guardModifier, _ ->
                                    val isFieldActive = isHeadersFieldFocused || isEditing
                                    Box(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .border(
                                                width = if (isFieldActive) 2.5.dp else 0.dp,
                                                color = if (isFieldActive) Color.White else Color.Transparent,
                                                shape = RoundedCornerShape(10.dp)
                                            )
                                    ) {
                                        androidx.compose.material3.OutlinedTextField(
                                            value = customHeaders,
                                            onValueChange = { customHeaders = it },
                                            readOnly = readOnly,
                                            interactionSource = interactionSource,
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(110.dp)
                                                .onFocusChanged { isHeadersFieldFocused = it.isFocused || it.hasFocus }
                                                .then(guardModifier),
                                            placeholder = {
                                                Text(
                                                    "X-Forwarded-For: 1.2.3.4\nReferer: https://site.com\nAuthorization: Bearer token",
                                                    style = androidx.compose.ui.text.TextStyle(
                                                        color = TextSecondary.copy(alpha = 0.5f),
                                                        fontSize = 11.sp
                                                    )
                                                )
                                            },
                                            textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 12.sp),
                                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                                focusedBorderColor = Color.White,
                                                unfocusedBorderColor = if (isFieldActive) Color.White else Color.White.copy(alpha = 0.20f),
                                                cursorColor = AccentBlue,
                                                focusedTextColor = Color.White,
                                                unfocusedTextColor = Color.White,
                                                unfocusedContainerColor = if (isFieldActive) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f),
                                                focusedContainerColor = Color.White.copy(alpha = 0.18f),
                                            ),
                                            shape = RoundedCornerShape(10.dp)
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(modifier = Modifier.fillMaxWidth()) {
                    var isTestFocused by remember { mutableStateOf(false) }
                    OutlinedButton(
                        onClick = { handleTest() },
                        enabled = !isTesting,
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (isTestFocused) Color.White else AccentBlue,
                            containerColor = if (isTestFocused) AccentBlue.copy(alpha = 0.25f) else Color.Transparent
                        ),
                        border = androidx.compose.foundation.BorderStroke(
                            if (isTestFocused) 2.5.dp else 1.dp,
                            if (isTestFocused) Color.White else AccentBlue
                        ),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier
                            .weight(1f)
                            .tvFocusRing(
                                shape = RoundedCornerShape(12.dp),
                                color = Color.White,
                                width = 2.5.dp,
                                scaleOnFocus = 1.03f
                            )
                            .onFocusChanged { isTestFocused = it.isFocused || it.hasFocus }
                    ) {
                        if (isTesting) {
                            CircularProgressIndicator(color = AccentBlue, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(8.dp)); Text(com.dinsplayer.app.core.i18n.S.checking)
                        } else {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp)); Text(if (selectedType == 0) "Test URL" else "Test Akun")
                        }
                    }
                }

                if (testResult != null) {
                    val isProtectedSuccess = testResult == true && isPremiumProtected
                    val bannerFill = when {
                        isProtectedSuccess -> CinemaGold.copy(alpha = 0.12f)
                        testResult == true -> AccentBlue.copy(alpha = 0.10f)
                        else -> ColorError.copy(alpha = 0.10f)
                    }
                    val bannerBorder = when {
                        isProtectedSuccess -> CinemaGold.copy(alpha = 0.40f)
                        testResult == true -> AccentBlue.copy(alpha = 0.40f)
                        else -> ColorError.copy(alpha = 0.40f)
                    }
                    val bannerTint = when {
                        isProtectedSuccess -> CinemaGold
                        testResult == true -> AccentBlue
                        else -> ColorError
                    }
                    val bannerIcon = when {
                        isProtectedSuccess -> Icons.Filled.Lock
                        testResult == true -> Icons.Default.CheckCircle
                        else -> Icons.Default.Warning
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(bannerFill)
                            .border(1.dp, bannerBorder, RoundedCornerShape(10.dp))
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            bannerIcon,
                            contentDescription = null,
                            tint = bannerTint,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Text(
                            text = testMessage,
                            color = bannerTint,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                        )
                    }
                }
                
                if (selectedType == 0 && playlistToEdit == null) {
                    if (isPremiumProtected) {
                        if (testResult != true) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(CinemaGold.copy(alpha = 0.12f))
                                    .border(1.dp, CinemaGold.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                                    .padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Icon(
                                    Icons.Filled.Lock,
                                    contentDescription = null,
                                    tint = CinemaGold,
                                    modifier = Modifier.size(18.dp),
                                )
                                Spacer(Modifier.width(10.dp))
                                Text(
                                    text = PlaylistProtection.BLOCKED_DOWNLOAD_MESSAGE,
                                    color = CinemaGold,
                                    fontSize = 12.sp,
                                    lineHeight = 17.sp,
                                )
                            }
                        }
                    } else {
                        var isDownloadFocused by remember { mutableStateOf(false) }
                        OutlinedButton(
                            onClick = { handleDownloadToDevice() },
                            enabled = !isBusy,
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = if (isDownloadFocused) Color.White else AccentBlue,
                                containerColor = if (isDownloadFocused) Color.White.copy(alpha = 0.15f) else Color.Transparent,
                                disabledContentColor = AccentBlue.copy(alpha = 0.75f),
                            ),
                            border = androidx.compose.foundation.BorderStroke(
                                if (isDownloadFocused) 2.5.dp else 1.dp,
                                if (isDownloadFocused) Color.White else AccentBlue
                            ),
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .onFocusChanged { isDownloadFocused = it.isFocused || it.hasFocus }
                        ) {
                            if (isDownloading) {
                                CircularProgressIndicator(
                                    color = if (isDownloadFocused) Color.White else AccentBlue,
                                    strokeWidth = 2.dp,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = downloadStatus.ifBlank { "Mengunduh..." },
                                    fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            } else {
                                Icon(Icons.Default.Download, contentDescription = null, modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(com.dinsplayer.app.core.i18n.S.downloadM3u, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                        }
                        AnimatedVisibility(visible = isDownloading || downloadResult != null) {
                            Column(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(top = 8.dp),
                            ) {
                                if (isDownloading) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(AccentBlue.copy(alpha = 0.08f))
                                            .border(1.dp, AccentBlue.copy(alpha = 0.30f), RoundedCornerShape(10.dp))
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                    ) {
                                        Text(
                                            text = downloadStatus.ifBlank { "Mengunduh..." },
                                            color = AccentBlue,
                                            fontSize = 12.sp,
                                            fontWeight = FontWeight.Medium,
                                        )
                                        Spacer(Modifier.height(6.dp))
                                        LinearProgressIndicator(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .height(4.dp)
                                                .clip(RoundedCornerShape(2.dp)),
                                            color = AccentBlue,
                                            trackColor = AccentBlue.copy(alpha = 0.20f),
                                        )
                                    }
                                } else if (downloadResult != null) {
                                    val isOk = downloadResult == true
                                    val resTint = if (isOk) AccentBlue else ColorError
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(10.dp))
                                            .background(resTint.copy(alpha = 0.10f))
                                            .border(1.dp, resTint.copy(alpha = 0.40f), RoundedCornerShape(10.dp))
                                            .padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Icon(
                                            imageVector = if (isOk) Icons.Default.CheckCircle else Icons.Default.Warning,
                                            contentDescription = null,
                                            tint = resTint,
                                            modifier = Modifier.size(18.dp),
                                        )
                                        Spacer(Modifier.width(10.dp))
                                        Text(
                                            text = downloadResultMessage,
                                            color = resTint,
                                            fontSize = 12.sp,
                                            lineHeight = 17.sp,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                    var isBatalFocused by remember { mutableStateOf(false) }
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isBusy,
                        modifier = Modifier
                            .weight(1f)
                            .tvFocusRing(RoundedCornerShape(10.dp))
                            .onFocusChanged { isBatalFocused = it.isFocused || it.hasFocus },
                        shape = RoundedCornerShape(10.dp),
                        border = androidx.compose.foundation.BorderStroke(
                            if (isBatalFocused) 2.5.dp else 1.dp,
                            if (isBatalFocused) Color.White else DividerColor
                        ),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = if (isBatalFocused) Color.White else TextSecondary,
                            containerColor = if (isBatalFocused) Color.White.copy(alpha = 0.15f) else Color.Transparent
                        )
                    ) { Text(com.dinsplayer.app.core.i18n.S.cancel) }

                    var isSaveFocused by remember { mutableStateOf(false) }
                    Button(
                        enabled = !isBusy,
                        onClick = {
                            val trimmedServer = serverUrl.trim()
                            val trimmedSourceInput = urlOrRaw.trim()
                            val isXtreamHttp = trimmedServer.startsWith("http://", ignoreCase = true) ||
                                trimmedServer.startsWith("https://", ignoreCase = true)
                            val sourceValid = when (selectedType) {
                                0 -> trimmedSourceInput.isNotBlank()
                                1 -> isXtreamHttp && username.isNotBlank()
                                else -> false
                            }
                            if (name.isBlank() || !sourceValid) {
                                val missing = buildList {
                                    if (name.isBlank()) add("Nama Alias")
                                    if (selectedType == 0) {
                                        if (trimmedSourceInput.isBlank()) add("URL atau Isi Raw M3U")
                                    } else {
                                        if (trimmedServer.isBlank()) add("URL Server Xtream")
                                        else if (!isXtreamHttp) add("URL Server Xtream (harus diawali http:// atau https://)")
                                        if (username.isBlank()) add("Username")
                                    }
                                }
                                duplicateError = "Lengkapi dulu data yang wajib diisi: ${missing.joinToString(", ")}."
                                keyboardController?.hide()
                                coroutineScope.launch { scrollState.animateScrollTo(0) }
                                if (isWideNav) {
                                    val firstMissingRequester = when {
                                        name.isBlank() -> nameFocusRequester
                                        selectedType == 0 && trimmedSourceInput.isBlank() -> urlFocusRequester
                                        selectedType == 1 && (trimmedServer.isBlank() || !isXtreamHttp) -> serverUrlFocusRequester
                                        selectedType == 1 && username.isBlank() -> usernameFocusRequester
                                        else -> null
                                    }
                                    firstMissingRequester?.let { req -> runCatching { req.requestFocus() } }
                                } else {
                                    focusManager.clearFocus()
                                }
                                return@Button
                            }
                            if (name.isNotBlank() && sourceValid) {
                                val trimmedSource = trimmedSourceInput
                                // Normalisasi URL sebelum bandingkan (lowercase, tanpa trailing slash)
                                fun String.normalizeUrl() = this.trim().trimEnd('/').lowercase()
                                val normalizedSource = trimmedSource.normalizeUrl()
                                val normalizedServer = trimmedServer.trimEnd('/').normalizeUrl()
                                val normalizedUser = username.trim()

                                val duplicate = existingPlaylists.find { p ->
                                    p.id != (playlistToEdit?.id ?: 0L) &&
                                    (
                                        (selectedType == 0 && p.source.normalizeUrl() == normalizedSource) ||
                                        (selectedType == 1 && p.serverUrl.normalizeUrl() == normalizedServer && p.username.trim() == normalizedUser)
                                    )
                                }

                                if (duplicate != null) {
                                    duplicateError = "Sumber ini sudah digunakan oleh playlist \"${duplicate.name}\". Hapus atau edit playlist tersebut terlebih dahulu."
                                    return@Button
                                }

                                // Tentukan tipe berdasarkan isi source, bukan prefix "http":
                                // - Path file absolut (dari file picker) → dimulai "/" → M3U_FILE
                                // - URL → dimulai "http" → M3U_URL
                                // - Raw M3U paste (dimulai "#EXTM3U") → M3U_URL agar M3uParser
                                //   membacanya via branch contains("#EXTM3U"), bukan mencoba
                                //   membuka sebagai path file.
                                val t = if (selectedType == 1) PlaylistType.XTREAM else PlaylistType.M3U_URL
                                val finalType = when {
                                    t == PlaylistType.XTREAM -> t
                                    trimmedSource.startsWith("/") || trimmedSource.startsWith("file://") -> PlaylistType.M3U_FILE
                                    else -> PlaylistType.M3U_URL
                                }
                                val rawFinalUa = currentUserAgent.trim().takeIf { it.isNotBlank() } ?: ""
                                val finalUa = if (UserAgents.isPremium(rawFinalUa)) "" else rawFinalUa
                                val isXtream = finalType == PlaylistType.XTREAM
                                val savedPlaylist = Playlist(
                                    id            = playlistToEdit?.id ?: 0L,
                                    name          = name.trim(),
                                    type          = finalType,
                                    source        = if (isXtream) "" else trimmedSource,
                                    username      = if (isXtream) username.trim() else "",
                                    password      = if (isXtream) password else "",
                                    serverUrl     = if (isXtream) serverUrl.trim().trimEnd('/') else "",
                                    userAgent     = finalUa,
                                    customHeaders = customHeaders.trim(),
                                    channelCount  = playlistToEdit?.channelCount ?: 0,
                                    vodCount      = playlistToEdit?.vodCount ?: 0,
                                    lastRefreshed = playlistToEdit?.lastRefreshed ?: 0L,
                                    isActive      = playlistToEdit?.isActive ?: true,
                                    addedAt       = playlistToEdit?.addedAt ?: System.currentTimeMillis(),
                                    sortOrder     = playlistToEdit?.sortOrder ?: 0
                                )
                                if (isPremiumProtected || UserAgents.isPremium(rawFinalUa)) {
                                    PlaylistProtection.markProtected(context, savedPlaylist)
                                }
                                onAdd(savedPlaylist)
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .onFocusChanged { isSaveFocused = it.isFocused || it.hasFocus }
                            .border(
                                width = if (isSaveFocused) 2.5.dp else 0.dp,
                                color = if (isSaveFocused) Color.White else Color.Transparent,
                                shape = RoundedCornerShape(10.dp)
                            ),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = if (isSaveFocused) Color(0xFF3B82F6) else AccentBlue
                        ),
                        shape = RoundedCornerShape(10.dp),
                    ) {
                        if (isSaving) {
                            CircularProgressIndicator(
                                color = Color.White,
                                strokeWidth = 2.dp,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("Menyimpan...")
                        } else {
                            Text(if (playlistToEdit != null) com.dinsplayer.app.core.i18n.S.save else com.dinsplayer.app.core.i18n.S.add)
                        }
                    }
                }
            }
        }
    }
}

@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
fun SlimTextField(
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    isPassword: Boolean = false,
    showPassword: Boolean = false,
    onTogglePassword: () -> Unit = {},
    minLines: Int = 1,
    maxLines: Int = 1,
    isError: Boolean = false,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: androidx.compose.foundation.text.KeyboardActions = androidx.compose.foundation.text.KeyboardActions.Default,
    trailingIcon: (@Composable () -> Unit)? = null,
    modifier: Modifier = Modifier
) {
    var isFocused by remember { mutableStateOf(false) }
    val focusManager = LocalFocusManager.current
    val bringIntoViewRequester = remember { BringIntoViewRequester() }

    DpadTextInputGuard { isEditing, readOnly, interactionSource, guardModifier, finishEditing ->
        LaunchedEffect(isEditing) {
            if (isEditing) {
                delay(150L)
                runCatching { bringIntoViewRequester.bringIntoView() }
            }
        }

        val combinedKeyboardActions = androidx.compose.foundation.text.KeyboardActions(
            onDone = {
                finishEditing()
                keyboardActions.onDone?.invoke(this) ?: focusManager.clearFocus()
            },
            onNext = {
                keyboardActions.onNext?.invoke(this) ?: focusManager.moveFocus(FocusDirection.Down)
            }
        )

        Row(
            modifier = modifier
                .fillMaxWidth()
                .bringIntoViewRequester(bringIntoViewRequester)
                .border(
                    width = if (isFocused || isEditing) 2.5.dp else if (isError) 1.5.dp else 1.dp,
                    color = when {
                        isFocused || isEditing -> Color.White
                        isError -> ColorError
                        else -> Color.White.copy(alpha = 0.12f)
                    },
                    shape = RoundedCornerShape(10.dp)
                )
                .clip(RoundedCornerShape(10.dp))
                .background(if (isFocused || isEditing) Color.White.copy(alpha = 0.18f) else Color.White.copy(alpha = 0.05f))
                .padding(start = 14.dp, end = if (isPassword || trailingIcon != null) 10.dp else 14.dp),
            verticalAlignment = if (maxLines > 1) Alignment.Top else Alignment.CenterVertically
        ) {
            androidx.compose.foundation.text.BasicTextField(
                value = value,
                onValueChange = onValueChange,
                readOnly = readOnly,
                interactionSource = interactionSource,
                textStyle = androidx.compose.ui.text.TextStyle(color = Color.White, fontSize = 14.sp),
                singleLine = maxLines == 1,
                minLines = minLines,
                maxLines = maxLines,
                keyboardOptions = keyboardOptions,
                keyboardActions = combinedKeyboardActions,
                visualTransformation = if (isPassword && !showPassword) PasswordVisualTransformation() else VisualTransformation.None,
                cursorBrush = androidx.compose.ui.graphics.SolidColor(AccentBlue),
                modifier = Modifier
                    .weight(1f)
                    .defaultMinSize(minHeight = 48.dp)
                    .onFocusChanged { isFocused = it.isFocused || it.hasFocus }
                    .then(guardModifier),
                decorationBox = { innerTextField ->
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .defaultMinSize(minHeight = 48.dp)
                            .padding(vertical = 12.dp),
                        contentAlignment = if (maxLines > 1) Alignment.TopStart else Alignment.CenterStart
                    ) {
                        if (value.isEmpty()) {
                            Text(
                                placeholder,
                                color = Color.White.copy(alpha = 0.4f),
                                fontSize = 14.sp,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                }
            )
            if (isPassword) {
                Spacer(modifier = Modifier.width(8.dp))
                IconButton(
                    onClick = onTogglePassword,
                    modifier = Modifier.size(24.dp)
                ) {
                    Icon(
                        if (showPassword) Icons.Filled.Visibility else Icons.Filled.VisibilityOff,
                        contentDescription = null,
                        tint = TextSecondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            } else if (trailingIcon != null) {
                Spacer(modifier = Modifier.width(8.dp))
                Box(modifier = Modifier.padding(top = if (maxLines > 1) 12.dp else 0.dp)) {
                    trailingIcon()
                }
            }
        }
    }
}

@Composable
fun UaSelector(
    presets: List<String>,
    selectedPreset: String?,
    showCustom: Boolean,
    customText: String,
    accentColor: Color,
    onPresetSelected: (String?) -> Unit,
    onCustomSelected: () -> Unit,
    onDefaultSelected: () -> Unit,
    onCustomTextChange: (String) -> Unit,
    focusManager: androidx.compose.ui.focus.FocusManager
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color.White.copy(alpha = 0.04f), RoundedCornerShape(12.dp))
            .padding(12.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Computer, contentDescription = null, tint = accentColor, modifier = Modifier.size(15.dp))
            Spacer(Modifier.width(6.dp))
            Text("User Agent", color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(4.dp))
            Text("(opsional)", color = Color.White.copy(alpha = 0.4f), fontSize = 11.sp)
        }
        Spacer(Modifier.height(10.dp))
        val allChips = listOf("Default") + presets + listOf("Kustom")
        androidx.compose.foundation.lazy.LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(allChips) { chip ->
                val isSel = when (chip) {
                    "Default" -> !showCustom && selectedPreset == null
                    "Kustom"  -> showCustom
                    else      -> !showCustom && selectedPreset == chip
                }
                var isChipFocused by remember { mutableStateOf(false) }
                Box(
                    modifier = Modifier
                        .onFocusChanged { isChipFocused = it.isFocused || it.hasFocus }
                        .border(
                            width = if (isChipFocused) 2.5.dp else 1.dp, 
                            color = if (isChipFocused) Color.White else if (isSel) accentColor else Color.Transparent, 
                            shape = RoundedCornerShape(20.dp)
                        )
                        .clip(RoundedCornerShape(20.dp))
                        .clickable {
                            when (chip) {
                                "Default" -> onDefaultSelected()
                                "Kustom"  -> onCustomSelected()
                                else      -> onPresetSelected(chip)
                            }
                        }
                        .background(if (isChipFocused) Color.White.copy(alpha = 0.22f) else if (isSel) accentColor.copy(alpha = 0.2f) else Color.White.copy(alpha = 0.06f))
                        .padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    val label = if (chip == "Default" || chip == "Kustom") chip else chip.substringBefore("/").substringBefore(" (").take(14)
                    Text(
                        label,
                        color = if (isSel) accentColor else Color.White.copy(alpha = 0.7f),
                        fontSize = 12.sp, fontWeight = if (isSel) FontWeight.SemiBold else FontWeight.Normal
                    )
                }
            }
        }
        if (showCustom) {
            Spacer(Modifier.height(10.dp))
            SlimTextField(
                value = customText, onValueChange = onCustomTextChange,
                placeholder = "Masukkan User Agent kustom...",
                keyboardOptions = KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { focusManager.clearFocus() })
            )
        } else if (selectedPreset != null) {
            Spacer(Modifier.height(8.dp))
            Text(
                selectedPreset,
                color = Color.White.copy(alpha = 0.5f),
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

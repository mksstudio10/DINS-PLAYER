package com.dinsplayer.app.features.livetv

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.ui.res.painterResource
import com.dinsplayer.app.R
import com.dinsplayer.app.features.mobile.DpadTextInputGuard
import com.dinsplayer.app.features.mobile.rememberIsWideNav
import com.dinsplayer.app.features.mobile.tvFocusRing
import com.dinsplayer.app.features.mobile.tvMarquee
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material.icons.automirrored.filled.ViewList
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.datastore.preferences.core.edit
import com.dinsplayer.app.data.KEY_LIVETV_GRID
import com.dinsplayer.app.data.settingsDataStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.dinsplayer.app.core.network.M3uParser
import com.dinsplayer.app.core.network.XtreamParser
import com.dinsplayer.app.core.player.Media3Manager
import com.dinsplayer.app.features.multistream.MultiPlayerActivity
import com.dinsplayer.app.data.db.AppDatabase
import com.dinsplayer.app.data.models.Channel
import com.dinsplayer.app.data.models.PlaylistType
import com.dinsplayer.app.features.player.ChannelItem
import com.dinsplayer.app.features.player.PlayerScreen
import com.dinsplayer.app.ui.theme.AccentBlue
import com.dinsplayer.app.ui.theme.AccentBlueSoft
import com.dinsplayer.app.ui.theme.BgDialog
import com.dinsplayer.app.ui.theme.BgBase
import com.dinsplayer.app.ui.theme.BgElevated
import com.dinsplayer.app.ui.theme.BgSurface
import com.dinsplayer.app.ui.theme.DividerColor
import com.dinsplayer.app.ui.theme.TextMuted
import com.dinsplayer.app.ui.theme.TextPrimary
import com.dinsplayer.app.ui.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

@Composable
fun LiveTvScreen(initialPlaylistId: Long? = null) {
    val context = LocalContext.current
    val wide = rememberIsWideNav()
    val db = remember { AppDatabase.get(context) }
    val playlistsState by db.playlistDao().observeAll().collectAsState(initial = null)
    val playlists = playlistsState.orEmpty()
    
    var channels by remember { mutableStateOf<List<Channel>>(emptyList()) }
    var channelItems by remember { mutableStateOf<List<ChannelItem>>(emptyList()) }
    var groups by remember { mutableStateOf<List<String>>(listOf("Semua")) }
    var selectedGroup by remember { mutableStateOf("Semua") }
    
    var searchQuery by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    // ponytail: restore nowPlayingChannel when live-tv mini-player or history view added
    var isLoading by remember { mutableStateOf(false) }
    var loadingMessage by remember { mutableStateOf("") }
    var errorMessage by remember { mutableStateOf("") }

    // Multi-select mode: user long-press channel atau pilih lewat header untuk masuk mode ini, max 4 slot
    var isMultiSelectMode by remember { mutableStateOf(false) }
    var multiSelectedIds by remember { mutableStateOf<List<String>>(emptyList()) }
    var showMultiMenu by remember { mutableStateOf(false) }
    val haptic = LocalHapticFeedback.current

    fun toggleMultiSelect(channel: Channel) {
        val id = channel.id.toString()
        multiSelectedIds = if (id in multiSelectedIds) {
            multiSelectedIds - id
        } else if (multiSelectedIds.size < 4) {
            multiSelectedIds + id
        } else {
            multiSelectedIds
        }
    }

    fun exitMultiSelect() {
        isMultiSelectMode = false
        multiSelectedIds = emptyList()
    }

    fun syncLiveChannelsToPlayer(): List<ChannelItem> {
        val items = channelItems.ifEmpty { channels.toChannelItems() }
        Media3Manager.setActiveChannels(items)
        return items
    }

    fun startMultiTvFromSelection() {
        val allChannelItems = syncLiveChannelsToPlayer()
        val selected = multiSelectedIds.mapNotNull { id ->
            allChannelItems.find { it.id == id }
        }
        if (selected.isNotEmpty()) {
            MultiPlayerActivity.launch(context, selected.map { it.id })
        }
        exitMultiSelect()
    }

    BackHandler(enabled = isMultiSelectMode) {
        exitMultiSelect()
    }

    val scope = rememberCoroutineScope()
    val isGridFlow = remember(context) {
        context.settingsDataStore.data
            .map { it[KEY_LIVETV_GRID] ?: false }
            .distinctUntilChanged()
    }
    val isGridView by isGridFlow.collectAsState(initial = false)

    fun toggleGridView() {
        val nextMode = !isGridView
        scope.launch {
            context.settingsDataStore.edit { prefs ->
                prefs[KEY_LIVETV_GRID] = nextMode
            }
        }
    }
    
    val epgData by com.dinsplayer.app.core.epg.EpgManager.epgData.collectAsState()
    val normalizedIndex by com.dinsplayer.app.core.epg.EpgManager.normalizedIndex.collectAsState()

    // Keyed on a minute counter so the list re-resolves when a programme ends.
    // Without the ticker the key never changed: nothing recomposed the screen, so the
    // EPG card kept showing whatever was on air when the list was first drawn.
    var epgMinute by remember { mutableLongStateOf(System.currentTimeMillis() / 60_000L) }
    LaunchedEffect(Unit) {
        while (isActive) {
            delay(30_000L)
            epgMinute = System.currentTimeMillis() / 60_000L
        }
    }
    val epgNowMap: Map<String, com.dinsplayer.app.core.epg.EpgProgram> by produceState(
        initialValue = emptyMap(),
        epgData,
        epgMinute,
    ) {
        val snapMs = System.currentTimeMillis()
        value = withContext(Dispatchers.Default) {
            com.dinsplayer.app.core.epg.EpgManager.buildNowMap(epgData, snapMs)
        }
    }

    // Derive a stable reload key from only the fields that affect what gets loaded.
    // Using the whole `playlists` list as a LaunchedEffect key causes a full channel
    // reload on every metadata change (name, addedAt, isActive toggle on another row).
    val activePlaylist = playlists.firstOrNull { it.isActive }
    val reloadKey = remember(activePlaylist) {
        // Reload whenever connection, auth, agent, or header fields change on the active playlist.
        "${activePlaylist?.id}|${activePlaylist?.type}|${activePlaylist?.source}|${activePlaylist?.serverUrl}|${activePlaylist?.username}|${activePlaylist?.password}|${activePlaylist?.userAgent}|${activePlaylist?.customHeaders}"
    }

    val playlistsLoaded = playlistsState != null
    LaunchedEffect(reloadKey, playlistsLoaded) {
        exitMultiSelect()
        if (!playlistsLoaded) return@LaunchedEffect
        if (playlists.isEmpty() || activePlaylist == null) {
            channels = emptyList()
            channelItems = emptyList()
            groups = emptyList()
            errorMessage = ""
            loadingMessage = ""
            com.dinsplayer.app.core.network.LiveTvChannelCache.clear()
            Media3Manager.setActiveChannels(emptyList())
            Media3Manager.setActivePlaylist(null)
            Media3Manager.setActivePlaylistProtected(false)
            return@LaunchedEffect
        }

        val targetPlaylist = activePlaylist
        val isProtected = com.dinsplayer.app.core.network.PlaylistProtection.isProtected(targetPlaylist)

        com.dinsplayer.app.core.network.LiveTvChannelCache.get(reloadKey)?.let { cached ->
            channels = cached.channels
            channelItems = cached.items
            groups = cached.groups
            if (selectedGroup !in cached.groups) selectedGroup = "Semua"
            errorMessage = ""
            loadingMessage = ""
            isLoading = false
            Media3Manager.setActiveChannels(cached.items)
            Media3Manager.setActivePlaylist(targetPlaylist)
            Media3Manager.setActivePlaylistProtected(isProtected)
            return@LaunchedEffect
        }

        isLoading = true
        errorMessage = ""
        loadingMessage = if (targetPlaylist.type == PlaylistType.XTREAM) "Menghubungkan ke Xtream..." else ""
        val updateProgress: suspend (String) -> Unit = { msg ->
            withContext(Dispatchers.Main) { loadingMessage = msg }
        }
        try {
            val (fetchedChannels, fetchedItems, uniqueGroups) = withContext(Dispatchers.IO) {
                val list = if (targetPlaylist.type == PlaylistType.XTREAM) {
                    XtreamParser.fetchChannels(targetPlaylist, context, updateProgress)
                } else {
                    M3uParser.parsePlaylist(targetPlaylist, context, updateProgress)
                }
                Triple(
                    list,
                    list.toChannelItems(),
                    list.map { it.groupTitle }.filter { it.isNotBlank() && it != "Semua" }.distinct().sorted(),
                )
            }
            val resolvedGroups = listOf("Semua") + uniqueGroups
            channels = fetchedChannels
            channelItems = fetchedItems
            com.dinsplayer.app.core.network.LiveTvChannelCache.put(
                com.dinsplayer.app.core.network.LiveTvChannelCache.Entry(
                    reloadKey = reloadKey,
                    channels = fetchedChannels,
                    items = fetchedItems,
                    groups = resolvedGroups,
                    loadedAtMs = System.currentTimeMillis(),
                )
            )
            // Push channel list to Media3Manager so PlayerScreen can use it for in-player menu
            Media3Manager.setActiveChannels(fetchedItems)
            Media3Manager.setActivePlaylist(targetPlaylist)
            Media3Manager.setActivePlaylistProtected(isProtected)
            groups = resolvedGroups
            if (selectedGroup !in resolvedGroups) selectedGroup = "Semua"
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Exception) {
            errorMessage = e.message ?: "Gagal memuat playlist"
        } finally {
            isLoading = false
        }
    }


    val filtered by produceState(
        initialValue = channels,
        selectedGroup,
        searchQuery,
        channels,
    ) {
        if (searchQuery.isNotBlank()) delay(120L)
        value = withContext(Dispatchers.Default) {
            channels.filter { ch ->
                val groupMatch = selectedGroup == "Semua" || ch.groupTitle == selectedGroup
                val searchMatch = searchQuery.isBlank() || ch.name.contains(searchQuery, ignoreCase = true)
                groupMatch && searchMatch
            }
        }
    }

    // Tampilkan PlayerScreen saat channel dipilih
    // Dikelola secara global di MobileAppScreen melalui Media3Manager.state

    // No background here: the shell paints AppWallpaper behind every tab and a solid fill would
    // cover it. Header rows raise their own surface where they need contrast.
    Column(modifier = Modifier.fillMaxSize()) {
        // Header
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            if (isMultiSelectMode) {
                // Header mode multi-select: tampilkan jumlah terpilih + tombol Batal & Mulai di kanan atas
                Row(
                    modifier = Modifier.weight(1f),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Icon(Icons.Filled.Dashboard, contentDescription = null, tint = AccentBlue, modifier = Modifier.size(20.dp))
                    Spacer(Modifier.width(8.dp))
                    Column {
                        Text(
                            com.dinsplayer.app.core.i18n.S.selectChannelsTitle,
                            style = MaterialTheme.typography.titleSmall.copy(color = TextPrimary, fontWeight = FontWeight.SemiBold)
                        )
                        Text(
                            com.dinsplayer.app.core.i18n.S.fmtSelectedOf4(multiSelectedIds.size),
                            style = MaterialTheme.typography.bodySmall.copy(color = AccentBlue)
                        )
                    }
                }
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    TextButton(
                        onClick = { exitMultiSelect() },
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp)),
                    ) {
                        Text(com.dinsplayer.app.core.i18n.S.cancel, color = TextSecondary)
                    }
                    Button(
                        onClick = { startMultiTvFromSelection() },
                        enabled = multiSelectedIds.size >= 2,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = AccentBlue,
                            disabledContainerColor = AccentBlue.copy(alpha = 0.3f),
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
                        modifier = Modifier.tvFocusRing(RoundedCornerShape(10.dp)),
                    ) {
                        Icon(Icons.Filled.Dashboard, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (multiSelectedIds.size >= 2) com.dinsplayer.app.core.i18n.S.fmtStartMulti(multiSelectedIds.size) else com.dinsplayer.app.core.i18n.S.start,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            } else if (showSearch) {
                val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                DpadTextInputGuard { _, readOnly, interactionSource, guardModifier, finishEditing ->
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        readOnly = readOnly,
                        interactionSource = interactionSource,
                        placeholder = { Text(com.dinsplayer.app.core.i18n.S.searchChannels, fontSize = 14.sp, color = TextMuted) },
                        modifier = Modifier
                            .weight(1f)
                            .tvFocusRing(RoundedCornerShape(10.dp), width = 2.dp)
                            .then(guardModifier),
                        singleLine = true,
                        textStyle = LocalTextStyle.current.copy(color = TextPrimary, fontSize = 15.sp),
                        keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Search),
                        keyboardActions = androidx.compose.foundation.text.KeyboardActions(onSearch = {
                            finishEditing()
                            focusManager.clearFocus()
                        }),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor   = Color.Transparent,
                            unfocusedBorderColor = DividerColor,
                            focusedTextColor     = TextPrimary,
                            unfocusedTextColor   = TextPrimary,
                            unfocusedContainerColor = BgElevated,
                            focusedContainerColor   = BgElevated,
                        ),
                        shape = RoundedCornerShape(10.dp),
                        leadingIcon = { Icon(Icons.Filled.Search, null, tint = TextSecondary) }
                    )
                }
                IconButton(
                    onClick = { showSearch = false; searchQuery = "" },
                    modifier = Modifier.tvFocusRing(CircleShape)
                ) {
                    Icon(Icons.Filled.Close, null, tint = TextSecondary)
                }
            } else {
                Column(modifier = Modifier.weight(1f)) {
                    Text(com.dinsplayer.app.core.i18n.S.liveTvTitle, style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold, color = TextPrimary))
                    Text(com.dinsplayer.app.core.i18n.S.fmtChannels(filtered.size), style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary))
                }
                IconButton(
                    onClick = { toggleGridView() },
                    modifier = Modifier.tvFocusRing(CircleShape)
                ) {
                    Icon(
                        if (isGridView) Icons.AutoMirrored.Filled.ViewList else Icons.Filled.GridView,
                        contentDescription = if (isGridView) com.dinsplayer.app.core.i18n.S.listViewDesc else com.dinsplayer.app.core.i18n.S.gridViewDesc,
                        tint = if (isGridView) AccentBlue else TextSecondary,
                        modifier = Modifier.size(22.dp)
                    )
                }
                // Multi TV: pilih mode multi-select atau buka layar Multi TV langsung
                Box {
                    val selectChannelsFocusRequester = remember { FocusRequester() }
                    val blankScreenFocusRequester = remember { FocusRequester() }

                    LaunchedEffect(showMultiMenu, channels.isEmpty()) {
                        if (showMultiMenu) {
                            delay(50L)
                            runCatching {
                                (if (channels.isNotEmpty()) selectChannelsFocusRequester else blankScreenFocusRequester).requestFocus()
                            }
                        }
                    }

                    IconButton(
                        onClick = { showMultiMenu = true },
                        modifier = Modifier.tvFocusRing(CircleShape)
                    ) {
                        Icon(
                            Icons.Filled.Dashboard,
                            contentDescription = com.dinsplayer.app.core.i18n.S.multiTvTitle,
                            tint = TextSecondary,
                            modifier = Modifier.size(22.dp)
                        )
                    }
                    DropdownMenu(
                        expanded = showMultiMenu,
                        onDismissRequest = { showMultiMenu = false },
                        containerColor = BgDialog,
                    ) {
                        var isSelectFocused by remember { mutableStateOf(false) }
                        var isBlankFocused by remember { mutableStateOf(false) }

                        DropdownMenuItem(
                            modifier = Modifier
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isSelectFocused) AccentBlue.copy(alpha = 0.28f) else Color.Transparent)
                                .border(
                                    width = if (isSelectFocused) 2.5.dp else 0.dp,
                                    color = if (isSelectFocused) Color.White else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .focusRequester(selectChannelsFocusRequester)
                                .onFocusChanged { isSelectFocused = it.isFocused || it.hasFocus },
                            text = {
                                Text(
                                    com.dinsplayer.app.core.i18n.S.selectChannelsMenu,
                                    color = if (isSelectFocused) Color.White else TextPrimary,
                                    fontWeight = if (isSelectFocused) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Checklist,
                                    contentDescription = null,
                                    tint = if (isSelectFocused) Color.White else AccentBlue,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            enabled = channels.isNotEmpty(),
                            onClick = {
                                showMultiMenu = false
                                multiSelectedIds = emptyList()
                                isMultiSelectMode = true
                            },
                        )
                        DropdownMenuItem(
                            modifier = Modifier
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .defaultMinSize(minHeight = 44.dp)
                                .clip(RoundedCornerShape(10.dp))
                                .background(if (isBlankFocused) AccentBlue.copy(alpha = 0.28f) else Color.Transparent)
                                .border(
                                    width = if (isBlankFocused) 2.5.dp else 0.dp,
                                    color = if (isBlankFocused) Color.White else Color.Transparent,
                                    shape = RoundedCornerShape(10.dp)
                                )
                                .focusRequester(blankScreenFocusRequester)
                                .onFocusChanged { isBlankFocused = it.isFocused || it.hasFocus },
                            text = {
                                Text(
                                    com.dinsplayer.app.core.i18n.S.openBlankScreenMenu,
                                    color = if (isBlankFocused) Color.White else TextPrimary,
                                    fontWeight = if (isBlankFocused) FontWeight.SemiBold else FontWeight.Normal,
                                )
                            },
                            leadingIcon = {
                                Icon(
                                    Icons.Filled.Dashboard,
                                    contentDescription = null,
                                    tint = if (isBlankFocused) Color.White else TextSecondary,
                                    modifier = Modifier.size(18.dp),
                                )
                            },
                            onClick = {
                                showMultiMenu = false
                                syncLiveChannelsToPlayer()
                                MultiPlayerActivity.launch(context)
                            },
                        )
                    }
                }
                IconButton(
                    onClick = { showSearch = true },
                    modifier = Modifier.tvFocusRing(CircleShape)
                ) {
                    Icon(Icons.Filled.Search, contentDescription = "Cari", tint = TextSecondary)
                }
            }
        }

        // Group filter chips
        if (groups.size > 1 && !isLoading) {
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.padding(bottom = 8.dp)
            ) {
                items(groups, key = { it }) { group ->
                    val selected = selectedGroup == group
                    var isChipFocused by remember { mutableStateOf(false) }
                    Surface(
                        onClick   = { selectedGroup = group },
                        shape     = RoundedCornerShape(8.dp),
                        color     = if (selected) AccentBlue else (if (isChipFocused) BgSurface else BgElevated),
                        modifier  = Modifier
                            .onFocusChanged { isChipFocused = it.isFocused || it.hasFocus }
                            .border(1.dp, if (selected) AccentBlue else DividerColor, RoundedCornerShape(8.dp))
                            .tvFocusRing(shape = RoundedCornerShape(8.dp), color = Color.White, width = 2.5.dp)
                    ) {
                        Text(
                            text  = if (group == "Semua") com.dinsplayer.app.core.i18n.S.allGroup else group,
                            style = MaterialTheme.typography.labelMedium.copy(
                                color = if (selected || isChipFocused) Color.White else TextSecondary,
                                fontWeight = if (selected || isChipFocused) FontWeight.Bold else FontWeight.Normal
                            ),
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
                        )
                    }
                }
            }
        }

        // States
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
        when {
            isLoading -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        CircularProgressIndicator(color = AccentBlue)
                        Spacer(Modifier.height(16.dp))
                        Text(loadingMessage, style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary))
                    }
                }
            }
            errorMessage.isNotBlank() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(32.dp)) {
                        Icon(Icons.Filled.ErrorOutline, null, tint = AccentBlue, modifier = Modifier.size(56.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(com.dinsplayer.app.core.i18n.S.errorOccurred, style = MaterialTheme.typography.titleMedium.copy(color = TextPrimary))
                        Spacer(Modifier.height(8.dp))
                        Text(errorMessage, style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                    }
                }
            }
            channels.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.Tv, null, tint = TextMuted, modifier = Modifier.size(56.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(com.dinsplayer.app.core.i18n.S.noChannels, style = MaterialTheme.typography.bodyMedium.copy(color = TextSecondary))
                        Text(com.dinsplayer.app.core.i18n.S.addPlaylistHint, style = MaterialTheme.typography.bodySmall.copy(color = TextMuted))
                    }
                }
            }
            filtered.isEmpty() -> {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(com.dinsplayer.app.core.i18n.S.channelNotFound, style = MaterialTheme.typography.bodyMedium.copy(color = TextPrimary))
                        Spacer(Modifier.height(4.dp))
                        Text(
                            "\"$searchQuery\"" +
                                if (selectedGroup != "Semua") " ($selectedGroup)" else "",
                            style = MaterialTheme.typography.bodySmall.copy(color = TextSecondary),
                            textAlign = androidx.compose.ui.text.style.TextAlign.Center
                        )
                        Spacer(Modifier.height(12.dp))
                        TextButton(
                            onClick = { searchQuery = ""; selectedGroup = "Semua" },
                            modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp)),
                        ) {
                            Text(com.dinsplayer.app.core.i18n.S.resetFilter, color = AccentBlue, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
            else -> {
                val keyboardController = androidx.compose.ui.platform.LocalSoftwareKeyboardController.current
                val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
                val onPlayChannel: (Channel) -> Unit = { channel ->
                    keyboardController?.hide()
                    focusManager.clearFocus()
                    syncLiveChannelsToPlayer()
                    Media3Manager.setActiveChannelId(channel.id.toString())
                    Media3Manager.playSources(
                        sources = channel.resolvedSources(),
                        title = channel.name,
                    )
                    Media3Manager.launchPlayer(context)
                }

                if (isGridView) {
                    LazyVerticalGrid(
                        // Portrait stays 3 across. Wide screens get a fixed 5 so the channel
                        // fleet reads as a stable wall of logos instead of a shifting count.
                        columns = GridCells.Fixed(if (wide) 5 else 3),
                        contentPadding = PaddingValues(
                            start = 12.dp, end = 12.dp,
                            top = 6.dp, bottom = 8.dp
                        ),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(filtered, key = { index, ch -> "${ch.id}_$index" }, contentType = { _, _ -> "channel_grid" }) { _, channel ->
                            val epgProgram = remember(channel.tvgId, channel.name, epgNowMap, normalizedIndex) {
                                com.dinsplayer.app.core.epg.EpgManager
                                    .resolve(channel.tvgId, channel.name, epgNowMap, normalizedIndex)
                            }
                            val slotNumber = multiSelectedIds.indexOf(channel.id.toString()).let { if (it >= 0) it + 1 else null }
                            ChannelGridCard(
                                channel = channel,
                                epgProgram = epgProgram,
                                wide = wide,
                                isMultiSelectMode = isMultiSelectMode,
                                slotNumber = slotNumber,
                                onPlay = { onPlayChannel(channel) },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    isMultiSelectMode = true
                                    toggleMultiSelect(channel)
                                }
                            )
                        }
                    }
                } else {
                    LazyColumn(
                        contentPadding = PaddingValues(
                            start = 16.dp, end = 16.dp,
                            top = 4.dp, bottom = 8.dp
                        ),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        itemsIndexed(filtered, key = { index, ch -> "${ch.id}_$index" }, contentType = { _, _ -> "channel_row" }) { _, channel ->
                            val epgProgram = remember(channel.tvgId, channel.name, epgNowMap, normalizedIndex) {
                                com.dinsplayer.app.core.epg.EpgManager
                                    .resolve(channel.tvgId, channel.name, epgNowMap, normalizedIndex)
                            }
                            val slotNumber = multiSelectedIds.indexOf(channel.id.toString()).let { if (it >= 0) it + 1 else null }
                            ChannelRow(
                                channel = channel,
                                epgProgram = epgProgram,
                                isMultiSelectMode = isMultiSelectMode,
                                slotNumber = slotNumber,
                                onPlay = { onPlayChannel(channel) },
                                onLongClick = {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    isMultiSelectMode = true
                                    toggleMultiSelect(channel)
                                }
                            )
                        }
                    }
                }
            }
        }
        } // end weight(1f) Box

        // Tray multi-select didock di bawah list agar tidak menutupi baris channel terbawah
        if (isMultiSelectMode) {
            MultiSelectTray(
                selectedCount = multiSelectedIds.size,
                onCancel = { exitMultiSelect() },
                onStart = { startMultiTvFromSelection() }
            )
        }
    } // end Column
}

private fun List<Channel>.toChannelItems(): List<ChannelItem> = map { ch ->
    ChannelItem(
        id = ch.id.toString(),
        name = ch.name,
        groupTitle = ch.groupTitle,
        logoUrl = ch.logoUrl,
        url = ch.url,
        userAgent = ch.userAgent,
        referer = ch.referer,
        origin = ch.origin,
        drmScheme = ch.drmScheme.takeIf { it.isNotBlank() },
        drmLicenseUri = ch.drmLicenseUri?.takeIf { it.isNotBlank() },
        manifestType = ch.manifestType,
        tvgId = ch.tvgId,
        streamSources = ch.resolvedSources(),
    )
}

private val epgTimeFormatter = java.time.format.DateTimeFormatter.ofPattern("HH:mm")

private fun formatEpgTimeRange(startMillis: Long, stopMillis: Long): String {
    val zone  = java.time.ZoneId.systemDefault()
    val start = java.time.Instant.ofEpochMilli(startMillis).atZone(zone).format(epgTimeFormatter)
    val stop  = java.time.Instant.ofEpochMilli(stopMillis).atZone(zone).format(epgTimeFormatter)
    return "$start - $stop"
}

@Composable
private fun ChannelRow(
    channel: Channel,
    epgProgram: com.dinsplayer.app.core.epg.EpgProgram?,
    isMultiSelectMode: Boolean = false,
    slotNumber: Int? = null,
    onPlay: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    Box {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(
                    if (slotNumber != null) AccentBlueSoft else BgElevated
                )
                .border(
                    1.dp,
                    if (slotNumber != null) AccentBlue else DividerColor,
                    RoundedCornerShape(12.dp)
                )
                .tvFocusRing(RoundedCornerShape(12.dp))
                .combinedClickable(
                    onClick = {
                        if (isMultiSelectMode) onLongClick() else onPlay()
                    },
                    onLongClick = onLongClick
                )
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(8.dp))
                .background(BgSurface),
            contentAlignment = Alignment.Center
        ) {
            val defaultLogo = painterResource(R.drawable.ic_default_channel_logo)
            if (channel.logoUrl.isNotBlank()) {
                val logoContext = LocalContext.current
                val logoRequest = remember(channel.logoUrl, logoContext) {
                    coil.request.ImageRequest.Builder(logoContext)
                        .data(channel.logoUrl)
                        .size(160, 160)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = logoRequest,
                    placeholder = defaultLogo,
                    error = defaultLogo,
                    fallback = defaultLogo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(40.dp)
                )
            } else {
                Image(
                    painter = defaultLogo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.size(38.dp)
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = channel.name,
                style = MaterialTheme.typography.titleSmall.copy(color = TextPrimary),
                maxLines = 1,
                overflow = TextOverflow.Clip,
                modifier = Modifier.tvMarquee()
            )
            if (epgProgram != null) {
                val timeRange = remember(epgProgram.startMillis, epgProgram.stopMillis) {
                    formatEpgTimeRange(epgProgram.startMillis, epgProgram.stopMillis)
                }
                Text(
                    text = "$timeRange • ${epgProgram.title}",
                    style = MaterialTheme.typography.bodySmall.copy(color = AccentBlue),
                    maxLines = 1,
                    overflow = TextOverflow.Clip,
                    modifier = Modifier.tvMarquee()
                )
            } else if (channel.groupTitle.isNotBlank()) {
                Text(channel.groupTitle, style = MaterialTheme.typography.bodySmall.copy(color = TextMuted))
            }
        }
        if (isMultiSelectMode) {
            Box(
                modifier = Modifier
                    .size(28.dp)
                    .clip(CircleShape)
                    .background(if (slotNumber != null) AccentBlue else Color.Transparent)
                    .border(
                        width = if (slotNumber != null) 0.dp else 1.5.dp,
                        color = if (slotNumber != null) AccentBlue else DividerColor,
                        shape = CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                if (slotNumber != null) {
                    Text(
                        text = slotNumber.toString(),
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }
        } else {
            Icon(Icons.Filled.PlayCircle, contentDescription = com.dinsplayer.app.core.i18n.S.play, tint = AccentBlue, modifier = Modifier.size(28.dp))
        }
        }
    }
}

@Composable
private fun ChannelGridCard(
    channel: Channel,
    epgProgram: com.dinsplayer.app.core.epg.EpgProgram? = null,
    wide: Boolean,
    isMultiSelectMode: Boolean = false,
    slotNumber: Int? = null,
    onPlay: () -> Unit,
    onLongClick: () -> Unit = {},
) {
    Box {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(12.dp))
                .background(if (slotNumber != null) AccentBlueSoft else BgElevated)
                .border(1.dp, if (slotNumber != null) AccentBlue else DividerColor, RoundedCornerShape(12.dp))
                .tvFocusRing(RoundedCornerShape(12.dp))
                .combinedClickable(
                    onClick = { if (isMultiSelectMode) onLongClick() else onPlay() },
                    onLongClick = onLongClick
                )
                .padding(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (wide) Modifier.aspectRatio(1.6f) else Modifier.height(54.dp))
                .clip(RoundedCornerShape(8.dp))
                .background(BgSurface),
            contentAlignment = Alignment.Center
        ) {
            val defaultLogo = painterResource(R.drawable.ic_default_channel_logo)
            if (channel.logoUrl.isNotBlank()) {
                val logoContext = LocalContext.current
                val logoRequest = remember(channel.logoUrl, logoContext) {
                    coil.request.ImageRequest.Builder(logoContext)
                        .data(channel.logoUrl)
                        .size(160, 160)
                        .crossfade(false)
                        .build()
                }
                AsyncImage(
                    model = logoRequest,
                    placeholder = defaultLogo,
                    error = defaultLogo,
                    fallback = defaultLogo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp)
                )
            } else {
                Image(
                    painter = defaultLogo,
                    contentDescription = null,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(6.dp)
                )
            }
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = channel.name,
            style = MaterialTheme.typography.labelMedium.copy(
                color = TextPrimary,
                fontWeight = FontWeight.SemiBold,
                fontSize = 11.sp
            ),
            maxLines = 1,
            overflow = TextOverflow.Clip,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center,
            modifier = Modifier.fillMaxWidth().tvMarquee()
        )
        if (epgProgram != null) {
            Spacer(Modifier.height(2.dp))
            Text(
                text = epgProgram.title,
                style = MaterialTheme.typography.labelSmall.copy(
                    color = AccentBlue,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Normal
                ),
                maxLines = 1,
                overflow = TextOverflow.Clip,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                modifier = Modifier.fillMaxWidth().tvMarquee()
            )
        }
        }
        // Badge nomor slot
        if (slotNumber != null) {
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(4.dp)
                    .background(AccentBlue, RoundedCornerShape(6.dp))
                    .padding(horizontal = 6.dp, vertical = 2.dp)
            ) {
                Text(slotNumber.toString(), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

@Composable
private fun MultiSelectTray(
    selectedCount: Int,
    onCancel: () -> Unit,
    onStart: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 10.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(BgDialog)
            .border(1.dp, AccentBlue.copy(alpha = 0.45f), RoundedCornerShape(16.dp))
            .padding(horizontal = 16.dp, vertical = 12.dp)
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        com.dinsplayer.app.core.i18n.S.fmtSelectedOf4Channels(selectedCount),
                        color = TextPrimary,
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 14.sp
                    )
                    Text(
                        if (selectedCount < 2) com.dinsplayer.app.core.i18n.S.selectMinTwo else com.dinsplayer.app.core.i18n.S.readyForMultiTv,
                        color = if (selectedCount >= 2) AccentBlue else TextMuted,
                        fontSize = 12.sp
                    )
                }
                Spacer(Modifier.width(10.dp))
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(8.dp)),
                ) {
                    Text(com.dinsplayer.app.core.i18n.S.cancel, color = TextSecondary)
                }
                Spacer(Modifier.width(4.dp))
                Button(
                    onClick = onStart,
                    enabled = selectedCount >= 2,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = AccentBlue,
                        disabledContainerColor = AccentBlue.copy(alpha = 0.3f)
                    ),
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.tvFocusRing(RoundedCornerShape(10.dp)),
                ) {
                    Icon(Icons.Filled.Dashboard, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(com.dinsplayer.app.core.i18n.S.start)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (slot in 1..4) {
                    val filled = slot <= selectedCount
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (filled) AccentBlueSoft else BgSurface)
                            .border(
                                1.dp,
                                if (filled) AccentBlue else DividerColor,
                                RoundedCornerShape(8.dp),
                            )
                            .padding(vertical = 4.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = com.dinsplayer.app.core.i18n.S.fmtSlotN(slot),
                            color = if (filled) AccentBlue else TextMuted,
                            fontSize = 10.sp,
                            fontWeight = if (filled) FontWeight.SemiBold else FontWeight.Normal,
                        )
                    }
                }
            }
        }
    }
}

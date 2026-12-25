package com.openmausbot.companion.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.rememberVectorPainter
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmausbot.companion.R
import com.openmausbot.companion.core.Bot
import com.openmausbot.companion.core.Chat
import com.openmausbot.companion.core.NeedsYouItem
import com.openmausbot.companion.core.Room
import com.openmausbot.companion.core.SearchHit
import com.openmausbot.companion.core.Session
import com.openmausbot.companion.core.displayTitle
import com.openmausbot.companion.core.forTask
import com.openmausbot.companion.core.needsYou
import com.openmausbot.companion.core.withNews
import java.util.Locale
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Chats: every bot once, by name and role, in the computer's own order.
 *
 * A row says only what decides whether to open it. An amber "!" is a bot that
 * cannot go on without the person, a blue dot is something unread, and both
 * count every chat the bot has. The chats themselves are one tap further, under
 * the bot's name in the conversation ([ChatHistorySheet]).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RosterScreen(navigator: CompanionNavigator) {
    val environment = LocalCompanion.current
    val session = environment.session
    val scope = rememberCoroutineScope()
    val haptics = rememberHaptics()
    val fleet by session.state.collectAsState()
    val inbox by session.inbox.collectAsState()
    val state = remember(fleet, inbox) { fleet.withNews(inbox) }
    val connection by session.connection.collectAsState()

    var bar by rememberSaveable(stateSaver = RosterBarSaver) { mutableStateOf(RosterBar()) }
    var toggled by rememberSaveable(stateSaver = StringSetSaver) { mutableStateOf(emptySet<String>()) }
    var hits by remember { mutableStateOf<List<SearchHit>>(emptyList()) }
    var searching by remember { mutableStateOf(false) }
    var refreshing by remember { mutableStateOf(false) }
    var showingNewGroup by remember { mutableStateOf(false) }
    var showingNewSection by remember { mutableStateOf(false) }
    // One createBot at a time: a second tap while the first is in flight
    // would race two bots into existence.
    var creatingBot by remember { mutableStateOf(false) }
    // The same for a message that has to be fetched before its chat opens.
    var opening by remember { mutableStateOf(false) }

    val query = bar.query.trim()

    // Names and titles are filtered here at once; the computer is only asked past
    // two characters and after a quiet moment (§10).
    LaunchedEffect(bar.query) {
        when (val decision = SearchPolicy.decide(bar.query)) {
            SearchPolicy.Decision.Clear -> {
                hits = emptyList()
                searching = false
            }
            is SearchPolicy.Decision.Remote -> {
                searching = true
                delay(SearchPolicy.DEBOUNCE_MILLIS)
                hits = session.search(decision.query)
                searching = false
            }
        }
    }

    val needsYou = remember(state, inbox) { state.needsYou(inbox) }

    fun openFetched(fetch: suspend () -> Chat?) {
        if (opening) return
        opening = true
        scope.launch {
            try {
                val chat = fetch()
                if (chat != null) {
                    navigator.open(chat)
                } else if (session.actionError == null) {
                    session.actionError = "That chat is no longer on your computer."
                }
            } finally {
                opening = false
            }
        }
    }

    fun toggle(id: String) {
        haptics.play(TactileAction.TOGGLE_SECTION)
        toggled = if (id in toggled) toggled - id else toggled + id
    }

    fun open(bot: Bot) {
        val remembered = environment.chatPreferences.restoringThread(Chat.BotChat(bot), connection?.id)
        when (val opening = ChatListRules.opening(bot, needsYou, remembered)) {
            is BotOpening.Waiting -> openFetched { session.open(opening.item) }
            is BotOpening.Show -> navigator.open(opening.chat)
        }
    }

    val botRow: @Composable (Bot) -> Unit = { bot ->
        BotRow(bot, marks = ChatListRules.marks(bot, needsYou), onClick = { open(bot) })
    }
    val roomRow: @Composable (Room) -> Unit = { room ->
        GroupRow(
            room = room,
            members = ChatListRules.memberBots(state, room),
            marks = ChatListRules.marks(room, needsYou),
            onClick = { navigator.open(Chat.RoomChat(room)) },
        )
    }

    fun LazyListScope.section(id: String, title: String, marks: RowMarks, rows: LazyListScope.() -> Unit) {
        val expanded = ChatListRules.isExpanded(id, toggled)
        item(key = "header:$id") {
            // Only what a closed section hides needs saying on its heading.
            SectionHeader(title, expanded, if (expanded) RowMarks() else marks) { toggle(id) }
        }
        if (expanded) rows()
    }

    Column(modifier = Modifier.fillMaxSize()) {
        if (bar.searchOpen) {
            SearchHeader(bar = bar, onBar = { bar = it })
        } else {
            TabHeader(title = "Chats", onOpenSettings = { navigator.push(Destination.Settings) }) {
                HeaderAction(Icons.Filled.Search, "Search") {
                    haptics.play(TactileAction.OPEN_SEARCH)
                    bar = bar.openSearch()
                }
                NewMenu(
                    canCreateBot = !creatingBot,
                    // The same rule the sheet picks from: two copies of "which bots can
                    // be sectioned" could disagree about a hidden one.
                    canCreateSection = remember(state) { SectionRules.selectable(state).isNotEmpty() },
                    onNewBot = {
                        if (!creatingBot) {
                            creatingBot = true
                            scope.launch {
                                try {
                                    session.createBot()?.let {
                                        haptics.play(TactileAction.CREATE_BOT_SUCCESS)
                                        navigator.open(Chat.BotChat(it))
                                    }
                                } finally {
                                    creatingBot = false
                                }
                            }
                        }
                    },
                    onNewGroup = {
                        haptics.play(TactileAction.START_NEW_GROUP)
                        showingNewGroup = true
                    },
                    onNewSection = {
                        haptics.play(TactileAction.START_NEW_SECTION)
                        showingNewSection = true
                    },
                )
            }
        }
        StatusBanner()

        PullToRefreshBox(
            isRefreshing = refreshing,
            onRefresh = {
                scope.launch {
                    refreshing = true
                    // Session.refresh waits until the stream leaves connecting
                    // (or 10s), so the spinner means what it appears to mean.
                    session.refresh()
                    refreshing = false
                }
            },
            modifier = Modifier.fillMaxWidth().weight(1f),
        ) {
            if (query.isNotEmpty()) {
                SearchResults(
                    bots = remember(state, query) { ChatListRules.bots(state, query) },
                    rooms = remember(state, query) { ChatListRules.rooms(state, query) },
                    chats = remember(state, query) { ChatListRules.chats(state, query) },
                    hits = hits,
                    searching = searching,
                    query = query,
                    botRow = botRow,
                    roomRow = roomRow,
                    onOpenChat = { match -> match.bot.forTask(match.task.threadId)?.let { navigator.open(Chat.BotChat(it)) } },
                    onOpenHit = { hit ->
                        // Session.open switches chat, sets the active branch, loads the
                        // page around the message and focuses it.
                        openFetched {
                            session.open(hit)?.also { haptics.play(TactileAction.OPEN_SEARCH_RESULT) }
                        }
                    },
                )
                return@PullToRefreshBox
            }

            if (state.bots.none { it.hidden != true }) {
                EmptyState(
                    title = "No bots yet",
                    description = "Bots you create on your computer show up here.",
                )
            }

            LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
                if (needsYou.isNotEmpty()) {
                    item(key = "needs-you") {
                        NeedsYouCard(
                            items = needsYou,
                            bot = state::bot,
                            expanded = ChatListRules.isExpanded(ChatListRules.NEEDS_YOU, toggled),
                            onToggle = { toggle(ChatListRules.NEEDS_YOU) },
                            onOpen = { item -> openFetched { session.open(item) } },
                        )
                    }
                }

                state.unsectionedChief?.let { chief -> item(key = "main") { botRow(chief) } }

                val pinned = state.pinnedBots
                if (pinned.isNotEmpty()) {
                    section(ChatListRules.PINNED, "Pinned", pinned.marks(needsYou)) {
                        items(pinned, key = { "pinned:${it.id}" }) { botRow(it) }
                    }
                }

                val groups = ChatListRules.groups(state.unsectionedChannels)
                if (groups.isNotEmpty()) {
                    section(ChatListRules.GROUPS, "Group chats", groups.roomMarks(needsYou)) {
                        items(groups, key = { "group:${it.id}" }) { roomRow(it) }
                    }
                }

                val general = state.unsectionedBots
                if (general.isNotEmpty()) {
                    section(ChatListRules.GENERAL, "General", general.marks(needsYou)) {
                        items(general, key = { "bot:${it.id}" }) { botRow(it) }
                    }
                }

                state.sidebarSections.forEach { section ->
                    val members = section.chiefs + section.bots
                    section(
                        id = ChatListRules.sectionId(section.name),
                        title = section.name,
                        marks = members.marks(needsYou) + section.channels.roomMarks(needsYou),
                    ) {
                        items(section.chiefs, key = { "chief:${section.name}:${it.id}" }) { botRow(it) }
                        items(section.channels, key = { "group:${section.name}:${it.id}" }) { roomRow(it) }
                        items(section.bots, key = { "bot:${section.name}:${it.id}" }) { botRow(it) }
                    }
                }

                val between = state.botChats
                if (between.isNotEmpty()) {
                    // Bots talking among themselves is theirs to read, so it never marks the heading.
                    section(ChatListRules.BOT_TO_BOT, "Between bots", RowMarks()) {
                        items(between, key = { "room:${it.id}" }) { roomRow(it) }
                    }
                }
            }
        }
    }

    if (showingNewGroup) {
        NewGroupSheet(
            onCreated = { room ->
                showingNewGroup = false
                navigator.open(Chat.RoomChat(room))
            },
            onDismiss = { showingNewGroup = false },
        )
    }

    if (showingNewSection) {
        NewSectionSheet(onDismiss = { showingNewSection = false })
    }
}

private fun List<Bot>.marks(needsYou: List<NeedsYouItem>): RowMarks =
    fold(RowMarks()) { sum, bot -> sum + ChatListRules.marks(bot, needsYou) }

private fun List<Room>.roomMarks(needsYou: List<NeedsYouItem>): RowMarks =
    fold(RowMarks()) { sum, room -> sum + ChatListRules.marks(room, needsYou) }

/** Two flags and a string: enough to survive a rotation with the search still up. */
private val RosterBarSaver = listSaver<RosterBar, Any>(
    save = { listOf(it.searchOpen, it.query) },
    restore = { RosterBar(searchOpen = it[0] as Boolean, query = it[1] as String) },
)

private val StringSetSaver = listSaver<Set<String>, String>(
    save = { it.toList() },
    restore = { it.toSet() },
)

/** A plain icon button in a header. */
@Composable
internal fun HeaderAction(icon: ImageVector, description: String, enabled: Boolean = true, onClick: () -> Unit) {
    IconButton(onClick = onClick, enabled = enabled) { Icon(icon, contentDescription = description) }
}

@Composable
private fun NewMenu(
    canCreateBot: Boolean,
    canCreateSection: Boolean,
    onNewBot: () -> Unit,
    onNewGroup: () -> Unit,
    onNewSection: () -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        HeaderAction(Icons.Filled.Add, "New") { open = true }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            DropdownMenuItem(text = { Text("New bot") }, enabled = canCreateBot, onClick = { open = false; onNewBot() })
            DropdownMenuItem(text = { Text("New group") }, onClick = { open = false; onNewGroup() })
            if (canCreateSection) {
                DropdownMenuItem(text = { Text("New section") }, onClick = { open = false; onNewSection() })
            }
        }
    }
}

@Composable
private fun SearchHeader(bar: RosterBar, onBar: (RosterBar) -> Unit) {
    val focus = remember { FocusRequester() }
    val focusManager = LocalFocusManager.current
    LaunchedEffect(Unit) { focus.requestFocus() }
    BackHandler { onBar(bar.cancelSearch()) }

    Row(
        modifier = Modifier.fillMaxWidth().heightIn(min = 68.dp).padding(start = 16.dp, end = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        SearchField(
            query = bar.query,
            placeholder = "Search bots and chats",
            onQuery = { onBar(bar.typed(it)) },
            onSearch = { focusManager.clearFocus() },
            modifier = Modifier.weight(1f).focusRequester(focus),
        )
        TextButton(onClick = { focusManager.clearFocus(); onBar(bar.cancelSearch()) }) { Text("Cancel") }
    }
}

/** The rounded search field used by the chat list and by a bot's chat history. */
@Composable
internal fun SearchField(
    query: String,
    placeholder: String,
    onQuery: (String) -> Unit,
    modifier: Modifier = Modifier,
    onSearch: () -> Unit = {},
) {
    TextField(
        value = query,
        onValueChange = onQuery,
        modifier = modifier.semantics { contentDescription = placeholder },
        placeholder = { Text(placeholder, maxLines = 1, overflow = TextOverflow.Ellipsis) },
        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
        trailingIcon = if (query.isEmpty()) {
            null
        } else {
            { HeaderAction(Icons.Filled.Close, "Clear search") { onQuery("") } }
        },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        shape = CircleShape,
        colors = TextFieldDefaults.colors(
            focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            focusedIndicatorColor = Color.Transparent,
            unfocusedIndicatorColor = Color.Transparent,
        ),
    )
}

/** A heading that opens and closes what is under it. */
@Composable
private fun SectionHeader(title: String, expanded: Boolean, marks: RowMarks, onToggle: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onToggle)
            .heightIn(min = MIN_TOUCH_TARGET)
            .semantics(mergeDescendants = true) {
                heading()
                stateDescription = listOfNotNull(
                    if (expanded) "Expanded" else "Collapsed",
                    ChatListRules.spoken(marks),
                ).joinToString(", ")
            }
            .padding(horizontal = 20.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = secondaryTint,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
        )
        Icon(
            imageVector = if (expanded) Icons.Filled.KeyboardArrowDown else Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = secondaryTint,
            modifier = Modifier.padding(start = 4.dp).size(20.dp),
        )
        if (marks.waiting || marks.unread) {
            Spacer(Modifier.width(8.dp))
            if (marks.waiting) WaitingMark() else UnreadDot()
        }
    }
}

/** The amber "!" of a bot that cannot go on by itself. */
@Composable
internal fun WaitingMark(modifier: Modifier = Modifier, size: Dp = 18.dp) {
    Box(
        modifier = modifier.size(size).background(statusColors.attention, CircleShape).clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        // Drawn, not typed: large text would push a "!" out of its circle.
        val ink = statusColors.onAttention
        Canvas(Modifier.size(size)) {
            val unit = this.size.minDimension / 18f
            drawLine(ink, Offset(center.x, 4.5f * unit), Offset(center.x, 9.6f * unit), 2.2f * unit, StrokeCap.Round)
            drawCircle(ink, 1.25f * unit, Offset(center.x, 13f * unit))
        }
    }
}

@Composable
internal fun UnreadDot(modifier: Modifier = Modifier) {
    Box(modifier.size(10.dp).background(statusColors.unread, CircleShape))
}

@Composable
private fun BotRow(bot: Bot, marks: RowMarks, onClick: () -> Unit) {
    ListRow(
        name = bot.name,
        role = bot.title,
        marks = marks,
        chief = bot.chiefOfStaff == true,
        onClick = onClick,
    ) {
        BotAvatar(bot = bot, size = 40.dp, state = if (marks.working) MausState.WORKING else MausState.IDLE)
    }
}

@Composable
private fun GroupRow(room: Room, members: List<Bot>, marks: RowMarks, onClick: () -> Unit) {
    ListRow(name = room.name, role = "", marks = marks, chief = false, onClick = onClick) {
        // The first two members, stacked: a group is recognised by who is in it.
        Box(Modifier.size(40.dp).background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)) {
            members.getOrNull(0)?.let {
                BotAvatar(bot = it, size = 24.dp, animated = false, modifier = Modifier.align(Alignment.TopStart))
            }
            members.getOrNull(1)?.let {
                BotAvatar(bot = it, size = 24.dp, animated = false, modifier = Modifier.align(Alignment.BottomEnd))
            }
        }
    }
}

@Composable
private fun ListRow(
    name: String,
    role: String,
    marks: RowMarks,
    chief: Boolean,
    onClick: () -> Unit,
    avatar: @Composable () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 60.dp)
            .semantics(mergeDescendants = true) {
                ChatListRules.spoken(marks)?.let { stateDescription = it }
            }
            .padding(horizontal = 20.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box {
            avatar()
            if (marks.waiting) {
                WaitingMark(
                    Modifier
                        .align(Alignment.BottomEnd)
                        .offset(x = 4.dp, y = 4.dp)
                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape)
                        .padding(2.dp),
                )
            }
        }
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = name,
                    fontSize = 16.sp,
                    fontWeight = if (marks.unread) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (chief) {
                    Icon(
                        painter = painterResource(R.drawable.ic_crown),
                        contentDescription = "Main bot",
                        tint = statusColors.attentionText,
                        modifier = Modifier.padding(start = 6.dp).size(16.dp),
                    )
                }
            }
            if (marks.working) {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(7.dp).background(statusColors.ok, CircleShape))
                    Text("Working", fontSize = 14.sp, color = statusColors.ok, maxLines = 1)
                }
            } else if (role.isNotBlank()) {
                Text(role, fontSize = 14.sp, color = secondaryTint, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        if (marks.unread) UnreadDot()
    }
}

/** What the bots cannot go on without, folded to one line until it is opened. */
@Composable
private fun NeedsYouCard(
    items: List<NeedsYouItem>,
    bot: (String) -> Bot?,
    expanded: Boolean,
    onToggle: () -> Unit,
    onOpen: (NeedsYouItem) -> Unit,
) {
    val colors = statusColors
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = 4.dp, bottom = 8.dp)
            .clip(RoundedCornerShape(16.dp))
            .background(colors.attentionContainer)
            .border(1.dp, colors.attentionOutline, RoundedCornerShape(16.dp)),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(role = Role.Button, onClick = onToggle)
                .heightIn(min = 52.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "Needs you, ${items.size}"
                    stateDescription = if (expanded) "Expanded" else "Collapsed"
                }
                .padding(horizontal = 16.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Needs you", fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
            CountBadge(items.size)
            Spacer(Modifier.weight(1f))
            Icon(
                imageVector = if (expanded) Icons.Filled.KeyboardArrowUp else Icons.Filled.KeyboardArrowDown,
                contentDescription = null,
                tint = secondaryTint,
            )
        }
        if (!expanded) return@Column
        items.forEach { item ->
            HorizontalDivider(color = colors.attentionOutline)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable(role = Role.Button) { onOpen(item) }
                    .heightIn(min = 64.dp)
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                bot(item.botId)?.let { BotAvatar(bot = it, size = 36.dp, animated = false) }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = buildAnnotatedString {
                            withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) { append(item.botName) }
                            withStyle(SpanStyle(fontSize = 14.sp, color = colors.attentionText)) {
                                append("  ${ChatListRules.reason(item.reason)}")
                            }
                        },
                        fontSize = 15.sp,
                    )
                    if (item.text.isNotBlank()) {
                        Text(item.text, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = secondaryTint)
            }
        }
    }
}

@Composable
private fun SearchResults(
    bots: List<Bot>,
    rooms: List<Room>,
    chats: List<ChatMatch>,
    hits: List<SearchHit>,
    searching: Boolean,
    query: String,
    botRow: @Composable (Bot) -> Unit,
    roomRow: @Composable (Room) -> Unit,
    onOpenChat: (ChatMatch) -> Unit,
    onOpenHit: (SearchHit) -> Unit,
) {
    if (bots.isEmpty() && rooms.isEmpty() && chats.isEmpty() && hits.isEmpty()) {
        if (searching) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(22.dp), strokeWidth = 2.dp)
            }
        } else {
            EmptyState(title = "Nothing matches", description = "No bot, chat or message matches “$query”.")
        }
        return
    }
    LazyColumn(modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 16.dp)) {
        items(bots, key = { "bot:${it.id}" }) { botRow(it) }
        items(rooms, key = { "room:${it.id}" }) { roomRow(it) }
        if (chats.isNotEmpty()) {
            item(key = "chats") { ResultsLabel("Chats") }
            items(chats, key = { "chat:${it.task.threadId}" }) { match ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable(role = Role.Button) { onOpenChat(match) }
                        .heightIn(min = 60.dp)
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    BotAvatar(bot = match.bot, size = 32.dp, animated = false)
                    Column(modifier = Modifier.weight(1f)) {
                        Text(match.task.displayTitle, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(match.bot.name, fontSize = 13.sp, color = secondaryTint, maxLines = 1)
                    }
                    if (match.task.unread == true) UnreadDot()
                }
            }
        }
        if (hits.isNotEmpty() || searching) {
            item(key = "messages") {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ResultsLabel("Messages", Modifier.weight(1f))
                    if (searching) {
                        CircularProgressIndicator(Modifier.padding(end = 20.dp).size(14.dp), strokeWidth = 2.dp)
                    }
                }
            }
            items(hits, key = { it.id }) { hit -> SearchHitRow(hit = hit, onClick = { onOpenHit(hit) }) }
        }
    }
}

@Composable
private fun ResultsLabel(text: String, modifier: Modifier = Modifier) {
    Text(
        text = text,
        fontSize = 14.sp,
        fontWeight = FontWeight.Medium,
        color = secondaryTint,
        modifier = modifier.padding(start = 20.dp, end = 20.dp, top = 14.dp, bottom = 6.dp).semantics { heading() },
    )
}

@Composable
private fun SearchHitRow(hit: SearchHit, onClick: () -> Unit) {
    val now = remember(hit.id) { System.currentTimeMillis() }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        // Who said it. Two hits with the same words are otherwise identical.
        Icon(
            // A person for what you said, the Maus mark for what a bot said —
            // iOS makes the same split with person.fill and a speech bubble.
            painter = if (SearchHitRole.isFromUser(hit.role)) {
                rememberVectorPainter(Icons.Filled.Person)
            } else {
                painterResource(R.drawable.ic_maus_mark)
            },
            contentDescription = SearchHitRole.contentDescription(hit.role, hit.name),
            tint = secondaryTint,
            modifier = Modifier
                .size(26.dp)
                .background(secondaryTint.copy(alpha = 0.13f), CircleShape)
                .padding(5.dp),
        )

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Text(hit.name, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                hit.task?.takeIf { it.isNotEmpty() }?.let {
                    Text(it, fontSize = 12.sp, color = secondaryTint)
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = RelativeStamp.list(hit.at, now, locale = Locale.getDefault()),
                    fontSize = 12.sp,
                    color = secondaryTint,
                )
            }
            Text(
                text = hit.snippet,
                fontSize = 14.sp,
                color = secondaryTint,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** Connection state, shown only when it is not "fine". */
@Composable
fun StatusBanner() {
    val session = LocalCompanion.current.session
    val status by session.status.collectAsState()
    val banner: Pair<String, Color>? = when (val current = status) {
        Session.Status.Live, Session.Status.Unpaired -> null
        Session.Status.Connecting -> "Connecting…" to secondaryTint
        is Session.Status.Offline -> current.message to Color(MausPalette.argb("orange"))
        Session.Status.Unauthorized ->
            "This phone was unpaired on the computer." to MaterialTheme.colorScheme.error
    }
    val (text, tint) = banner ?: return
    Text(
        text = text,
        fontSize = 13.sp,
        color = tint,
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 4.dp)
            .background(secondaryTint.copy(alpha = 0.12f), CircleShape)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

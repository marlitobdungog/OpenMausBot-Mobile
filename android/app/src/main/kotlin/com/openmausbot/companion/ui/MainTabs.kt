package com.openmausbot.companion.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.openmausbot.companion.R
import com.openmausbot.companion.core.Session
import com.openmausbot.companion.core.needsYou

/** The bottom bar and whichever tab is above it. Chats and what they open cover the bar. */
@Composable
internal fun TabScaffold(
    current: Destination.Tab,
    onSelect: (Destination.Tab) -> Unit,
    content: @Composable () -> Unit,
) {
    val session = LocalCompanion.current.session
    val state by session.state.collectAsState()
    val inbox by session.inbox.collectAsState()
    val waiting = remember(state, inbox) { state.needsYou(inbox).size }

    Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.weight(1f).fillMaxWidth()) { content() }
        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceContainer)
                .selectableGroup()
                .heightIn(min = 76.dp)
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TabItem("Chats", R.drawable.ic_tab_chats, current == Destination.Roster, badge = waiting) {
                onSelect(Destination.Roster)
            }
            TabItem("Routines", R.drawable.ic_tab_routines, current == Destination.Routines) {
                onSelect(Destination.Routines)
            }
            TabItem("Tools", R.drawable.ic_tab_tools, current == Destination.Tools) {
                onSelect(Destination.Tools)
            }
        }
    }
}

@Composable
private fun RowScope.TabItem(
    label: String,
    @DrawableRes icon: Int,
    selected: Boolean,
    badge: Int = 0,
    onClick: () -> Unit,
) {
    val tint = if (selected) MaterialTheme.colorScheme.onSurface else secondaryTint
    Column(
        modifier = Modifier
            .weight(1f)
            .clip(RoundedCornerShape(16.dp))
            .selectable(selected = selected, role = Role.Tab, onClick = onClick)
            .semantics(mergeDescendants = true) {
                if (badge > 0) contentDescription = "$label, $badge waiting for you"
            }
            .padding(vertical = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp),
    ) {
        Box(contentAlignment = Alignment.TopEnd) {
            Box(
                modifier = Modifier
                    .size(width = 60.dp, height = 32.dp)
                    .background(
                        if (selected) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent,
                        CircleShape,
                    ),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), contentDescription = null, tint = tint, modifier = Modifier.size(22.dp))
            }
            if (badge > 0) CountBadge(badge, Modifier.offset(x = (-6).dp, y = (-4).dp))
        }
        Text(
            text = label,
            fontSize = 12.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium,
            color = tint,
            maxLines = 1,
        )
    }
}

/** How many things wait. Said in words by whatever carries it, so it stays silent itself. */
@Composable
internal fun CountBadge(count: Int, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .defaultMinSize(minWidth = 20.dp, minHeight = 20.dp)
            .background(statusColors.attention, CircleShape)
            .padding(horizontal = 5.dp)
            .clearAndSetSemantics { },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = if (count > 99) "99+" else "$count",
            // A fixed size: scaled with the text, the badge would cover its icon.
            fontSize = with(LocalDensity.current) { 12.dp.toSp() },
            fontWeight = FontWeight.Bold,
            color = statusColors.onAttention,
        )
    }
}

/** A tab's title over the computer it is about, which is also where you change computers. */
@Composable
internal fun TabHeader(
    title: String,
    onOpenSettings: () -> Unit,
    actions: @Composable RowScope.() -> Unit = {},
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .padding(start = 20.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                fontSize = 24.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.semantics { heading() },
            )
            ComputerMenu(onOpenSettings)
        }
        actions()
    }
}

@Composable
private fun ComputerMenu(onOpenSettings: () -> Unit) {
    val session = LocalCompanion.current.session
    val haptics = rememberHaptics()
    val connection by session.connection.collectAsState()
    val connections by session.connections.collectAsState()
    val status by session.status.collectAsState()
    var open by remember { mutableStateOf(false) }
    val name = connection?.name ?: "Not connected"
    val live = status == Session.Status.Live

    Box {
        Row(
            modifier = Modifier
                .clip(RoundedCornerShape(8.dp))
                .clickable(role = Role.Button, onClickLabel = "Change computer") { open = true }
                .heightIn(min = 32.dp)
                .semantics(mergeDescendants = true) {
                    contentDescription = "Computer: $name, ${if (live) "connected" else "not connected"}"
                },
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).background(if (live) statusColors.ok else secondaryTint, CircleShape))
            Text(
                text = name,
                fontSize = 14.sp,
                color = secondaryTint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f, fill = false),
            )
            Icon(Icons.Filled.KeyboardArrowDown, contentDescription = null, tint = secondaryTint, modifier = Modifier.size(18.dp))
        }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            connections.forEach { computer ->
                val active = computer.id == connection?.id
                DropdownMenuItem(
                    text = { Text(computer.name) },
                    trailingIcon = if (active) {
                        { Icon(Icons.Filled.Check, contentDescription = "Current") }
                    } else {
                        null
                    },
                    onClick = {
                        open = false
                        if (!active) {
                            haptics.play(TactileAction.SWITCH_COMPUTER)
                            session.switchComputer(computer.id)
                        }
                    },
                )
            }
            HorizontalDivider()
            DropdownMenuItem(
                text = { Text("Connect another computer") },
                onClick = {
                    open = false
                    haptics.play(TactileAction.CONNECT_ANOTHER_COMPUTER)
                    session.beginPairing()
                },
            )
            DropdownMenuItem(
                text = { Text("Connection settings") },
                onClick = {
                    open = false
                    onOpenSettings()
                },
            )
        }
    }
}

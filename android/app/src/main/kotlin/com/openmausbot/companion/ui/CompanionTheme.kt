package com.openmausbot.companion.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.style.TextDirection

/**
 * The app's colours: near-black (or white) surfaces, one quiet blue for what can
 * be pressed, and [StatusColors] for the few things that ask for attention.
 */
private val LightColors = lightColorScheme(
    primary = Color(0xFF1F5FA6),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD6E6FA),
    onPrimaryContainer = Color(0xFF0B2A4D),
    secondary = Color(0xFF1F5FA6),
    secondaryContainer = Color(0xFFE2E4EA),
    onSecondaryContainer = Color(0xFF1B1C20),
    background = Color(0xFFFFFFFF),
    onBackground = Color(0xFF1B1C20),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B1C20),
    surfaceVariant = Color(0xFFECEDF1),
    onSurfaceVariant = Color(0xFF585B66),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF7F7F9),
    surfaceContainer = Color(0xFFF3F4F7),
    surfaceContainerHigh = Color(0xFFF0F1F4),
    surfaceContainerHighest = Color(0xFFE6E8ED),
    outline = Color(0xFF7D808B),
    outlineVariant = Color(0xFFDDDFE5),
    error = Color(0xFFB3261E),
)

private val DarkColors = darkColorScheme(
    primary = Color(0xFFA9CDF7),
    onPrimary = Color(0xFF0B1D31),
    primaryContainer = Color(0xFF23405F),
    onPrimaryContainer = Color(0xFFF2F2F4),
    secondary = Color(0xFFA9CDF7),
    secondaryContainer = Color(0xFF34363D),
    onSecondaryContainer = Color(0xFFF2F2F4),
    background = Color(0xFF111214),
    onBackground = Color(0xFFF2F2F4),
    surface = Color(0xFF111214),
    onSurface = Color(0xFFF2F2F4),
    surfaceVariant = Color(0xFF26282D),
    onSurfaceVariant = Color(0xFFABADB6),
    surfaceContainerLowest = Color(0xFF0C0D0F),
    surfaceContainerLow = Color(0xFF222428),
    surfaceContainer = Color(0xFF18191C),
    surfaceContainerHigh = Color(0xFF26282D),
    surfaceContainerHighest = Color(0xFF34363D),
    outline = Color(0xFF7C7F8A),
    outlineVariant = Color(0xFF26282D),
    error = Color(0xFFF0918A),
    onError = Color(0xFF3A0B08),
)

/**
 * The colours that mean something here and have no Material role. Each one is
 * always beside a word or a sign, never the only thing that says it.
 */
@Immutable
internal data class StatusColors(
    /** Something waits on the person. */
    val attention: Color,
    val onAttention: Color,
    /** The same, as small text on a surface. */
    val attentionText: Color,
    val attentionContainer: Color,
    val attentionOutline: Color,
    val unread: Color,
    val ok: Color,
)

private val DarkStatus = StatusColors(
    attention = Color(0xFFE5AC55),
    onAttention = Color(0xFF1B1304),
    attentionText = Color(0xFFE5AC55),
    attentionContainer = Color(0xFF221F1A),
    attentionOutline = Color(0xFF4A3F2C),
    unread = Color(0xFF8AB8F0),
    ok = Color(0xFF62C295),
)

private val LightStatus = StatusColors(
    attention = Color(0xFFE5AC55),
    onAttention = Color(0xFF1B1304),
    attentionText = Color(0xFF805000),
    attentionContainer = Color(0xFFFFF8EC),
    attentionOutline = Color(0xFFE5CFA6),
    unread = Color(0xFF2F6FBE),
    ok = Color(0xFF1B7A4E),
)

/** Follows the scheme in force rather than the system setting, so a forced theme stays whole. */
internal val statusColors: StatusColors
    @Composable get() =
        if (MaterialTheme.colorScheme.surface.luminance() < 0.5f) DarkStatus else LightStatus

/**
 * Reading direction comes from the words, not from the locale's layout.
 *
 * Compose's default is [TextDirection.Unspecified], and — unlike the platform's
 * own `TextView`, whose default is `TEXT_DIRECTION_FIRST_STRONG` — it resolves
 * straight off `LocalLayoutDirection`: an RTL locale gives *every* paragraph an
 * RTL base level, English or not. On an `ar-EG` device that produced three
 * measured defects, all of them the same bidi reordering:
 *
 *  - trailing punctuation jumped to the front — *"What do you mostly want help
 *    with?"* drew as *"?What do you mostly want help with"*, because a neutral
 *    `?` at the end of an LTR run inside an RTL paragraph resolves to the
 *    paragraph level and is reordered to the paragraph's leading edge;
 *  - a counted list came out backwards — the bot's *"1 2 3 … 20"* drew as
 *    *"16 15 … 1"*, because digits are weak, the spaces between them resolve to
 *    R, and the whole sequence lays out right to left;
 *  - one-line roster previews lost their opening characters — *"error: CUA
 *    Driver is not ready…"* drew as *"ror: CUA Driver…"*, the line being aligned
 *    to the right and ellipsised at what the paragraph thought was its start.
 *
 * [TextDirection.ContentOrLtr] resolves the base level from the first strong
 * character instead: English stays LTR with its punctuation in place, Arabic a
 * user types stays RTL, and text with no strong character at all — a bare
 * number, a timestamp, a path — falls back to LTR rather than to the locale.
 * That last fallback is the one place this goes past `TextView`'s
 * `FIRST_STRONG` (which falls back to the layout direction), and it is what
 * fixes the counted list.
 *
 * It is a choice about this product, not a fact about text, and it has a price:
 * a paragraph with no strong character is anchored LTR even when an Arabic user
 * typed it — Arabic-Indic digits, an emoji-only line, bare punctuation from the
 * composer. The choice is made for what this app actually carries: counts,
 * clock times, file paths, code and command output, read left to right whoever
 * is holding the phone. If the app ever ships an RTL translation, or grows text
 * where a neutral line should follow the reader rather than the content, this
 * is the line to come back to.
 *
 * This is only about the direction glyphs are *ordered* in. Where the box sits
 * is untouched: `Row`/`Column`, `padding(start=)`, `placeRelative` and the
 * auto-mirrored icons all keep reading `LocalLayoutDirection`, so the chrome,
 * the bubble sides and the table's mirrored columns still follow the locale.
 *
 * It is set on the theme's [Typography] rather than at every call site, so it
 * reaches whatever Compose draws under this theme — the message bubbles, the
 * roster previews, the labels — by way of `LocalTextStyle` and the
 * `MaterialTheme.typography` slots, with nothing new to remember at the next
 * call site.
 *
 * Its reach ends where the theme does. Notifications are drawn by SystemUI in
 * its own window, from strings that never pass through a Compose typography, so
 * the same policy has to be carried there inside the string itself — see
 * `notifications.NotificationText`, which anchors each notification paragraph
 * that would otherwise take the shade's base direction.
 */
private fun TextStyle.readingFromContent(): TextStyle =
    copy(textDirection = TextDirection.ContentOrLtr)

private val ContentDirectedTypography: Typography = Typography().run {
    copy(
        displayLarge = displayLarge.readingFromContent(),
        displayMedium = displayMedium.readingFromContent(),
        displaySmall = displaySmall.readingFromContent(),
        headlineLarge = headlineLarge.readingFromContent(),
        headlineMedium = headlineMedium.readingFromContent(),
        headlineSmall = headlineSmall.readingFromContent(),
        titleLarge = titleLarge.readingFromContent(),
        titleMedium = titleMedium.readingFromContent(),
        titleSmall = titleSmall.readingFromContent(),
        bodyLarge = bodyLarge.readingFromContent(),
        bodyMedium = bodyMedium.readingFromContent(),
        bodySmall = bodySmall.readingFromContent(),
        labelLarge = labelLarge.readingFromContent(),
        labelMedium = labelMedium.readingFromContent(),
        labelSmall = labelSmall.readingFromContent(),
    )
}

@Composable
fun CompanionTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(
        colorScheme = if (darkTheme) DarkColors else LightColors,
        typography = ContentDirectedTypography,
        content = content,
    )
}

/** SwiftUI's `Color.secondary` — the muted foreground everything quiet uses. */
val secondaryTint: Color
    @Composable get() = MaterialTheme.colorScheme.onSurfaceVariant

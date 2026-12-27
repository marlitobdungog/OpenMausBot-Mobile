package com.openmausbot.companion.ui

import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Surface
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/** A table inside a reply is drawn as a grid, measured off the laid-out bubble. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-420dpi")
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class MarkdownTableRenderTest {
    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    private fun show(reply: String) = compose.setContent {
        CompanionTheme(darkTheme = true) {
            Surface(Modifier.fillMaxSize()) {
                Box(Modifier.padding(16.dp)) { StreamingBubble(text = reply, reasoning = null) }
            }
        }
    }

    private fun bounds(text: String) = compose.onNodeWithText(text).fetchSemanticsNode().boundsInRoot

    @Test
    fun `columns line up, rows share a top, and a wide table scrolls`() {
        show(
            "Here are the build times. Linux is fastest at **9 min**.\n\n" +
                "| Platform | Average time over ten runs | Last run | Machine | Result |\n" +
                "|---|---:|---|---|---|\n" +
                "| Linux (x64) | 9 min | Monday morning, first attempt | **Shared runner** | Passed |\n" +
                "| Windows (arm64) | 14 min | Monday morning, second attempt | Own runner | Passed, one retry |\n\n" +
                "**Caveats:**\n\n- Source: the build log",
        )
        compose.waitForIdle()
        screenshot("table-in-reply")

        assertEquals(bounds("Platform").left, bounds("Linux (x64)").left)
        assertEquals(bounds("Linux (x64)").left, bounds("Windows (arm64)").left)
        assertEquals(bounds("9 min").right, bounds("14 min").right, 1f, "times are right-aligned")
        assertEquals(bounds("Linux (x64)").top, bounds("9 min").top)
        assertTrue(bounds("Windows (arm64)").top >= bounds("Linux (x64)").bottom)

        val range = compose
            .onNode(SemanticsMatcher.keyIsDefined(SemanticsProperties.HorizontalScrollAxisRange))
            .fetchSemanticsNode().config[SemanticsProperties.HorizontalScrollAxisRange]
        assertTrue(range.maxValue() > 0f)
    }

    @Test
    fun `a sentence in a cell wraps instead of running off`() {
        val sentence = "A long note that would otherwise push every later column a whole screen away from the first"
        show("Notes:\n\n| Item | Note |\n|---|---|\n| One | $sentence |")
        compose.waitForIdle()
        val cell = compose.onNodeWithText(sentence, substring = true).fetchSemanticsNode()
        assertTrue(cell.size.height > bounds("One").height * 1.5f, "the note takes more than one line")
    }

    private fun screenshot(name: String) = compose.runOnIdle {
        val view = compose.activity.window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        val file = File("build/outputs/transcript-screenshots/$name.png")
        file.parentFile?.mkdirs()
        file.outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }
}

package com.openmausbot.companion.core

import com.openmausbot.companion.core.TableAlignment.CENTER
import com.openmausbot.companion.core.TableAlignment.LEADING
import com.openmausbot.companion.core.TableAlignment.TRAILING
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** The cases of `ios/Tests/CompanionCoreTests/MarkdownTableTests.swift` that are about tables. */
class MarkdownTableTest {
    private fun table(
        headers: List<String>,
        vararg rows: List<String>,
        alignments: List<TableAlignment> = headers.map { LEADING },
    ) = MarkdownBlock.Table(headers, alignments, rows.toList())

    private val ab = table(listOf("A", "B"), listOf("1", "2"))

    private fun paragraph(text: String) = MarkdownBlock.Paragraph(text)

    @Test
    fun `a table between sentences is a table between paragraphs`() {
        assertEquals(
            listOf(paragraph("Lead-in"), ab, paragraph("After")),
            Markdown.blocks("Lead-in\n| A | B |\n| --- | --- |\n| 1 | 2 |\n\nAfter"),
        )
        assertEquals(
            listOf(ab, paragraph("After")),
            Markdown.blocks("| A | B |\r\n|---|---|\r\n| 1 | 2 |\r\nAfter"),
        )
    }

    @Test
    fun `a table that arrived on one line is still a table`() {
        assertEquals(
            listOf(paragraph("Lead-in"), ab, paragraph("After")),
            Markdown.blocks("Lead-in\n| A | B | |---|---| | 1 | 2 |\n\nAfter"),
        )
        assertEquals(
            listOf(table(listOf("A", "B"), listOf("", "2"), listOf("", "4"))),
            Markdown.blocks("| A | B | |---|---| | | 2 | | | 4 |"),
        )
        assertEquals(
            listOf(table(listOf("A", "B"), listOf("1", ""))),
            Markdown.blocks("| A | B | |---|---| | 1 |"),
        )
        assertEquals(listOf(ab), Markdown.blocks("| A | B | |---| | 1 | 2 |"))
    }

    @Test
    fun `a ragged row is padded, and an extra cell grows the table`() {
        assertEquals(
            listOf(table(listOf("A", "B", ""), listOf("1", "", ""), listOf("1", "2", "3"))),
            Markdown.blocks("| A | B |\n| --- | --- |\n| 1 |\n| 1 | 2 | 3 |"),
        )
    }

    @Test
    fun `colons set the alignment`() {
        assertEquals(
            listOf(
                table(
                    listOf("A", "B", "C", "D"),
                    listOf("1", "2", "3", "4"),
                    alignments = listOf(LEADING, TRAILING, CENTER, LEADING),
                ),
            ),
            Markdown.blocks("| A | B | C | D |\n| :--- | ---: | :-: |\n| 1 | 2 | 3 | 4 |"),
        )
    }

    @Test
    fun `an escaped pipe and a pipe in code do not split a cell`() {
        assertEquals(
            listOf(table(listOf("a | b", "`c|d`"), listOf("C:\\x", "2"))),
            Markdown.blocks("| a \\| b | `c|d` |\n| --- | --- |\n| C:\\x | 2 |"),
        )
    }

    @Test
    fun `outer pipes are optional, and up to three spaces of indent`() {
        assertEquals(listOf(ab), Markdown.blocks("A | B\n--- | ---\n1 | 2"))
        assertEquals(listOf(ab), Markdown.blocks("| A | B\n| - | - |\n1 | 2 |"))
        assertEquals(listOf(ab), Markdown.blocks("  | A | B |\n  | --- | --- |\n  | 1 | 2 |"))
    }

    @Test
    fun `what is not a table stays text`() {
        listOf(
            "Example: | A | B | |---|---| | 1 | 2 |",
            "| A | B | |---|---| then prose",
            "| Step | --- | Done |",
            "| A | B |",
            "this | that",
        ).forEach { assertEquals(listOf<MarkdownBlock>(paragraph(it)), Markdown.blocks(it)) }
        assertEquals(
            listOf(paragraph("Pros | Cons"), MarkdownBlock.Rule),
            Markdown.blocks("Pros | Cons\n---"),
        )
        assertEquals(
            listOf(MarkdownBlock.Code(null, "| A |\n| - |")),
            Markdown.blocks("```\n| A |\n| - |\n```"),
        )
    }

    @Test
    fun `a table under a list item is a table, and a list after a table is a list`() {
        assertEquals(
            listOf(MarkdownBlock.Bullet(0, "intro"), ab, MarkdownBlock.Bullet(0, "a | b")),
            Markdown.blocks("- intro\n  | A | B |\n  | --- | --- |\n  | 1 | 2 |\n- a | b"),
        )
    }

    @Test
    fun `no cell is lost while the reply is still arriving`() {
        val reply = "Times\n| On | Seconds |\n|---|---:|\n| Linux | `540` |\n| Windows | 840 |\n\nDone"
        for (length in 1..reply.length) {
            val partial = reply.take(length)
            val shown = Markdown.blocks(partial).joinToString("\n") {
                when (it) {
                    is MarkdownBlock.Table -> (it.headers + it.rows.flatten()).joinToString("\n")
                    is MarkdownBlock.Paragraph -> it.text
                    else -> ""
                }
            }
            Regex("\\w+").findAll(partial).forEach {
                assertTrue(it.value in shown, "lost ${it.value} at $length characters")
            }
        }
    }
}

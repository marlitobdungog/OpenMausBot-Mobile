package com.openmausbot.companion.core

/**
 * Pipe tables, read by the same rules as `ios/Sources/CompanionCore/Markdown.swift`.
 *
 * Looser than [TranscriptCards.table], which only fires when a message is nothing
 * but a table: this one finds a table among other blocks, so outer pipes are
 * optional and a ragged row is padded rather than disqualifying. What it does not
 * recognise stays a paragraph, which loses nothing.
 */
internal object MarkdownTables {
    /**
     * The table whose header is [line], with the index of the first line after
     * it, or null. [next] is the index in [lines] just past [line].
     */
    fun take(line: String, lines: List<String>, next: Int): Pair<MarkdownBlock.Table, Int>? {
        if (!isRow(line)) return null
        var index = next
        val table = if (lines.getOrNull(next)?.let(::isDelimiterRow) == true) {
            index += 1
            val headers = cells(line)
            Builder(headers, alignments(cells(lines[next]), headers.size))
        } else {
            welded(line) ?: return null
        }
        while (index < lines.size && isRow(lines[index])) {
            table.append(cells(lines[index]))
            index += 1
        }
        return table.build() to index
    }

    private class Builder(headers: List<String>, alignments: List<TableAlignment>) {
        private val headers = headers.toMutableList()
        private val alignments = alignments.toMutableList()
        private val rows = mutableListOf<List<String>>()

        /** A row wider than the header grows the table: a cell is never dropped. */
        fun append(row: List<String>) {
            while (headers.size < row.size) {
                headers += ""
                alignments += TableAlignment.LEADING
            }
            rows += row
        }

        fun build() = MarkdownBlock.Table(
            headers = headers.toList(),
            alignments = alignments.toList(),
            rows = rows.map { row -> List(headers.size) { row.getOrElse(it) { "" } } },
        )
    }

    /** Four spaces or a tab is not a table, as GFM has it. */
    private fun isRow(line: String): Boolean {
        val leading = line.takeWhile { it == ' ' || it == '\t' }
        if ('\t' in leading || leading.length > 3 || '|' !in line) return false
        val trimmed = line.trim()
        if (trimmed.startsWith('>') || trimmed.startsWith("```") || trimmed.startsWith("~~~")) return false
        if (Markdown.listItem(line) != null || Markdown.heading(trimmed) != null) return false
        return !hasOpenCodeSpan(line) && cells(line).isNotEmpty()
    }

    private fun isDelimiterRow(line: String): Boolean =
        isRow(line) && cells(line).all(DELIMITER_CELL::matches)

    private fun alignments(delimiters: List<String>, count: Int): List<TableAlignment> =
        List(count) { column ->
            val cell = delimiters.getOrElse(column) { "" }
            when {
                !cell.endsWith(':') -> TableAlignment.LEADING
                cell.startsWith(':') -> TableAlignment.CENTER
                else -> TableAlignment.TRAILING
            }
        }

    /**
     * A whole table that arrived on one line: `| A | B | |---|---| | 1 | 2 |`.
     * Null when the line is not that shape, including any line with a code span
     * or an escape, where the row boundaries would be a guess.
     */
    private fun welded(line: String): Builder? {
        val trimmed = line.trim()
        if (!trimmed.startsWith('|') || '`' in trimmed || '\\' in trimmed) return null
        val run = DELIMITER_RUN.find(trimmed) ?: return null
        val header = trimmed.substring(0, run.range.first).trim()
        val body = trimmed.substring(run.range.last + 1).trim()
        val headers = cells(header)
        if (headers.size < 2 || !header.endsWith('|')) return null
        if (body.isNotEmpty() && !body.startsWith('|')) return null

        val table = Builder(headers, alignments(cells(run.value), headers.size))
        var row = mutableListOf<String>()
        var atBoundary = false
        for (cell in cells(body)) {
            // `| 1 | 2 | | 3 | 4 |`: the gap between two rows reads as a cell.
            val isGap = atBoundary && cell.isEmpty()
            atBoundary = false
            if (isGap) continue
            row += cell
            if (row.size == headers.size) {
                table.append(row)
                row = mutableListOf()
                atBoundary = true
            }
        }
        if (row.isNotEmpty()) table.append(row)
        return table
    }

    /** Split on pipes that are neither escaped nor inside a code span. */
    private fun cells(line: String): List<String> {
        val trimmed = line.trim()
        val parts = mutableListOf<String>()
        val current = StringBuilder()
        var inCode = false
        var index = 0
        while (index < trimmed.length) {
            val character = trimmed[index++]
            when {
                character == '\\' && index < trimmed.length -> {
                    // Only the pipe's escape belongs to the grid; the rest are
                    // the inline renderer's to resolve.
                    if (trimmed[index] != '|') current.append(character)
                    current.append(trimmed[index++])
                }

                character == '|' && !inCode -> {
                    parts += current.toString().trim()
                    current.setLength(0)
                }

                else -> {
                    if (character == '`') inCode = !inCode
                    current.append(character)
                }
            }
        }
        parts += current.toString().trim()
        if (trimmed.startsWith('|') && parts.firstOrNull() == "") parts.removeAt(0)
        if (trimmed.endsWith('|') && parts.lastOrNull() == "") parts.removeAt(parts.lastIndex)
        return parts
    }

    private fun hasOpenCodeSpan(line: String): Boolean {
        var ticks = 0
        var index = 0
        while (index < line.length) {
            when (line[index]) {
                '\\' -> index += 1
                '`' -> ticks += 1
            }
            index += 1
        }
        return ticks % 2 == 1
    }

    private val DELIMITER_CELL = Regex(":?-+:?")
    private val DELIMITER_RUN = Regex("""\|(?: *:?-+:? *\|)+""")
}

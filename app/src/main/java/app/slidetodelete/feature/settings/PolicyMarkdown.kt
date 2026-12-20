package app.slidetodelete.feature.settings

/**
 * A deliberately small markdown parser for the bundled privacy policy (docs/play/privacy-policy.md). It handles
 * exactly what that file uses: `#`..`###` headings, hard-wrapped paragraphs, `- ` bullets with indented continuation
 * lines, `**bold**`, `` `code` ``, pipe tables and bare `https://` URLs. Pure Kotlin, so it is unit-tested on the JVM;
 * [PrivacyPolicyScreen] turns the blocks into Compose text.
 */
object PolicyMarkdown {

    sealed interface Block {
        data class Heading(val level: Int, val text: Inline) : Block
        data class Paragraph(val text: Inline) : Block
        data class Bullet(val text: Inline) : Block

        /** [header] is the first row; [rows] the body rows (the `|---|` separator row is dropped). */
        data class Table(val header: List<Inline>, val rows: List<List<Inline>>) : Block
    }

    enum class SpanKind { BOLD, CODE, LINK }

    /** A styled range of [Inline.text]; [end] is exclusive. [url] is set for [SpanKind.LINK]. */
    data class Span(val start: Int, val end: Int, val kind: SpanKind, val url: String? = null)

    /** Text with the markdown markers removed and their meaning kept as [spans]. */
    data class Inline(val text: String, val spans: List<Span> = emptyList())

    private val HEADING = Regex("^(#{1,6})\\s+(.*)$")
    private val TABLE_SEPARATOR = Regex("^\\|?\\s*:?-{3,}:?\\s*(\\|\\s*:?-{3,}:?\\s*)*\\|?$")
    private val URL = Regex("https?://\\S+")
    private const val URL_TRAILING_PUNCTUATION = ".,;:!?)"

    fun parse(markdown: String): List<Block> {
        val blocks = mutableListOf<Block>()
        // The block being collected: its kind and its source lines (joined with single spaces when it ends).
        var paragraph: MutableList<String>? = null
        var bullet: MutableList<String>? = null
        var table: MutableList<String>? = null

        fun flush() {
            paragraph?.let { blocks += Block.Paragraph(parseInline(it.joinToString(" "))) }
            bullet?.let { blocks += Block.Bullet(parseInline(it.joinToString(" "))) }
            table?.let { tableBlock(it)?.let(blocks::add) }
            paragraph = null
            bullet = null
            table = null
        }

        for (raw in markdown.lineSequence()) {
            val line = raw.trimEnd()
            val trimmed = line.trim()
            val heading = HEADING.find(trimmed)
            when {
                trimmed.isEmpty() -> flush()
                heading != null && !line.first().isWhitespace() -> {
                    flush()
                    blocks += Block.Heading(heading.groupValues[1].length, parseInline(heading.groupValues[2].trim()))
                }
                trimmed.startsWith("|") -> {
                    if (table == null) flush()
                    (table ?: mutableListOf<String>().also { table = it }) += trimmed
                }
                trimmed.startsWith("- ") && !line.first().isWhitespace() -> {
                    flush()
                    bullet = mutableListOf(trimmed.removePrefix("- ").trim())
                }
                // Indented or lazy continuation of the current bullet.
                bullet != null -> bullet!! += trimmed
                else -> {
                    if (paragraph == null) flush()
                    (paragraph ?: mutableListOf<String>().also { paragraph = it }) += trimmed
                }
            }
        }
        flush()
        return blocks
    }

    private fun tableBlock(lines: List<String>): Block.Table? {
        val rows = lines.filterNot { TABLE_SEPARATOR.matches(it) }.map { row ->
            row.removePrefix("|").removeSuffix("|").split('|').map { parseInline(it.trim()) }
        }
        if (rows.isEmpty()) return null
        return Block.Table(header = rows.first(), rows = rows.drop(1))
    }

    /** Strips `**` and backtick markers (only when they have a closing partner) and finds bare URLs. */
    fun parseInline(source: String): Inline {
        val out = StringBuilder()
        val spans = mutableListOf<Span>()
        var boldStart = -1
        var i = 0
        while (i < source.length) {
            when {
                source.startsWith("`", i) -> {
                    val close = source.indexOf('`', i + 1)
                    if (close > i) {
                        val start = out.length
                        out.append(source, i + 1, close)
                        spans += Span(start, out.length, SpanKind.CODE)
                        i = close + 1
                    } else {
                        out.append('`')
                        i++
                    }
                }
                source.startsWith("**", i) && boldStart >= 0 -> {
                    spans += Span(boldStart, out.length, SpanKind.BOLD)
                    boldStart = -1
                    i += 2
                }
                source.startsWith("**", i) && source.indexOf("**", i + 2) > 0 -> {
                    boldStart = out.length
                    i += 2
                }
                else -> {
                    out.append(source[i])
                    i++
                }
            }
        }
        val text = out.toString()
        URL.findAll(text).forEach { match ->
            val url = match.value.trimEnd { it in URL_TRAILING_PUNCTUATION }
            spans += Span(match.range.first, match.range.first + url.length, SpanKind.LINK, url)
        }
        return Inline(text, spans.sortedBy { it.start })
    }

    /** All visible text of [blocks], one block per line (table cells separated by newlines). For tests and search. */
    fun plainText(blocks: List<Block>): String = blocks.joinToString("\n") { block ->
        when (block) {
            is Block.Heading -> block.text.text
            is Block.Paragraph -> block.text.text
            is Block.Bullet -> block.text.text
            is Block.Table -> (listOf(block.header) + block.rows).flatten().joinToString("\n") { it.text }
        }
    }
}

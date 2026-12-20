package app.slidetodelete.feature.settings

import app.slidetodelete.feature.settings.PolicyMarkdown.Block
import app.slidetodelete.feature.settings.PolicyMarkdown.Inline
import app.slidetodelete.feature.settings.PolicyMarkdown.Span
import app.slidetodelete.feature.settings.PolicyMarkdown.SpanKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class PolicyMarkdownTest {

    private fun Inline.spanText(span: Span) = text.substring(span.start, span.end)

    @Test fun headingsOfEachLevel() {
        val blocks = PolicyMarkdown.parse("# Title\n\n## Section\n\n### Sub section")
        assertEquals(
            listOf(Block.Heading(1, Inline("Title")), Block.Heading(2, Inline("Section")), Block.Heading(3, Inline("Sub section"))),
            blocks,
        )
    }

    @Test fun hardWrappedLinesJoinIntoOneParagraph() {
        val blocks = PolicyMarkdown.parse("First line\nsecond line\nthird.\n\nNext paragraph.")
        assertEquals(
            listOf(Block.Paragraph(Inline("First line second line third.")), Block.Paragraph(Inline("Next paragraph."))),
            blocks,
        )
    }

    @Test fun headingEndsAParagraphWithoutABlankLine() {
        val blocks = PolicyMarkdown.parse("Text\n## Heading\nMore")
        assertEquals(listOf(Block.Paragraph(Inline("Text")), Block.Heading(2, Inline("Heading")), Block.Paragraph(Inline("More"))), blocks)
    }

    @Test fun bulletsWithIndentedContinuationLines() {
        val md = "Intro:\n\n- One item\n  that wraps\n  twice.\n- Two\n\nAfter."
        assertEquals(
            listOf(
                Block.Paragraph(Inline("Intro:")),
                Block.Bullet(Inline("One item that wraps twice.")),
                Block.Bullet(Inline("Two")),
                Block.Paragraph(Inline("After.")),
            ),
            PolicyMarkdown.parse(md),
        )
    }

    @Test fun paragraphDirectlyFollowedByBullets() {
        val blocks = PolicyMarkdown.parse("Lead in:\n- a\n- b")
        assertEquals(listOf(Block.Paragraph(Inline("Lead in:")), Block.Bullet(Inline("a")), Block.Bullet(Inline("b"))), blocks)
    }

    @Test fun boldAndCodeSpansLoseTheirMarkers() {
        val inline = PolicyMarkdown.parseInline("**Photos and videos** use `READ_MEDIA_IMAGES` and **`MANAGE_MEDIA`** here")
        assertEquals("Photos and videos use READ_MEDIA_IMAGES and MANAGE_MEDIA here", inline.text)
        val bold = inline.spans.filter { it.kind == SpanKind.BOLD }.map { inline.spanText(it) }
        val code = inline.spans.filter { it.kind == SpanKind.CODE }.map { inline.spanText(it) }
        assertEquals(listOf("Photos and videos", "MANAGE_MEDIA"), bold)
        assertEquals(listOf("READ_MEDIA_IMAGES", "MANAGE_MEDIA"), code)
    }

    @Test fun unmatchedMarkersStayLiteral() {
        assertEquals("a ** b ` c", PolicyMarkdown.parseInline("a ** b ` c").text)
        assertTrue(PolicyMarkdown.parseInline("a ** b ` c").spans.isEmpty())
    }

    @Test fun codeSpanKeepsMarkupCharactersInside() {
        val inline = PolicyMarkdown.parseInline("Package visibility (`<queries>`)")
        assertEquals("Package visibility (<queries>)", inline.text)
        assertEquals("<queries>", inline.spanText(inline.spans.single()))
    }

    @Test fun pipeTableBecomesRowsWithoutSeparator() {
        val md = """
            | Permission | Why |
            |---|---|
            | `POST_NOTIFICATIONS` | Progress and **results**. |
            | `MANAGE_MEDIA` (optional) | Skips the dialog. |
        """.trimIndent()
        val table = PolicyMarkdown.parse(md).single() as Block.Table
        assertEquals(listOf("Permission", "Why"), table.header.map { it.text })
        assertEquals(
            listOf(listOf("POST_NOTIFICATIONS", "Progress and results."), listOf("MANAGE_MEDIA (optional)", "Skips the dialog.")),
            table.rows.map { row -> row.map { it.text } },
        )
        assertEquals(SpanKind.CODE, table.rows[0][0].spans.single().kind)
        assertEquals(SpanKind.BOLD, table.rows[0][1].spans.single().kind)
    }

    @Test fun tableEndsBeforeFollowingHeading() {
        val blocks = PolicyMarkdown.parse("| A | B |\n|---|---|\n| 1 | 2 |\n\n### Next")
        assertEquals(2, blocks.size)
        assertTrue(blocks[0] is Block.Table)
        assertEquals(Block.Heading(3, Inline("Next")), blocks[1])
    }

    @Test fun bareUrlsBecomeLinksWithoutTrailingPunctuation() {
        val inline = PolicyMarkdown.parseInline("Published at https://example.com/a/b.md with a date. See https://example.org.")
        val links = inline.spans.filter { it.kind == SpanKind.LINK }
        assertEquals(listOf("https://example.com/a/b.md", "https://example.org"), links.map { it.url })
        assertEquals(links.map { it.url }, links.map { inline.spanText(it) })
    }

    @Test fun textWithoutUrlsHasNoLinks() {
        assertTrue(PolicyMarkdown.parseInline("no internet permission: nothing is uploaded").spans.isEmpty())
    }

    /** The real policy bundled into the APK (unit tests run with the app module as the working directory). */
    @Test fun parsesTheBundledPrivacyPolicy() {
        val file = File("../docs/play/privacy-policy.md")
        assertTrue("missing ${file.absolutePath}", file.isFile)
        val blocks = PolicyMarkdown.parse(file.readText())

        val headings = blocks.filterIsInstance<Block.Heading>()
        assertEquals(Block.Heading(1, Inline("SlideToDelete privacy policy")), blocks.first())
        assertEquals(1, headings.count { it.level == 1 })
        assertTrue(headings.count { it.level == 2 } >= 5)
        assertTrue(headings.any { it.level == 3 })
        assertTrue(blocks.filterIsInstance<Block.Bullet>().size >= 5)
        val table = blocks.filterIsInstance<Block.Table>().single()
        assertTrue(table.rows.size >= 5)
        assertTrue(table.rows.all { it.size == 2 })

        val text = PolicyMarkdown.plainText(blocks)
        assertFalse(text.contains("**"))
        assertFalse(text.contains("`"))
        assertFalse(text.contains("|"))
        assertFalse(text.lines().any { it.startsWith("#") || it.startsWith("- ") })

        val links = blocks.flatMap { block ->
            when (block) {
                is Block.Heading -> listOf(block.text)
                is Block.Paragraph -> listOf(block.text)
                is Block.Bullet -> listOf(block.text)
                is Block.Table -> (listOf(block.header) + block.rows).flatten()
            }
        }.flatMap { it.spans }.filter { it.kind == SpanKind.LINK }.map { it.url }
        assertTrue(PRIVACY_POLICY_URL in links)
    }
}

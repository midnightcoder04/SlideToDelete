package app.slidetodelete.data.categories

import app.slidetodelete.data.analysis.GrayImage
import app.slidetodelete.data.analysis.ImageSignals

/** Block statistics of one polarity (dark ink on light paper, or the inverse) and the score derived from them. */
data class DocumentEvidence(
    /** 0..1: how much this looks like a page or a screen of text. */
    val score: Float,
    /** Share of blocks that look like ink strokes on a plain background (bimodal, mostly background). */
    val ink: Float,
    /** Share of plain blocks (paper, whiteboard, screen background). */
    val flat: Float,
    /** Share of everything else: texture, gradients, objects. */
    val texture: Float,
    /** Mean light/dark changes per row and column inside ink blocks; text strokes give several, a single edge one. */
    val transitions: Float,
    /** True when the light-on-dark reading won (dark-mode screens, blackboards). */
    val inverted: Boolean,
) {
    companion object {
        val None = DocumentEvidence(0f, 0f, 0f, 1f, 0f, false)
    }
}

/**
 * A classical detector for photographed text: receipts, pages, whiteboards, slides and screens of text. The picture is
 * cut into 8x8 blocks of a greyscale copy at most [WORK_LONG_EDGE] pixels long, and each block is either plain
 * ("paper"), ink (a few dark strokes on a light background, with little in between), or texture. A text page is
 * mostly paper and ink, with ink blocks crossed by several strokes. Natural photos fail on texture (foliage, food,
 * faces, fabric); single hard edges (window frames, poles) fail on the stroke count.
 *
 * Expected weaknesses (by design: precision over coverage): a page that fills only a small part of a cluttered scene,
 * text in colours of similar brightness to its background, and very large lettering (posters) are missed.
 */
object DocumentSignal {
    const val WORK_LONG_EDGE = 384
    private const val BLOCK = 8
    private const val PIXELS = BLOCK * BLOCK

    /** 10th and 90th percentile of the 64 values of a block. */
    private const val LOW_RANK = 6
    private const val HIGH_RANK = 57

    /** Blocks whose 10-90% spread is under this are plain. */
    const val FLAT_SPREAD = 16

    /** Ink blocks need at least this spread between background and stroke. */
    const val INK_SPREAD = 48

    // Score ramps: each feature maps linearly to 0..1 between its two bounds; the score is the weakest of them.
    const val INK_LOW = 0.10f
    const val INK_HIGH = 0.22f
    const val TEXTURE_MAX = 0.40f
    const val TEXTURE_MARGIN = 0.15f
    const val TRANSITIONS_LOW = 0.85f
    const val TRANSITIONS_HIGH = 1.10f

    fun analyze(argb: IntArray, width: Int, height: Int): DocumentEvidence =
        analyze(ImageSignals.normalised(ImageSignals.grayFromArgb(argb, width, height), WORK_LONG_EDGE))

    /** Both polarities are measured; the more text-like reading is returned. */
    fun analyze(image: GrayImage): DocumentEvidence {
        if (image.width < BLOCK * 4 || image.height < BLOCK * 4) return DocumentEvidence.None
        val normal = measure(image, inverted = false)
        val inverse = measure(image, inverted = true)
        return if (inverse.score > normal.score) inverse else normal
    }

    private fun measure(image: GrayImage, inverted: Boolean): DocumentEvidence {
        val bx = image.width / BLOCK
        val by = image.height / BLOCK
        val block = IntArray(PIXELS)
        val sorted = IntArray(PIXELS)
        var flat = 0
        var ink = 0
        var texture = 0
        var transitionSum = 0.0
        for (j in 0 until by) {
            for (i in 0 until bx) {
                var k = 0
                for (y in j * BLOCK until (j + 1) * BLOCK) {
                    val row = y * image.width
                    for (x in i * BLOCK until (i + 1) * BLOCK) {
                        val v = image.pixels[row + x]
                        block[k++] = if (inverted) 255 - v else v
                    }
                }
                block.copyInto(sorted)
                sorted.sort()
                val lo = sorted[LOW_RANK]
                val hi = sorted[HIGH_RANK]
                val spread = hi - lo
                when {
                    spread < FLAT_SPREAD -> flat++
                    spread >= INK_SPREAD && isInk(block, lo, hi) -> {
                        ink++
                        transitionSum += transitions(block, (lo + hi) / 2.0)
                    }
                    else -> texture++
                }
            }
        }
        val n = (bx * by).toFloat()
        val inkShare = ink / n
        val textureShare = texture / n
        val meanTransitions = if (ink > 0) (transitionSum / ink).toFloat() else 0f
        return DocumentEvidence(
            score = score(inkShare, textureShare, meanTransitions),
            ink = inkShare,
            flat = flat / n,
            texture = textureShare,
            transitions = meanTransitions,
            inverted = inverted,
        )
    }

    /** At least half the block near its bright level, some of it near its dark level, little in between. */
    private fun isInk(block: IntArray, lo: Int, hi: Int): Boolean {
        val spread = hi - lo
        val brightFrom = hi - spread * 0.3
        val darkTo = lo + spread * 0.3
        var bright = 0
        var dark = 0
        for (v in block) {
            if (v >= brightFrom) bright++ else if (v <= darkTo) dark++
        }
        val middle = PIXELS - bright - dark
        return bright >= PIXELS * 0.5 && dark >= PIXELS * 0.05 && middle <= PIXELS * 0.3
    }

    /** Light/dark changes along every row and column of the block, per row/column. */
    private fun transitions(block: IntArray, threshold: Double): Double {
        var changes = 0
        for (y in 0 until BLOCK) {
            for (x in 1 until BLOCK) {
                if ((block[y * BLOCK + x] < threshold) != (block[y * BLOCK + x - 1] < threshold)) changes++
            }
        }
        for (x in 0 until BLOCK) {
            for (y in 1 until BLOCK) {
                if ((block[y * BLOCK + x] < threshold) != (block[(y - 1) * BLOCK + x] < threshold)) changes++
            }
        }
        return changes / (2.0 * BLOCK)
    }

    fun score(ink: Float, texture: Float, transitions: Float): Float = minOf(
        ramp(ink, INK_LOW, INK_HIGH),
        ramp(TEXTURE_MAX - texture, 0f, TEXTURE_MARGIN),
        ramp(transitions, TRANSITIONS_LOW, TRANSITIONS_HIGH),
    )

    internal fun ramp(x: Float, low: Float, high: Float): Float = ((x - low) / (high - low)).coerceIn(0f, 1f)
}

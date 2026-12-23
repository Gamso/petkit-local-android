package org.petkitlocal.feature.device.litter.guide

import androidx.compose.foundation.Canvas
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextOverflow
import org.petkitlocal.core.designsystem.theme.PkTheme
import org.petkitlocal.feature.device.common.guide.DRAWING_RATIO
import org.petkitlocal.feature.device.litter.roundRect

/** What a step of the litter box's guides draws. */
internal enum class LitterSketch {
    /** A bag being lowered into the open waste bin. */
    NewBag,

    /** The remover going up onto the sifter. */
    ClipOn,

    /** The drum and its litter, with the bin under it. */
    Ready,

    /** The drum turning, its litter falling into the bin. */
    Emptying,

    /** The remover pinched and pulled off the sifter. */
    TakeOff,

    /** The bin filled to the brim. */
    BinFull,

    /** The box standing still. */
    Still,

    /** Litter poured in, below the line. */
    Pour,

    /** The drum going back to its place. */
    BackInPlace,

    /** The litter spread evenly. */
    Level,
}

/**
 * Our own schematic drawings, made of plain shapes: no PetKit artwork, and no claim to be what
 * the parts look like. Decorative: each step's words say all of it, so TalkBack skips them.
 */
@Composable
internal fun LitterGuideDrawing(sketch: LitterSketch, modifier: Modifier = Modifier) {
    val colors = PkTheme.colors
    val measurer = rememberTextMeasurer()
    val pen = Pen(
        line = colors.onSurfaceMuted,
        body = colors.surface,
        hollow = colors.surfaceMuted,
        litter = colors.secondary,
        accent = colors.accent,
        bag = colors.accentContainer,
        warning = colors.warning,
        maxStyle = MaxLabel(measurer, PkTheme.typography.labelMedium.copy(color = colors.warning)),
    )
    Canvas(modifier) {
        val scene = Scene(this, pen, size.width / WIDTH)
        when (sketch) {
            LitterSketch.NewBag -> scene.newBag()
            LitterSketch.ClipOn -> scene.remover(on = true)
            LitterSketch.Ready -> scene.box(litter = 1f)
            LitterSketch.Emptying -> scene.emptying()
            LitterSketch.TakeOff -> scene.remover(on = false)
            LitterSketch.BinFull -> scene.binFull()
            LitterSketch.Still -> scene.still()
            LitterSketch.Pour -> scene.pour()
            LitterSketch.BackInPlace -> scene.turning()
            LitterSketch.Level -> scene.level()
        }
    }
}

private class MaxLabel(val measurer: TextMeasurer, val style: androidx.compose.ui.text.TextStyle)

@Suppress("LongParameterList") // One colour per thing drawn.
private class Pen(
    val line: Color,
    val body: Color,
    val hollow: Color,
    val litter: Color,
    val accent: Color,
    val bag: Color,
    val warning: Color,
    val maxStyle: MaxLabel,
)

/** The drawings are made on a grid [WIDTH] units across. */
private const val WIDTH = 120f
private const val HEIGHT = WIDTH / DRAWING_RATIO

@Suppress("MagicNumber", "TooManyFunctions") // Positions on the drawing; one function per sketch or part.
private class Scene(private val scope: DrawScope, private val pen: Pen, private val u: Float) {
    private val outline = Stroke(1.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)
    private val bold = Stroke(2.4f * u, cap = StrokeCap.Round, join = StrokeJoin.Round)

    private fun at(x: Float, y: Float) = Offset(x * u, y * u)

    private fun rect(l: Float, t: Float, r: Float, b: Float, radius: Float, fill: Color, stroke: Color? = pen.line) {
        scope.roundRect(fill, l, t, r, b, radius, u)
        stroke?.let { scope.roundRect(it, l, t, r, b, radius, u, outline) }
    }

    private fun shape(color: Color, style: Stroke? = null, build: Path.() -> Unit) {
        val path = Path().apply(build)
        if (style == null) scope.drawPath(path, color) else scope.drawPath(path, color, style = style)
    }

    private fun Path.to(x: Float, y: Float) = lineTo(x * u, y * u)

    private fun Path.from(x: Float, y: Float) = moveTo(x * u, y * u)

    private fun Path.curve(cx: Float, cy: Float, x: Float, y: Float) = quadraticTo(cx * u, cy * u, x * u, y * u)

    /** An arrow along one axis, its head at ([x2], [y2]). */
    private fun arrow(x1: Float, y1: Float, x2: Float, y2: Float, color: Color = pen.accent) {
        val dx = (x2 - x1).coerceIn(-1f, 1f) * 4f
        val dy = (y2 - y1).coerceIn(-1f, 1f) * 4f
        shape(color, bold) {
            from(x1, y1)
            to(x2, y2)
            from(x2 - dx - dy, y2 - dy - dx)
            to(x2, y2)
            to(x2 - dx + dy, y2 - dy + dx)
        }
    }

    private fun dots(vararg points: Pair<Float, Float>) =
        points.forEach { (x, y) -> scope.drawCircle(pen.litter, 1.5f * u, at(x, y)) }

    // --- the box, seen from the front -------------------------------------------------------------

    /** The box: its drum's opening holds [litter], 0 (none) to 1. */
    fun box(litter: Float) {
        rect(28f, 52f, 92f, 74f, 6f, pen.body)
        rect(40f, 60f, 80f, 70f, 3f, pen.hollow)
        rect(30f, 6f, 90f, 58f, 25f, pen.body)
        opening(litter)
    }

    private fun opening(litter: Float) {
        val topLeft = at(41f, 14f)
        val size = Size(38f * u, 36f * u)
        scope.drawOval(pen.hollow, topLeft, size)
        if (litter > 0f) {
            val half = 25f + 40f * litter
            scope.drawArc(pen.litter, 90f - half, 2 * half, useCenter = false, topLeft = topLeft, size = size)
        }
        scope.drawOval(pen.line, topLeft, size, style = outline)
    }

    /** Two arcs around the opening's centre: the drum turns. */
    private fun turnArrows() {
        val radius = 10f
        val centre = 60f to 30f
        for (start in listOf(200f, 20f)) {
            scope.drawArc(
                pen.accent,
                start,
                110f,
                useCenter = false,
                topLeft = at(centre.first - radius, centre.second - radius),
                size = Size(2 * radius * u, 2 * radius * u),
                style = bold,
            )
        }
        shape(pen.accent, bold) {
            from(65f, 18.5f)
            to(67.2f, 23f)
            to(62.2f, 24.2f)
            from(55f, 41.5f)
            to(52.8f, 37f)
            to(57.8f, 35.8f)
        }
    }

    fun turning() {
        box(litter = 0f)
        turnArrows()
    }

    fun emptying() {
        box(litter = 0f)
        turnArrows()
        dots(52f to 54f, 60f to 53f, 68f to 54f, 56f to 57.5f, 64f to 57.5f)
        rect(42f, 65f, 78f, 69f, 2f, pen.litter, stroke = null)
    }

    /** The drum still, two bars in it. */
    fun still() {
        box(litter = 0.35f)
        rect(53f, 21f, 57.5f, 36f, 2f, pen.warning, stroke = null)
        rect(62.5f, 21f, 67f, 36f, 2f, pen.warning, stroke = null)
    }

    // --- the waste bin, seen open from the side ----------------------------------------------------

    private fun bin() {
        shape(pen.body) { binOutline() }
        shape(pen.line, outline) { binOutline() }
    }

    private fun Path.binOutline() {
        from(32f, 38f)
        to(36f, 68f)
        curve(36.5f, 72f, 41f, 72f)
        to(79f, 72f)
        curve(83.5f, 72f, 84f, 68f)
        to(88f, 38f)
        close()
    }

    /** The bag's edge, folded over the bin's rim. */
    private fun bagRim() {
        rect(29f, 34f, 91f, 42f, 4f, pen.bag)
    }

    fun newBag() {
        bin()
        shape(pen.bag) { sack() }
        shape(pen.line, outline) { sack() }
        bagRim()
        arrow(60f, 8f, 60f, 26f)
    }

    private fun Path.sack() {
        from(37f, 42f)
        to(41f, 63f)
        curve(42f, 68f, 47f, 68f)
        to(73f, 68f)
        curve(78f, 68f, 79f, 63f)
        to(83f, 42f)
        close()
    }

    fun binFull() {
        bin()
        shape(pen.litter) {
            from(33f, 36f)
            curve(40f, 22f, 52f, 22f)
            curve(60f, 14f, 70f, 22f)
            curve(82f, 24f, 87f, 36f)
            close()
        }
        bagRim()
        shape(pen.warning) {
            from(60f, 46f)
            to(70f, 63f)
            curve(71f, 65f, 68.5f, 65f)
            to(51.5f, 65f)
            curve(49f, 65f, 50f, 63f)
            close()
        }
        scope.drawLine(pen.body, at(60f, 52f), at(60f, 58f), 2f * u, StrokeCap.Round)
        scope.drawCircle(pen.body, 1.2f * u, at(60f, 61.6f))
    }

    // --- the remover under the sifter --------------------------------------------------------------

    fun remover(on: Boolean) {
        // The sifter: a grid across the drum.
        rect(22f, 8f, 98f, 28f, 5f, pen.body)
        for (i in 0..8) {
            val x = 29f + i * 7.3f
            rect(x, 12f, x + 3.4f, 24f, 1.6f, pen.hollow)
        }
        // The remover, a bar of the same width with a raised part to hold it by.
        rect(28f, 44f, 92f, 56f, 4f, pen.bag)
        rect(50f, 52f, 70f, 66f, 4f, pen.accent, stroke = null)
        if (on) {
            arrow(38f, 40f, 38f, 31.5f)
            arrow(82f, 40f, 82f, 31.5f)
        } else {
            arrow(38f, 31f, 38f, 40f)
            arrow(82f, 31f, 82f, 40f)
            // Pinched from both sides.
            arrow(32f, 63f, 46f, 63f)
            arrow(88f, 63f, 74f, 63f)
        }
    }

    // --- the drum, close up ------------------------------------------------------------------------

    /** The drum's lower half filled up to [level] (its height on the drawing), and the MAX line. */
    private fun drum(level: Float, label: Boolean) {
        val radius = 34f
        val centre = at(60f, HEIGHT / 2)
        val size = Size(2 * radius * u, 2 * radius * u)
        val topLeft = at(60f - radius, HEIGHT / 2 - radius)
        scope.drawCircle(pen.body, radius * u, centre)
        val sine = ((level - HEIGHT / 2) / radius).toDouble()
        val start = Math.toDegrees(Math.asin(sine)).toFloat()
        scope.drawArc(pen.litter, start, 180f - 2 * start, useCenter = false, topLeft = topLeft, size = size)
        scope.drawCircle(pen.line, radius * u, centre, style = outline)
        if (label) maxLine()
    }

    private fun maxLine() {
        for (i in 0..5) {
            val x = 28f + i * 7f
            scope.drawLine(pen.warning, at(x, 47f), at(x + 4f, 47f), 1.6f * u, StrokeCap.Round)
        }
        val text = pen.maxStyle.measurer.measure(MAX, pen.maxStyle.style, TextOverflow.Clip, softWrap = false)
        scope.drawText(text, topLeft = at(72f, 47f) - Offset(0f, text.size.height / 2f))
    }

    fun pour() {
        drum(level = 53f, label = true)
        // A bag of litter tipped over the opening.
        shape(pen.bag) { pouch() }
        shape(pen.line, outline) { pouch() }
        dots(53f to 24f, 57f to 30f, 52f to 34f, 58f to 38f, 54f to 42f)
    }

    private fun Path.pouch() {
        from(20f, 6f)
        to(38f, 2f)
        to(52f, 16f)
        to(47f, 22f)
        to(26f, 24f)
        close()
    }

    fun level() {
        drum(level = 48f, label = false)
        arrow(60f, 38f, 42f, 38f)
        arrow(60f, 38f, 78f, 38f)
    }

    private companion object {
        /** The word printed on the boxes themselves, in every language. */
        const val MAX = "MAX"
    }
}

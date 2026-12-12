package com.example.temupikmin

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View

/**
 * "Sprig", the TemuPikmin buddy: a round seed that sprouts and grows as the
 * participant's reviewed green trips add up. Drawn entirely from rounded
 * shapes on a 100 x 100 grid, so it scales to any size and needs no assets.
 */
class MascotView(
    context: Context,
    var stage: Int,
    var mood: Mood,
    var bodyColor: Int = Color.parseColor("#F7D27A"),
) : View(context) {

    enum class Mood { HAPPY, CHEER, SLEEPY }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val ink = Color.parseColor("#3E2B13")
    private val stem = Color.parseColor("#3E8E41")
    private val leaf = Color.parseColor("#6CC24A")

    override fun onDraw(canvas: Canvas) {
        val unit = minOf(width, height) / 100f
        canvas.save()
        canvas.translate((width - 100 * unit) / 2, (height - 100 * unit) / 2)
        canvas.scale(unit, unit)
        draw100(canvas)
        canvas.restore()
    }

    private fun draw100(c: Canvas) {
        val s = stage.coerceIn(0, Growth.STAGES - 1)
        oval(c, 28f, 88f, 72f, 96f, Color.argb(30, 0, 0, 0))

        // Stubby arms appear once Sprig is strong enough to flex.
        if (s >= 3 || mood == Mood.CHEER) {
            if (mood == Mood.CHEER) {
                bordered(c, 12f, 34f, 27f, 54f, bodyColor)
                bordered(c, 73f, 34f, 88f, 54f, bodyColor)
            } else {
                bordered(c, 11f, 66f, 26f, 79f, bodyColor)
                bordered(c, 74f, 66f, 89f, 79f, bodyColor)
            }
        }

        bordered(c, 20f, 35f, 80f, 89f, bodyColor)
        oval(c, 30f, 42f, 46f, 52f, Color.argb(90, 255, 255, 255))

        val stemLength = floatArrayOf(0f, 8f, 12f, 15f, 18f)[s]
        val top = 36f - stemLength
        if (s >= 1) {
            stroke(c, stem, 3f)
            c.drawLine(50f, 36f, 50f, top, line)
            val size = floatArrayOf(0f, 10f, 15f, 17f, 19f)[s]
            if (s >= 3) {
                val mid = 36f - stemLength * 0.45f
                leafShape(c, 50f, mid, 11f, 200f)
                leafShape(c, 50f, mid, 11f, -20f)
            }
            leafShape(c, 50f, top, size, -150f)
            leafShape(c, 50f, top, size, -30f)
        }
        if (s >= 4) {
            fill.color = Color.parseColor("#FF8FB1")
            for (k in 0 until 5) {
                val a = Math.toRadians(-90.0 + k * 72.0)
                c.drawCircle(50f + 5f * Math.cos(a).toFloat(), top - 4f + 5f * Math.sin(a).toFloat(), 4f, fill)
            }
            fill.color = Color.parseColor("#FFD54F")
            c.drawCircle(50f, top - 4f, 3.5f, fill)
            c.drawCircle(12f, 22f, 2.5f, fill)
            c.drawCircle(88f, 24f, 2.5f, fill)
        }

        // Face
        if (mood == Mood.SLEEPY) {
            stroke(c, ink, 2.5f)
            c.drawArc(RectF(35f, 57f, 44f, 65f), 0f, 180f, false, line)
            c.drawArc(RectF(56f, 57f, 65f, 65f), 0f, 180f, false, line)
        } else {
            oval(c, 36f, 56f, 43f, 66f, ink)
            oval(c, 57f, 56f, 64f, 66f, ink)
            fill.color = Color.WHITE
            c.drawCircle(41f, 59f, 1.3f, fill)
            c.drawCircle(62f, 59f, 1.3f, fill)
        }
        oval(c, 30f, 66f, 38f, 71f, Color.argb(180, 255, 154, 162))
        oval(c, 62f, 66f, 70f, 71f, Color.argb(180, 255, 154, 162))
        when (mood) {
            // Smiles lean to one side: asymmetry reads as more alive.
            Mood.HAPPY -> { stroke(c, ink, 2.5f); c.drawArc(RectF(44f, 64f, 58f, 74f), 20f, 140f, false, line) }
            Mood.CHEER -> { fill.color = Color.parseColor("#8B2F2F"); c.drawArc(RectF(43f, 64f, 59f, 78f), 0f, 180f, true, fill) }
            Mood.SLEEPY -> {
                stroke(c, ink, 2f)
                c.drawOval(RectF(48f, 70f, 53f, 74f), line)
                fill.color = ink
                fill.textSize = 11f
                fill.isFakeBoldText = true
                c.drawText("z", 76f, 36f, fill)
            }
        }
    }

    private fun leafShape(c: Canvas, x: Float, y: Float, length: Float, angle: Float) {
        val path = Path().apply {
            moveTo(0f, 0f)
            quadTo(length / 2, -length * 0.45f, length, 0f)
            quadTo(length / 2, length * 0.45f, 0f, 0f)
            close()
        }
        c.save()
        c.translate(x, y)
        c.rotate(angle)
        fill.color = leaf
        c.drawPath(path, fill)
        stroke(c, stem, 1.8f)
        c.drawPath(path, line)
        c.restore()
    }

    private fun bordered(c: Canvas, l: Float, t: Float, r: Float, b: Float, colour: Int) {
        oval(c, l, t, r, b, colour)
        stroke(c, darker(colour), 2.5f)
        c.drawOval(RectF(l, t, r, b), line)
    }

    private fun oval(c: Canvas, l: Float, t: Float, r: Float, b: Float, colour: Int) {
        fill.color = colour
        c.drawOval(RectF(l, t, r, b), fill)
    }

    private fun stroke(@Suppress("UNUSED_PARAMETER") c: Canvas, colour: Int, width: Float) {
        line.color = colour
        line.strokeWidth = width
    }

    private fun darker(colour: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(colour, hsv)
        hsv[2] *= 0.72f
        return Color.HSVToColor(hsv)
    }
}

/** Growth rules, kept in one place so the buddy, avatars and progress bar agree. */
object Growth {
    const val STAGES = 5
    /** Reviewed scenario kg CO2e needed to reach each stage. */
    val THRESHOLD_KG = doubleArrayOf(0.0, 1.0, 5.0, 15.0, 40.0)
    val NAMES = intArrayOf(
        R.string.sprig_stage_0, R.string.sprig_stage_1, R.string.sprig_stage_2,
        R.string.sprig_stage_3, R.string.sprig_stage_4,
    )

    fun stage(grams: Long): Int {
        val kg = grams / 1000.0
        return THRESHOLD_KG.indexOfLast { kg >= it }.coerceAtLeast(0)
    }

    /** Kilograms still needed for the next stage, or null at the top stage. */
    fun toNext(grams: Long): Double? {
        val next = stage(grams) + 1
        return if (next >= STAGES) null else THRESHOLD_KG[next] - grams / 1000.0
    }

    /** 0..1 progress within the current stage. */
    fun progress(grams: Long): Float {
        val s = stage(grams)
        if (s >= STAGES - 1) return 1f
        val low = THRESHOLD_KG[s]; val high = THRESHOLD_KG[s + 1]
        return ((grams / 1000.0 - low) / (high - low)).toFloat().coerceIn(0f, 1f)
    }
}

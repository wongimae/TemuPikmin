package com.example.temupikmin

import android.content.Context
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView

/** One leaderboard row as returned by GET /v1/carbon. */
data class BoardRow(val rank: Int, val member: Long, val grams: Long)

/**
 * "Sprout Garden" leaderboard: a chunky game-style header, a podium for the top
 * three, and cream cards for everyone else. Built from plain views and shape
 * drawables, so it needs no image assets. Each avatar is that traveller's own
 * Sprig (see MascotView), grown to their stage and tinted by member number.
 */
object LeaderboardView {
    private val SKY_TOP = Color.parseColor("#2E7D32")
    private val SKY_BOTTOM = Color.parseColor("#66BB6A")
    private val CREAM = Color.parseColor("#FFF6DC")
    private val CREAM_EDGE = Color.parseColor("#E8D3A0")
    private val INK = Color.parseColor("#3E2B13")
    private val YOU = Color.parseColor("#43A047")
    private val GOLD = intArrayOf(Color.parseColor("#FFE36E"), Color.parseColor("#F9B701"))
    private val SILVER = intArrayOf(Color.parseColor("#EEF3FA"), Color.parseColor("#B7C4D6"))
    private val BRONZE = intArrayOf(Color.parseColor("#FFB877"), Color.parseColor("#E07A2E"))
    fun build(context: Context, rows: List<BoardRow>, me: Long, onBack: () -> Unit): View {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(SKY_TOP, SKY_BOTTOM))
            setPadding(dp(context, 12), dp(context, 16), dp(context, 12), dp(context, 16))
        }
        root.addView(title(context))
        root.addView(note(context, context.uiText(R.string.carbon_explain)))
        root.addView(buddy(context, rows.firstOrNull { it.member == me }))

        if (rows.isEmpty()) {
            root.addView(card(context, CREAM, CREAM_EDGE).apply {
                addView(text(context, "🌱", 40f).apply { gravity = Gravity.CENTER })
                addView(text(context, context.uiText(R.string.carbon_empty), 16f, bold = true).apply { gravity = Gravity.CENTER })
            })
        } else {
            root.addView(podium(context, rows.take(3), me))
            rows.drop(3).forEach { root.addView(row(context, it, me)) }
        }

        root.addView(TextView(context).apply {
            text = context.uiText(R.string.msg_17_back)
            setTextColor(Color.WHITE)
            textSize = 16f
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(context, 12), 0, dp(context, 12))
            background = pill(context, intArrayOf(Color.parseColor("#FF8A3D"), Color.parseColor("#F4511E")), Color.parseColor("#B53A12"))
            setOnClickListener { onBack() }
            layoutParams = margins(context, top = 16)
        })
        return root  // The trip screen already scrolls.
    }

    private fun title(context: Context) = TextView(context).apply {
        text = "🌿 " + context.uiText(R.string.carbon_board) + " 🌿"
        textSize = 26f
        typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
        setTextColor(Color.parseColor("#FFF3B0"))
        setShadowLayer(6f, 0f, 4f, Color.parseColor("#1B5E20"))
        gravity = Gravity.CENTER
        setPadding(0, dp(context, 8), 0, dp(context, 4))
    }

    private fun note(context: Context, value: String) = TextView(context).apply {
        text = value
        textSize = 12f
        setTextColor(Color.parseColor("#F1F8E9"))
        gravity = Gravity.CENTER
        setPadding(dp(context, 8), 0, dp(context, 8), dp(context, 12))
    }

    private fun podium(context: Context, top: List<BoardRow>, me: Long): View {
        val stage = LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.BOTTOM
            setPadding(dp(context, 6), dp(context, 10), dp(context, 6), dp(context, 10))
            background = rounded(context, Color.parseColor("#A5D6A7"), Color.parseColor("#2E7D32"), 22)
            layoutParams = margins(context, bottom = 12)
        }
        // Classic podium order: 2nd, 1st, 3rd, with 1st standing tallest.
        val order = listOf(1, 0, 2)
        order.forEach { index ->
            val entry = top.getOrNull(index)
            val colours = when (index) { 0 -> GOLD; 1 -> SILVER; else -> BRONZE }
            val height = when (index) { 0 -> 190; 1 -> 160; else -> 145 }
            stage.addView(step(context, entry, colours, height, entry?.member == me),
                LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, if (index == 0) 1.15f else 1f).apply {
                    marginStart = dp(context, 4); marginEnd = dp(context, 4)
                })
        }
        return stage
    }

    private fun step(context: Context, entry: BoardRow?, colours: IntArray, height: Int, isMe: Boolean): View {
        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
        }
        if (entry == null) return column
        if (entry.rank == 1) column.addView(text(context, "👑", 22f).apply { gravity = Gravity.CENTER })
        column.addView(avatarTile(context, entry, 56))
        column.addView(LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            minimumHeight = dp(context, height - 70)
            setPadding(dp(context, 4), dp(context, 8), dp(context, 4), dp(context, 8))
            background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colours).apply {
                cornerRadius = dp(context, 16).toFloat()
                setStroke(dp(context, if (isMe) 4 else 2), if (isMe) YOU else darker(colours[1]))
            }
            addView(text(context, name(context, entry, isMe), 13f, bold = true).apply { gravity = Gravity.CENTER; maxLines = 2 })
            addView(text(context, context.uiText(R.string.carbon_kg, entry.grams / 1000.0), 18f, bold = true).apply { gravity = Gravity.CENTER })
            addView(text(context, "CO₂e", 10f).apply { gravity = Gravity.CENTER })
            addView(medal(context, entry.rank, darker(colours[1])))
        }, margins(context, top = -8))
        return column
    }

    private fun row(context: Context, entry: BoardRow, me: Long): View {
        val isMe = entry.member == me
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 12), dp(context, 8), dp(context, 14), dp(context, 8))
            background = rounded(context, if (isMe) Color.parseColor("#E8F5E9") else CREAM, if (isMe) YOU else CREAM_EDGE, 18, if (isMe) 4 else 2)
            layoutParams = margins(context, bottom = 8)
            addView(text(context, entry.rank.toString(), 22f, bold = true).apply {
                setTextColor(Color.parseColor("#8D6E63"))
                minWidth = dp(context, 34)
            })
            addView(avatarTile(context, entry, 46))
            addView(text(context, name(context, entry, isMe), 16f, bold = true).apply {
                setPadding(dp(context, 10), 0, 0, 0)
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                gravity = Gravity.END
                addView(text(context, context.uiText(R.string.carbon_unit), 10f).apply { setTextColor(Color.parseColor("#8D6E63")) })
                addView(text(context, "%.2f".format(entry.grams / 1000.0), 18f, bold = true))
            })
        }
    }

    private fun name(context: Context, entry: BoardRow, isMe: Boolean): String {
        val base = context.uiText(R.string.carbon_traveller, entry.member)
        return if (isMe) base + "\n" + context.uiText(R.string.carbon_you) else base
    }

    /** Each traveller's avatar is their own Sprig, grown to their stage. */
    private fun avatarTile(context: Context, entry: BoardRow, size: Int) = FrameLayout(context).apply {
        val hue = (Math.floorMod(entry.member * 47, 360L)).toFloat()
        background = rounded(context, Color.HSVToColor(floatArrayOf(hue, 0.22f, 1f)), Color.WHITE, 14, 3)
        layoutParams = LinearLayout.LayoutParams(dp(context, size), dp(context, size))
        val body = Color.HSVToColor(floatArrayOf((hue + 180f) % 360f, 0.45f, 1f))
        addView(MascotView(context, Growth.stage(entry.grams), MascotView.Mood.HAPPY, body),
            FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
    }

    /** The participant's own Sprig, its stage and how far to the next one. */
    private fun buddy(context: Context, mine: BoardRow?): View {
        val grams = mine?.grams ?: 0L
        val stage = Growth.stage(grams)
        val mood = when {
            grams == 0L -> MascotView.Mood.SLEEPY
            mine != null && mine.rank <= 3 -> MascotView.Mood.CHEER
            else -> MascotView.Mood.HAPPY
        }
        return LinearLayout(context).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(context, 12), dp(context, 10), dp(context, 14), dp(context, 10))
            background = rounded(context, CREAM, CREAM_EDGE, 22, 3)
            layoutParams = margins(context, bottom = 12)
            addView(MascotView(context, stage, mood), LinearLayout.LayoutParams(dp(context, 96), dp(context, 96)))
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(context, 12), 0, 0, 0)
                addView(text(context, context.uiText(R.string.sprig_title), 13f).apply { setTextColor(Color.parseColor("#8D6E63")) })
                addView(text(context, context.uiText(Growth.NAMES[stage]), 20f, bold = true))
                addView(progressBar(context, Growth.progress(grams)))
                val next = Growth.toNext(grams)
                addView(text(context, if (next == null) context.uiText(R.string.sprig_max)
                    else context.uiText(R.string.sprig_next, next), 12f))
                addView(text(context, context.uiText(R.string.sprig_hint), 11f).apply { setTextColor(Color.parseColor("#8D6E63")) })
            }, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        }
    }

    private fun progressBar(context: Context, fraction: Float) = FrameLayout(context).apply {
        background = rounded(context, Color.parseColor("#EADFC4"), Color.parseColor("#EADFC4"), 8, 0)
        layoutParams = LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, dp(context, 14)).apply {
            topMargin = dp(context, 6); bottomMargin = dp(context, 4)
        }
        addView(View(context).apply {
            background = GradientDrawable(GradientDrawable.Orientation.LEFT_RIGHT,
                intArrayOf(Color.parseColor("#9CCC65"), Color.parseColor("#43A047"))).apply { cornerRadius = dp(context, 8).toFloat() }
        }, FrameLayout.LayoutParams(0, FrameLayout.LayoutParams.MATCH_PARENT))
        // Size the fill once the bar's width is known; keep a sliver visible at 0.
        post {
            val fillView = getChildAt(0)
            fillView.layoutParams = FrameLayout.LayoutParams(maxOf(dp(context, 14), (width * fraction).toInt()), FrameLayout.LayoutParams.MATCH_PARENT)
            fillView.requestLayout()
        }
    }

    private fun medal(context: Context, rank: Int, colour: Int) = TextView(context).apply {
        text = rank.toString()
        textSize = 15f
        typeface = Typeface.DEFAULT_BOLD
        setTextColor(Color.WHITE)
        gravity = Gravity.CENTER
        background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(colour)
            setStroke(dp(context, 3), Color.WHITE)
        }
        layoutParams = LinearLayout.LayoutParams(dp(context, 32), dp(context, 32)).apply {
            topMargin = dp(context, 6); gravity = Gravity.CENTER_HORIZONTAL
        }
    }

    private fun card(context: Context, fill: Int, edge: Int) = LinearLayout(context).apply {
        orientation = LinearLayout.VERTICAL
        setPadding(dp(context, 16), dp(context, 24), dp(context, 16), dp(context, 24))
        background = rounded(context, fill, edge, 20)
    }

    private fun text(context: Context, value: String, size: Float, bold: Boolean = false) = TextView(context).apply {
        text = value
        textSize = size
        setTextColor(INK)
        if (bold) typeface = Typeface.DEFAULT_BOLD
    }

    private fun rounded(context: Context, fill: Int, edge: Int, radius: Int, stroke: Int = 2) = GradientDrawable().apply {
        setColor(fill)
        cornerRadius = dp(context, radius).toFloat()
        setStroke(dp(context, stroke), edge)
    }

    private fun pill(context: Context, colours: IntArray, edge: Int) =
        GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, colours).apply {
            cornerRadius = dp(context, 28).toFloat()
            setStroke(dp(context, 3), edge)
        }

    private fun darker(colour: Int): Int {
        val hsv = FloatArray(3)
        Color.colorToHSV(colour, hsv)
        hsv[2] *= 0.75f
        return Color.HSVToColor(hsv)
    }

    private fun margins(context: Context, top: Int = 0, bottom: Int = 0) =
        LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
            topMargin = dp(context, top); bottomMargin = dp(context, bottom)
        }

    private fun dp(context: Context, value: Int) =
        TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), context.resources.displayMetrics).toInt()
}

package com.yulemdokeyboard.ime

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin

/**
 * Emoji o'rniga jiddiy, bir rangli (oq yoki qora) chiziqli ikonkalar.
 * Hammasi 24x24 koordinata setkasida chiziladi va o'lchamga qarab masshtablanadi.
 */
class IconView(
    context: Context,
    var type: Type,
    var color: Int,
    var filled: Boolean = false
) : View(context) {

    enum class Type {
        SMILE, KEYBOARD, CLIPBOARD, GEAR, PIN, CLOSE, TRASH, CHECK, FONT,
        CLOCK, HAND, PAW, FOOD, BALL, CAR, BULB, HEART, FLAG, BACKSPACE, SEARCH, MORE, GRID
    }

    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        strokeWidth = 1.9f
    }
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }

    override fun onDraw(canvas: Canvas) {
        val side = min(width, height).toFloat()
        if (side <= 0f) return
        val s = side * 0.72f
        canvas.save()
        canvas.translate((width - s) / 2f, (height - s) / 2f)
        canvas.scale(s / 24f, s / 24f)
        stroke.color = color
        fill.color = color
        when (type) {
            Type.KEYBOARD -> {
                canvas.drawRoundRect(RectF(2.2f, 6f, 21.8f, 18f), 2.2f, 2.2f, stroke)
                for (i in 0 until 5) canvas.drawCircle(6f + i * 3f, 9.6f, 0.9f, fill)
                for (i in 0 until 4) canvas.drawCircle(7.5f + i * 3f, 12.6f, 0.9f, fill)
                canvas.drawLine(8f, 15.4f, 16f, 15.4f, stroke)
            }
            Type.CLIPBOARD -> {
                canvas.drawRoundRect(RectF(5f, 4.5f, 19f, 21f), 2.2f, 2.2f, stroke)
                canvas.drawRoundRect(RectF(9f, 2.5f, 15f, 6.5f), 1.2f, 1.2f, stroke)
                canvas.drawLine(8.5f, 11f, 15.5f, 11f, stroke)
                canvas.drawLine(8.5f, 14.5f, 15.5f, 14.5f, stroke)
                canvas.drawLine(8.5f, 18f, 12.5f, 18f, stroke)
            }
            Type.GEAR -> {
                val p = Path()
                for (i in 0 until 8) {
                    val base = i * 45.0
                    val pts = listOf(base - 14 to 7.0, base - 8 to 9.8, base + 8 to 9.8, base + 14 to 7.0)
                    pts.forEachIndexed { j, (deg, r) ->
                        val rad = Math.toRadians(deg)
                        val x = (12 + r * cos(rad)).toFloat()
                        val y = (12 + r * sin(rad)).toFloat()
                        if (i == 0 && j == 0) p.moveTo(x, y) else p.lineTo(x, y)
                    }
                }
                p.close()
                canvas.drawPath(p, stroke)
                canvas.drawCircle(12f, 12f, 3f, stroke)
            }
            Type.PIN -> {
                val p = Path().apply {
                    moveTo(9f, 3.5f); lineTo(15f, 3.5f)
                    moveTo(10f, 3.5f); lineTo(10f, 10.5f); lineTo(7f, 14f); lineTo(17f, 14f)
                    lineTo(14f, 10.5f); lineTo(14f, 3.5f)
                }
                if (filled) {
                    canvas.drawPath(p, fill)
                }
                canvas.drawPath(p, stroke)
                canvas.drawLine(12f, 14f, 12f, 21f, stroke)
            }
            Type.FONT -> {
                val a = Path().apply { moveTo(2.5f, 19f); lineTo(8.5f, 5f); lineTo(14.5f, 19f) }
                canvas.drawPath(a, stroke)
                canvas.drawLine(4.8f, 14f, 12.2f, 14f, stroke)
                canvas.drawCircle(18f, 15.8f, 2.9f, stroke)
                canvas.drawLine(20.9f, 12.8f, 20.9f, 19f, stroke)
            }
            Type.CHECK -> {
                canvas.drawCircle(12f, 12f, 10f, fill)
                val c = Paint(stroke).apply { color = if (color == android.graphics.Color.WHITE || android.graphics.Color.red(color) > 128) android.graphics.Color.BLACK else android.graphics.Color.WHITE; strokeWidth = 2.4f }
                canvas.drawLine(7f, 12.5f, 10.7f, 16f, c)
                canvas.drawLine(10.7f, 16f, 17f, 8.5f, c)
            }
            Type.BACKSPACE -> {
                val b = Path().apply {
                    moveTo(2.5f, 12f); lineTo(7.5f, 5.5f); lineTo(21.5f, 5.5f)
                    lineTo(21.5f, 18.5f); lineTo(7.5f, 18.5f); close()
                }
                canvas.drawPath(b, stroke)
                canvas.drawLine(12.2f, 9.2f, 17.2f, 14.8f, stroke)
                canvas.drawLine(17.2f, 9.2f, 12.2f, 14.8f, stroke)
            }
            Type.CLOCK -> {
                drawData(canvas, "M12 7 L12 12 L15.5 14.2")
                canvas.drawCircle(12.0f, 12.0f, 9.0f, stroke)
            }
            Type.GRID -> {
                drawData(canvas, "M4 4 L10 4 L10 10 L4 10 Z")
                drawData(canvas, "M14 4 L20 4 L20 10 L14 10 Z")
                drawData(canvas, "M4 14 L10 14 L10 20 L4 20 Z")
                drawData(canvas, "M14 14 L20 14 L20 20 L14 20 Z")
            }
            Type.SMILE -> {
                drawData(canvas, "M8 14 C9.5 17.2 14.5 17.2 16 14")
                canvas.drawCircle(12.0f, 12.0f, 9.0f, stroke)
                canvas.drawCircle(9.0f, 10.0f, 1.2f, fill)
                canvas.drawCircle(15.0f, 10.0f, 1.2f, fill)
            }
            Type.HAND -> {
                drawData(canvas, "M4.5 20.5 C4.5 16.3 8 14 12 14 C16 14 19.5 16.3 19.5 20.5")
                canvas.drawCircle(12.0f, 7.5f, 4.0f, stroke)
            }
            Type.PAW -> {
                drawData(canvas, "M12 12.5 C15 12.5 17.8 16 17.2 18.6 C16.4 21.4 14 19.6 12 19.6 C10 19.6 7.6 21.4 6.8 18.6 C6.2 16 9 12.5 12 12.5 Z")
                canvas.drawCircle(5.2f, 11.0f, 1.7f, stroke)
                canvas.drawCircle(9.0f, 6.3f, 1.8f, stroke)
                canvas.drawCircle(15.0f, 6.3f, 1.8f, stroke)
                canvas.drawCircle(18.8f, 11.0f, 1.7f, stroke)
            }
            Type.FOOD -> {
                drawData(canvas, "M5 9.5 L17 9.5 L17 15 C17 18 14.8 20.5 12 20.5 L10 20.5 C7.2 20.5 5 18 5 15 Z")
                drawData(canvas, "M17 11.5 C21.3 11 21.3 17 16.6 16.5")
                drawData(canvas, "M9 3.5 L9 6.5")
                drawData(canvas, "M13 3.5 L13 6.5")
            }
            Type.BALL -> {
                drawData(canvas, "M12 8.2 L15.6 10.8 L14.2 15 L9.8 15 L8.4 10.8 Z")
                drawData(canvas, "M12 8.2 L12 3")
                drawData(canvas, "M15.6 10.8 L20.6 9.2")
                drawData(canvas, "M14.2 15 L17.3 19.3")
                drawData(canvas, "M9.8 15 L6.7 19.3")
                drawData(canvas, "M8.4 10.8 L3.4 9.2")
                canvas.drawCircle(12.0f, 12.0f, 9.0f, stroke)
            }
            Type.CAR -> {
                drawData(canvas, "M5 11 L6.8 6.6 C7.1 5.9 7.7 5.5 8.5 5.5 L15.5 5.5 C16.3 5.5 16.9 5.9 17.2 6.6 L19 11")
                drawData(canvas, "M5 11 L19 11 C20 11 20.5 11.8 20.5 12.8 L20.5 17 L3.5 17 L3.5 12.8 C3.5 11.8 4 11 5 11 Z")
                drawData(canvas, "M6 17 L6 19.5")
                drawData(canvas, "M18 17 L18 19.5")
                canvas.drawCircle(7.2f, 14.0f, 1.2f, fill)
                canvas.drawCircle(16.8f, 14.0f, 1.2f, fill)
            }
            Type.BULB -> {
                drawData(canvas, "M9 17 L9 15.2 C7 13.9 6 12 6 9.5 C6 6.1 8.7 3.5 12 3.5 C15.3 3.5 18 6.1 18 9.5 C18 12 17 13.9 15 15.2 L15 17 Z")
                drawData(canvas, "M10 20.5 L14 20.5")
            }
            Type.HEART -> {
                drawData(canvas, "M12 20 C7 16.5 3.5 13.3 3.5 9.3 C3.5 6.5 5.6 4.5 8.1 4.5 C9.8 4.5 11.2 5.4 12 6.9 C12.8 5.4 14.2 4.5 15.9 4.5 C18.4 4.5 20.5 6.5 20.5 9.3 C20.5 13.3 17 16.5 12 20 Z")
            }
            Type.FLAG -> {
                drawData(canvas, "M5.5 21 L5.5 4")
                drawData(canvas, "M5.5 4.8 C9 2.8 11.5 6.2 15 5.6 C16.6 5.4 17.8 5 19 4.5 L19 13.5 C15.5 15.6 12.8 11.8 9.5 12.8 C7.8 13.2 6.6 13.6 5.5 14.2")
            }
            Type.MORE -> {
                canvas.drawCircle(12f, 5f, 2f, fill)
                canvas.drawCircle(12f, 12f, 2f, fill)
                canvas.drawCircle(12f, 19f, 2f, fill)
            }
            Type.SEARCH -> {
                canvas.drawCircle(10.5f, 10.5f, 6.5f, stroke)
                canvas.drawLine(15.4f, 15.4f, 20.5f, 20.5f, stroke)
            }
            Type.CLOSE -> {
                canvas.drawLine(6f, 6f, 18f, 18f, stroke)
                canvas.drawLine(18f, 6f, 6f, 18f, stroke)
            }
            Type.TRASH -> {
                canvas.drawLine(4.5f, 7f, 19.5f, 7f, stroke)
                val h = Path().apply { moveTo(9.5f, 7f); lineTo(9.5f, 4.5f); lineTo(14.5f, 4.5f); lineTo(14.5f, 7f) }
                canvas.drawPath(h, stroke)
                val b = Path().apply { moveTo(6.5f, 7f); lineTo(7.5f, 20f); lineTo(16.5f, 20f); lineTo(17.5f, 7f) }
                canvas.drawPath(b, stroke)
                canvas.drawLine(10.5f, 10.5f, 10.5f, 17f, stroke)
                canvas.drawLine(13.5f, 10.5f, 13.5f, 17f, stroke)
            }
        }
        canvas.restore()
    }

    /** "M x y  L x y  C ... Z" ko'rinishidagi chizma (faqat mutlaq koordinatalar). */
    private fun drawData(canvas: Canvas, data: String) {
        val t = data.split(' ')
        val p = Path()
        var i = 0
        fun n() = t[i++].toFloat()
        while (i < t.size) {
            val cmd = t[i++]
            when (cmd.first()) {
                'M' -> { i--; val x = t[i++].drop(1).toFloat(); p.moveTo(x, n()) }
                'L' -> { i--; val x = t[i++].drop(1).toFloat(); p.lineTo(x, n()) }
                'C' -> { i--; val x = t[i++].drop(1).toFloat(); p.cubicTo(x, n(), n(), n(), n(), n()) }
                'Z' -> p.close()
            }
        }
        canvas.drawPath(p, stroke)
    }
}

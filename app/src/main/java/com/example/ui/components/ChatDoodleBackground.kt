package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import kotlin.math.cos
import kotlin.math.sin

/**
 * Original procedural low-opacity communication-themed doodle wallpaper for chat screens.
 * Draws repeating geometric speech bubbles, 4-point stars, headphones, hearts, cameras,
 * paper planes, music notes, and phone icons cleanly in both light and dark themes.
 */
@Composable
fun ChatDoodleBackground(
    modifier: Modifier = Modifier,
    wallpaperPreset: String = "OBSIDIAN"
) {
    val bg = MaterialTheme.colorScheme.background
    val isDark = bg.luminance() < 0.5f

    val baseBg = when (wallpaperPreset.uppercase()) {
        "INDIGO_MIST" -> if (isDark) Color(0xFF0E1226) else Color(0xFFF1F3FC)
        "AURORA_TEAL" -> if (isDark) Color(0xFF091B20) else Color(0xFFEDF8F8)
        else -> bg
    }
    val strokeColor = if (isDark) Color.White.copy(alpha = 0.055f) else Color(0xFF1F2937).copy(alpha = 0.065f)
    val accentColor = when (wallpaperPreset.uppercase()) {
        "AURORA_TEAL" -> if (isDark) Color(0xFF2DD4BF).copy(alpha = 0.07f) else Color(0xFF0D9488).copy(alpha = 0.075f)
        else -> if (isDark) Color(0xFF818CF8).copy(alpha = 0.07f) else Color(0xFF4F46E5).copy(alpha = 0.07f)
    }

    Canvas(modifier = modifier.fillMaxSize()) {
        drawRect(color = baseBg)
        val tile = 132.dp.toPx()
        val cols = (size.width / tile).toInt() + 2
        val rows = (size.height / tile).toInt() + 2
        val stroke = Stroke(width = 1.4.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)

        for (r in 0 until rows) {
            for (c in 0 until cols) {
                val ox = c * tile + if (r % 2 == 1) tile * 0.45f else 0f
                val oy = r * tile

                // 1. Speech Bubble
                rotate(degrees = -10f, pivot = Offset(ox + tile * 0.2f, oy + tile * 0.22f)) {
                    drawSpeechBubble(Offset(ox + tile * 0.2f, oy + tile * 0.22f), tile * 0.16f, strokeColor, stroke)
                }
                // 2. Four-point Sparkle Star
                drawSparkleStar(Offset(ox + tile * 0.56f, oy + tile * 0.16f), tile * 0.08f, accentColor, stroke)

                // 3. Headphones
                rotate(degrees = 12f, pivot = Offset(ox + tile * 0.80f, oy + tile * 0.30f)) {
                    drawHeadphones(Offset(ox + tile * 0.80f, oy + tile * 0.30f), tile * 0.14f, strokeColor, stroke)
                }
                // 4. Heart
                rotate(degrees = -8f, pivot = Offset(ox + tile * 0.44f, oy + tile * 0.50f)) {
                    drawDoodleHeart(Offset(ox + tile * 0.44f, oy + tile * 0.50f), tile * 0.09f, accentColor, stroke)
                }
                // 5. Camera
                rotate(degrees = 6f, pivot = Offset(ox + tile * 0.16f, oy + tile * 0.72f)) {
                    drawDoodleCamera(Offset(ox + tile * 0.16f, oy + tile * 0.72f), tile * 0.14f, strokeColor, stroke)
                }
                // 6. Paper Plane (send)
                rotate(degrees = -18f, pivot = Offset(ox + tile * 0.74f, oy + tile * 0.76f)) {
                    drawPaperPlane(Offset(ox + tile * 0.74f, oy + tile * 0.76f), tile * 0.12f, accentColor, stroke)
                }
                // 7. Music Note
                drawMusicNote(Offset(ox + tile * 0.44f, oy + tile * 0.84f), tile * 0.09f, strokeColor, stroke)

                // 8. Tiny Accent Dots
                drawCircle(color = strokeColor, radius = 2.dp.toPx(), center = Offset(ox + tile * 0.62f, oy + tile * 0.42f))
                drawCircle(color = accentColor, radius = 2.5.dp.toPx(), center = Offset(ox + tile * 0.32f, oy + tile * 0.36f))
            }
        }
    }
}

private fun DrawScope.drawSpeechBubble(center: Offset, size: Float, color: Color, stroke: Stroke) {
    val w = size * 1.4f
    val h = size * 0.95f
    val left = center.x - w / 2f
    val top = center.y - h / 2f
    drawRoundRect(
        color = color,
        topLeft = Offset(left, top),
        size = Size(w, h),
        cornerRadius = CornerRadius(h * 0.35f, h * 0.35f),
        style = stroke
    )
    // Inner text lines
    drawLine(color, Offset(left + w * 0.22f, top + h * 0.36f), Offset(left + w * 0.78f, top + h * 0.36f), stroke.width, StrokeCap.Round)
    drawLine(color, Offset(left + w * 0.22f, top + h * 0.64f), Offset(left + w * 0.58f, top + h * 0.64f), stroke.width, StrokeCap.Round)
}

private fun DrawScope.drawSparkleStar(center: Offset, r: Float, color: Color, stroke: Stroke) {
    val path = Path().apply {
        moveTo(center.x, center.y - r)
        quadraticTo(center.x, center.y, center.x + r, center.y)
        quadraticTo(center.x, center.y, center.x, center.y + r)
        quadraticTo(center.x, center.y, center.x - r, center.y)
        quadraticTo(center.x, center.y, center.x, center.y - r)
        close()
    }
    drawPath(path, color = color, style = stroke)
}

private fun DrawScope.drawHeadphones(center: Offset, r: Float, color: Color, stroke: Stroke) {
    drawArc(
        color = color,
        startAngle = 180f,
        sweepAngle = 180f,
        useCenter = false,
        topLeft = Offset(center.x - r, center.y - r * 0.9f),
        size = Size(r * 2f, r * 1.8f),
        style = stroke
    )
    drawRoundRect(
        color = color,
        topLeft = Offset(center.x - r * 1.1f, center.y - r * 0.05f),
        size = Size(r * 0.42f, r * 0.8f),
        cornerRadius = CornerRadius(r * 0.2f, r * 0.2f),
        style = stroke
    )
    drawRoundRect(
        color = color,
        topLeft = Offset(center.x + r * 0.68f, center.y - r * 0.05f),
        size = Size(r * 0.42f, r * 0.8f),
        cornerRadius = CornerRadius(r * 0.2f, r * 0.2f),
        style = stroke
    )
}

private fun DrawScope.drawDoodleHeart(center: Offset, r: Float, color: Color, stroke: Stroke) {
    val path = Path().apply {
        moveTo(center.x, center.y + r * 0.85f)
        cubicTo(center.x - r * 1.4f, center.y + r * 0.1f, center.x - r * 1.1f, center.y - r * 1.1f, center.x, center.y - r * 0.3f)
        cubicTo(center.x + r * 1.1f, center.y - r * 1.1f, center.x + r * 1.4f, center.y + r * 0.1f, center.x, center.y + r * 0.85f)
        close()
    }
    drawPath(path, color = color, style = stroke)
}

private fun DrawScope.drawDoodleCamera(center: Offset, s: Float, color: Color, stroke: Stroke) {
    val w = s * 1.5f
    val h = s
    drawRoundRect(
        color = color,
        topLeft = Offset(center.x - w / 2f, center.y - h / 2f),
        size = Size(w, h),
        cornerRadius = CornerRadius(h * 0.22f, h * 0.22f),
        style = stroke
    )
    drawCircle(color = color, radius = h * 0.26f, center = center, style = stroke)
    drawLine(
        color = color,
        start = Offset(center.x - w * 0.2f, center.y - h / 2f),
        end = Offset(center.x + w * 0.2f, center.y - h / 2f - h * 0.16f),
        strokeWidth = stroke.width
    )
}

private fun DrawScope.drawPaperPlane(center: Offset, s: Float, color: Color, stroke: Stroke) {
    val path = Path().apply {
        moveTo(center.x + s, center.y - s * 0.6f)
        lineTo(center.x - s, center.y)
        lineTo(center.x - s * 0.1f, center.y + s * 0.35f)
        lineTo(center.x + s * 0.35f, center.y + s * 0.9f)
        lineTo(center.x + s, center.y - s * 0.6f)
        close()
    }
    drawPath(path, color = color, style = stroke)
}

private fun DrawScope.drawMusicNote(center: Offset, r: Float, color: Color, stroke: Stroke) {
    val angle = 0.2
    val head = Offset(center.x - r * 0.2f, center.y + r * 0.55f)
    drawCircle(color = color, radius = r * 0.32f, center = head, style = stroke)
    val top = Offset(head.x + r * 0.32f, head.y - r * 1.4f)
    drawLine(color, Offset(head.x + r * 0.32f, head.y), top, stroke.width, StrokeCap.Round)
    drawLine(color, top, Offset(top.x + (cos(angle) * r * 0.65).toFloat(), top.y + (sin(angle) * r * 0.9).toFloat()), stroke.width, StrokeCap.Round)
}

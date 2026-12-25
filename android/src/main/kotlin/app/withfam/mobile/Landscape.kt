package app.withfam.mobile

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.*
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.*
import androidx.compose.ui.unit.dp
import app.withfam.mobile.ui.*

@Composable
fun Landscape() {
    Canvas(Modifier.fillMaxWidth().aspectRatio(2.5f).clip(RoundedCornerShape(26.dp))) {
        scale(size.width / 350f, pivot = Offset.Zero) {
            drawRect(PeachAccent, size = Size(350f, 140f))
            drawCircle(Coral, 34f, Offset(76f, 56f))
            drawPath(Path().apply {
                moveTo(0f, 93f); cubicTo(82f, 12f, 158f, 124f, 350f, 33f)
                lineTo(350f, 140f); lineTo(0f, 140f); close()
            }, Color(0xFFFFAE97))
            drawPath(Path().apply {
                moveTo(0f, 87f); cubicTo(107f, 135f, 204f, 28f, 350f, 91f)
                lineTo(350f, 140f); lineTo(0f, 140f); close()
            }, Coral)
            drawPath(Path().apply {
                moveTo(259f, 78f); cubicTo(193f, 85f, 260f, 102f, 44f, 140f)
                lineTo(137f, 140f); cubicTo(273f, 102f, 206f, 95f, 269f, 78f)
            }, Color(0xFFFFF5F3))
            for (x in listOf(17f, 37f, 209f, 310f, 327f)) {
                val y = if (x < 100) 109f else 80f
                val h = if (x == 37f || x == 310f) 41f else 28f
                drawLine(Ink, Offset(x, y), Offset(x, y - h), 3f)
                drawRoundRect(Ink, Offset(x - 7f, y - h), Size(14f, h - 9f), CornerRadius(7f))
            }
            drawRect(Color.White, Offset(240f, 44f), Size(48f, 36f))
            drawPath(Path().apply {
                moveTo(232f, 46f); lineTo(264f, 19f); lineTo(296f, 46f); close()
            }, Ink)
            drawRoundRect(Coral, Offset(257f, 56f), Size(14f, 26f), CornerRadius(7f))
            drawRect(Coral, Offset(257f, 70f), Size(14f, 10f))
            for (x in listOf(130f, 153f)) {
                val y = if (x == 130f) 30f else 21f
                drawPath(Path().apply {
                    moveTo(x, y); relativeQuadraticBezierTo(5f, 0f, 8f, 5f)
                    relativeQuadraticBezierTo(3f, -5f, 8f, -5f)
                }, Ink, style = Stroke(2.5f, cap = StrokeCap.Round))
            }
        }
    }
}

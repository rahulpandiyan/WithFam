package app.withfam.mobile

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.Encoder

/**
 * Gen-Z modern WithFam QR code (Instagram / Threads inspired):
 *  - Zero harsh horizontal "underline" bars — every single module is a crisp, bouncy
 *    individual rounded squircle/circle dot with silky breathing space.
 *  - Vibrant Coral Pop v2 diagonal gradient (Ink #150B14 -> Hot Berry #A81F4A -> Coral #E63E57)
 *    kept strictly high-contrast on pure white so every camera scans instantly.
 *  - Sleek rounded finder eyes with vibrant Coral Pop (#FF596A) inner cores.
 *  - Centered Coral Pop (#FF596A) circular WithFam emblem inside a clean white halo.
 */
object CustomQrCode {

    const val INK_COLOR = 0xFF150B14.toInt()
    const val BERRY_COLOR = 0xFF9C1B44.toInt()
    const val DEEP_CORAL_COLOR = 0xFFC82848.toInt()
    const val CORAL_COLOR = 0xFFFF596A.toInt()
    const val WHITE_COLOR = 0xFFFFFFFF.toInt()

    internal data class QrPlan(
        val size: Int,
        val modules: Array<BooleanArray>,
        val logoRadiusModules: Float,
    ) {
        fun isFinderArea(x: Int, y: Int): Boolean =
            (x < 7 && y < 7) || (x >= size - 7 && y < 7) || (x < 7 && y >= size - 7)

        fun isInsideLogo(x: Int, y: Int): Boolean {
            val center = size / 2f
            val dx = (x + 0.5f) - center
            val dy = (y + 0.5f) - center
            val r = logoRadiusModules + 0.55f
            return dx * dx + dy * dy <= r * r
        }
    }

    internal fun buildPlan(payload: String): QrPlan {
        val hints = mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")
        val qr = Encoder.encode(payload, ErrorCorrectionLevel.H, hints)
        val matrix = qr.matrix
        val size = matrix.width
        val modules = Array(size) { y ->
            BooleanArray(size) { x -> matrix.get(x, y).toInt() == 1 }
        }
        val logoRadiusModules = size * 0.175f
        return QrPlan(size, modules, logoRadiusModules)
    }

    /**
     * Generates a bouncy, ultra-modern Gen-Z WithFam QR bitmap scannable by ML Kit,
     * Google Lens, Android Camera, and iPhone Camera.
     */
    fun generateModernQrBitmap(
        payload: String,
        sizePx: Int = 900,
    ): Bitmap? = runCatching {
        val plan = buildPlan(payload)
        val bitmap = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        canvas.drawColor(WHITE_COLOR)

        // Generous quiet zone for instant lock-on at any angle or distance.
        val pad = sizePx * 0.088f
        val qrSide = sizePx - pad * 2f
        val cell = qrSide / plan.size

        // Vibrant, high-contrast Coral Pop v2 diagonal gradient across individual dots.
        val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                pad, pad,
                pad + qrSide, pad + qrSide,
                intArrayOf(DEEP_CORAL_COLOR, BERRY_COLOR, INK_COLOR),
                floatArrayOf(0f, 0.45f, 1f),
                Shader.TileMode.CLAMP,
            )
        }

        // Draw crisp individual rounded squircle dots (ZERO horizontal underline bars!).
        val dotInset = cell * 0.06f
        val dotSize = cell - dotInset * 2f
        val dotRadius = dotSize * 0.44f // plump rounded IG/Threads squircle-dot
        for (y in 0 until plan.size) {
            for (x in 0 until plan.size) {
                if (!plan.modules[y][x] || plan.isFinderArea(x, y) || plan.isInsideLogo(x, y)) continue
                val left = pad + x * cell + dotInset
                val top = pad + y * cell + dotInset
                canvas.drawRoundRect(
                    RectF(left, top, left + dotSize, top + dotSize),
                    dotRadius,
                    dotRadius,
                    dotPaint,
                )
            }
        }

        // Sleek rounded squircle finder eyes matching the vibrant gradient corners.
        drawFinderEye(canvas, pad, pad, cell, INK_COLOR, CORAL_COLOR)
        drawFinderEye(canvas, pad + (plan.size - 7) * cell, pad, cell, INK_COLOR, BERRY_COLOR)
        drawFinderEye(canvas, pad, pad + (plan.size - 7) * cell, cell, INK_COLOR, CORAL_COLOR)

        // Clean white halo + vibrant Coral Pop circular WithFam emblem dead-center.
        val cx = sizePx / 2f
        val cy = sizePx / 2f
        val badgeR = plan.logoRadiusModules * cell
        val whitePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = WHITE_COLOR
            style = Paint.Style.FILL
        }
        canvas.drawCircle(cx, cy, badgeR + cell * 0.72f, whitePaint)

        val badgePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            shader = LinearGradient(
                cx - badgeR, cy - badgeR,
                cx + badgeR, cy + badgeR,
                intArrayOf(CORAL_COLOR, DEEP_CORAL_COLOR),
                null,
                Shader.TileMode.CLAMP,
            )
        }
        canvas.drawCircle(cx, cy, badgeR, badgePaint)

        drawWithFamLogoMark(canvas, cx, cy, badgeR * 1.18f)

        bitmap
    }.getOrNull()

    private fun drawFinderEye(
        canvas: Canvas,
        x: Float,
        y: Float,
        cell: Float,
        ringColor: Int,
        coreColor: Int,
    ) {
        val outerSize = 7f * cell
        val strokeW = cell * 0.96f
        val outerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ringColor
            style = Paint.Style.STROKE
            strokeWidth = strokeW
        }
        val inset = strokeW / 2f
        canvas.drawRoundRect(
            RectF(x + inset, y + inset, x + outerSize - inset, y + outerSize - inset),
            cell * 2.2f,
            cell * 2.2f,
            outerPaint,
        )
        val innerPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = coreColor
            style = Paint.Style.FILL
        }
        val innerPad = 2f * cell
        canvas.drawRoundRect(
            RectF(x + innerPad, y + innerPad, x + outerSize - innerPad, y + outerSize - innerPad),
            cell * 1.35f,
            cell * 1.35f,
            innerPaint,
        )
    }

    /** Exact WithFam vector mark from `ic_withfam_monochrome.xml` (viewport 108×108). */
    private fun drawWithFamLogoMark(canvas: Canvas, cx: Float, cy: Float, targetBox: Float) {
        val scale = targetBox / 108f
        canvas.save()
        canvas.translate(cx - (54f * scale), cy - (54f * scale))
        canvas.scale(scale, scale)

        val whiteFill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = WHITE_COLOR
            style = Paint.Style.FILL
        }
        canvas.drawCircle(32f, 28f, 10.7f, whiteFill)
        canvas.drawCircle(80f, 31f, 9.1f, whiteFill)

        val whiteStroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = WHITE_COLOR
            style = Paint.Style.STROKE
            strokeWidth = 15f
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
        }
        val arch = Path().apply {
            moveTo(13f, 76f)
            cubicTo(21f, 52f, 34f, 47f, 45f, 59f)
            lineTo(55f, 70f)
            quadTo(60f, 76f, 65f, 70f)
            lineTo(75f, 61f)
            cubicTo(87f, 49f, 96f, 61f, 100f, 76f)
        }
        canvas.drawPath(arch, whiteStroke)
        canvas.restore()
    }
}

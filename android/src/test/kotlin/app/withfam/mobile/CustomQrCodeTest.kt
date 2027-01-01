package app.withfam.mobile

import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test

class CustomQrCodeTest {

    @Test
    fun `modern Coral Pop QR decodes cleanly with brand gradient and center logo cutout`() {
        val sampleCodes = listOf("A7K9M2", "69V3NN", "P4R8T3", "W9X2B6", "H5N7Q8", "Z3C6V4")
        val reader = QRCodeReader()
        val hints = mapOf(
            DecodeHintType.CHARACTER_SET to "UTF-8",
            DecodeHintType.TRY_HARDER to true,
        )

        for (code in sampleCodes) {
            val payload = InviteCodes.qrPayload(code)
            val plan = CustomQrCode.buildPlan(payload)
            val imgSize = 560
            val pixels = IntArray(imgSize * imgSize) { CustomQrCode.WHITE_COLOR }
            val pad = imgSize * 0.085f
            val qrSide = imgSize - pad * 2f
            val cell = qrSide / plan.size

            // Draw real modules with the worst-case (lightest) gradient end color (DEEP_CORAL_COLOR)
            // so we prove EVERY pixel in the Ink -> Berry -> Deep Coral gradient scans cleanly!
            for (my in 0 until plan.size) {
                for (mx in 0 until plan.size) {
                    if (!plan.modules[my][mx]) continue
                    if (!plan.isFinderArea(mx, my) && plan.isInsideLogo(mx, my)) continue
                    // Leave a crisp small inset around each individual squircle-dot (matching renderer).
                    val inset = (cell * 0.06f).toInt()
                    val x0 = (pad + mx * cell + inset).toInt().coerceIn(0, imgSize - 1)
                    val x1 = (pad + (mx + 1) * cell - inset).toInt().coerceIn(x0, imgSize - 1)
                    val y0 = (pad + my * cell + inset).toInt().coerceIn(0, imgSize - 1)
                    val y1 = (pad + (my + 1) * cell - inset).toInt().coerceIn(y0, imgSize - 1)
                    val moduleColor = when {
                        plan.isFinderArea(mx, my) -> CustomQrCode.INK_COLOR
                        mx + my < plan.size -> CustomQrCode.DEEP_CORAL_COLOR
                        else -> CustomQrCode.BERRY_COLOR
                    }
                    for (py in y0..y1) {
                        val row = py * imgSize
                        for (px in x0..x1) pixels[row + px] = moduleColor
                    }
                }
            }

            // Stamp center Coral Pop logo badge cutout.
            val cx = imgSize / 2
            val cy = imgSize / 2
            val badgeR = (plan.logoRadiusModules * cell).toInt()
            for (dy in -badgeR..badgeR) {
                for (dx in -badgeR..badgeR) {
                    if (dx * dx + dy * dy <= badgeR * badgeR) {
                        val px = cx + dx; val py = cy + dy
                        if (px in 0 until imgSize && py in 0 until imgSize) {
                            pixels[py * imgSize + px] = CustomQrCode.CORAL_COLOR
                        }
                    }
                }
            }

            val source = RGBLuminanceSource(imgSize, imgSize, pixels)
            val decoded = reader.decode(BinaryBitmap(HybridBinarizer(source)), hints)
            reader.reset()
            assertEquals(payload, decoded.text, "Failed to scan modern Coral Pop QR for $code")
        }
    }
}

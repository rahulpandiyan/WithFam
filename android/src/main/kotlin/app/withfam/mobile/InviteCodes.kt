package app.withfam.mobile

import android.graphics.Bitmap
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import java.security.SecureRandom
import java.util.UUID

/**
 * Life360-style short 6-character circle invite codes (e.g. `A7K-9M2`),
 * offline QR bitmap generation, and QR payload parsing.
 *
 * Excludes visually confusing characters (0, O, 1, I, L) for effortless reading aloud.
 * Remains backwards-compatible with legacy 36-character UUID invite codes.
 */
object InviteCodes {
    private const val ALPHABET = "23456789ABCDEFGHJKMNPQRSTUVWXYZ"
    private val SHORT_CODE_REGEX = Regex("^[23456789ABCDEFGHJKMNPQRSTUVWXYZ]{6}$")
    private val random = SecureRandom()

    fun generateShortCode(): String = buildString(6) {
        repeat(6) { append(ALPHABET[random.nextInt(ALPHABET.length)]) }
    }

    fun formatDisplayCode(raw: String): String {
        val clean = raw.trim().uppercase().replace("-", "").replace(" ", "")
        return if (clean.length == 6 && SHORT_CODE_REGEX.matches(clean)) {
            "${clean.substring(0, 3)}-${clean.substring(3, 6)}"
        } else {
            raw.trim()
        }
    }

    fun normalizeInput(raw: String): String? {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return null
        val extracted = when {
            trimmed.startsWith("withfam://join/", ignoreCase = true) ->
                trimmed.substringAfter("withfam://join/").substringBefore('#').substringBefore('?').substringBefore('/')
            else -> trimmed
        }.trim()

        val compact = extracted.uppercase().replace("-", "").replace(" ", "")
        if (SHORT_CODE_REGEX.matches(compact)) return compact

        return runCatching { UUID.fromString(extracted).toString() }.getOrNull()
    }

    fun qrPayload(code: String): String = "withfam://join/${code.trim().uppercase()}"

    fun generateQrBitmap(
        payload: String,
        sizePx: Int = 512,
        fgColor: Int = 0xFF150B14.toInt(),
        bgColor: Int = 0xFFFFFFFF.toInt(),
    ): Bitmap? = runCatching {
        val hints = mapOf(
            EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M,
            EncodeHintType.MARGIN to 1,
            EncodeHintType.CHARACTER_SET to "UTF-8",
        )
        val matrix = QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, sizePx, sizePx, hints)
        val w = matrix.width
        val h = matrix.height
        val pixels = IntArray(w * h)
        for (y in 0 until h) {
            val rowOffset = y * w
            for (x in 0 until w) {
                pixels[rowOffset + x] = if (matrix.get(x, y)) fgColor else bgColor
            }
        }
        Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888).apply {
            setPixels(pixels, 0, w, 0, 0, w, h)
        }
    }.getOrNull()
}

/**
 * Launches Google Play Services' built-in QR scanner (no runtime CAMERA permission prompt needed).
 */
@Composable
internal fun rememberQrScanner(
    onCodeScanned: (String) -> Unit,
    onError: (String) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    return {
        val options = GmsBarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .enableAutoZoom()
            .build()
        runCatching {
            val scanner = GmsBarcodeScanning.getClient(context, options)
            scanner.startScan()
                .addOnSuccessListener { barcode ->
                    val raw = barcode.rawValue.orEmpty()
                    val parsed = InviteCodes.normalizeInput(raw)
                    if (parsed != null) {
                        onCodeScanned(parsed)
                    } else {
                        onError("That QR code isn’t a valid WithFam invitation.")
                    }
                }
                .addOnFailureListener {
                    onError("Couldn’t open the QR scanner. Enter the 6-character code below.")
                }
        }.onFailure {
            onError("QR scanner isn’t available on this phone. Enter the 6-character code below.")
        }
    }
}

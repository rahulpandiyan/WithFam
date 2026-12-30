package app.withfam.mobile

import android.animation.ValueAnimator
import android.graphics.ImageDecoder
import android.graphics.drawable.AnimatedImageDrawable
import android.os.Build
import android.widget.ImageView
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView

/** Maps a [Travel] enum to its studio-rendered 3D static transport icon (or `null` when still/uncertain). */
internal fun travelAnimationRes(travel: Travel?): Int? = when (travel) {
    Travel.WALK, Travel.RUN -> R.drawable.mode_3d_walk
    Travel.CYCLE -> R.drawable.mode_3d_cycle
    Travel.MOTO, Travel.RIDE -> R.drawable.mode_3d_bike
    Travel.AUTO -> R.drawable.mode_3d_auto
    Travel.CAR -> R.drawable.mode_3d_car
    Travel.BUS, Travel.RAIL -> R.drawable.mode_3d_transit
    Travel.STILL, Travel.MOVING, null -> null
}

/** Maps a stored mode badge string (e.g. `"Car"`, `"Motorbike"`, `"Auto"`) to its static 3D transport icon. */
internal fun travelAnimationResForBadge(badge: String?): Int? {
    val clean = badge?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val matched = Travel.entries.firstOrNull { it.badge.equals(clean, ignoreCase = true) }
        ?: Travel.choice(clean)
    return travelAnimationRes(matched)
}

/** Maps a [Travel] enum to its real animated 3D WebP resource (spinning wheels / crossing stride). */
internal fun travelAnimatedWebpRes(travel: Travel?): Int? = when (travel) {
    Travel.WALK, Travel.RUN -> R.drawable.anim_mode_walk
    Travel.CYCLE -> R.drawable.anim_mode_cycle
    Travel.MOTO, Travel.RIDE -> R.drawable.anim_mode_bike
    Travel.AUTO -> R.drawable.anim_mode_auto
    Travel.CAR -> R.drawable.anim_mode_car
    Travel.BUS, Travel.RAIL -> R.drawable.anim_mode_transit
    Travel.STILL, Travel.MOVING, null -> null
}

/** Maps a stored mode badge string (e.g. `"Walking"`, `"Auto"`, `"Car"`) to its animated 3D WebP resource. */
internal fun travelAnimatedWebpResForBadge(badge: String?): Int? {
    val clean = badge?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    val matched = Travel.entries.firstOrNull { it.badge.equals(clean, ignoreCase = true) }
        ?: Travel.choice(clean)
    return travelAnimatedWebpRes(matched)
}

/** True when Android can hardware-decode animated WebPs and animations are enabled by the user. */
internal fun canPlayAnimatedWebp(): Boolean =
    Build.VERSION.SDK_INT >= Build.VERSION_CODES.P &&
        runCatching { ValueAnimator.areAnimatorsEnabled() }.getOrDefault(true)

/** Crisp non-animated 3D transport icon for static surfaces like Driving cards and trip summaries. */
@Composable
fun TravelModeStaticIcon(
    drawableRes: Int,
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    Image(
        painter = painterResource(drawableRes),
        contentDescription = null,
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}

/**
 * Plays a real transparent animated 3D WebP (spinning wheels / front-to-back walking stride)
 * with zero artificial bobbing or floating. Falls back to the matching static 3D PNG on
 * API 26–27 or when reduced motion is enabled.
 */
@Composable
fun TravelModeAnimation(
    animatedRes: Int,
    fallbackStaticRes: Int,
    modifier: Modifier = Modifier,
    size: Dp = 30.dp,
) {
    val play = remember { canPlayAnimatedWebp() }
    if (!play) {
        TravelModeStaticIcon(drawableRes = fallbackStaticRes, modifier = modifier, size = size)
        return
    }
    AndroidView(
        modifier = modifier.size(size),
        factory = { ctx ->
            ImageView(ctx).apply {
                scaleType = ImageView.ScaleType.FIT_CENTER
                importantForAccessibility = ImageView.IMPORTANT_FOR_ACCESSIBILITY_NO
            }
        },
        update = { view ->
            if (view.tag != animatedRes) {
                view.tag = animatedRes
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    val decoded = runCatching {
                        val src = ImageDecoder.createSource(view.context.resources, animatedRes)
                        ImageDecoder.decodeDrawable(src)
                    }.getOrNull()
                    if (decoded != null) {
                        view.setImageDrawable(decoded)
                        (decoded as? AnimatedImageDrawable)?.apply {
                            repeatCount = AnimatedImageDrawable.REPEAT_INFINITE
                            start()
                        }
                    } else {
                        view.setImageResource(fallbackStaticRes)
                    }
                } else {
                    view.setImageResource(fallbackStaticRes)
                }
            }
        },
        onRelease = { view ->
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                (view.drawable as? AnimatedImageDrawable)?.stop()
            }
            view.setImageDrawable(null)
            view.tag = null
        },
    )
}

package `in`.anshul.finances.ui

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.fillMaxWidth
import `in`.anshul.finances.core.Money

/** A money figure that counts to its new value. */
@Composable
fun AnimatedMoney(value: Double, style: TextStyle, modifier: Modifier = Modifier, color: Color = Color.Unspecified, paise: Boolean = false, prefix: String = "") {
    val anim = remember { Animatable(value.toFloat()) }
    LaunchedEffect(value) { anim.animateTo(value.toFloat(), tween(durationMillis = 700, easing = FastOutSlowInEasing)) }
    val shown = if (anim.isRunning) anim.value.toDouble() else value
    Text(prefix + Money.format(shown, paise = paise && !anim.isRunning), style = style, color = color, modifier = modifier, maxLines = 1)
}

/** Progress bar that slides to its value. */
@Composable
fun AnimatedBar(progress: Float, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.primary, track: Color = MaterialTheme.colorScheme.surfaceContainerHighest, height: Int = 6) {
    val p by animateFloatAsState(progress.coerceIn(0f, 1f), tween(800, easing = FastOutSlowInEasing), label = "bar")
    LinearProgressIndicator(
        progress = { p }, modifier = modifier.fillMaxWidth().height(height.dp), strokeCap = StrokeCap.Round,
        color = color, trackColor = track,
    )
}

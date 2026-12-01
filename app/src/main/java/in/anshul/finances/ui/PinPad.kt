package `in`.anshul.finances.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import `in`.anshul.finances.data.Prefs
import `in`.anshul.finances.ui.icons.AppIcons

/** Number pad with dots. Calls [onComplete] when [length] digits are in; return false to shake it off and clear. */
@Composable
fun PinPad(title: String, subtitle: String, error: String = "", length: Int = 4, onComplete: (String) -> Boolean) {
    var pin by remember { mutableStateOf("") }
    val cs = MaterialTheme.colorScheme
    Column(
        Modifier.fillMaxSize().systemBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        IconBadge(AppIcons.Lock, cs.primaryContainer, cs.onPrimaryContainer, 64.dp)
        Spacer(Modifier.height(20.dp))
        Text(title, style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
        Spacer(Modifier.height(6.dp))
        Text(subtitle, style = MaterialTheme.typography.bodyMedium, color = cs.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(28.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            repeat(length) { i ->
                Box(Modifier.size(14.dp).clip(CircleShape).background(if (i < pin.length) cs.primary else cs.surfaceContainerHighest))
            }
        }
        Spacer(Modifier.height(14.dp))
        Text(error, color = cs.error, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.height(22.dp))
        Spacer(Modifier.height(18.dp))
        val keys = listOf("1", "2", "3", "4", "5", "6", "7", "8", "9", "", "0", "del")
        for (row in keys.chunked(3)) {
            Row(horizontalArrangement = Arrangement.spacedBy(20.dp), modifier = Modifier.padding(vertical = 8.dp)) {
                for (k in row) {
                    when (k) {
                        "" -> Spacer(Modifier.size(76.dp))
                        "del" -> Surface(onClick = { pin = pin.dropLast(1) }, shape = CircleShape, color = Color.Transparent, modifier = Modifier.size(76.dp)) {
                            Box(contentAlignment = Alignment.Center) { Icon(AppIcons.Back, "Delete", tint = cs.onSurfaceVariant) }
                        }
                        else -> Surface(
                            onClick = {
                                if (pin.length < length) {
                                    pin += k
                                    if (pin.length == length) {
                                        val entered = pin
                                        if (!onComplete(entered)) pin = ""
                                    }
                                }
                            },
                            shape = CircleShape, color = cs.surfaceContainerHigh, modifier = Modifier.size(76.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) { Text(k, style = MaterialTheme.typography.headlineSmall) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun LockScreen(prefs: Prefs, onUnlock: () -> Unit) {
    var error by remember { mutableStateOf("") }
    val activity = androidx.compose.ui.platform.LocalContext.current as? androidx.fragment.app.FragmentActivity
    val finger = prefs.biometric && activity != null && Biometric.available(activity)
    val ask = {
        if (activity != null) Biometric.prompt(activity, "Unlock Finances", "Touch the fingerprint sensor", onSuccess = onUnlock, onFail = { error = it })
    }
    // Ask for the fingerprint straight away; the PIN pad stays underneath as the fallback.
    androidx.compose.runtime.LaunchedEffect(finger) { if (finger) ask() }
    Box(Modifier.fillMaxSize()) {
        PinPad("Finances is locked", if (finger) "Use your fingerprint or enter your PIN" else "Enter your PIN", error) { pin ->
            if (prefs.checkPin(pin)) { onUnlock(); true } else { error = "Wrong PIN"; false }
        }
        if (finger) {
            androidx.compose.material3.TextButton(
                onClick = { ask() },
                modifier = Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(bottom = 12.dp),
            ) {
                Icon(AppIcons.Fingerprint, null, Modifier.size(20.dp))
                Spacer(Modifier.size(8.dp))
                Text("Use fingerprint")
            }
        }
    }
}

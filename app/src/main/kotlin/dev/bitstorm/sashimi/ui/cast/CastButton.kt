package dev.bitstorm.sashimi.ui.cast

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.bitstorm.sashimi.R
import dev.bitstorm.sashimi.core.cast.CastConnection
import dev.bitstorm.sashimi.core.cast.CastDeviceInfo
import dev.bitstorm.sashimi.core.cast.CastDevices
import dev.bitstorm.sashimi.ui.theme.SashimiAccent
import dev.bitstorm.sashimi.ui.theme.SashimiCard
import dev.bitstorm.sashimi.ui.theme.SashimiTextSecondary

/** Looks for TVs for as long as the player is on screen, and not at any other time. */
@Composable
internal fun LookForTvs(devices: CastDevices) {
    val viewer = remember { Any() }
    LifecycleStartEffect(devices) {
        devices.look(viewer, wants = true)
        onStopOrDispose { devices.look(viewer, wants = false) }
    }
}

/** In the player's top bar once there is a TV to play on, and nothing before. */
@Composable
internal fun CastButton(
    devices: CastDevices,
    onPick: (id: String) -> Unit,
    /** The list is open: the controls have to stay. */
    onHeld: (Boolean) -> Unit,
) {
    val found by devices.devices.collectAsStateWithLifecycle()
    val connection by devices.connection.collectAsStateWithLifecycle()
    var isOpen by remember { mutableStateOf(false) }
    LaunchedEffect(isOpen) { onHeld(isOpen) }

    val connecting = connection as? CastConnection.Connecting
    if (connecting != null) {
        val label = stringResource(R.string.cast_connecting, connecting.name)
        IconButton(onClick = {}, enabled = false, modifier = Modifier.semantics { contentDescription = label }) {
            CircularProgressIndicator(Modifier.size(22.dp), color = Color.White, strokeWidth = 2.dp)
        }
    } else if (found.isNotEmpty() || isOpen) {
        IconButton(onClick = { isOpen = true }) {
            Icon(Icons.Filled.Cast, contentDescription = stringResource(R.string.cast_button), tint = Color.White)
        }
    }
    if (isOpen) {
        Dialog(onDismissRequest = { isOpen = false }) {
            CastPicker(found, onPick = {
                isOpen = false
                onPick(it)
            }, onCancel = { isOpen = false })
        }
    }
}

@Composable
internal fun CastPicker(
    devices: List<CastDeviceInfo>,
    onPick: (id: String) -> Unit,
    onCancel: () -> Unit,
) {
    Surface(Modifier.widthIn(max = 420.dp), shape = RoundedCornerShape(16.dp), color = SashimiCard) {
        Column(Modifier.fillMaxWidth().padding(vertical = 16.dp)) {
            Text(
                stringResource(R.string.cast_picker_title),
                Modifier.padding(horizontal = 20.dp).padding(bottom = 8.dp),
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp,
            )
            Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState())) {
                devices.forEach { device ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clickable(role = Role.Button) { onPick(device.id) }
                            .heightIn(min = 56.dp)
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Filled.Tv, contentDescription = null, tint = SashimiAccent)
                        Text(device.name, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
            if (devices.isEmpty()) {
                Text(stringResource(R.string.cast_picker_empty), Modifier.padding(20.dp), color = SashimiTextSecondary)
            }
            TextButton(onCancel, Modifier.align(Alignment.End).padding(horizontal = 12.dp)) {
                Text(stringResource(R.string.cast_picker_cancel))
            }
        }
    }
}

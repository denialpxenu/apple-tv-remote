package com.onyxmoon.appletvremote.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Apps
import androidx.compose.material.icons.filled.ClosedCaption
import androidx.compose.material.icons.filled.FastForward
import androidx.compose.material.icons.filled.FastRewind
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.PowerSettingsNew
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Tv
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.onyxmoon.appletvremote.BuildConfig
import com.onyxmoon.appletvremote.protocol.AppleTvDevice
import com.onyxmoon.appletvremote.protocol.HidCommand
import com.onyxmoon.appletvremote.protocol.InputAction
import com.onyxmoon.appletvremote.protocol.SystemStatus
import com.onyxmoon.appletvremote.protocol.TouchAction

private val SlateBg = Color(0xFF0F172A)
private val SlateSurface = Color(0xFF1E293B)
private val SlateCard = Color(0xFF162033)
private val SlateBorder = Color(0xFF334155)
private val IndigoAccent = Color(0xFF6366F1)
private val IndigoSoft = Color(0xFF312E81)
private val EmeraldOk = Color(0xFF34D399)
private val RoseAlert = Color(0xFFFB7185)
private val TextPrimary = Color(0xFFF1F5F9)
private val TextSecondary = Color(0xFF94A3B8)

private val OnyxMoonColorScheme = darkColorScheme(
    primary = IndigoAccent,
    onPrimary = Color.White,
    secondary = Color(0xFF818CF8),
    background = SlateBg,
    surface = SlateSurface,
    onBackground = TextPrimary,
    onSurface = TextPrimary,
    outline = SlateBorder,
)

@Composable
fun OnyxMoonRemoteTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = OnyxMoonColorScheme, content = content)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemoteScreen(
    state: RemoteUiState,
    onSelectDevice: (AppleTvDevice) -> Unit,
    onRefreshDevices: () -> Unit,
    onAddManualDevice: (name: String, host: String, port: Int) -> Unit,
    onToggleSimulator: () -> Unit,
    onForgetDevice: () -> Unit,
    onSubmitPin: (String) -> Unit,
    onCancelPairing: () -> Unit,
    onButton: (HidCommand, InputAction) -> Unit,
    onTouch: (Int, Int, TouchAction) -> Unit,
    onPowerToggle: () -> Unit,
    onSkipBy: (Double) -> Unit,
    onToggleCaptions: () -> Unit,
    onToggleMute: () -> Unit,
    onSendText: (String) -> Unit,
    onClearText: () -> Unit,
    onRefreshKeyboardText: () -> Unit,
    onStartSiri: () -> Unit,
    onStopSiri: () -> Unit,
    onRefreshApps: () -> Unit,
    onLaunchApp: (bundleId: String, name: String) -> Unit,
) {
    var dropdownExpanded by remember { mutableStateOf(false) }
    var useDpadMode by remember { mutableStateOf(false) }
    var showLiveTv by remember { mutableStateOf(false) }
    var showKeyboardDialog by remember { mutableStateOf(false) }
    var showAppsDialog by remember { mutableStateOf(false) }
    var showManualDialog by remember { mutableStateOf(false) }

    Scaffold(
        containerColor = SlateBg,
        topBar = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(SlateBg)
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    // Apple TV Dropdown Picker
                    Box(modifier = Modifier.weight(1f)) {
                        Surface(
                            onClick = { dropdownExpanded = true },
                            shape = RoundedCornerShape(12.dp),
                            color = SlateSurface,
                            border = BorderStroke(1.dp, if (state.isConnected) IndigoAccent else SlateBorder),
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(9.dp)
                                            .clip(CircleShape)
                                            .background(
                                                when {
                                                    state.isConnected -> EmeraldOk
                                                    state.isConnecting -> IndigoAccent
                                                    else -> TextSecondary
                                                }
                                            ),
                                    )
                                    Spacer(Modifier.width(10.dp))
                                    Text(
                                        text = state.selectedDevice?.name ?: "Choose an Apple TV",
                                        color = TextPrimary,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                                Icon(
                                    imageVector = Icons.Default.KeyboardArrowDown,
                                    contentDescription = "Select Apple TV",
                                    tint = TextSecondary,
                                )
                            }
                        }

                        DropdownMenu(
                            expanded = dropdownExpanded,
                            onDismissRequest = { dropdownExpanded = false },
                            modifier = Modifier.background(SlateSurface),
                        ) {
                            if (state.devices.isEmpty()) {
                                DropdownMenuItem(
                                    text = { Text("No Apple TVs found on Wi-Fi yet", color = TextSecondary) },
                                    onClick = {
                                        dropdownExpanded = false
                                        onRefreshDevices()
                                    },
                                )
                            } else {
                                for (device in state.devices) {
                                    DropdownMenuItem(
                                        text = {
                                            Column {
                                                Text(device.name, color = TextPrimary, fontWeight = FontWeight.Medium)
                                                Text(
                                                    text = buildString {
                                                        append(device.host)
                                                        append(if (device.isPaired) " · Paired" else " · Tap to pair")
                                                    },
                                                    color = if (device.isPaired) EmeraldOk else TextSecondary,
                                                    fontSize = 12.sp,
                                                )
                                            }
                                        },
                                        onClick = {
                                            dropdownExpanded = false
                                            onSelectDevice(device)
                                        },
                                    )
                                }
                            }
                            HorizontalDivider(color = SlateBorder)
                            DropdownMenuItem(
                                text = { Text("Scan Wi-Fi again", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Default.Refresh, null, tint = IndigoAccent) },
                                onClick = {
                                    dropdownExpanded = false
                                    onRefreshDevices()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("Add Apple TV by IP…", color = TextPrimary) },
                                leadingIcon = { Icon(Icons.Default.Add, null, tint = IndigoAccent) },
                                onClick = {
                                    dropdownExpanded = false
                                    showManualDialog = true
                                },
                            )
                            if (state.selectedDevice?.isPaired == true) {
                                DropdownMenuItem(
                                    text = { Text("Forget / Unpair selected TV", color = RoseAlert) },
                                    onClick = {
                                        dropdownExpanded = false
                                        onForgetDevice()
                                    },
                                )
                            }
                            if (BuildConfig.DEBUG) {
                                HorizontalDivider(color = SlateBorder)
                                DropdownMenuItem(
                                    text = {
                                        Text(
                                            if (state.simulatorEnabled) "Stop Demo Simulator" else "Start Local Demo Simulator (PIN ${state.simulatorPin})",
                                            color = Color(0xFF818CF8),
                                        )
                                    },
                                    onClick = {
                                        dropdownExpanded = false
                                        onToggleSimulator()
                                    },
                                )
                            }
                        }
                    }

                    // Power button (Wake / Sleep)
                    Surface(
                        onClick = onPowerToggle,
                        enabled = state.isConnected,
                        shape = CircleShape,
                        color = if (state.powerState == SystemStatus.Awake && state.isConnected) IndigoSoft else SlateSurface,
                        border = BorderStroke(1.dp, SlateBorder),
                        modifier = Modifier.size(48.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.PowerSettingsNew,
                                contentDescription = "Power Wake or Sleep",
                                tint = if (state.isConnected) TextPrimary else TextSecondary,
                            )
                        }
                    }
                }

                Spacer(Modifier.height(6.dp))
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = state.statusMessage,
                        color = TextSecondary,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    if (state.isConnected) {
                        Text(
                            text = state.powerState.name,
                            color = EmeraldOk,
                            fontSize = 11.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }
        },
    ) { innerPadding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(innerPadding)
                .navigationBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // Mode Switcher: Touch Surface vs Clickpad D-Pad
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = if (useDpadMode) "Clickpad D-Pad" else "Touch Surface (swipe · tap · hold)",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
                TextButton(onClick = { useDpadMode = !useDpadMode }) {
                    Text(if (useDpadMode) "Switch to Touchpad" else "Switch to D-Pad")
                }
            }

            // Touch Surface / Clickpad
            if (useDpadMode) {
                ClickpadDpadCard(enabled = state.isConnected, onButton = onButton)
            } else {
                TouchSurfaceCard(
                    enabled = state.isConnected,
                    onTouch = onTouch,
                    onSelect = { action -> onButton(HidCommand.Select, action) },
                )
            }

            // Row 1: Back (<) | TV / Control Center (tap / double-tap / hold)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                GestureActionButton(
                    modifier = Modifier.weight(1f),
                    enabled = state.isConnected,
                    icon = Icons.AutoMirrored.Filled.ArrowBack,
                    label = "Back",
                    subLabel = "Hold: Home",
                    onTap = { onButton(HidCommand.Menu, InputAction.SingleTap) },
                    onLongPress = { onButton(HidCommand.Menu, InputAction.Hold) },
                )
                GestureActionButton(
                    modifier = Modifier.weight(1f),
                    enabled = state.isConnected,
                    icon = Icons.Default.Tv,
                    label = "TV / Home",
                    subLabel = "2x: Apps · Hold: CC",
                    onTap = { onButton(HidCommand.Home, InputAction.SingleTap) },
                    onDoubleTap = { onButton(HidCommand.Home, InputAction.DoubleTap) },
                    onLongPress = { onButton(HidCommand.Home, InputAction.Hold) },
                )
            }

            // Row 2: -10s | Play / Pause | +10s
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RemotePillButton(
                    modifier = Modifier.weight(1f),
                    enabled = state.isConnected,
                    icon = Icons.Default.FastRewind,
                    label = "-10s",
                    onClick = { onSkipBy(-10.0) },
                )
                RemotePillButton(
                    modifier = Modifier.weight(1.3f),
                    enabled = state.isConnected,
                    icon = Icons.Default.PlayArrow,
                    label = "Play / Pause",
                    highlighted = true,
                    onClick = { onButton(HidCommand.PlayPause, InputAction.SingleTap) },
                )
                RemotePillButton(
                    modifier = Modifier.weight(1f),
                    enabled = state.isConnected,
                    icon = Icons.Default.FastForward,
                    label = "+10s",
                    onClick = { onSkipBy(10.0) },
                )
            }

            // Row 3: Mute | Vol - | Vol +
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RemotePillButton(
                    modifier = Modifier.weight(1f),
                    enabled = state.isConnected,
                    icon = Icons.AutoMirrored.Filled.VolumeOff,
                    label = if (state.isMuted) "Unmute" else "Mute",
                    highlighted = state.isMuted,
                    onClick = onToggleMute,
                )
                RemotePillButton(
                    modifier = Modifier.weight(1f),
                    enabled = state.isConnected,
                    icon = Icons.AutoMirrored.Filled.VolumeDown,
                    label = "Vol −",
                    onClick = { onButton(HidCommand.VolumeDown, InputAction.SingleTap) },
                )
                RemotePillButton(
                    modifier = Modifier.weight(1f),
                    enabled = state.isConnected,
                    icon = Icons.AutoMirrored.Filled.VolumeUp,
                    label = "Vol +",
                    onClick = { onButton(HidCommand.VolumeUp, InputAction.SingleTap) },
                )
            }

            // Row 4: Siri Push-to-Talk (with live Opus RMS level meter) + Android Keyboard
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                SiriPushToTalkCard(
                    modifier = Modifier.weight(1f),
                    enabled = state.isConnected,
                    isActive = state.isSiriActive,
                    level = state.siriLevel,
                    onStart = onStartSiri,
                    onStop = onStopSiri,
                )
                RemotePillButton(
                    modifier = Modifier
                        .weight(1f)
                        .height(64.dp),
                    enabled = state.isConnected,
                    icon = Icons.Default.Keyboard,
                    label = if (state.keyboardFocused) "Keyboard ●" else "Keyboard",
                    highlighted = state.keyboardFocused,
                    onClick = {
                        onRefreshKeyboardText()
                        showKeyboardDialog = true
                    },
                )
            }

            // Row 5: Captions (CC) | Apps | Live TV Controls
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                RemotePillButton(
                    modifier = Modifier.weight(1f),
                    enabled = state.isConnected,
                    icon = Icons.Default.ClosedCaption,
                    label = if (state.captionsEnabled) "CC On" else "Captions",
                    highlighted = state.captionsEnabled,
                    onClick = onToggleCaptions,
                )
                RemotePillButton(
                    modifier = Modifier.weight(1f),
                    enabled = state.isConnected,
                    icon = Icons.Default.Apps,
                    label = "Apps",
                    onClick = {
                        onRefreshApps()
                        showAppsDialog = true
                    },
                )
                RemotePillButton(
                    modifier = Modifier.weight(1f),
                    enabled = state.isConnected,
                    icon = Icons.Default.LiveTv,
                    label = "Live TV",
                    highlighted = showLiveTv,
                    onClick = { showLiveTv = !showLiveTv },
                )
            }

            if (showLiveTv) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = SlateCard),
                    border = BorderStroke(1.dp, SlateBorder),
                    shape = RoundedCornerShape(14.dp),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text("Live TV Controls", color = TextSecondary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { onButton(HidCommand.Guide, InputAction.SingleTap) },
                                enabled = state.isConnected,
                                modifier = Modifier.weight(1f),
                            ) { Text("Guide") }
                            OutlinedButton(
                                onClick = { onButton(HidCommand.ChannelIncrement, InputAction.SingleTap) },
                                enabled = state.isConnected,
                                modifier = Modifier.weight(1f),
                            ) { Text("Ch +") }
                            OutlinedButton(
                                onClick = { onButton(HidCommand.ChannelDecrement, InputAction.SingleTap) },
                                enabled = state.isConnected,
                                modifier = Modifier.weight(1f),
                            ) { Text("Ch −") }
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            OutlinedButton(
                                onClick = { onButton(HidCommand.PageUp, InputAction.SingleTap) },
                                enabled = state.isConnected,
                                modifier = Modifier.weight(1f),
                            ) { Text("Page Up") }
                            OutlinedButton(
                                onClick = { onButton(HidCommand.PageDown, InputAction.SingleTap) },
                                enabled = state.isConnected,
                                modifier = Modifier.weight(1f),
                            ) { Text("Page Down") }
                        }
                    }
                }
            }

            Text(
                text = "Physical Android volume buttons also control Apple TV volume while connected (HDMI-CEC / AirPlay).",
                color = TextSecondary,
                fontSize = 11.sp,
                modifier = Modifier.padding(bottom = 16.dp),
            )
        }
    }

    // 4-Digit PIN Authentication Dialog
    if (state.pairingDevice != null) {
        PinAuthDialog(
            deviceName = state.pairingDevice.name,
            error = state.pairingError,
            busy = state.isPairingBusy,
            onSubmit = onSubmitPin,
            onCancel = onCancelPairing,
        )
    }

    // Android Keyboard Dialog (Companion RTI)
    if (showKeyboardDialog) {
        KeyboardInputDialog(
            remoteText = state.keyboardRemoteText,
            onSend = onSendText,
            onClear = onClearText,
            onDismiss = { showKeyboardDialog = false },
        )
    }

    // Launchable Apple TV Apps Dialog
    if (showAppsDialog) {
        AppsPickerDialog(
            apps = state.apps,
            onLaunch = { bundle, name ->
                onLaunchApp(bundle, name)
                showAppsDialog = false
            },
            onDismiss = { showAppsDialog = false },
        )
    }

    // Manual IP Entry Dialog
    if (showManualDialog) {
        ManualDeviceDialog(
            onAdd = { name, host, port ->
                onAddManualDevice(name, host, port)
                showManualDialog = false
            },
            onDismiss = { showManualDialog = false },
        )
    }
}

@Composable
private fun TouchSurfaceCard(
    enabled: Boolean,
    onTouch: (Int, Int, TouchAction) -> Unit,
    onSelect: (InputAction) -> Unit,
) {
    var boxSize by remember { mutableStateOf(IntSize(1, 1)) }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(230.dp)
            .onSizeChanged { boxSize = it }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onTap = { onSelect(InputAction.SingleTap) },
                    onLongPress = { onSelect(InputAction.Hold) },
                )
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectDragGestures(
                    onDragStart = { pos ->
                        val x = ((pos.x / boxSize.width.coerceAtLeast(1)) * 1000f).toInt().coerceIn(0, 1000)
                        val y = ((pos.y / boxSize.height.coerceAtLeast(1)) * 1000f).toInt().coerceIn(0, 1000)
                        onTouch(x, y, TouchAction.Press)
                    },
                    onDrag = { change, _ ->
                        val pos = change.position
                        val x = ((pos.x / boxSize.width.coerceAtLeast(1)) * 1000f).toInt().coerceIn(0, 1000)
                        val y = ((pos.y / boxSize.height.coerceAtLeast(1)) * 1000f).toInt().coerceIn(0, 1000)
                        onTouch(x, y, TouchAction.Hold)
                    },
                    onDragEnd = {
                        onTouch(500, 500, TouchAction.Release)
                    },
                )
            },
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, if (enabled) IndigoAccent.copy(alpha = 0.6f) else SlateBorder),
        shape = RoundedCornerShape(22.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(
                    text = if (enabled) "Swipe to navigate" else "Not connected",
                    color = if (enabled) TextPrimary else TextSecondary,
                    fontWeight = FontWeight.Medium,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (enabled) "Tap to select · Hold for menu" else "Choose an Apple TV above",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
            }
        }
    }
}

@Composable
private fun ClickpadDpadCard(
    enabled: Boolean,
    onButton: (HidCommand, InputAction) -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .height(230.dp),
        colors = CardDefaults.cardColors(containerColor = SlateCard),
        border = BorderStroke(1.dp, SlateBorder),
        shape = RoundedCornerShape(22.dp),
    ) {
        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            IconButton(
                onClick = { onButton(HidCommand.Up, InputAction.SingleTap) },
                enabled = enabled,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 12.dp).size(56.dp),
            ) {
                Icon(Icons.Default.KeyboardArrowUp, "Up", tint = TextPrimary, modifier = Modifier.size(36.dp))
            }
            IconButton(
                onClick = { onButton(HidCommand.Down, InputAction.SingleTap) },
                enabled = enabled,
                modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp).size(56.dp),
            ) {
                Icon(Icons.Default.KeyboardArrowDown, "Down", tint = TextPrimary, modifier = Modifier.size(36.dp))
            }
            IconButton(
                onClick = { onButton(HidCommand.Left, InputAction.SingleTap) },
                enabled = enabled,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 24.dp).size(56.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "Left", tint = TextPrimary, modifier = Modifier.size(36.dp))
            }
            IconButton(
                onClick = { onButton(HidCommand.Right, InputAction.SingleTap) },
                enabled = enabled,
                modifier = Modifier.align(Alignment.CenterEnd).padding(end = 24.dp).size(56.dp),
            ) {
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, "Right", tint = TextPrimary, modifier = Modifier.size(36.dp))
            }
            Surface(
                shape = CircleShape,
                color = if (enabled) IndigoAccent else SlateSurface,
                modifier = Modifier
                    .size(76.dp)
                    .pointerInput(enabled) {
                        if (!enabled) return@pointerInput
                        detectTapGestures(
                            onTap = { onButton(HidCommand.Select, InputAction.SingleTap) },
                            onLongPress = { onButton(HidCommand.Select, InputAction.Hold) },
                        )
                    },
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Text("OK", color = Color.White, fontWeight = FontWeight.Bold)
                }
            }
        }
    }
}

@Composable
private fun GestureActionButton(
    modifier: Modifier,
    enabled: Boolean,
    icon: ImageVector,
    label: String,
    subLabel: String,
    onTap: () -> Unit,
    onDoubleTap: (() -> Unit)? = null,
    onLongPress: (() -> Unit)? = null,
) {
    Surface(
        modifier = modifier
            .height(64.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onTap = { onTap() },
                    onDoubleTap = onDoubleTap?.let { dt -> { dt() } },
                    onLongPress = onLongPress?.let { lp -> { lp() } },
                )
            },
        shape = RoundedCornerShape(16.dp),
        color = SlateSurface,
        border = BorderStroke(1.dp, SlateBorder),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.Center,
        ) {
            Icon(icon, label, tint = if (enabled) TextPrimary else TextSecondary)
            Spacer(Modifier.width(8.dp))
            Column {
                Text(label, color = if (enabled) TextPrimary else TextSecondary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                Text(subLabel, color = TextSecondary, fontSize = 10.sp)
            }
        }
    }
}

@Composable
private fun RemotePillButton(
    modifier: Modifier,
    enabled: Boolean,
    icon: ImageVector,
    label: String,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    FilledTonalButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.height(54.dp),
        shape = RoundedCornerShape(14.dp),
        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
        colors = ButtonDefaults.filledTonalButtonColors(
            containerColor = if (highlighted) IndigoAccent else SlateSurface,
            contentColor = if (highlighted) Color.White else TextPrimary,
            disabledContainerColor = SlateSurface.copy(alpha = 0.5f),
            disabledContentColor = TextSecondary,
        ),
    ) {
        Icon(icon, label, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun SiriPushToTalkCard(
    modifier: Modifier,
    enabled: Boolean,
    isActive: Boolean,
    level: Float,
    onStart: () -> Unit,
    onStop: () -> Unit,
) {
    Surface(
        modifier = modifier
            .height(64.dp)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(
                    onPress = {
                        onStart()
                        tryAwaitRelease()
                        onStop()
                    },
                )
            },
        shape = RoundedCornerShape(14.dp),
        color = if (isActive) IndigoAccent else SlateSurface,
        border = BorderStroke(1.dp, if (isActive) Color.White else IndigoAccent.copy(alpha = 0.5f)),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Default.Mic, "Siri Push to Talk", tint = if (enabled) Color.White else TextSecondary, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(6.dp))
                Text(
                    text = if (isActive) "Listening…" else "Hold for Siri",
                    color = if (enabled) TextPrimary else TextSecondary,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                )
            }
            if (isActive) {
                Spacer(Modifier.height(4.dp))
                LinearProgressIndicator(
                    progress = { level.coerceIn(0.08f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape),
                    color = Color.White,
                    trackColor = IndigoSoft,
                )
            }
        }
    }
}

@Composable
private fun PinAuthDialog(
    deviceName: String,
    error: String?,
    busy: Boolean,
    onSubmit: (String) -> Unit,
    onCancel: () -> Unit,
) {
    var pin by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = SlateSurface,
        title = { Text("Pair with $deviceName", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Enter the 4-digit AirPlay/Remote PIN shown on your Apple TV screen.",
                    color = TextSecondary,
                    fontSize = 13.sp,
                )
                OutlinedTextField(
                    value = pin,
                    onValueChange = { next -> pin = next.filter { it.isDigit() }.take(4) },
                    label = { Text("4-digit PIN") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                if (error != null) {
                    Text(error, color = RoseAlert, fontSize = 12.sp)
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onSubmit(pin) },
                enabled = !busy && pin.length == 4,
            ) {
                Text(if (busy) "Pairing…" else "Pair")
            }
        },
        dismissButton = {
            TextButton(onClick = onCancel, enabled = !busy) { Text("Cancel") }
        },
    )
}

@Composable
private fun KeyboardInputDialog(
    remoteText: String,
    onSend: (String) -> Unit,
    onClear: () -> Unit,
    onDismiss: () -> Unit,
) {
    var draft by remember { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        title = { Text("Apple TV Keyboard", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = if (remoteText.isBlank()) "Current Apple TV field: (empty)" else "On TV: \"$remoteText\"",
                    color = TextSecondary,
                    fontSize = 12.sp,
                )
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    label = { Text("Type or paste text to send") },
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        confirmButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedButton(onClick = onClear) { Text("Clear TV") }
                Button(
                    onClick = {
                        if (draft.isNotEmpty()) {
                            onSend(draft)
                            draft = ""
                        }
                    },
                    enabled = draft.isNotEmpty(),
                ) { Text("Send") }
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Close") }
        },
    )
}

@Composable
private fun AppsPickerDialog(
    apps: List<com.onyxmoon.appletvremote.protocol.AppleTvApp>,
    onLaunch: (String, String) -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        title = { Text("Launch Apple TV App", color = TextPrimary) },
        text = {
            if (apps.isEmpty()) {
                Text("No launchable apps reported yet.", color = TextSecondary)
            } else {
                LazyColumn(modifier = Modifier.height(260.dp)) {
                    items(apps) { app ->
                        TextButton(
                            onClick = { onLaunch(app.bundleId, app.name) },
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Text(app.name, color = TextPrimary, modifier = Modifier.fillMaxWidth())
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

@Composable
private fun ManualDeviceDialog(
    onAdd: (name: String, host: String, port: Int) -> Unit,
    onDismiss: () -> Unit,
) {
    var name by remember { mutableStateOf("Apple TV") }
    var host by remember { mutableStateOf("") }
    var portStr by remember { mutableStateOf("49153") }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = SlateSurface,
        title = { Text("Add Apple TV by IP", color = TextPrimary) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = it }, label = { Text("Label") }, singleLine = true)
                OutlinedTextField(value = host, onValueChange = { host = it }, label = { Text("IP Address (e.g. 192.168.1.42)") }, singleLine = true)
                OutlinedTextField(
                    value = portStr,
                    onValueChange = { portStr = it.filter { c -> c.isDigit() }.take(5) },
                    label = { Text("Companion Port") },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                )
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(name, host.trim(), portStr.toIntOrNull() ?: 49153) },
                enabled = host.isNotBlank(),
            ) { Text("Add & Pair") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

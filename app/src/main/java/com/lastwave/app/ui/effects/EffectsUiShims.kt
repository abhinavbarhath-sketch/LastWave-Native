package com.lastwave.app.ui.effects

import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonShapes
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.IconButtonShapes
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow

data class HardwareDacStats(
    val deviceName: String = "Device Speaker",
    val isUsbDac: Boolean = false,
    val isBluetooth: Boolean = false,
    val bluetoothCodec: String? = null,
    val activeHardwareSampleRateHz: Int = 0,
    val activeHardwareEncoding: String = "",
) {
    val activeSampleRate: String?
        get() = if (activeHardwareSampleRateHz > 0) "${activeHardwareSampleRateHz / 1000} kHz" else null
}

object UsbDacManager {
    private val _liveDacStats = MutableStateFlow(HardwareDacStats())
    val liveDacStats: StateFlow<HardwareDacStats> = _liveDacStats.asStateFlow()

    private val _isDacConnected = MutableStateFlow(false)
    val isDacConnected: StateFlow<Boolean> = _isDacConnected.asStateFlow()

    fun update(stats: HardwareDacStats) {
        _liveDacStats.value = stats
        _isDacConnected.value = stats.isUsbDac
    }
}

object SnackbarController {
    private val _messages = MutableSharedFlow<String>(
        replay = 0,
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST,
    )
    val messages = _messages.asSharedFlow()

    fun showMessage(message: String) {
        _messages.tryEmit(message)
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
object ExpressiveButtonTokens {
    private val DefaultPressedShape = RoundedCornerShape(12.dp)
    private val CompactPressedShape = RoundedCornerShape(10.dp)

    @Composable
    fun shapes(pressedShape: RoundedCornerShape = DefaultPressedShape): ButtonShapes =
        ButtonDefaults.shapes(shape = CircleShape, pressedShape = pressedShape)

    @Composable
    fun iconShapes(pressedShape: RoundedCornerShape = CompactPressedShape): IconButtonShapes =
        IconButtonDefaults.shapes(shape = CircleShape, pressedShape = pressedShape)
}

@Composable
fun ExpressiveSwitch(checked: Boolean, onCheckedChange: (Boolean) -> Unit, enabled: Boolean) {
    val onPrimaryColor = MaterialTheme.colorScheme.onPrimary
    val primaryColor = MaterialTheme.colorScheme.primary
    val primaryContainerColor = MaterialTheme.colorScheme.primaryContainer

    Switch(
        checked = checked,
        onCheckedChange = onCheckedChange,
        enabled = enabled,
        thumbContent = if (checked) {
            {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = null,
                    modifier = Modifier.size(SwitchDefaults.IconSize),
                    tint = onPrimaryColor,
                )
            }
        } else null,
        colors = SwitchDefaults.colors(
            checkedThumbColor = primaryColor,
            checkedIconColor = onPrimaryColor,
            checkedTrackColor = primaryContainerColor,
            uncheckedThumbColor = MaterialTheme.colorScheme.outline,
            uncheckedTrackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
        ),
    )
}

@Composable
fun ResponsiveSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    valueRange: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    steps: Int = 0,
) {
    var isDragging by remember { mutableStateOf(false) }
    var localValue by remember(value) { mutableFloatStateOf(value.coerceIn(valueRange)) }

    LaunchedEffect(value) {
        if (!isDragging) {
            localValue = value.coerceIn(valueRange)
        }
    }

    val animatedValue by animateFloatAsState(
        targetValue = localValue,
        animationSpec = if (isDragging) {
            snap()
        } else {
            spring(
                dampingRatio = Spring.DampingRatioLowBouncy,
                stiffness = Spring.StiffnessLow,
            )
        },
        label = "expressive_slider",
    )

    Slider(
        value = animatedValue,
        onValueChange = {
            isDragging = true
            localValue = it
        },
        onValueChangeFinished = {
            isDragging = false
            onValueChange(localValue)
        },
        valueRange = valueRange,
        steps = steps,
        enabled = enabled,
        modifier = modifier,
    )
}

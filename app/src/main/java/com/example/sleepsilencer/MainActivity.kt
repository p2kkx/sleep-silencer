@file:OptIn(ExperimentalMaterial3Api::class)
package com.example.sleepsilencer

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Intent
import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.*
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.example.sleepsilencer.data.SettingsRepository
import com.example.sleepsilencer.ui.theme.SleepSilencerTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.roundToInt

private val Purple = Color(0xFFB57CFF)
private val Orange = Color(0xFFFF8A3D)
private val Pink = Color(0xFFFF5C8A)

class MainActivity : ComponentActivity() {
    private lateinit var audioManager: AudioManager
    private lateinit var settings: SettingsRepository
    private val admin by lazy { ComponentName(this, AdminReceiver::class.java) }
    private val dpm by lazy { getSystemService(DevicePolicyManager::class.java) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        audioManager = getSystemService(AudioManager::class.java)
        settings = SettingsRepository(this)

        setContent {
            SleepSilencerTheme(darkTheme = true) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color.Transparent) {
                    MainScreen(settings, onTick = ::tick, onRequestAdmin = ::requestAdmin)
                }
            }
        }
    }

    private fun requestAdmin() {
        if (dpm.isAdminActive(admin)) return
        startActivity(
            Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN)
                .putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, admin)
        )
    }

    /** Lowers the volume; if already silent for a full interval and blackout is on, locks the screen. Returns true when locked. */
    private fun tick(steps: Int, blackout: Boolean): Boolean {
        try {
            if (audioManager.getStreamVolume(AudioManager.STREAM_MUSIC) == 0) {
                if (blackout && dpm.isAdminActive(admin)) {
                    dpm.lockNow()
                    return true
                }
                return false
            }
            repeat(steps) { audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0) }
        } catch (_: Throwable) { }
        return false
    }
}

@Composable
private fun MainScreen(
    settings: SettingsRepository,
    onTick: (Int, Boolean) -> Boolean,
    onRequestAdmin: () -> Unit
) {
    val scope = rememberCoroutineScope()

    var startMin by remember { mutableStateOf(SettingsRepository.DEFAULT_START_MIN.toFloat()) }
    var stopMin by remember { mutableStateOf(SettingsRepository.DEFAULT_STOP_MIN.toFloat()) }
    var intervalMin by remember { mutableStateOf(SettingsRepository.DEFAULT_INTERVAL_MIN.toFloat()) }
    var volumeSteps by remember { mutableStateOf(SettingsRepository.DEFAULT_VOLUME_STEPS) }
    var blackout by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<Pair<String, String>?>(null) }

    LaunchedEffect(Unit) {
        startMin = settings.getStartMinutes().toFloat()
        stopMin = settings.getStopMinutes().toFloat()
        intervalMin = settings.getIntervalMinutes().toFloat()
        volumeSteps = settings.getVolumeSteps()
        blackout = settings.getBlackout()
    }

    var isRunning by remember { mutableStateOf(false) }
    var remainingSeconds by remember { mutableStateOf(0L) }
    var totalSeconds by remember { mutableStateOf(0L) }
    var untilNext by remember { mutableStateOf(0L) }
    var periodSeconds by remember { mutableStateOf(1L) }
    var worker: Job? by remember { mutableStateOf(null) }

    val lifecycleOwner = LocalLifecycleOwner.current
    var isForeground by remember { mutableStateOf(true) }
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            isForeground = event == Lifecycle.Event.ON_RESUME || event == Lifecycle.Event.ON_START
        }
        val lifecycle = lifecycleOwner.lifecycle
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    fun stopTask() {
        worker?.cancel()
        worker = null
        isRunning = false
        remainingSeconds = 0
        totalSeconds = 0
        untilNext = 0
    }

    DisposableEffect(Unit) { onDispose { stopTask() } }

    fun startTask() {
        stopTask()
        val startDelaySec = (startMin * 60).toLong()
        val stopAfterSec = (stopMin * 60).toLong()
        val intervalSec = (intervalMin * 60).toLong().coerceAtLeast(1)
        isRunning = true
        remainingSeconds = stopAfterSec
        totalSeconds = stopAfterSec
        untilNext = startDelaySec
        periodSeconds = startDelaySec.coerceAtLeast(1)
        worker = scope.launch {
            var elapsed = 0L
            var nextTickLowerAt = startDelaySec
            var locked = false
            while (elapsed < stopAfterSec && isActive && !locked) {
                delay(1000)
                if (isForeground) {
                    elapsed += 1
                    remainingSeconds = (stopAfterSec - elapsed).coerceAtLeast(0)
                    if (elapsed >= nextTickLowerAt) {
                        locked = onTick(volumeSteps, blackout)
                        nextTickLowerAt += intervalSec
                        periodSeconds = intervalSec
                    }
                    untilNext = (nextTickLowerAt - elapsed).coerceAtLeast(0)
                }
            }
            isRunning = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(Color(0xFF1B1240), Color(0xFF0C0820))))
            .systemBarsPadding()
            .padding(horizontal = 24.dp),
        verticalArrangement = Arrangement.spacedBy(18.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
            horizontalArrangement = Arrangement.Center,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Image(painterResource(R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(56.dp))
            Spacer(Modifier.width(8.dp))
            Text("SleepQuiet", fontSize = 26.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
        }
        SliderField("Start", onInfo = { info = "Start" to "Minutes after pressing Start until the volume is lowered for the first time." }, valueText = "${startMin.toInt()} min", minutesToPos(startMin, 1f, 360f), !isRunning, onChange = {
            startMin = posToMinutes(it, 1f, 360f)
            scope.launch { settings.setStartMinutes(startMin.toInt()) }
        })
        SliderField("Stop", onInfo = { info = "Stop" to "Total run time in minutes. When it ends, the volume is no longer lowered." }, valueText = "${stopMin.toInt()} min", minutesToPos(stopMin, 1f, 720f), !isRunning, onChange = {
            stopMin = posToMinutes(it, 1f, 720f)
            scope.launch { settings.setStopMinutes(stopMin.toInt()) }
        })
        SliderField("Interval", onInfo = { info = "Interval" to "Minutes between each volume reduction after the first one." }, valueText = "${intervalMin.toInt()} min", minutesToPos(intervalMin, 1f, 60f), !isRunning, onChange = {
            intervalMin = posToMinutes(it, 1f, 60f)
            scope.launch { settings.setIntervalMinutes(intervalMin.toInt()) }
        })
        SliderField("Volume Steps", onInfo = { info = "Volume Steps" to "How many volume steps are lowered at each reduction." }, valueText = "$volumeSteps", (volumeSteps - 1) / 14f, !isRunning, steps = 13, onChange = {
            volumeSteps = (it * 14).roundToInt() + 1
            scope.launch { settings.setVolumeSteps(volumeSteps) }
        })

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Checkbox(checked = blackout, enabled = !isRunning, onCheckedChange = {
                blackout = it
                scope.launch { settings.setBlackout(it) }
                if (it) onRequestAdmin()
            })
            Text("Silent Blackout", color = Color.White, fontWeight = FontWeight.Medium)
            Spacer(Modifier.weight(1f))
            InfoButton { info = "Silent Blackout" to "Turns off the screen after a full interval of silence. This feature requires Device administration permissions to be able to lock the screen." }
        }

        Spacer(Modifier.weight(1f))

        val progress = if (isRunning && totalSeconds > 0) 1f - remainingSeconds.toFloat() / totalSeconds else 0f
        val animatedProgress by animateFloatAsState(progress, label = "prog")
        Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            StartRings(
                progress = animatedProgress,
                nextFraction = if (isRunning) (untilNext.toFloat() / periodSeconds).coerceIn(0f, 1f) else 1f,
                running = isRunning,
                text = if (isRunning) formatRemaining(remainingSeconds) else "Start",
                onClick = { if (isRunning) stopTask() else startTask() }
            )
        }
        Spacer(Modifier.height(24.dp))
    }

    info?.let { (title, text) ->
        AlertDialog(
            onDismissRequest = { info = null },
            confirmButton = { TextButton(onClick = { info = null }) { Text("OK") } },
            title = { Text(title) },
            text = { Text(text) }
        )
    }
}

private fun formatRemaining(seconds: Long): String {
    val h = seconds / 3600
    val m = seconds % 3600 / 60
    val s = seconds % 60
    return if (h > 0) String.format("%d:%02d:%02d", h, m, s) else String.format("%02d:%02d", m, s)
}

@Composable
private fun StartRings(progress: Float, nextFraction: Float, running: Boolean, text: String, onClick: () -> Unit) {
    val pulse by rememberInfiniteTransition(label = "pulse").animateFloat(
        initialValue = 0f, targetValue = 1f,
        animationSpec = infiniteRepeatable(tween(1800, easing = FastOutSlowInEasing), RepeatMode.Reverse),
        label = "pulse"
    )
    // Rings get smaller as the timer runs down
    val scale = 1f - 0.3f * progress
    Box(
        modifier = Modifier
            .size(170.dp)
            .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        Canvas(Modifier.fillMaxSize()) {
            val c = center
            val outerR = size.minDimension / 2 * scale * (0.94f + 0.06f * pulse)
            val innerR = outerR - 16.dp.toPx()
            // Outer ring: total remaining run time
            drawCircle(Purple.copy(alpha = 0.15f), outerR, c, style = Stroke(6.dp.toPx()))
            drawArc(
                Purple.copy(alpha = 0.6f + 0.4f * pulse), -90f, 360f * (1f - progress), false,
                Offset(c.x - outerR, c.y - outerR), Size(outerR * 2, outerR * 2),
                style = Stroke(6.dp.toPx(), cap = StrokeCap.Round)
            )
            // Inner ring: time until the next volume reduction
            val sweep = 360f * nextFraction
            drawArc(
                brush = Brush.sweepGradient(listOf(Orange, Pink, Orange), c),
                startAngle = -90f, sweepAngle = sweep, useCenter = false,
                topLeft = Offset(c.x - innerR, c.y - innerR), size = Size(innerR * 2, innerR * 2),
                style = Stroke(7.dp.toPx(), cap = StrokeCap.Round)
            )
        }
        Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 20.sp)
    }
}

@Composable
private fun SliderField(
    label: String,
    onInfo: () -> Unit,
    valueText: String,
    pos: Float,
    enabled: Boolean,
    onChange: (Float) -> Unit,
    steps: Int = 0
) {
    Column {
        Row(modifier = Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(label, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
            Text(valueText, color = Color.White, fontSize = 15.sp, modifier = Modifier.weight(1f))
            InfoButton(onClick = onInfo)
        }
        val colors = SliderDefaults.colors(
            thumbColor = Purple,
            activeTrackColor = Purple,
            inactiveTrackColor = Color.White.copy(alpha = 0.22f),
            activeTickColor = Color.Transparent,
            inactiveTickColor = Color.White.copy(alpha = 0.6f),
            disabledThumbColor = Purple.copy(alpha = 0.5f),
            disabledActiveTrackColor = Purple.copy(alpha = 0.5f),
            disabledInactiveTrackColor = Color.White.copy(alpha = 0.12f),
            disabledActiveTickColor = Color.Transparent,
            disabledInactiveTickColor = Color.White.copy(alpha = 0.3f)
        )
        Slider(
            value = pos,
            onValueChange = onChange,
            enabled = enabled,
            steps = steps,
            colors = colors,
            thumb = {
                Box(
                    Modifier
                        .size(width = 4.dp, height = 32.dp)
                        .background(if (enabled) Purple else Purple.copy(alpha = 0.5f), RoundedCornerShape(2.dp))
                )
            }
        )
    }
}

private fun minutesToPos(value: Float, min: Float, max: Float): Float {
    // Exact inverse of posToMinutes using logarithmic mapping: value = min * (max/min)^pos
    val v = value.coerceIn(min, max)
    val ratio = (max / min).coerceAtLeast(1.0001f)
    val pos = (ln(v / min) / ln(ratio)).toFloat()
    return pos.coerceIn(0f, 1f)
}

private fun posToMinutes(pos: Float, min: Float, max: Float): Float {
    // Logarithmic mapping: value = min * (max/min)^pos
    val p = pos.coerceIn(0f, 1f)
    val ratio = (max / min).coerceAtLeast(1.0001f)
    val value = min * ratio.pow(p)
    return value.coerceIn(min, max)
}

@Composable
private fun InfoButton(onClick: () -> Unit) {
    IconButton(onClick = onClick) {
        Box(Modifier.size(24.dp).background(Color.White, CircleShape), contentAlignment = Alignment.Center) {
            Text("i", color = Color(0xFF1B1240), fontWeight = FontWeight.Bold, fontSize = 15.sp)
        }
    }
}

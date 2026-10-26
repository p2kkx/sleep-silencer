@file:OptIn(ExperimentalMaterial3Api::class)
package com.example.sleepsilencer

import android.media.AudioManager
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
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

class MainActivity : ComponentActivity() {
    private lateinit var audioManager: AudioManager
    private lateinit var settings: SettingsRepository

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        audioManager = getSystemService(AudioManager::class.java)
        settings = SettingsRepository(this)

        setContent {
            SleepSilencerTheme(darkTheme = true) {
                Surface(modifier = Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    MainScreen(settings, onLowerVolume = { lowerOnce() })
                }
            }
        }
    }

    private fun lowerOnce() {
        // Lower media stream by one step if possible
        try {
            @Suppress("DEPRECATION")
            audioManager.adjustStreamVolume(AudioManager.STREAM_MUSIC, AudioManager.ADJUST_LOWER, 0)
        } catch (_: Throwable) { }
    }
}

@Composable
private fun MainScreen(
    settings: SettingsRepository,
    onLowerVolume: () -> Unit
) {
    val scope = rememberCoroutineScope()

    var startMin by remember { mutableStateOf(SettingsRepository.DEFAULT_START_MIN.toFloat()) }
    var stopMin by remember { mutableStateOf(SettingsRepository.DEFAULT_STOP_MIN.toFloat()) }
    var intervalMin by remember { mutableStateOf(SettingsRepository.DEFAULT_INTERVAL_MIN.toFloat()) }

    // Load persisted values once
    LaunchedEffect(Unit) {
        val s = settings.getStartMinutes()
        val e = settings.getStopMinutes()
        val i = settings.getIntervalMinutes()
        startMin = s.toFloat()
        stopMin = e.toFloat()
        intervalMin = i.toFloat()
    }

    var isRunning by remember { mutableStateOf(false) }
    var remainingSeconds by remember { mutableStateOf(0L) }
    var totalSeconds by remember { mutableStateOf(0L) }
    var worker: Job? by remember { mutableStateOf(null) }

    // Track foreground (RESUMED) state to run logic only when app is active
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
    }

    DisposableEffect(Unit) {
        onDispose { stopTask() }
    }

    fun startTask() {
        stopTask()
        val startDelaySec = (startMin * 60).toLong()
        val stopAfterSec = (stopMin * 60).toLong()
        val intervalSec = (intervalMin * 60).toLong().coerceAtLeast(1)
        isRunning = true
        remainingSeconds = stopAfterSec
        totalSeconds = stopAfterSec
        worker = scope.launch {
            var elapsed = 0L
            var nextTickLowerAt = startDelaySec
            while (elapsed < stopAfterSec && isActive) {
                delay(1000)
                if (isForeground) {
                    elapsed += 1
                    remainingSeconds = (stopAfterSec - elapsed).coerceAtLeast(0)
                    if (elapsed >= nextTickLowerAt) {
                        onLowerVolume()
                        nextTickLowerAt += intervalSec
                    }
                }
            }
            isRunning = false
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(id = R.drawable.ic_logo), contentDescription = null, modifier = Modifier.size(28.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("Sleep Silencer", fontWeight = FontWeight.SemiBold)
                    }
                }
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .padding(horizontal = 20.dp)
                .fillMaxSize(),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Spacer(Modifier.height(12.dp))
            ExponentialSliderField(
                label = "Start",
                description = "Nach wie vielen Minuten das erste Mal leiser gemacht wird",
                value = startMin,
                onValueChange = {
                    startMin = it
                    scope.launch { settings.setStartMinutes(it.toInt()) }
                },
                min = 1f,
                max = 360f,
                defaultValue = SettingsRepository.DEFAULT_START_MIN.toFloat()
            )
            ExponentialSliderField(
                label = "Stop",
                description = "Nach wie vielen Minuten der Task stoppt",
                value = stopMin,
                onValueChange = {
                    stopMin = it
                    scope.launch { settings.setStopMinutes(it.toInt()) }
                },
                min = 1f,
                max = 720f,
                defaultValue = SettingsRepository.DEFAULT_STOP_MIN.toFloat()
            )
            ExponentialSliderField(
                label = "Intervall",
                description = "Nach wie vielen Minuten immer leiser gemacht wird",
                value = intervalMin,
                onValueChange = {
                    intervalMin = it
                    scope.launch { settings.setIntervalMinutes(it.toInt()) }
                },
                min = 1f,
                max = 60f,
                defaultValue = SettingsRepository.DEFAULT_INTERVAL_MIN.toFloat()
            )

            Spacer(Modifier.weight(1f))

            val progress: Float = if (isRunning && totalSeconds > 0) 1f - (remainingSeconds.toFloat() / totalSeconds.toFloat()) else 0f
            val animatedProgress by animateFloatAsState(targetValue = progress, label = "prog")

            Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                CircularProgressButton(
                    radius = 64.dp,
                    progress = animatedProgress,
                    onClick = {
                        if (isRunning) {
                            stopTask()
                        } else {
                            startTask()
                        }
                    },
                    text = if (isRunning) formatRemaining(remainingSeconds) else "Start"
                )
            }

            Spacer(Modifier.height(24.dp))
        }
    }
}

private fun formatRemaining(seconds: Long): String {
    val m = seconds / 60
    val s = seconds % 60
    return String.format("%d:%02d", m, s)
}

@Composable
private fun CircularProgressButton(radius: Dp, progress: Float, onClick: () -> Unit, text: String) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val active = MaterialTheme.colorScheme.primary
    val bg = MaterialTheme.colorScheme.background
    Box(contentAlignment = Alignment.Center) {
        Canvas(modifier = Modifier.size(radius * 2)) {
            val stroke = 12.dp.toPx()
            // Full ring in active color
            drawArc(color = active, startAngle = -90f, sweepAngle = 360f, useCenter = false, style = Stroke(width = stroke, cap = StrokeCap.Round))
            // Remaining portion as a "cutout" using background/track color to visualize shrinking gap
            val remaining = 1f - progress
            if (remaining > 0f) {
                drawArc(color = bg, startAngle = -90f + (360f * progress), sweepAngle = 360f * remaining, useCenter = false, style = Stroke(width = stroke, cap = StrokeCap.Round))
            }
        }
        Button(onClick = onClick, shape = CircleShape, colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Text(text)
        }
    }
}

@Composable
private fun ExponentialSliderField(
    label: String,
    description: String,
    value: Float,
    onValueChange: (Float) -> Unit,
    min: Float,
    max: Float,
    defaultValue: Float
) {
    // Map minutes to 0..1 slider position using logarithmic space for fine control at small values
    val pos = minutesToPos(value, min, max)
    var sliderPos by remember(value, min, max) { mutableStateOf(pos) }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(label, fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        Text(description, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(text = String.format("%d min", value.toInt()), modifier = Modifier.weight(1f))
            TextButton(onClick = { sliderPos = minutesToPos(defaultValue, min, max); onValueChange(defaultValue) }) { Text("Reset") }
        }
        Slider(
            value = sliderPos,
            onValueChange = {
                sliderPos = it
                val minutes = posToMinutes(it, min, max)
                onValueChange(minutes)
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

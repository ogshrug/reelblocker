package com.reelblocker.challenge

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.pose.Pose
import com.google.mlkit.vision.pose.PoseDetection
import com.google.mlkit.vision.pose.PoseLandmark
import com.google.mlkit.vision.pose.defaults.PoseDetectorOptions
import com.reelblocker.data.AppGraph
import com.reelblocker.data.ChallengeKind
import com.reelblocker.data.exercise
import com.reelblocker.ui.ReelTheme
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.util.concurrent.Executors

/**
 * Earn a short unlock by doing a physical challenge (push-ups or squats counted on-device with
 * ML Kit pose detection, then checked by a vision model) or by writing a reflection the model judges.
 */
class ChallengeActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val fixedMinutes = intent.getIntExtra(EXTRA_MINUTES, 0).takeIf { it > 0 }
        val label = intent.getStringExtra(EXTRA_LABEL) ?: "Earned unlock"
        setContent { ReelTheme { ChallengeScreen(fixedMinutes, label, onClose = { finish() }) } }
    }

    companion object {
        const val EXTRA_MINUTES = "minutes"
        const val EXTRA_LABEL = "label"
        fun intent(c: Context, minutes: Int? = null, label: String? = null) =
            Intent(c, ChallengeActivity::class.java).apply {
                minutes?.let { putExtra(EXTRA_MINUTES, it) }
                label?.let { putExtra(EXTRA_LABEL, it) }
            }
    }
}

private sealed interface Phase {
    data object Setup : Phase
    data object Exercising : Phase
    data object Reflecting : Phase
    data object Verifying : Phase
    data class Done(val minutes: Int, val note: String) : Phase
    data class Failed(val reason: String) : Phase
}

@Composable
private fun ChallengeScreen(fixedMinutes: Int?, label: String, onClose: () -> Unit) {
    val s by AppGraph.settings.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    var kind by remember { mutableStateOf(s.challengeKind) }
    val options = remember(s.maxUnlockMinutes) { listOf(5, s.maxUnlockMinutes).filter { it > 0 }.distinct().sorted() }
    var minutes by remember { mutableIntStateOf(fixedMinutes ?: options.last()) }
    var phase by remember { mutableStateOf<Phase>(Phase.Setup) }
    var used by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { used = AppGraph.unlocksUsedToday() }

    val requiredReps = minutes * s.repsPerMinute

    fun finishWith(verdict: Result<Verdict>?, localNote: String) {
        scope.launch {
            if (verdict == null) {
                AppGraph.grantUnlock(minutes, label)
                phase = Phase.Done(minutes, localNote)
                return@launch
            }
            verdict.fold(
                onSuccess = { v ->
                    if (v.passes()) {
                        AppGraph.grantUnlock(minutes, label)
                        phase = Phase.Done(minutes, "AI check passed: ${v.reason}")
                    } else phase = Phase.Failed("AI check failed: ${v.reason.ifBlank { "not convinced" }}")
                },
                onFailure = { phase = Phase.Failed(it.message ?: "Couldn't reach the AI. Check your connection and try again.") },
            )
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            when (val p = phase) {
                Phase.Setup -> {
                    Text("Earn some time", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                    if (used >= s.dailyUnlockCap) {
                        Text("You've used all ${s.dailyUnlockCap} unlocks for today. They reset at midnight.")
                        Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("OK") }
                        return@Column
                    }
                    Text("${s.dailyUnlockCap - used} of ${s.dailyUnlockCap} unlocks left today.", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (fixedMinutes == null) {
                        Text("How long?", fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            options.forEach { m -> FilterChip(selected = minutes == m, onClick = { minutes = m }, label = { Text("$m min") }) }
                        }
                    } else Text("$label: $minutes minutes", fontWeight = FontWeight.SemiBold)
                    Text("Challenge", fontWeight = FontWeight.SemiBold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ChallengeKind.entries.forEach { k -> FilterChip(selected = kind == k, onClick = { kind = k }, label = { Text(k.title) }) }
                    }
                    val desc = when (kind) {
                        ChallengeKind.REFLECTION -> "Write at least 40 words on why you need this time. ${if (s.ai.isConfigured) "An AI checks that it's genuine." else ""}"
                        else -> "Do $requiredReps ${kind.title.lowercase()} (${s.repsPerMinute} per minute of unlock). " +
                            "Prop your phone up so your whole body is in view, side-on. " +
                            if (s.ai.isConfigured) "Photos taken during your reps are checked by an AI (${s.aiModel})." else "Counted on your phone only. Add an AI key in Settings for verification."
                    }
                    Text(desc, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.weight(1f))
                    Button(
                        onClick = { phase = if (kind == ChallengeKind.REFLECTION) Phase.Reflecting else Phase.Exercising },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text("Start") }
                    OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Never mind, I'll stay focused") }
                }

                Phase.Exercising -> {
                    val ex = kind.exercise()!!
                    ExerciseCamera(ex, requiredReps, onCancel = { phase = Phase.Setup }) { frames ->
                        if (s.ai.isConfigured) {
                            phase = Phase.Verifying
                            scope.launch { finishWith(AiVerifier.verifyExercise(s.ai, ex, requiredReps, frames), "") }
                        } else finishWith(null, "Counted on-device only (no AI key set).")
                    }
                }

                Phase.Reflecting -> {
                    var text by remember { mutableStateOf("") }
                    val words = text.trim().split(Regex("\\s+")).count { it.isNotBlank() }
                    Text("Why do you need this time?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    OutlinedTextField(text, { text = it }, Modifier.fillMaxWidth().height(220.dp), placeholder = { Text("Be honest with yourself…") })
                    Text("$words / 40 words", color = if (words >= 40) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    Button(
                        enabled = words >= 40,
                        onClick = {
                            if (s.ai.isConfigured) {
                                phase = Phase.Verifying
                                scope.launch { finishWith(AiVerifier.judgeReflection(s.ai, text), "") }
                            } else finishWith(null, "Not AI-checked (no AI key set).")
                        },
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text("Submit") }
                    OutlinedButton(onClick = { phase = Phase.Setup }, modifier = Modifier.fillMaxWidth()) { Text("Back") }
                }

                Phase.Verifying -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator()
                    Spacer(Modifier.height(16.dp))
                    Text("Checking with ${s.aiModel}…")
                }

                is Phase.Done -> Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("✅", fontSize = 56.sp)
                    Text("${p.minutes} minutes unlocked", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(p.note, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Done") }
                }

                is Phase.Failed -> Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("❌", fontSize = 56.sp)
                    Text("Not unlocked", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(p.reason, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Spacer(Modifier.height(24.dp))
                    Button(onClick = { phase = Phase.Setup }, modifier = Modifier.fillMaxWidth()) { Text("Try again") }
                    OutlinedButton(onClick = onClose, modifier = Modifier.fillMaxWidth()) { Text("Close") }
                }
            }
        }
    }
}

/** Live camera with on-device rep counting. Calls [onComplete] with evidence photos once the target is reached. */
@Composable
private fun ExerciseCamera(exercise: Exercise, target: Int, onCancel: () -> Unit, onComplete: (List<ByteArray>) -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var granted by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted = it }
    LaunchedEffect(Unit) { if (!granted) launcher.launch(Manifest.permission.CAMERA) }

    var reps by remember { mutableIntStateOf(0) }
    var status by remember { mutableStateOf("Get your whole body in view") }
    var finished by remember { mutableStateOf(false) }

    if (!granted) {
        Text("Camera permission is needed to count your reps.")
        Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Allow camera") }
        OutlinedButton(onClick = onCancel) { Text("Back") }
        return
    }

    Box(Modifier.fillMaxSize()) {
        val previewView = remember { PreviewView(context).apply { scaleType = PreviewView.ScaleType.FILL_CENTER } }
        AndroidView({ previewView }, Modifier.fillMaxSize())

        DisposableEffect(Unit) {
            val executor = Executors.newSingleThreadExecutor()
            val detector = PoseDetection.getClient(
                PoseDetectorOptions.Builder().setDetectorMode(PoseDetectorOptions.STREAM_MODE).build()
            )
            val counter = RepCounter.forExercise(exercise)
            val frames = ArrayList<ByteArray>()
            var tookFirst = false
            val providerFuture = ProcessCameraProvider.getInstance(context)
            providerFuture.addListener({
                val provider = providerFuture.get()
                val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
                val analysis = ImageAnalysis.Builder()
                    .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                    .build()
                analysis.setAnalyzer(executor) { proxy ->
                    @androidx.annotation.OptIn(ExperimentalGetImage::class)
                    val media = proxy.image
                    if (media == null || finished) { proxy.close(); return@setAnalyzer }
                    val input = InputImage.fromMediaImage(media, proxy.imageInfo.rotationDegrees)
                    detector.process(input)
                        .addOnSuccessListener { pose ->
                            val reading = readPose(pose, exercise)
                            if (reading == null) {
                                status = "Get your whole body in view"
                                return@addOnSuccessListener
                            }
                            if (!reading.postureOk) {
                                status = if (exercise == Exercise.PUSHUPS) "Get into push-up position (side-on to the camera)" else "Stand up straight, side-on to the camera"
                                return@addOnSuccessListener
                            }
                            status = "Go!"
                            val ev = counter.onAngle(reading.angle)
                            val capture = (!tookFirst) || ev != null
                            if (capture && frames.size < 16) {
                                tookFirst = true
                                runCatching { frames += proxy.toSmallJpeg() }
                            }
                            reps = counter.reps
                            if (counter.reps >= target && !finished) {
                                finished = true
                                onComplete(sample(frames, 8))
                            }
                        }
                        .addOnCompleteListener { proxy.close() }
                }
                provider.unbindAll()
                provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
            }, ContextCompat.getMainExecutor(context))

            onDispose {
                runCatching { providerFuture.get().unbindAll() }
                detector.close()
                executor.shutdown()
            }
        }

        Column(
            Modifier.fillMaxWidth().align(Alignment.TopCenter).background(Color(0xAA000000)).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("$reps / $target", color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Bold)
            Text(exercise.title, color = Color.White)
            Text(status, color = Color(0xFFC8F169))
        }
        OutlinedButton(onClick = onCancel, modifier = Modifier.align(Alignment.BottomCenter).padding(24.dp)) {
            Text("Cancel", color = Color.White)
        }
    }
}

private data class Reading(val angle: Double, val postureOk: Boolean)

/** Picks the body side the camera sees best and returns the working joint angle. */
private fun readPose(pose: Pose, exercise: Exercise): Reading? {
    fun side(sh: Int, el: Int, wr: Int, hip: Int, kn: Int, an: Int): Pair<Double, Reading?> {
        val ids = if (exercise == Exercise.PUSHUPS) listOf(sh, el, wr, hip) else listOf(sh, hip, kn, an)
        val lm = ids.map { pose.getPoseLandmark(it) ?: return 0.0 to null }
        val conf = lm.sumOf { it.inFrameLikelihood.toDouble() } / lm.size
        fun p(id: Int) = pose.getPoseLandmark(id)!!.position.let { Pt(it.x.toDouble(), it.y.toDouble()) }
        val r = if (exercise == Exercise.PUSHUPS) {
            Reading(PoseMath.angle(p(sh), p(el), p(wr)), PoseMath.tiltFromHorizontal(p(sh), p(hip)) < 50)
        } else {
            Reading(PoseMath.angle(p(hip), p(kn), p(an)), PoseMath.tiltFromHorizontal(p(sh), p(hip)) > 45)
        }
        return conf to r
    }
    val l = side(PoseLandmark.LEFT_SHOULDER, PoseLandmark.LEFT_ELBOW, PoseLandmark.LEFT_WRIST, PoseLandmark.LEFT_HIP, PoseLandmark.LEFT_KNEE, PoseLandmark.LEFT_ANKLE)
    val r = side(PoseLandmark.RIGHT_SHOULDER, PoseLandmark.RIGHT_ELBOW, PoseLandmark.RIGHT_WRIST, PoseLandmark.RIGHT_HIP, PoseLandmark.RIGHT_KNEE, PoseLandmark.RIGHT_ANKLE)
    val best = if (l.first >= r.first) l else r
    return if (best.first < 0.5) null else best.second
}

private fun ImageProxy.toSmallJpeg(): ByteArray {
    val src = toBitmap()
    val m = Matrix().apply { postRotate(imageInfo.rotationDegrees.toFloat()) }
    val scale = 448f / maxOf(src.width, src.height)
    if (scale < 1f) m.postScale(scale, scale)
    val bmp = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
    return ByteArrayOutputStream().use { out ->
        bmp.compress(Bitmap.CompressFormat.JPEG, 70, out); out.toByteArray()
    }
}

/** Keep at most [n] frames spread evenly across the set. */
internal fun <T> sample(items: List<T>, n: Int): List<T> =
    if (items.size <= n) items else (0 until n).map { items[it * (items.size - 1) / (n - 1)] }

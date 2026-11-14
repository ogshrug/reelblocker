package com.reelblocker.ui

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelblocker.challenge.AiProvider
import com.reelblocker.challenge.AiVerifier
import com.reelblocker.data.AppGraph
import com.reelblocker.data.ChallengeKind
import com.reelblocker.data.PlanMode
import com.reelblocker.data.Settings
import com.reelblocker.policy.ManualAction
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

@Composable
fun ToggleRow(title: String, subtitle: String?, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            subtitle?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
        }
        Switch(
            checked, onChange, enabled = enabled,
            colors = androidx.compose.material3.SwitchDefaults.colors(
                checkedThumbColor = Quiet.Bg,
                checkedTrackColor = Quiet.Lime,
                checkedBorderColor = Quiet.Lime,
                uncheckedThumbColor = Quiet.Muted,
                uncheckedTrackColor = Quiet.Bg,
                uncheckedBorderColor = androidx.compose.ui.graphics.Color(0xFF3A3D44),
                disabledCheckedThumbColor = Quiet.Bg,
                disabledCheckedTrackColor = Quiet.Lime.copy(alpha = 0.35f),
                disabledCheckedBorderColor = androidx.compose.ui.graphics.Color.Transparent,
                disabledUncheckedThumbColor = Quiet.Faint,
                disabledUncheckedTrackColor = Quiet.Bg,
                disabledUncheckedBorderColor = Quiet.Line,
            ),
        )
    }
}

@Composable
private fun Stepper(label: String, value: Int, range: IntRange, step: Int = 1, suffix: String = "", canDecrease: Boolean = true, canIncrease: Boolean = true, onChange: (Int) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        TextButton({ onChange((value - step).coerceIn(range)) }, enabled = canDecrease && value > range.first) { Text("−", fontSize = 20.sp) }
        Text("$value$suffix", fontWeight = FontWeight.SemiBold)
        TextButton({ onChange((value + step).coerceIn(range)) }, enabled = canIncrease && value < range.last) { Text("+", fontSize = 20.sp) }
    }
}

private fun fmt(m: Int) = "%d:%02d".format(m / 60, m % 60)

@Composable
fun SettingsScreen(modifier: Modifier) {
    val context = LocalContext.current
    val s by AppGraph.settings.collectAsStateWithLifecycle()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    val loosen = s.canLoosen(now)
    val scope = rememberCoroutineScope()
    fun set(t: (Settings) -> Settings) = AppGraph.update(t)

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Settings", fontSize = 28.sp, fontWeight = FontWeight.Bold)

        // ---------- Strict mode ----------
        Section("Strict mode") {
            ToggleRow(
                "Strict mode",
                "Loosening any setting takes a 10-minute wait, and the system pages that would turn ReelBlocker off are blocked.",
                s.strictMode, enabled = !s.strictMode || loosen,
            ) { v -> set { it.copy(strictMode = v, settingsUnlockRequestedAt = 0) } }
            if (s.strictMode) {
                val r = s.settingsUnlockRequestedAt
                val opensAt = r + Settings.STRICT_COOLDOWN_MS
                val closesAt = opensAt + Settings.STRICT_WINDOW_MS
                when {
                    loosen -> Text("🔓 Settings unlocked for %d:%02d".format((closesAt - now) / 60000, (closesAt - now) / 1000 % 60),
                        color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                    r > 0 && now < opensAt -> Text("Settings unlock in %d:%02d. Still want to?".format((opensAt - now) / 60000, (opensAt - now) / 1000 % 60),
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    else -> OutlinedButton({ set { it.copy(settingsUnlockRequestedAt = System.currentTimeMillis()) } }) {
                        Text("Request settings unlock (10 min wait)")
                    }
                }
            }
        }

        // ---------- What to block ----------
        Section("What to manage") {
            ToggleRow("Instagram Reels", "Reels tab, the reels viewer and scrolling on from a shared reel", s.manageReels, enabled = loosen || !s.manageReels) { v -> set { it.copy(manageReels = v) } }
            ToggleRow("YouTube Shorts", "Shorts tab and the Shorts player", s.manageShorts, enabled = loosen || !s.manageShorts) { v -> set { it.copy(manageShorts = v) } }
            ToggleRow("Hide the Reels & Shorts buttons", "While they're blocked, the tab buttons are covered so you can't tap them.", s.hideTabButtons,
                enabled = loosen || !s.hideTabButtons) { v -> set { it.copy(hideTabButtons = v) } }
            ToggleRow("Remove Shorts from YouTube's feed", "Presses YouTube's own \"Show fewer Shorts\" on any Short tile that appears.",
                s.removeFeedShorts, enabled = loosen || !s.removeFeedShorts) { v -> set { it.copy(removeFeedShorts = v) } }
            ToggleRow("Block Instagram home feed", "Optional. DMs, Stories and search keep working.", s.blockFeed, enabled = loosen || !s.blockFeed) { v -> set { it.copy(blockFeed = v) } }
            ToggleRow("Block Instagram Explore", "Optional. Blocks the explore grid on the search tab.", s.blockExplore, enabled = loosen || !s.blockExplore) { v -> set { it.copy(blockExplore = v) } }
        }

        // ---------- Plan mode ----------
        Section("Plan") {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(s.mode == PlanMode.TAPER, { if (loosen) set { it.copy(mode = PlanMode.TAPER) } }, label = { Text("Gradual taper") })
                FilterChip(s.mode == PlanMode.MANUAL, { if (loosen) set { it.copy(mode = PlanMode.MANUAL) } }, label = { Text("Manual") })
            }
            if (s.mode == PlanMode.TAPER) {
                Stepper("Taper length", s.taperWeeks, 1..12, suffix = " wk", canDecrease = true, canIncrease = loosen) { v -> set { it.copy(taperWeeks = v) } }
                Stepper("Starting point", s.baselineMinutes, 10..300, step = 10, suffix = " min", canIncrease = loosen) { v -> set { it.copy(baselineMinutes = v) } }
            } else {
                androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    ManualAction.entries.forEach { a ->
                        val stricter = a.ordinal >= s.manualAction.ordinal
                        FilterChip(s.manualAction == a, { if (loosen || stricter) set { it.copy(manualAction = a) } }, label = { Text(a.title, fontSize = 12.sp) })
                    }
                }
                if (s.manualAction == ManualAction.LIMIT)
                    Stepper("Daily limit", s.manualLimitMinutes, 1..240, step = 5, suffix = " min", canIncrease = loosen) { v -> set { it.copy(manualLimitMinutes = v) } }
                if (s.manualAction == ManualAction.FRICTION)
                    Stepper("Pause length", s.manualFrictionSeconds, 5..120, step = 5, suffix = " s", canDecrease = loosen) { v -> set { it.copy(manualFrictionSeconds = v) } }
            }
            if (!loosen) Text("Strict mode: you can only make things stricter right now.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }

        // ---------- Sleep mode ----------
        Section("Sleep mode") {
            ToggleRow("Lock apps at night", "Instagram and YouTube are fully locked from wind-down until a while after you wake up.", s.sleepEnabled,
                enabled = loosen || !s.sleepEnabled) { v -> set { it.copy(sleepEnabled = v) } }
            if (s.sleepEnabled) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(enabled = loosen, onClick = {
                        TimePickerDialog(context, { _, h, m -> set { it.copy(bedMinute = h * 60 + m) } }, s.bedMinute / 60, s.bedMinute % 60, true).show()
                    }) { Text("Bed ${fmt(s.bedMinute)}") }
                    OutlinedButton(enabled = loosen, onClick = {
                        TimePickerDialog(context, { _, h, m -> set { it.copy(wakeMinute = h * 60 + m) } }, s.wakeMinute / 60, s.wakeMinute % 60, true).show()
                    }) { Text("Wake ${fmt(s.wakeMinute)}") }
                }
                Stepper("Wind-down before bed", s.windDownMinutes, 0..180, step = 15, suffix = " min", canDecrease = loosen) { v -> set { it.copy(windDownMinutes = v) } }
                Stepper("Morning lock after waking", s.morningLockMinutes, 0..240, step = 15, suffix = " min", canDecrease = loosen) { v -> set { it.copy(morningLockMinutes = v) } }
                Text("Locked ${fmt(s.sleep.lockStart())} → ${fmt(s.sleep.lockEnd())} every day.", color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        // ---------- Challenges ----------
        Section("Earning time (challenges)") {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                ChallengeKind.entries.forEach { k ->
                    FilterChip(s.challengeKind == k, { set { it.copy(challengeKind = k) } }, label = { Text(k.title, fontSize = 12.sp) })
                }
            }
            Stepper("Reps per minute unlocked", s.repsPerMinute, 1..10, canDecrease = loosen) { v -> set { it.copy(repsPerMinute = v) } }
            Stepper("Longest unlock", s.maxUnlockMinutes, 5..30, step = 5, suffix = " min", canIncrease = loosen) { v -> set { it.copy(maxUnlockMinutes = v) } }
            Stepper("Unlocks per day", s.dailyUnlockCap, 0..10, canIncrease = loosen) { v -> set { it.copy(dailyUnlockCap = v) } }
            Stepper("Post Mode length", s.postModeMinutes, 5..30, step = 5, suffix = " min", canIncrease = loosen) { v -> set { it.copy(postModeMinutes = v) } }
        }

        Section("Keep it running") { KeepRunningSteps() }

        // ---------- AI verification ----------
        AiSection(s, loosen)

        RulesSection(s)

        // ---------- Developer ----------
        DevSection()

        Text("ReelBlocker 0.1.0", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun AiSection(s: Settings, loosen: Boolean) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var key by remember(s.aiApiKey) { mutableStateOf(s.aiApiKey) }
    var model by remember(s.aiModel) { mutableStateOf(s.aiModel) }
    var url by remember(s.aiBaseUrl) { mutableStateOf(s.aiBaseUrl) }
    var test by remember { mutableStateOf<String?>(null) }

    Section("AI verification") {
        Text(
            "Challenge photos (a few small frames) or your reflection are sent to this model to check you actually did it. " +
                "OpenRouter's \":free\" vision models cost nothing; you just need a free API key.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        androidx.compose.foundation.layout.FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            AiProvider.entries.forEach { p ->
                FilterChip(s.aiProvider == p, {
                    AppGraph.update { it.copy(aiProvider = p, aiBaseUrl = p.baseUrl.ifBlank { it.aiBaseUrl }, aiModel = p.defaultModel.ifBlank { it.aiModel }) }
                }, label = { Text(p.title.substringBefore(" ("), fontSize = 12.sp) })
            }
        }
        OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Base URL") }, singleLine = true)
        OutlinedTextField(model, { model = it }, Modifier.fillMaxWidth(), label = { Text("Model") }, singleLine = true)
        if (s.aiProvider == AiProvider.OPENROUTER) {
            Text("Free vision models: " + AiVerifier.OPENROUTER_FREE_VISION.joinToString(), style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        OutlinedTextField(
            key, { key = it }, Modifier.fillMaxWidth(), label = { Text("API key") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                // Removing the key would make challenges unverified, so that counts as loosening.
                enabled = loosen || key.isNotBlank(),
                onClick = { AppGraph.update { it.copy(aiApiKey = key.trim(), aiModel = model.trim(), aiBaseUrl = url.trim()) } },
            ) { Text("Save") }
            OutlinedButton({
                test = "Testing…"
                scope.launch {
                    val cfg = s.ai.copy(apiKey = key.trim(), model = model.trim(), baseUrl = url.trim())
                    test = AiVerifier.testConnection(cfg).fold({ "✅ Connected: \"${it.trim().take(40)}\"" }, { "❌ ${it.message}" })
                }
            }) { Text("Test") }
            if (s.aiProvider.keyUrl.isNotBlank()) TextButton({
                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(s.aiProvider.keyUrl)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            }) { Text("Get key") }
        }
        test?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun RulesSection(s: Settings) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember(s.rulesUrl) { mutableStateOf(s.rulesUrl) }
    var status by remember { mutableStateOf<String?>(null) }
    Section("Detection rules") {
        Text(
            "Using rules v${com.reelblocker.detect.RulesStore.currentVersion(context)}. If Instagram or YouTube changes and blocking " +
                "breaks, newer rules can be downloaded from a URL (for example a raw GitHub file). Checked daily.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(url, { url = it }, Modifier.fillMaxWidth(), label = { Text("Rules URL (optional)") }, singleLine = true)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button({ AppGraph.update { it.copy(rulesUrl = url.trim()) } }) { Text("Save") }
            OutlinedButton(enabled = url.isNotBlank(), onClick = {
                status = "Checking…"
                scope.launch {
                    val r = com.reelblocker.detect.RulesStore.update(context, url.trim())
                    status = r.fold({ it }, { "Failed: ${it.message}" })
                    if (r.getOrNull()?.startsWith("Updated") == true) AppGraph.service?.reloadRules()
                    AppGraph.update { it.copy(rulesUrl = url.trim(), lastRulesCheckMs = System.currentTimeMillis(), lastRulesResult = status ?: "") }
                }
            }) { Text("Check now", color = Quiet.Text) }
        }
        (status ?: s.lastRulesResult.takeIf { it.isNotBlank() })?.let { Text(it, style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun DevSection() {
    var dump by remember { mutableStateOf<String?>(null) }
    var status by remember { mutableStateOf("") }
    Section("Developer") {
        Text("If Instagram or YouTube changes its layout and detection breaks, capture the screen tree and update detection_rules.json.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton({
                val svc = AppGraph.service
                if (svc == null) status = "Service isn't running." else {
                    status = "Switch to Instagram/YouTube now. Capturing in 6s…"
                    svc.captureDump(6000) { dump = it; status = "Captured (also in logcat, tag ReelBlocker)." }
                }
            }) { Text("Capture screen in 6s") }
            OutlinedButton({
                val svc = AppGraph.service
                if (svc == null) status = "Service isn't running." else svc.previewBlock()
            }) { Text("Preview block") }
        }
        if (status.isNotEmpty()) Text(status, style = MaterialTheme.typography.bodySmall)
        dump?.let {
            Text(it.take(6000), fontFamily = FontFamily.Monospace, fontSize = 10.sp, lineHeight = 12.sp,
                modifier = Modifier.heightIn(max = 400.dp).verticalScroll(rememberScrollState()))
        }
    }
}

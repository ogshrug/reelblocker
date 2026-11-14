package com.reelblocker.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material3.Card
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.reelblocker.data.AppGraph
import com.reelblocker.data.PlanMode
import com.reelblocker.policy.ManualAction
import com.reelblocker.policy.PlanConfig
import com.reelblocker.policy.PlanEngine
import com.reelblocker.track.UsageTracker

@Composable
fun OnboardingScreen() {
    val context = LocalContext.current
    val perms = rememberPerms(context)
    var step by rememberSaveable { mutableIntStateOf(0) }
    var baseline by rememberSaveable { mutableIntStateOf(60) }
    var estimated by rememberSaveable { mutableStateOf(false) }
    var weeks by rememberSaveable { mutableIntStateOf(4) }
    var taper by rememberSaveable { mutableStateOf(true) }

    LaunchedEffect(perms.usage) {
        if (perms.usage && !estimated) {
            UsageTracker.estimateBaselineMinutes(context)?.let { baseline = it; estimated = true }
        }
    }

    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().safeDrawingPadding().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            Text("Step ${step + 1} of 5", color = MaterialTheme.colorScheme.onSurfaceVariant)
            when (step) {
                0 -> {
                    Text("Block Reels.\nEarn them back.", fontSize = 38.sp, fontWeight = FontWeight.SemiBold, lineHeight = 44.sp, letterSpacing = (-1).sp)
                    Text(
                        "ReelBlocker blocks Instagram Reels and YouTube Shorts. DMs, Stories, search and normal videos keep working.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        "Need a few minutes? Do push-ups. Your phone counts them.",
                        style = MaterialTheme.typography.bodyLarge, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    listOf(
                        "Taper down over 2–6 weeks, or block right away",
                        "Shorts removed from your YouTube feed",
                        "Strict mode so you can't just switch it off",
                    ).forEach { line ->
                        androidx.compose.foundation.layout.Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                            androidx.compose.foundation.layout.Box(
                                Modifier.padding(end = 12.dp).size(6.dp)
                                    .background(Quiet.Lime, androidx.compose.foundation.shape.CircleShape)
                            )
                            Text(line, fontSize = 15.sp)
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Button({ step = 1 }, Modifier.fillMaxWidth().height(52.dp)) { Text("Get started") }
                }
                1 -> {
                    Text("Allow ReelBlocker to see Reels and Shorts", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Card {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text("Why we use the Accessibility Service", fontWeight = FontWeight.SemiBold)
                            Text(
                                "ReelBlocker uses Android's Accessibility Service API to read which screen is open in Instagram " +
                                    "and YouTube (for example, the Reels tab or the Shorts player) and to press Back or show a " +
                                    "block screen when that screen is limited. It also detects the system Settings pages that " +
                                    "would turn it off while Strict Mode is on.",
                            )
                            Text(
                                "It doesn't read your messages, record your screen or collect personal data. Nothing leaves " +
                                    "your phone, except the challenge photos you choose to send for AI verification.",
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    if (perms.accessibility) {
                        Text("✅ Accessibility service is on", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
                        Button({ step = 2 }, Modifier.fillMaxWidth().height(52.dp)) { Text("Continue") }
                    } else {
                        Text("In the list, open ReelBlocker → turn it on. (If Android says \"Restricted setting\", open App info → ⋮ → Allow restricted settings first.)",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Button({
                            context.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }, Modifier.fillMaxWidth().height(52.dp)) { Text("I agree, open Accessibility settings") }
                    }
                }
                2 -> {
                    Text("Keep it running", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Phones close background apps to save battery. If Android closes ReelBlocker, blocking stops, so allow these.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    KeepRunningSteps()
                    Button({ step = 3 }, Modifier.fillMaxWidth().height(52.dp)) { Text("Continue") }
                }
                3 -> {
                    Text("How much do you scroll now?", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text("Usage access lets us estimate your starting point from the last 7 days. It's optional.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    if (!perms.usage) {
                        OutlinedButton({
                            context.startActivity(Intent(AndroidSettings.ACTION_USAGE_ACCESS_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                        }, Modifier.fillMaxWidth()) { Text("Grant usage access") }
                    } else if (estimated) {
                        Text("Based on last week, about $baseline min/day of short-form video.", color = MaterialTheme.colorScheme.primary)
                    }
                    Text("$baseline min / day", fontSize = 40.sp, fontWeight = FontWeight.Bold)
                    Slider(baseline.toFloat(), { baseline = it.toInt() }, valueRange = 10f..300f, steps = 28)
                    Button({ step = 4 }, Modifier.fillMaxWidth().height(52.dp)) { Text("Continue") }
                }
                else -> {
                    Text("Pick your plan", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(taper, { taper = true }, label = { Text("Gradual taper") })
                        FilterChip(!taper, { taper = false }, label = { Text("Block right away") })
                    }
                    if (taper) {
                        Text("Taper length", fontWeight = FontWeight.SemiBold)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf(2, 4, 6).forEach { w -> FilterChip(weeks == w, { weeks = w }, label = { Text("$w weeks") }) }
                        }
                        val cfg = PlanConfig(baseline, weeks)
                        val l = PlanEngine.stageLengths(cfg)
                        Card {
                            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text("Days 1–${l.awareness}: Awareness, tracking with nudges")
                                Text("Days ${l.awareness + 1}–${l.awareness + l.friction}: Friction, a ${PlanEngine.FRICTION_MIN_S}s → ${PlanEngine.FRICTION_MAX_S}s pause")
                                Text("Days ${l.awareness + l.friction + 1}–${l.total}: Budget, ${PlanEngine.budgetForDay(baseline, 0, l.budget)} → ${PlanEngine.FINAL_BUDGET} min/day")
                                Text("Day ${l.total + 1}+: Full block", fontWeight = FontWeight.SemiBold)
                                Text("A day over budget doesn't advance the plan. It never goes backwards.",
                                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    } else {
                        Text("Reels and Shorts are blocked from now on. A reel a friend sends you still opens once.",
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Button({
                        val today = AppGraph.today()
                        AppGraph.update {
                            it.copy(
                                onboarded = true,
                                mode = if (taper) PlanMode.TAPER else PlanMode.MANUAL,
                                manualAction = ManualAction.BLOCK,
                                baselineMinutes = baseline,
                                taperWeeks = weeks,
                                planStartEpochDay = today,
                                planStep = 0,
                                lastRolloverEpochDay = today,
                            )
                        }
                    }, Modifier.fillMaxWidth().height(52.dp)) { Text("Start") }
                }
            }
            if (step > 0) TextButton({ step-- }) { Text("Back") }
        }
    }
}

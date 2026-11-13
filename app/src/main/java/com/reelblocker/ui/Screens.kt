package com.reelblocker.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.Canvas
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelblocker.challenge.ChallengeActivity
import com.reelblocker.data.AppGraph
import com.reelblocker.data.DailyStats
import com.reelblocker.data.PlanMode
import com.reelblocker.policy.PlanEngine
import com.reelblocker.policy.Stage
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            content()
        }
    }
}

@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    return now
}

@Composable
fun HomeScreen(modifier: Modifier) {
    val context = LocalContext.current
    val s by AppGraph.settings.collectAsStateWithLifecycle()
    val today by AppGraph.db.stats().observe(AppGraph.today()).collectAsStateWithLifecycle(null)
    val perms = rememberPerms(context)
    val now = rememberNow()
    val scope = rememberCoroutineScope()
    val policy = s.todayPolicy()
    val usedMin = ((today?.shortFormSeconds ?: 0L) / 60).toInt()

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("ReelBlocker", fontSize = 28.sp, fontWeight = FontWeight.Bold)

        if (!perms.accessibility) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Protection is OFF", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                    Text("The accessibility service isn't running, so nothing is being blocked.", color = MaterialTheme.colorScheme.onErrorContainer)
                    Button({ context.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
                        Text("Turn it on")
                    }
                }
            }
        }

        if (s.unlockActive(now)) {
            val left = (s.unlockUntilMs - now) / 1000
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                Row(Modifier.fillMaxWidth().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(s.unlockLabel.ifBlank { "Unlocked" }, fontWeight = FontWeight.Bold)
                        Text("Everything is allowed for %d:%02d".format(left / 60, left % 60))
                    }
                    OutlinedButton({ AppGraph.update { it.copy(unlockUntilMs = 0) } }) { Text("End now") }
                }
            }
        }

        // Today: a ring of budget used, or a status for the stages without a budget.
        Section(if (s.mode == PlanMode.TAPER) "${policy.stage.title} · day ${policy.stepInStage + 1}${if (policy.stageLength > 0) " of ${policy.stageLength}" else ""}" else "Manual: ${s.manualAction.title}") {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                BudgetRing(usedMin, policy.budgetMinutes)
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(policy.stage.blurb)
                    when {
                        policy.budgetMinutes == null -> Text("$usedMin min used today", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        policy.budgetMinutes == 0 -> Text("Blocked all day", color = MaterialTheme.colorScheme.onSurfaceVariant)
                        else -> Text("${(policy.budgetMinutes - usedMin).coerceAtLeast(0)} of ${policy.budgetMinutes} min left", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (policy.frictionSeconds > 0) Text("${policy.frictionSeconds}s pause before each entry", color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            if (s.mode == PlanMode.TAPER && policy.stage != Stage.FULL_BLOCK && policy.stage != Stage.MAX) {
                val next = PlanEngine.policyFor(s.planConfig, s.planStep + 1)
                HorizontalDivider()
                Text(
                    "Tomorrow, if you stay on track: ${next.stage.title}" + when {
                        next.budgetMinutes == null && next.frictionSeconds > 0 -> ", ${next.frictionSeconds}s pause"
                        next.budgetMinutes != null && next.budgetMinutes > 0 -> ", ${next.budgetMinutes} min"
                        else -> ""
                    },
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("🔥 ${s.streak}", "day streak", Modifier.weight(1f))
            StatTile("${today?.blocks ?: 0}", "blocks today", Modifier.weight(1f))
            StatTile("${(s.baselineMinutes - usedMin).coerceAtLeast(0)}m", "saved today", Modifier.weight(1f))
        }

        Section("Need to post something?") {
            Text(
                if (s.strictMode) "Strict mode is on, so Post Mode costs a challenge."
                else "Post Mode unlocks everything for ${s.postModeMinutes} minutes.",
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button({
                    if (s.strictMode) context.startActivity(ChallengeActivity.intent(context, s.postModeMinutes, "Post Mode"))
                    else scope.launch {
                        if (AppGraph.unlocksUsedToday() < s.dailyUnlockCap) AppGraph.grantUnlock(s.postModeMinutes, "Post Mode")
                    }
                }) { Text("Post Mode") }
                OutlinedButton({ context.startActivity(ChallengeActivity.intent(context)) }) { Text("Earn time") }
            }
        }
    }
}

@Composable
private fun StatTile(value: String, label: String, modifier: Modifier) {
    Card(modifier, colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer)) {
        Column(Modifier.padding(14.dp)) {
            Text(value, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun BudgetRing(used: Int, budget: Int?) {
    val track = MaterialTheme.colorScheme.surfaceVariant
    val fill = if (budget != null && used >= budget) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary
    val frac = when {
        budget == null -> 0f
        budget == 0 -> 1f
        else -> (used.toFloat() / budget).coerceIn(0f, 1f)
    }
    Box(Modifier.size(96.dp), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 10.dp.toPx()
            drawArc(track, 0f, 360f, false, style = Stroke(w))
            drawArc(fill, -90f, 360f * frac, false, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(if (budget == 0) "⛔" else "$used", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            if (budget != 0) Text("min", style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun PlanScreen(modifier: Modifier) {
    val s by AppGraph.settings.collectAsStateWithLifecycle()
    val now = rememberNow()
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Your plan", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        if (s.mode == PlanMode.MANUAL) {
            Section("Manual mode") {
                Text("You're on a fixed rule (${s.manualAction.title}). Switch to the gradual taper in Settings.")
            }
            return@Column
        }
        val cfg = s.planConfig
        val l = PlanEngine.stageLengths(cfg)
        val start = LocalDate.ofEpochDay(s.planStartEpochDay.coerceAtLeast(0))
        Text("Day ${s.planStep + 1} of the plan · ${s.taperWeeks}-week taper from ${s.baselineMinutes} min/day",
            color = MaterialTheme.colorScheme.onSurfaceVariant)

        val total = PlanEngine.fullBlockStep(cfg) + if (cfg.maxOptIn) 1 else 0
        Section("Timeline") {
            for (step in 0..total) {
                val p = PlanEngine.policyFor(cfg, step)
                val isNow = step == s.planStep
                val done = step < s.planStep
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(12.dp).background(
                            when {
                                isNow -> MaterialTheme.colorScheme.primary
                                done -> MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)
                                else -> MaterialTheme.colorScheme.surfaceVariant
                            }, CircleShape,
                        )
                    )
                    Spacer(Modifier.width(12.dp))
                    Text(
                        "Step ${step + 1} · ${p.stage.title}" + when {
                            p.stage == Stage.FRICTION -> " · ${p.frictionSeconds}s pause"
                            p.stage == Stage.BUDGET -> " · ${p.budgetMinutes} min"
                            p.stage == Stage.FULL_BLOCK || p.stage == Stage.MAX -> " · ongoing"
                            else -> ""
                        },
                        fontWeight = if (isNow) FontWeight.Bold else FontWeight.Normal,
                        color = if (done) MaterialTheme.colorScheme.onSurfaceVariant else MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
            Text("Started ${start}. Steps advance at midnight after a day on track.", color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        val canLoosen = s.canLoosen(now)
        Section("Options") {
            ToggleRow("Go to Max at the end", "Also block the Instagram feed and Explore once Reels are fully blocked.", s.maxOptIn,
                enabled = canLoosen || !s.maxOptIn) { v -> AppGraph.update { it.copy(maxOptIn = v) } }
            ToggleRow("Advance even on bad days", "The plan moves forward every day no matter what.", s.advanceRegardless) { v ->
                AppGraph.update { it.copy(advanceRegardless = v) }
            }
            Text("Stage lengths: Awareness ${l.awareness}d, Friction ${l.friction}d, Budget ${l.budget}d.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            OutlinedButton(
                enabled = canLoosen,
                onClick = {
                    AppGraph.update { it.copy(planStep = 0, planStartEpochDay = AppGraph.today(), lastRolloverEpochDay = AppGraph.today(), streak = 0) }
                },
            ) { Text(if (canLoosen) "Restart plan from day 1" else "Restart plan (locked by strict mode)") }
        }
    }
}

@Composable
fun StatsScreen(modifier: Modifier) {
    val s by AppGraph.settings.collectAsStateWithLifecycle()
    val from = AppGraph.today() - 13
    val rows by AppGraph.db.stats().observeSince(from).collectAsStateWithLifecycle(emptyList())
    val byDay = rows.associateBy { it.epochDay }
    val days = (0..13).map { from + it }.map { byDay[it] ?: DailyStats(it) }
    val totalMin = days.sumOf { it.shortFormSeconds } / 60
    val tracked = rows.size.coerceAtLeast(1)
    val saved = (s.baselineMinutes * tracked - totalMin).coerceAtLeast(0)

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Stats", fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("${saved / 60}h ${saved % 60}m", "reclaimed vs baseline", Modifier.weight(1f))
            StatTile("${days.sumOf { it.blocks }}", "blocks (14 days)", Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            StatTile("${s.bestStreak}", "best streak", Modifier.weight(1f))
            StatTile("${days.sumOf { it.unlocks }}", "unlocks earned", Modifier.weight(1f))
        }
        Section("Reels + Shorts minutes, last 14 days") {
            BarChart(days)
            Row(horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
                listOf(days.first(), days[7], days.last()).forEach {
                    val d = LocalDate.ofEpochDay(it.epochDay)
                    Text("${d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())} ${d.dayOfMonth}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            Text("Line = that day's budget. Faded bars = days over budget.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Section("Breakdown") {
            Text("Instagram Reels: ${days.sumOf { it.reelsSeconds } / 60} min")
            Text("YouTube Shorts: ${days.sumOf { it.shortsSeconds } / 60} min")
            Text("Instagram feed: ${days.sumOf { it.feedSeconds } / 60} min")
            Text("Pauses shown: ${days.sumOf { it.frictions }} · Nudges: ${days.sumOf { it.nudges }}")
        }
    }
}

@Composable
private fun BarChart(days: List<DailyStats>) {
    val bar = MaterialTheme.colorScheme.primary
    val over = MaterialTheme.colorScheme.error
    val line = MaterialTheme.colorScheme.onSurfaceVariant
    val maxMin = (days.maxOf { maxOf(it.shortFormSeconds / 60, (it.budgetMinutes ?: 0).toLong()) }).coerceAtLeast(10)
    Canvas(Modifier.fillMaxWidth().height(160.dp)) {
        val slot = size.width / days.size
        val bw = slot * 0.6f
        days.forEachIndexed { i, d ->
            val mins = d.shortFormSeconds / 60f
            val h = size.height * (mins / maxMin)
            val x = i * slot + (slot - bw) / 2
            val isOver = d.success == false
            drawRoundRect(
                if (isOver) over.copy(alpha = 0.6f) else bar,
                topLeft = Offset(x, size.height - h), size = Size(bw, h.coerceAtLeast(2f)),
                cornerRadius = CornerRadius(6f, 6f),
            )
            d.budgetMinutes?.takeIf { it > 0 }?.let {
                val y = size.height - size.height * (it / maxMin.toFloat())
                drawLine(line, Offset(x - 2, y), Offset(x + bw + 2, y), strokeWidth = 3f)
            }
        }
    }
}

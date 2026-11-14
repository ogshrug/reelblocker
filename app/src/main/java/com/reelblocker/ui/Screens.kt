package com.reelblocker.ui

import android.content.Intent
import android.provider.Settings as AndroidSettings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelblocker.challenge.ChallengeActivity
import com.reelblocker.data.AppGraph
import com.reelblocker.data.DailyStats
import com.reelblocker.data.PlanMode
import com.reelblocker.policy.DayPolicy
import com.reelblocker.policy.PlanEngine
import com.reelblocker.policy.Stage
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.TextStyle as JTextStyle
import java.util.Locale

// ---------- shared building blocks ----------

/** A quiet group: muted sentence-case label, then a hairline-bordered surface. */
@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(title, fontSize = 13.sp, color = Quiet.Muted)
        Column(
            Modifier.fillMaxWidth()
                .background(Quiet.Surface, RoundedCornerShape(12.dp))
                .border(1.dp, Quiet.Line, RoundedCornerShape(12.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) { content() }
    }
}

@Composable
fun ScreenTitle(title: String, subtitle: String? = null, trailing: (@Composable () -> Unit)? = null) {
    Row(verticalAlignment = Alignment.Bottom) {
        Column(Modifier.weight(1f)) {
            subtitle?.let { Text(it, fontSize = 14.sp, color = Quiet.Muted) }
            Text(title, fontSize = 30.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.6).sp)
        }
        trailing?.invoke()
    }
}

@Composable
fun Pill(text: String, dot: Color? = null) {
    Row(
        Modifier.border(1.dp, Quiet.Line, CircleShape).padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        dot?.let { Box(Modifier.size(6.dp).background(it, CircleShape)); Spacer(Modifier.width(8.dp)) }
        Text(text, fontSize = 13.sp, color = Quiet.Text.copy(alpha = 0.85f))
    }
}

@Composable
private fun StatTile(value: String, label: String, modifier: Modifier) {
    Column(
        modifier
            .background(Quiet.Surface, RoundedCornerShape(12.dp))
            .border(1.dp, Quiet.Line, RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 16.dp),
    ) {
        Text(value, fontSize = 24.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.5).sp, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(label, fontSize = 13.sp, color = Quiet.Muted, lineHeight = 16.sp)
    }
}

@Composable
private fun rememberNow(): Long {
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { now = System.currentTimeMillis(); delay(1000) } }
    return now
}

private fun fmtMin(m: Long) = if (m >= 60) "${m / 60}h ${m % 60}m" else "${m}m"

// ---------- Home ----------

@Composable
fun HomeScreen(modifier: Modifier) {
    val context = LocalContext.current
    val s by AppGraph.settings.collectAsStateWithLifecycle()
    val today by AppGraph.db.stats().observe(AppGraph.today()).collectAsStateWithLifecycle(null)
    val week by AppGraph.db.stats().observeSince(AppGraph.today() - 6).collectAsStateWithLifecycle(emptyList())
    val perms = rememberPerms(context)
    val now = rememberNow()
    val policy = s.todayPolicy()
    val usedMin = ((today?.shortFormSeconds ?: 0L) / 60).toInt()
    val budget = policy.budgetMinutes
    val reclaimed = week.sumOf { (s.baselineMinutes - it.shortFormSeconds / 60).coerceAtLeast(0) }

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        ScreenTitle(
            "Today",
            subtitle = LocalDate.now().format(DateTimeFormatter.ofPattern("EEEE, d MMMM")),
            trailing = { Pill(stageLabel(s.mode, policy, s.manualAction.title), dot = Quiet.Lime) },
        )

        if (!perms.accessibility) {
            Column(
                Modifier.fillMaxWidth().background(Color(0xFF2A1512), RoundedCornerShape(12.dp)).padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("Blocking is off", fontWeight = FontWeight.SemiBold, color = Color(0xFFFFB4A8))
                Text("Turn on ReelBlocker in Accessibility settings.", color = Color(0xFFFFB4A8).copy(alpha = 0.8f), fontSize = 14.sp)
                Button({ context.startActivity(Intent(AndroidSettings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }) {
                    Text("Turn on")
                }
            }
        }

        val keep = rememberKeepAlive()
        if (perms.accessibility && !keep.batteryExempt) {
            Row(
                Modifier.fillMaxWidth().border(1.dp, Quiet.Line, RoundedCornerShape(12.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f).padding(end = 12.dp)) {
                    Text("Android may close ReelBlocker", fontWeight = FontWeight.SemiBold)
                    Text("Set battery to unrestricted so blocking keeps running.", fontSize = 14.sp, color = Quiet.Muted)
                }
                OutlinedButton({ com.reelblocker.system.Background.requestBatteryExemption(context) }) { Text("Fix", color = Quiet.Text) }
            }
        }

        if (s.unlockActive(now)) {
            val left = (s.unlockUntilMs - now) / 1000
            Row(
                Modifier.fillMaxWidth().border(1.dp, Quiet.Lime.copy(alpha = 0.5f), RoundedCornerShape(12.dp)).padding(16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Unlocked · %d:%02d".format(left / 60, left % 60), fontWeight = FontWeight.SemiBold)
                    Text(s.unlockLabel.ifBlank { "Earned time" }, fontSize = 14.sp, color = Quiet.Muted)
                }
                OutlinedButton({ AppGraph.update { it.copy(unlockUntilMs = 0) } }) { Text("Lock now") }
            }
        }

        // Hero ring
        Column(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Ring(
                fraction = when { budget == null -> 0f; budget == 0 -> 1f; else -> (usedMin.toFloat() / budget).coerceIn(0f, 1f) },
                color = if (budget != null && budget > 0 && usedMin >= budget) Quiet.Danger else Quiet.Lime,
                size = 208.dp,
            ) {
                if (budget == 0) {
                    Text("Blocked", fontSize = 26.sp, fontWeight = FontWeight.Medium)
                } else {
                    Text("$usedMin", fontSize = 64.sp, fontWeight = FontWeight.Light, letterSpacing = (-2).sp)
                    Text(if (budget != null) "of $budget min" else "min today", fontSize = 14.sp, color = Quiet.Muted)
                }
            }
            Spacer(Modifier.height(20.dp))
            Text(
                when {
                    budget == 0 -> "Reels & Shorts are blocked"
                    budget == null -> "$usedMin minutes of Reels & Shorts today"
                    usedMin >= budget -> "Today's minutes are used up"
                    else -> "${budget - usedMin} minutes of Reels & Shorts left today"
                },
                fontSize = 16.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center,
            )
            tomorrowLine(s.mode, s.planConfig.let { PlanEngine.policyFor(it, s.planStep + 1) }, policy)?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, fontSize = 14.sp, color = Quiet.Muted, textAlign = TextAlign.Center)
            }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("${s.streak}", "day streak", Modifier.weight(1f))
            StatTile("${today?.blocks ?: 0}", "blocks today", Modifier.weight(1f))
            StatTile(fmtMin(reclaimed), "reclaimed this week", Modifier.weight(1f))
        }

        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button({ context.startActivity(ChallengeActivity.intent(context)) }, Modifier.weight(1f).height(52.dp)) {
                    Text("Earn time")
                }
                OutlinedButton(
                    { context.startActivity(ChallengeActivity.intent(context, s.postModeMinutes, "Post Mode")) },
                    Modifier.weight(1f).height(52.dp),
                ) { Text("Post Mode", color = Quiet.Text) }
            }
            Text(
                "${s.maxUnlockMinutes} min for ${s.maxUnlockMinutes * s.repsPerMinute} ${s.challengeKind.title.lowercase()}",
                fontSize = 13.sp, color = Quiet.Faint, modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center,
            )
        }
    }
}

private fun stageLabel(mode: PlanMode, p: DayPolicy, manual: String) = when {
    mode == PlanMode.MANUAL -> manual
    p.stageLength > 0 -> "${p.stage.short} · day ${p.stepInStage + 1} of ${p.stageLength}"
    else -> p.stage.short
}

private val Stage.short get() = when (this) {
    Stage.AWARENESS -> "Tracking"
    Stage.FRICTION -> "Pause"
    Stage.BUDGET -> "Budget"
    Stage.FULL_BLOCK -> "Full block"
    Stage.MAX -> "Max"
}

private fun tomorrowLine(mode: PlanMode, next: DayPolicy, now: DayPolicy): String? {
    if (mode != PlanMode.TAPER || now.stage == Stage.FULL_BLOCK || now.stage == Stage.MAX) return null
    return when {
        next.budgetMinutes == 0 -> "Tomorrow: full block, if you stay under today."
        next.budgetMinutes != null -> "Tomorrow: ${next.budgetMinutes} min if you stay under today."
        next.frictionSeconds > 0 -> "Tomorrow: a ${next.frictionSeconds}s wait before each Reel."
        else -> null
    }
}

@Composable
private fun Ring(fraction: Float, color: Color, size: Dp, content: @Composable () -> Unit) {
    Box(Modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()) {
            val w = 7.dp.toPx()
            val inset = w / 2
            val arcSize = Size(this.size.width - w, this.size.height - w)
            drawArc(Quiet.Line, 0f, 360f, false, Offset(inset, inset), arcSize, style = Stroke(w))
            if (fraction > 0f) drawArc(color, -90f, 360f * fraction, false, Offset(inset, inset), arcSize, style = Stroke(w, cap = StrokeCap.Round))
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) { content() }
    }
}

// ---------- Plan ----------

@Composable
fun PlanScreen(modifier: Modifier) {
    val s by AppGraph.settings.collectAsStateWithLifecycle()
    val now = rememberNow()
    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        if (s.mode == PlanMode.MANUAL) {
            ScreenTitle("Your plan", subtitle = "Manual · ${s.manualAction.title}")
            Text("You're on a fixed rule. Switch to the gradual taper in Settings → Plan.", color = Quiet.Muted)
            return@Column
        }
        val cfg = s.planConfig
        val l = PlanEngine.stageLengths(cfg)
        val total = l.total
        val current = PlanEngine.policyFor(cfg, s.planStep)
        ScreenTitle("Your plan", subtitle = "${s.taperWeeks}-week taper from ${s.baselineMinutes} min a day")

        // Allowance chart
        Column(
            Modifier.fillMaxWidth().background(Quiet.Surface, RoundedCornerShape(12.dp))
                .border(1.dp, Quiet.Line, RoundedCornerShape(12.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Daily allowance", fontSize = 14.sp, color = Quiet.Muted, modifier = Modifier.weight(1f))
                Text("Day ${(s.planStep + 1).coerceAtMost(total + 1)} of $total  ", fontSize = 14.sp, color = Quiet.Muted)
                Text(current.budgetMinutes?.let { "${it}m" } ?: "${s.baselineMinutes}m", fontSize = 14.sp, color = Quiet.Lime, fontWeight = FontWeight.SemiBold)
            }
            AllowanceChart(s.baselineMinutes, (0 until total).map { PlanEngine.policyFor(cfg, it).budgetMinutes ?: s.baselineMinutes }, s.planStep)
        }

        // Stages
        Column {
            val stages = listOf(
                Triple(Stage.AWARENESS, "Days 1–${l.awareness}", "Tracking only"),
                Triple(Stage.FRICTION, "Days ${l.awareness + 1}–${l.awareness + l.friction}", "${PlanEngine.FRICTION_MIN_S}–${PlanEngine.FRICTION_MAX_S}s wait before each Reel"),
                Triple(Stage.BUDGET, "Days ${l.awareness + l.friction + 1}–$total", "A daily allowance that shrinks every day"),
                Triple(Stage.FULL_BLOCK, "Day ${total + 1}+", "Reels & Shorts blocked"),
            ) + if (cfg.maxOptIn) listOf(Triple(Stage.MAX, "After that", "Feed and Explore blocked too")) else emptyList()
            stages.forEachIndexed { i, (stage, days, desc) ->
                val state = when {
                    stage.ordinal < current.stage.ordinal -> 0
                    stage == current.stage -> 1
                    else -> 2
                }
                if (i > 0) HorizontalDivider(color = Quiet.Line)
                Row(Modifier.fillMaxWidth().padding(vertical = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier.size(10.dp).background(
                            when (state) { 0 -> Quiet.Faint; 1 -> Quiet.Lime; else -> Color.Transparent }, CircleShape,
                        ).border(1.dp, if (state == 2) Quiet.Faint else Color.Transparent, CircleShape)
                    )
                    Spacer(Modifier.width(14.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.Bottom) {
                            Text(stage.short, fontWeight = FontWeight.Medium, color = if (state == 0) Quiet.Muted else Quiet.Text)
                            Text("  $days", fontSize = 13.sp, color = Quiet.Muted)
                        }
                        Text(desc, fontSize = 14.sp, color = Quiet.Muted)
                    }
                    Text(
                        when (state) { 0 -> "Done"; 1 -> current.budgetMinutes?.let { if (it > 0) "$it min today" else "Now" } ?: "Now"; else -> "" },
                        fontSize = 13.sp, color = if (state == 1) Quiet.Lime else Quiet.Muted,
                    )
                }
            }
        }

        val canLoosen = s.canLoosen(now)
        Section("Options") {
            ToggleRow("Go to Max at the end", "Also block the Instagram feed and Explore.", s.maxOptIn,
                enabled = canLoosen || !s.maxOptIn) { v -> AppGraph.update { it.copy(maxOptIn = v) } }
            ToggleRow("Advance even on bad days", null, s.advanceRegardless) { v ->
                AppGraph.update { it.copy(advanceRegardless = v) }
            }
            OutlinedButton(
                enabled = canLoosen,
                onClick = {
                    AppGraph.update { it.copy(planStep = 0, planStartEpochDay = AppGraph.today(), lastRolloverEpochDay = AppGraph.today(), streak = 0) }
                },
            ) { Text(if (canLoosen) "Restart from day 1" else "Restart (locked by strict mode)", color = Quiet.Text) }
        }

        Text("A day over budget doesn't move the plan forward. It never goes backwards.", fontSize = 13.sp, color = Quiet.Faint)
    }
}

@Composable
private fun AllowanceChart(maxMin: Int, values: List<Int>, today: Int) {
    Canvas(Modifier.fillMaxWidth().height(140.dp)) {
        val maxV = maxMin.coerceAtLeast(1).toFloat()
        for (g in 0..2) {
            val y = size.height * g / 2f
            drawLine(Quiet.Line, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
        }
        if (values.size < 2) return@Canvas
        fun pt(i: Int) = Offset(size.width * i / (values.size - 1), size.height * (1f - values[i] / maxV))
        val past = Path().apply { moveTo(pt(0).x, pt(0).y); for (i in 1..today.coerceAtMost(values.size - 1)) lineTo(pt(i).x, pt(i).y) }
        val future = Path().apply {
            val start = today.coerceIn(0, values.size - 1)
            moveTo(pt(start).x, pt(start).y); for (i in start + 1 until values.size) lineTo(pt(i).x, pt(i).y)
        }
        drawPath(future, Quiet.Faint, style = Stroke(2.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(8f, 8f))))
        drawPath(past, Quiet.Text, style = Stroke(2.dp.toPx(), cap = StrokeCap.Round))
        if (today < values.size) drawCircle(Quiet.Lime, 5.dp.toPx(), pt(today))
    }
}

// ---------- Stats ----------

@Composable
fun StatsScreen(modifier: Modifier) {
    val s by AppGraph.settings.collectAsStateWithLifecycle()
    val from = AppGraph.today() - 13
    val rows by AppGraph.db.stats().observeSince(from).collectAsStateWithLifecycle(emptyList())
    val byDay = rows.associateBy { it.epochDay }
    val days = (0..13).map { from + it }.map { byDay[it] ?: DailyStats(it) }
    val totalMin = days.sumOf { it.shortFormSeconds } / 60
    val tracked = rows.size.coerceAtLeast(1)
    val saved = (s.baselineMinutes.toLong() * tracked - totalMin).coerceAtLeast(0)

    Column(
        modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp, vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(24.dp),
    ) {
        ScreenTitle("Stats", subtitle = "Last 14 days")
        Column {
            Text(fmtMin(saved), fontSize = 56.sp, fontWeight = FontWeight.Light, letterSpacing = (-2).sp)
            Text("reclaimed compared with ${s.baselineMinutes} min a day", fontSize = 14.sp, color = Quiet.Muted)
        }
        Column(
            Modifier.fillMaxWidth().background(Quiet.Surface, RoundedCornerShape(12.dp))
                .border(1.dp, Quiet.Line, RoundedCornerShape(12.dp)).padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Reels & Shorts minutes", fontSize = 14.sp, color = Quiet.Muted)
            BarChart(days)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                listOf(days.first(), days[7], days.last()).forEach {
                    val d = LocalDate.ofEpochDay(it.epochDay)
                    Text("${d.dayOfWeek.getDisplayName(JTextStyle.SHORT, Locale.getDefault())} ${d.dayOfMonth}", fontSize = 12.sp, color = Quiet.Faint)
                }
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            StatTile("${days.sumOf { it.blocks }}", "blocks", Modifier.weight(1f))
            StatTile("${days.sumOf { it.unlocks }}", "unlocks earned", Modifier.weight(1f))
            StatTile("${s.bestStreak}", "best streak", Modifier.weight(1f))
        }
        Column {
            listOf(
                "Instagram Reels" to days.sumOf { it.reelsSeconds } / 60,
                "YouTube Shorts" to days.sumOf { it.shortsSeconds } / 60,
                "Instagram feed" to days.sumOf { it.feedSeconds } / 60,
            ).forEachIndexed { i, (label, m) ->
                if (i > 0) HorizontalDivider(color = Quiet.Line)
                Row(Modifier.fillMaxWidth().padding(vertical = 14.dp)) {
                    Text(label, Modifier.weight(1f))
                    Text(fmtMin(m), color = Quiet.Muted)
                }
            }
        }
    }
}

@Composable
private fun BarChart(days: List<DailyStats>) {
    val maxMin = days.maxOf { maxOf(it.shortFormSeconds / 60, (it.budgetMinutes ?: 0).toLong()) }.coerceAtLeast(10)
    Canvas(Modifier.fillMaxWidth().height(150.dp)) {
        val slot = size.width / days.size
        val bw = slot * 0.5f
        days.forEachIndexed { i, d ->
            val mins = d.shortFormSeconds / 60f
            val h = (size.height * (mins / maxMin)).coerceAtLeast(3f)
            val x = i * slot + (slot - bw) / 2
            val c = when {
                i == days.size - 1 -> Quiet.Lime
                d.success == false -> Quiet.Danger.copy(alpha = 0.7f)
                else -> Quiet.Text.copy(alpha = 0.85f)
            }
            drawRoundRect(c, Offset(x, size.height - h), Size(bw, h), CornerRadius(4f, 4f))
            d.budgetMinutes?.takeIf { it > 0 }?.let {
                val y = size.height - size.height * (it / maxMin.toFloat())
                drawLine(Quiet.Faint, Offset(x - 3, y), Offset(x + bw + 3, y), strokeWidth = 2f)
            }
        }
    }
}

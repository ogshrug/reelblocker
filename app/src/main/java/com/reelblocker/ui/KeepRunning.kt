package com.reelblocker.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleResumeEffect
import com.reelblocker.system.Background
import com.reelblocker.system.Notifier

/** State of everything that keeps blocking alive, re-read whenever the app comes back to the front. */
data class KeepAlive(val batteryExempt: Boolean, val notifications: Boolean)

@Composable
fun rememberKeepAlive(): KeepAlive {
    val context = LocalContext.current
    var tick by remember { mutableIntStateOf(0) }
    LifecycleResumeEffect(Unit) { tick++; onPauseOrDispose {} }
    return remember(tick) { KeepAlive(Background.isBatteryExempt(context), Notifier.canPost(context)) }
}

/** The three switches that stop the phone from quietly killing ReelBlocker. */
@Composable
fun KeepRunningSteps() {
    val context = LocalContext.current
    val k = rememberKeepAlive()
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}

    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        StepRow(
            done = k.batteryExempt,
            title = "Battery: unrestricted",
            body = "Stops Android from closing ReelBlocker to save battery.",
            action = "Allow",
        ) { Background.requestBatteryExemption(context) }
        if (Background.hasMakerAutostart) {
            StepRow(
                done = null,
                title = "Background start",
                body = "Your phone (${Build.MANUFACTURER}) has its own manager that can stop apps. Turn ReelBlocker on there.",
                action = "Open",
            ) { Background.openMakerAutostart(context) }
        }
        if (Build.VERSION.SDK_INT >= 33) {
            StepRow(
                done = k.notifications,
                title = "Notifications",
                body = "So we can tell you if blocking ever gets switched off, plus a short daily summary.",
                action = "Allow",
            ) { notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS) }
        }
    }
}

/** [done] null = can't be checked (maker settings), shows the button always. */
@Composable
private fun StepRow(done: Boolean?, title: String, body: String, action: String, onClick: () -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontWeight = FontWeight.Medium)
            Text(body, fontSize = 13.sp, color = Quiet.Muted, lineHeight = 18.sp)
        }
        if (done == true) Text("On", color = Quiet.Lime, fontSize = 14.sp, fontWeight = FontWeight.Medium)
        else OutlinedButton(onClick) { Text(action, color = Quiet.Text) }
    }
}

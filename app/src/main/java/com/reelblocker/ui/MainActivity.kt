package com.reelblocker.ui

import android.content.ComponentName
import android.content.Context
import android.os.Bundle
import android.provider.Settings as AndroidSettings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.padding
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BarChart
import androidx.compose.material.icons.outlined.Home
import androidx.compose.material.icons.outlined.Route
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.reelblocker.data.AppGraph
import com.reelblocker.service.ReelBlockerService
import com.reelblocker.track.UsageTracker

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent { ReelTheme { App() } }
    }
}

fun isServiceEnabled(context: Context): Boolean {
    val enabled = AndroidSettings.Secure.getString(context.contentResolver, AndroidSettings.Secure.ENABLED_ACCESSIBILITY_SERVICES) ?: return false
    val me = ComponentName(context, ReelBlockerService::class.java)
    return enabled.split(':').any { ComponentName.unflattenFromString(it) == me }
}

/** Permission state, re-read every time the app comes back to the foreground. */
data class Perms(val accessibility: Boolean, val usage: Boolean)

@Composable
fun rememberPerms(context: Context): Perms {
    var perms by androidx.compose.runtime.remember { mutableStateOf(Perms(isServiceEnabled(context), UsageTracker.hasUsageAccess(context))) }
    LifecycleResumeEffect(Unit) {
        perms = Perms(isServiceEnabled(context), UsageTracker.hasUsageAccess(context))
        onPauseOrDispose {}
    }
    return perms
}

private enum class Tab(val label: String, val icon: ImageVector) {
    HOME("Home", Icons.Outlined.Home),
    PLAN("Plan", Icons.Outlined.Route),
    STATS("Stats", Icons.Outlined.BarChart),
    SETTINGS("Settings", Icons.Outlined.Settings),
}

@Composable
private fun App() {
    val s by AppGraph.settings.collectAsStateWithLifecycle()
    LaunchedEffect(Unit) { AppGraph.ensureRolledOver() }
    val loaded by AppGraph.settingsLoaded.collectAsStateWithLifecycle()
    if (!loaded) return
    if (!s.onboarded) {
        OnboardingScreen()
        return
    }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Scaffold(
        containerColor = Quiet.Bg,
        bottomBar = {
            Column {
                androidx.compose.material3.HorizontalDivider(color = Quiet.Line)
                NavigationBar(containerColor = Quiet.Bg, tonalElevation = 0.dp) {
                    Tab.entries.forEachIndexed { i, t ->
                        NavigationBarItem(
                            selected = tab == i, onClick = { tab = i },
                            icon = { Icon(t.icon, contentDescription = null) }, label = { Text(t.label) },
                            colors = androidx.compose.material3.NavigationBarItemDefaults.colors(
                                selectedIconColor = Quiet.Lime, selectedTextColor = Quiet.Lime,
                                unselectedIconColor = Quiet.Muted, unselectedTextColor = Quiet.Muted,
                                indicatorColor = Color.Transparent,
                            ),
                        )
                    }
                }
            }
        },
    ) { pad ->
        val m = Modifier.padding(pad)
        when (Tab.entries[tab]) {
            Tab.HOME -> HomeScreen(m)
            Tab.PLAN -> PlanScreen(m)
            Tab.STATS -> StatsScreen(m)
            Tab.SETTINGS -> SettingsScreen(m)
        }
    }
}

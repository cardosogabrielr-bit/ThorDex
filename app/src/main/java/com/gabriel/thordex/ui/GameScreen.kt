package com.gabriel.thordex.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.gabriel.thordex.ocr.OcrBus
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.unit.dp
import com.gabriel.thordex.AppViewModel
import com.gabriel.thordex.logic.GameRules

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GameScreen(vm: AppViewModel) {
    val version = vm.version ?: return
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        T("Which game are you playing?", 20.sp, weight = FontWeight.Bold)
        val permanent by OcrBus.permanent.collectAsState()
        var auto by remember { mutableStateOf(vm.player.autoOcr) }
        val ctx = androidx.compose.ui.platform.LocalContext.current
        Card {
            Label("Live OCR pace (battery)")
            var mode by remember { mutableStateOf(vm.player.ocrMode) }
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("fast" to "Fast", "balanced" to "Balanced", "eco" to "Battery saver").forEach { (k, l) ->
                    Btn(l, primary = mode == k) { mode = k; vm.player.ocrMode = k }
                }
            }
            T("Reading pauses by itself when the screen does not change, when the display is off and when the device gets hot.", 11.sp, C.muted)
        }
        Card {
            Label("Notification (single-screen devices)")
            var notify by remember { mutableStateOf(vm.player.notifyCurrent) }
            var popup by remember { mutableStateOf(vm.player.popupNew) }
            T("While live OCR runs, its notification shows the current Pokémon, the recommendation and weaknesses, with Open, Mark caught and Pause buttons.", 12.sp, C.muted)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T("Show current Pokémon in the notification", 14.sp, modifier = Modifier.weight(1f))
                Switch(checked = notify, onCheckedChange = { notify = it; vm.player.notifyCurrent = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.cyan, checkedThumbColor = C.text, uncheckedTrackColor = C.line, uncheckedThumbColor = C.text, uncheckedBorderColor = C.line))
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T("Pop-up at the top for a new Pokémon", 14.sp, modifier = Modifier.weight(1f))
                Switch(checked = popup, enabled = notify, onCheckedChange = { popup = it; vm.player.popupNew = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.cyan, checkedThumbColor = C.text, uncheckedTrackColor = C.line, uncheckedThumbColor = C.text, uncheckedBorderColor = C.line))
            }
        }
        Card {
            Label("Floating panel (single-screen devices)")
            var overlay by remember { mutableStateOf(vm.player.overlayEnabled && com.gabriel.thordex.overlay.OverlayService.canDraw(ctx)) }
            T("Shows a bubble over the game; tap it to see the recommendation and weaknesses. Hidden from the OCR capture.", 12.sp, C.muted)
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T("Show floating panel", 14.sp, modifier = Modifier.weight(1f))
                Switch(
                    checked = overlay,
                    onCheckedChange = { on ->
                        if (on && !com.gabriel.thordex.overlay.OverlayService.canDraw(ctx)) {
                            vm.player.overlayEnabled = true
                            ctx.startActivity(
                                android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + ctx.packageName))
                                    .addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
                            )
                        } else {
                            overlay = on
                            vm.player.overlayEnabled = on
                            if (on) com.gabriel.thordex.overlay.OverlayService.start(ctx) else com.gabriel.thordex.overlay.OverlayService.stop(ctx)
                        }
                    },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.cyan, checkedThumbColor = C.text, uncheckedTrackColor = C.line, uncheckedThumbColor = C.text, uncheckedBorderColor = C.line),
                )
            }
        }
        Card(borderColor = if (permanent) null else C.yellow) {
            Label("Live OCR permission")
            if (permanent) {
                T("Permanent — screen capture starts without asking.", 13.sp, C.cyan)
            } else {
                T("Android asks for screen-capture consent every session. To allow it permanently, connect the Thor to the PC and run the Gradle task app › Tasks › thordex › grantOcrPermission (or: adb shell appops set com.gabriel.thordex PROJECT_MEDIA allow).", 12.sp, C.muted)
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                T("Start OCR when the app opens", 14.sp, modifier = Modifier.weight(1f))
                Switch(
                    checked = auto, onCheckedChange = { auto = it; vm.player.autoOcr = it },
                    colors = SwitchDefaults.colors(checkedTrackColor = C.cyan, checkedThumbColor = C.text, uncheckedTrackColor = C.line, uncheckedThumbColor = C.text, uncheckedBorderColor = C.line),
                )
            }
        }
        Card {
            Label("Game rules · Gen ${version.generation}" + if (vm.overrides.isNotEmpty()) " · ${vm.overrides.size} changed (ROM hack)" else "")
            GameRules.definitions.forEach { (key, label, def) ->
                val default = def(version.generation)
                val on = vm.overrides[key] ?: default
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    T(label, 14.sp, modifier = Modifier.weight(1f))
                    if (on != default) T("CHANGED  ", 10.sp, C.yellow, FontWeight.Bold)
                    Switch(
                        checked = on, onCheckedChange = { vm.setRule(key, it) },
                        colors = SwitchDefaults.colors(checkedTrackColor = C.cyan, checkedThumbColor = C.text, uncheckedTrackColor = C.line, uncheckedThumbColor = C.text, uncheckedBorderColor = C.line),
                    )
                }
            }
            if (vm.overrides.isNotEmpty()) Btn("Reset to Gen ${version.generation} defaults") { vm.resetRules() }
        }
        vm.ref.versions.groupBy { it.generation }.forEach { (gen, list) ->
            Label("Generation $gen")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                list.forEach { v -> Btn(v.name, primary = v.id == version.id) { vm.selectVersion(v.id) } }
            }
        }
        T("Each game keeps its own Pokédex, team and rules. Pokémon Champions is under Generation 9 (battle-only, level 50).", 12.sp, C.muted)
    }
}

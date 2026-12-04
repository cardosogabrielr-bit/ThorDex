package com.gabriel.thordex.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items as gridItems
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.gabriel.thordex.AppViewModel
import com.gabriel.thordex.data.DexRow
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun DexScreen(vm: AppViewModel) {
    val version = vm.version ?: return
    var filter by remember { mutableStateOf(0) } // 0 todos, 1 faltando, 2 só vistos
    val rows by produceState<List<DexRow>>(emptyList(), version) {
        value = withContext(Dispatchers.IO) { vm.ref.regionalDex(version.versionGroupId) }
    }
    val dex by produceState<Map<Int, Pair<Boolean, Boolean>>>(emptyMap(), version, vm.dexVersion) {
        value = withContext(Dispatchers.IO) { vm.player.dex(version.id) }
    }
    val total = rows.size
    val caught = rows.count { dex[it.speciesId]?.second == true }
    val seen = rows.count { dex[it.speciesId]?.first == true }
    val shown = when (filter) {
        1 -> rows.filter { dex[it.speciesId]?.second != true }
        2 -> rows.filter { dex[it.speciesId]?.first == true && dex[it.speciesId]?.second != true }
        else -> rows
    }

    Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("Pokédex", 22.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
            T(version.name, 12.sp, C.muted)
        }
        if (total > 0) {
            Row(Modifier.fillMaxWidth().height(10.dp).background(C.chip, RoundedCornerShape(5.dp))) {
                if (caught > 0) Box(Modifier.fillMaxHeight().weight(caught.toFloat()).background(C.cyan, RoundedCornerShape(5.dp)))
                if (seen - caught > 0) Box(Modifier.fillMaxHeight().weight((seen - caught).toFloat()).background(C.yellow))
                if (total - seen > 0) Box(Modifier.fillMaxHeight().weight((total - seen).toFloat()))
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            T("$caught caught", 12.sp, C.cyan); T("$seen seen", 12.sp, C.yellow); T("$total total", 12.sp, C.muted)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("All", "Missing", "Seen only").forEachIndexed { i, l -> Btn(l, primary = filter == i) { filter = i } }
        }
        if (LocalCompact.current) {
            // celular na vertical: lista dupla (2 colunas)
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                gridItems(shown, key = { it.speciesId }) { r ->
                    val st = dex[r.speciesId]
                    DexCell(vm, r, st?.first == true, st?.second == true)
                }
            }
        } else LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            items(shown, key = { it.speciesId }) { r ->
                val st = dex[r.speciesId]
                val isSeen = st?.first == true
                val isCaught = st?.second == true
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(C.card, RoundedCornerShape(10.dp))
                        .clickable { vm.entrySpecies = r.speciesId }
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    PokeSprite(r.speciesId, version.versionGroup, 40, dim = !isSeen && !isCaught)
                    Gap(8)
                    T("#%03d".format(r.number), 12.sp, C.muted, modifier = Modifier.width(48.dp))
                    T(if (isSeen || isCaught) r.name else "———", 15.sp, if (isSeen) C.text else C.muted, FontWeight.SemiBold, Modifier.weight(1f))
                    T(if (isCaught) "Caught" else if (isSeen) "Seen" else "", 11.sp, if (isCaught) C.cyan else C.yellow)
                    Checkbox(
                        checked = isCaught,
                        onCheckedChange = { vm.setCaught(r.speciesId, it) },
                        colors = CheckboxDefaults.colors(checkedColor = C.cyan, uncheckedColor = C.line, checkmarkColor = C.dark),
                    )
                }
            }
        }
    }
}

/** Célula compacta da Dex (grade de 2 colunas no celular) */
@Composable
private fun DexCell(vm: AppViewModel, r: DexRow, isSeen: Boolean, isCaught: Boolean) {
    val known = isSeen || isCaught
    Column(
        Modifier
            .fillMaxWidth()
            .background(C.card, RoundedCornerShape(12.dp))
            .clickable { vm.entrySpecies = r.speciesId }
            .padding(8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            T("#%03d".format(r.number), 11.sp, C.muted, modifier = Modifier.weight(1f))
            // marcar capturado: bolinha tocável
            Box(
                Modifier
                    .size(26.dp)
                    .background(if (isCaught) C.cyan else C.chip, CircleShape)
                    .border(2.dp, if (isCaught) C.cyan else C.line, CircleShape)
                    .clickable { vm.setCaught(r.speciesId, !isCaught) },
                contentAlignment = Alignment.Center
            ) { if (isCaught) T("✓", 13.sp, C.dark, FontWeight.Bold) }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            PokeSprite(r.speciesId, vm.version?.versionGroup, 64, dim = !known)
        }
        Text(
            if (known) r.name else "———",
            color = if (known) C.text else C.muted, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.fillMaxWidth()
        )
        T(if (isCaught) "Caught" else if (isSeen) "Seen" else "Not seen", 11.sp, if (isCaught) C.cyan else if (isSeen) C.yellow else C.muted)
    }
}

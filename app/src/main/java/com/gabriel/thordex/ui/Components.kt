package com.gabriel.thordex.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.gabriel.thordex.data.Sprites
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties

/** true em celulares na vertical (menu embaixo, listas em grade, câmera empilhada) */
val LocalCompact = androidx.compose.runtime.staticCompositionLocalOf { false }

object C {
    val bg = Color(0xFF05080B)
    val card = Color(0xFF121A21)
    val chip = Color(0xFF1E2A34)
    val line = Color(0xFF2E3D49)
    val red = Color(0xFFC8102E)
    val redDark = Color(0xFFA50D26)
    val cyan = Color(0xFF7FE3D6)
    val yellow = Color(0xFFFFD166)
    val orange = Color(0xFFFF8A65)
    val text = Color(0xFFE8EEF2)
    val muted = Color(0xFF9FB0BD)
    val dark = Color(0xFF05080B)
}

private val typeColors = mapOf(
    "normal" to 0xFFD9D4C7, "fire" to 0xFFFF9D6E, "water" to 0xFF7FB8F5, "electric" to 0xFFF5D76E,
    "grass" to 0xFF8FD694, "ice" to 0xFFA8E6E6, "fighting" to 0xFFE88A7D, "poison" to 0xFFD9A3D9,
    "ground" to 0xFFE0C08A, "flying" to 0xFFA9C1F5, "psychic" to 0xFFF5A3C0, "bug" to 0xFFC5D96E,
    "rock" to 0xFFCFC08F, "ghost" to 0xFFB9A7E8, "dragon" to 0xFF9F8CF0, "dark" to 0xFFA89A8E,
    "steel" to 0xFFC3CCD6, "fairy" to 0xFFF5B8E0,
)

fun typeColor(t: String) = Color(typeColors[t] ?: 0xFF9FB0BD)
fun cap(s: String) = s.split('-').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } }

@Composable
fun Card(modifier: Modifier = Modifier, borderColor: Color? = null, content: @Composable ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier = modifier
            .fillMaxWidth()
            .background(C.card, shape)
            .let { if (borderColor != null) it.border(2.dp, borderColor, shape) else it }
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
fun Label(text: String, color: Color = C.muted) =
    Text(text.uppercase(), color = color, fontSize = 11.sp, fontWeight = FontWeight.Bold, letterSpacing = 0.8.sp)

@Composable
fun T(text: String, size: TextUnit = 14.sp, color: Color = C.text, weight: FontWeight = FontWeight.Normal, modifier: Modifier = Modifier) =
    Text(text, color = color, fontSize = size, fontWeight = weight, modifier = modifier)

@Composable
fun Pill(text: String, bg: Color, fg: Color = C.dark, size: TextUnit = 12.sp, onClick: (() -> Unit)? = null) {
    Box(
        Modifier
            .background(bg, RoundedCornerShape(8.dp))
            .let { if (onClick != null) it.clickable(onClick = onClick) else it }
            .padding(horizontal = 8.dp, vertical = 4.dp)
    ) { Text(text, color = fg, fontSize = size, fontWeight = FontWeight.Bold) }
}

@Composable
fun TypePill(type: String) = Pill(cap(type), typeColor(type))

@Composable
fun Btn(text: String, primary: Boolean = false, color: Color = C.cyan, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Button(
        onClick = onClick,
        modifier = modifier.heightIn(min = 36.dp),
        shape = RoundedCornerShape(10.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = if (primary) color else C.chip,
            contentColor = if (primary) C.dark else C.text,
        ),
    ) { Text(text, fontSize = 13.sp, fontWeight = FontWeight.SemiBold) }
}

@Composable
fun SpriteBox(size: Int = 44) = Box(Modifier.size(size.dp).background(C.chip, RoundedCornerShape(10.dp)))

/** Sprite do Pokémon (do jogo selecionado, se houver). dim = silhueta para não vistos. */
@Composable
fun PokeSprite(speciesId: Int, versionGroup: String?, size: Int = 44, dim: Boolean = false) {
    val bmp by produceState<ImageBitmap?>(null, speciesId, versionGroup) {
        value = withContext(Dispatchers.IO) { Sprites.get(versionGroup, speciesId)?.asImageBitmap() }
    }
    Box(Modifier.size(size.dp).background(C.chip, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
        bmp?.let {
            Image(
                bitmap = it,
                contentDescription = null,
                modifier = Modifier.fillMaxSize().padding(2.dp),
                filterQuality = FilterQuality.None, // pixel art nítida
                colorFilter = if (dim) ColorFilter.tint(C.line) else null,
            )
        }
    }
}

@Composable
fun Dot(color: Color) = Box(Modifier.size(8.dp).background(color, CircleShape))

@Composable
fun Stepper(value: Int, onChange: (Int) -> Unit, min: Int = 1, max: Int = 100) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Btn("−") { onChange((value - 1).coerceAtLeast(min)) }
        T("Lv. $value", 15.sp, weight = FontWeight.Bold)
        Btn("+") { onChange((value + 1).coerceAtMost(max)) }
    }
}

/** Busca de espécie por nome (só as que existem na geração do jogo). */
@Composable
fun SpeciesPicker(
    names: List<Pair<Int, String>>,
    title: String,
    onDismiss: () -> Unit,
    onPick: (Int) -> Unit,
) {
    var q by remember { mutableStateOf("") }
    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(
            Modifier
                .fillMaxSize()
                .background(C.bg)
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                T(title, 18.sp, weight = FontWeight.Bold, modifier = Modifier.weight(1f))
                TextButton(onClick = onDismiss) { T("Close", color = C.cyan) }
            }
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                placeholder = { T("Search Pokémon…", color = C.muted) },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = C.text, unfocusedTextColor = C.text,
                    focusedBorderColor = C.cyan, unfocusedBorderColor = C.line, cursorColor = C.cyan,
                ),
            )
            val filtered = remember(q, names) {
                val n = q.trim().lowercase()
                if (n.isEmpty()) names else names.filter { it.second.lowercase().contains(n) }
                    .sortedBy { if (it.second.lowercase().startsWith(n)) 0 else 1 }
            }
            LazyColumn(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                items(filtered, key = { it.first }) { (id, name) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .background(C.card, RoundedCornerShape(10.dp))
                            .clickable { onPick(id) }
                            .padding(horizontal = 12.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        PokeSprite(id, null, 36)
                        Gap(10)
                        T("#%03d".format(id), 12.sp, C.muted, modifier = Modifier.width(48.dp))
                        T(name, 15.sp, weight = FontWeight.SemiBold)
                    }
                }
            }
        }
    }
}

@Composable
fun Gap(h: Int = 8) = Spacer(Modifier.size(h.dp))

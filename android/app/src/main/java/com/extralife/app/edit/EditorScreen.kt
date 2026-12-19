package com.extralife.app.edit

import android.graphics.Bitmap
import android.graphics.RectF
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AutoFixHigh
import androidx.compose.material.icons.outlined.Compare
import androidx.compose.material.icons.outlined.Flip
import androidx.compose.material.icons.outlined.RestartAlt
import androidx.compose.material.icons.outlined.RotateLeft
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.extralife.app.ExtraLifeApp
import com.extralife.app.R
import com.extralife.app.ui.MainViewModel
import com.extralife.app.ui.theme.LocalLook
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

private enum class Tab { ADJUST, FILTERS, CROP }

/** Herramientas de ajuste: nombre visible + lectura/escritura del valor en [Adjust]. */
private data class Tool(val label: Int, val get: (Adjust) -> Float, val set: (Adjust, Float) -> Adjust, val min: Float = -1f)

private val tools = listOf(
    Tool(R.string.ed_exposure, { it.exposure }, { a, v -> a.copy(exposure = v) }),
    Tool(R.string.ed_brightness, { it.brightness }, { a, v -> a.copy(brightness = v) }),
    Tool(R.string.ed_contrast, { it.contrast }, { a, v -> a.copy(contrast = v) }),
    Tool(R.string.ed_highlights, { it.highlights }, { a, v -> a.copy(highlights = v) }),
    Tool(R.string.ed_shadows, { it.shadows }, { a, v -> a.copy(shadows = v) }),
    Tool(R.string.ed_saturation, { it.saturation }, { a, v -> a.copy(saturation = v) }),
    Tool(R.string.ed_vibrance, { it.vibrance }, { a, v -> a.copy(vibrance = v) }),
    Tool(R.string.ed_warmth, { it.warmth }, { a, v -> a.copy(warmth = v) }),
    Tool(R.string.ed_tint, { it.tint }, { a, v -> a.copy(tint = v) }),
    Tool(R.string.ed_sharpness, { it.sharpness }, { a, v -> a.copy(sharpness = v) }, min = 0f),
    Tool(R.string.ed_vignette, { it.vignette }, { a, v -> a.copy(vignette = v) }),
    Tool(R.string.ed_fade, { it.fade }, { a, v -> a.copy(fade = v) }, min = 0f),
)

private val ratios = listOf<Pair<Int, Float?>>(
    R.string.ed_free to null, R.string.ed_original to -1f, R.string.ed_square to 1f,
    R.string.ed_4_3 to 4f / 3f, R.string.ed_3_2 to 3f / 2f, R.string.ed_16_9 to 16f / 9f, R.string.ed_9_16 to 9f / 16f,
)

/**
 * Editor de fotos: ajustes de luz y color, filtros, recorte con proporciones, giro, volteo y enderezado.
 * Vista previa en tiempo real sobre una copia de ≈1600 px; al guardar se procesa el original a resolución
 * completa y se crea una foto nueva junto a la original (con su EXIF), que nunca se modifica.
 */
@Composable
fun EditorScreen(vm: MainViewModel, itemId: Long, onClose: () -> Unit) {
    val items by vm.items.collectAsStateWithLifecycle()
    val item = remember(itemId) { items.firstOrNull { it.id == itemId } } ?: run { onClose(); return }
    val ctx = LocalContext.current
    val editIo = (ctx.applicationContext as ExtraLifeApp).graph.editIo
    val scope = rememberCoroutineScope()
    val look = LocalLook.current

    var base by remember { mutableStateOf<Bitmap?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var edit by remember { mutableStateOf(Edit()) }
    var preview by remember { mutableStateOf<Bitmap?>(null) }
    var geoPreview by remember { mutableStateOf<Bitmap?>(null) } // girada sin recortar (pestaña Recortar)
    var tab by remember { mutableStateOf(Tab.ADJUST) }
    var tool by remember { mutableStateOf(tools.first()) }
    var comparing by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf<Float?>(null) }
    var ratio by remember { mutableStateOf<Float?>(null) }

    LaunchedEffect(itemId) {
        runCatching { base = editIo.decode(editIo.source(item), 1600) }.onFailure { error = it.message ?: it.toString() }
    }
    // Recalcular la vista previa (con un pequeño retardo para no saturar mientras se arrastra el control)
    LaunchedEffect(base, edit, tab) {
        val b = base ?: return@LaunchedEffect
        delay(16)
        withContext(Dispatchers.Default) {
            if (tab == Tab.CROP) {
                geoPreview = ImagePipeline.process(b, edit.copy(geometry = edit.geometry.copy(crop = RectF(0f, 0f, 1f, 1f))))
            } else {
                preview = ImagePipeline.process(b, edit)
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Color.Black)) {
        // Barra superior
        Row(Modifier.fillMaxWidth().statusBarsPadding().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
            TextButton(onClick = onClose) { Text(stringResource(R.string.cancel), color = Color.White) }
            Spacer(Modifier.weight(1f))
            IconButton(onClick = { edit = Edit() }) { Icon(Icons.Outlined.RestartAlt, stringResource(R.string.ed_reset), tint = Color.White) }
            Box(Modifier.pointerInput(Unit) {
                detectTapGestures(onPress = { comparing = true; tryAwaitRelease(); comparing = false })
            }.padding(12.dp)) { Icon(Icons.Outlined.Compare, stringResource(R.string.ed_compare), tint = if (comparing) look.accent else Color.White) }
            TextButton(enabled = base != null && saving == null, onClick = {
                saving = 0f
                scope.launch {
                    runCatching { editIo.save(item, edit) { p -> saving = p } }
                        .onSuccess { vm.toast(ctx.getString(R.string.ed_saved)); vm.scanNowInApp(); onClose() }
                        .onFailure { vm.toast(it.message ?: it.toString()) }
                    saving = null
                }
            }) { Text(stringResource(R.string.save), color = look.accent.takeIf { look.accent != Color.White } ?: Color.White, style = MaterialTheme.typography.labelLarge) }
        }
        saving?.let { LinearProgressIndicator(progress = { it }, Modifier.fillMaxWidth(), color = look.accent) }

        // Imagen
        Box(Modifier.weight(1f).fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
            when {
                error != null -> Text(error!!, color = Color.White)
                base == null -> CircularProgressIndicator(color = Color.White)
                tab == Tab.CROP -> geoPreview?.let { g ->
                    CropBox(g, edit.geometry.crop, ratio) { c -> edit = edit.copy(geometry = edit.geometry.copy(crop = c)) }
                }
                else -> {
                    val shown = if (comparing) base else preview ?: base
                    shown?.let { Image(it.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit) }
                }
            }
        }

        // Herramientas
        Column(Modifier.fillMaxWidth().background(Color(0xFF111111)).navigationBarsPadding().padding(vertical = 8.dp)) {
            AnimatedContent(tab, transitionSpec = { fadeIn() togetherWith fadeOut() }, label = "tools") { t ->
                when (t) {
                    Tab.ADJUST -> AdjustPanel(edit.adjust, tool, onTool = { tool = it }, onAuto = {
                        base?.let { b -> edit = edit.copy(adjust = ImagePipeline.auto(b)) }
                    }) { a -> edit = edit.copy(adjust = a) }
                    Tab.FILTERS -> FiltersPanel(base, edit.adjust) { a -> edit = edit.copy(adjust = a) }
                    Tab.CROP -> CropPanel(edit.geometry, ratio, base, onRatio = { r ->
                        ratio = r
                        base?.let { b ->
                            val (rw, rh) = ImagePipeline.rotatedSize(b.width, b.height, edit.geometry)
                            val target = if (r == -1f) rw.toFloat() / rh else r
                            edit = edit.copy(geometry = edit.geometry.copy(crop = fitRatio(target, rw, rh)))
                        }
                    }) { g -> edit = edit.copy(geometry = g) }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 6.dp), horizontalArrangement = Arrangement.SpaceEvenly) {
                listOf(Tab.ADJUST to R.string.ed_tab_adjust, Tab.FILTERS to R.string.ed_tab_filters, Tab.CROP to R.string.ed_tab_crop).forEach { (t, l) ->
                    Text(stringResource(l).uppercase(), Modifier.clickable { tab = t }.padding(12.dp),
                        color = if (tab == t) look.accent.takeIf { it != Color.White } ?: Color.White else Color(0xFF9A9A9A),
                        style = MaterialTheme.typography.labelLarge)
                }
            }
        }
    }
}

/** Recorte centrado más grande posible con la proporción dada (sobre la imagen girada rw×rh). */
private fun fitRatio(r: Float?, rw: Int, rh: Int): RectF {
    if (r == null) return RectF(0f, 0f, 1f, 1f)
    val imgR = rw.toFloat() / rh
    return if (r > imgR) { val h = imgR / r; RectF(0f, (1 - h) / 2, 1f, (1 + h) / 2) }
    else { val w = r / imgR; RectF((1 - w) / 2, 0f, (1 + w) / 2, 1f) }
}

@Composable
private fun AdjustPanel(a: Adjust, tool: Tool, onTool: (Tool) -> Unit, onAuto: () -> Unit, onChange: (Adjust) -> Unit) {
    val look = LocalLook.current
    val accent = look.accent
    Column {
        val v = tool.get(a)
        Text("${(v * 100).roundToInt()}", Modifier.fillMaxWidth(), color = Color.White,
            style = MaterialTheme.typography.titleMedium, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        Slider(v, { onChange(tool.set(a, it)) }, valueRange = tool.min..1f, modifier = Modifier.padding(horizontal = 24.dp),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = accent, inactiveTrackColor = Color(0xFF3A3A3A)))
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            item {
                Chip(stringResource(R.string.ed_auto), false, Icons.Outlined.AutoFixHigh, onAuto)
            }
            items(tools, key = { it.label }) { t ->
                val changed = t.get(a) != 0f
                Chip(stringResource(t.label) + if (changed) " •" else "", t == tool, null) { onTool(t) }
            }
        }
    }
}

@Composable
private fun Chip(text: String, selected: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector?, onClick: () -> Unit) {
    Row(
        Modifier.clip(CircleShape).background(if (selected) Color.White else Color(0xFF262626)).clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        icon?.let { Icon(it, null, Modifier.size(16.dp), tint = if (selected) Color.Black else Color.White); Spacer(Modifier.width(6.dp)) }
        Text(text, color = if (selected) Color.Black else Color.White, style = MaterialTheme.typography.labelLarge)
    }
}

/** Filtros con miniatura real de la foto procesada con cada uno. */
@Composable
private fun FiltersPanel(base: Bitmap?, current: Adjust, onPick: (Adjust) -> Unit) {
    val thumbs = remember { mutableStateOf<List<Bitmap>?>(null) }
    LaunchedEffect(base) {
        val b = base ?: return@LaunchedEffect
        thumbs.value = withContext(Dispatchers.Default) {
            val s = 160f / max(b.width, b.height)
            val small = Bitmap.createScaledBitmap(b, max(1, (b.width * s).toInt()), max(1, (b.height * s).toInt()), true)
            ImagePipeline.presets.map { (_, a) -> ImagePipeline.process(small, Edit(adjust = a)) }
        }
    }
    LazyRow(contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        items(ImagePipeline.presets.size) { i ->
            val (name, a) = ImagePipeline.presets[i]
            val sel = a == current
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.clickable { onPick(a) }) {
                Box(Modifier.size(72.dp).clip(RoundedCornerShape(8.dp))
                    .border(if (sel) 2.dp else 0.dp, if (sel) Color.White else Color.Transparent, RoundedCornerShape(8.dp))
                    .background(Color(0xFF262626))) {
                    thumbs.value?.getOrNull(i)?.let { Image(it.asImageBitmap(), name, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
                }
                Text(name, color = if (sel) Color.White else Color(0xFFB0B0B0), style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.padding(top = 4.dp))
            }
        }
    }
}

@Composable
private fun CropPanel(g: Geometry, ratio: Float?, base: Bitmap?, onRatio: (Float?) -> Unit, onChange: (Geometry) -> Unit) {
    val accent = LocalLook.current.accent
    Column {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { onChange(g.copy(quarterTurns = (g.quarterTurns + 3) % 4, crop = RectF(0f, 0f, 1f, 1f))); onRatio(null) }) {
                Icon(Icons.Outlined.RotateLeft, stringResource(R.string.ed_rotate), tint = Color.White)
            }
            IconButton(onClick = { onChange(g.copy(flipH = !g.flipH)) }) { Icon(Icons.Outlined.Flip, stringResource(R.string.ed_flip), tint = Color.White) }
            Text("${stringResource(R.string.ed_straighten)} ${"%.1f".format(g.straighten)}°", color = Color.White,
                style = MaterialTheme.typography.labelMedium, modifier = Modifier.padding(start = 8.dp))
        }
        Slider(g.straighten, { onChange(g.copy(straighten = (it * 10).roundToInt() / 10f)) }, valueRange = -45f..45f,
            modifier = Modifier.padding(horizontal = 24.dp),
            colors = SliderDefaults.colors(thumbColor = Color.White, activeTrackColor = accent, inactiveTrackColor = Color(0xFF3A3A3A)))
        LazyRow(contentPadding = PaddingValues(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(ratios) { (label, r) -> Chip(stringResource(label), r == ratio, null) { onRatio(r) } }
        }
    }
}

/**
 * Marco de recorte sobre la imagen girada: arrastrar una esquina cambia el tamaño (respetando la proporción
 * elegida); arrastrar dentro lo mueve. Fuera del marco la imagen se oscurece.
 */
@Composable
private fun CropBox(img: Bitmap, crop: RectF, ratio: Float?, onChange: (RectF) -> Unit) {
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val bw = constraints.maxWidth.toFloat(); val bh = constraints.maxHeight.toFloat()
        val s = min(bw / img.width, bh / img.height)
        val iw = img.width * s; val ih = img.height * s
        val ox = (bw - iw) / 2; val oy = (bh - ih) / 2
        var rect by remember(img, crop) { mutableStateOf(crop) }
        var corner by remember { mutableStateOf(-1) } // 0 TL,1 TR,2 BL,3 BR, 4 mover
        val touch = with(density) { 36.dp.toPx() }
        val minN = 0.08f
        val target = when (ratio) { null -> null; -1f -> img.width.toFloat() / img.height; else -> ratio }
        Image(img.asImageBitmap(), null, Modifier.fillMaxSize(), contentScale = ContentScale.Fit)
        Canvas(Modifier.fillMaxSize().pointerInput(img, ratio) {
            detectDragGestures(
                onDragStart = { p ->
                    val l = ox + rect.left * iw; val t = oy + rect.top * ih; val r = ox + rect.right * iw; val b = oy + rect.bottom * ih
                    corner = listOf(Offset(l, t), Offset(r, t), Offset(l, b), Offset(r, b))
                        .indexOfFirst { (it - p).getDistance() < touch }
                        .let { if (it >= 0) it else if (p.x in l..r && p.y in t..b) 4 else -1 }
                },
                onDragEnd = { corner = -1; onChange(rect) },
                onDrag = { ch, d ->
                    ch.consume()
                    val dx = d.x / iw; val dy = d.y / ih
                    var c = RectF(rect)
                    when (corner) {
                        4 -> { val mx = dx.coerceIn(-c.left, 1 - c.right); val my = dy.coerceIn(-c.top, 1 - c.bottom); c.offset(mx, my) }
                        0 -> { c.left = (c.left + dx).coerceIn(0f, c.right - minN); c.top = (c.top + dy).coerceIn(0f, c.bottom - minN) }
                        1 -> { c.right = (c.right + dx).coerceIn(c.left + minN, 1f); c.top = (c.top + dy).coerceIn(0f, c.bottom - minN) }
                        2 -> { c.left = (c.left + dx).coerceIn(0f, c.right - minN); c.bottom = (c.bottom + dy).coerceIn(c.top + minN, 1f) }
                        3 -> { c.right = (c.right + dx).coerceIn(c.left + minN, 1f); c.bottom = (c.bottom + dy).coerceIn(c.top + minN, 1f) }
                        else -> return@detectDragGestures
                    }
                    if (target != null && corner in 0..3) c = lockRatio(c, corner, target, img.width.toFloat() / img.height)
                    rect = c
                },
            )
        }) {
            val l = ox + rect.left * iw; val t = oy + rect.top * ih; val r = ox + rect.right * iw; val b = oy + rect.bottom * ih
            val shade = Color.Black.copy(alpha = .55f)
            drawRect(shade, Offset(ox, oy), Size(iw, t - oy))
            drawRect(shade, Offset(ox, b), Size(iw, oy + ih - b))
            drawRect(shade, Offset(ox, t), Size(l - ox, b - t))
            drawRect(shade, Offset(r, t), Size(ox + iw - r, b - t))
            drawRect(Color.White, Offset(l, t), Size(r - l, b - t), style = Stroke(2.dp.toPx()))
            // Cuadrícula de tercios
            for (k in 1..2) {
                val x = l + (r - l) * k / 3f; val y = t + (b - t) * k / 3f
                drawLine(Color.White.copy(alpha = .5f), Offset(x, t), Offset(x, b), 1.dp.toPx())
                drawLine(Color.White.copy(alpha = .5f), Offset(l, y), Offset(r, y), 1.dp.toPx())
            }
            val hl = 22.dp.toPx(); val sw = 4.dp.toPx()
            listOf(Offset(l, t) to Offset(1f, 1f), Offset(r, t) to Offset(-1f, 1f), Offset(l, b) to Offset(1f, -1f), Offset(r, b) to Offset(-1f, -1f))
                .forEach { (p, dir) ->
                    drawLine(Color.White, p, Offset(p.x + dir.x * hl, p.y), sw)
                    drawLine(Color.White, p, Offset(p.x, p.y + dir.y * hl), sw)
                }
        }
    }
}

/** Ajusta el rectángulo a la proporción, anclando la esquina opuesta a la que se arrastra. */
private fun lockRatio(c: RectF, corner: Int, target: Float, imgR: Float): RectF {
    val nr = target / imgR // proporción en coordenadas normalizadas
    var w = c.width(); var h = c.height()
    if (w / h > nr) w = h * nr else h = w / nr
    val out = RectF(c)
    when (corner) {
        0 -> { out.left = c.right - w; out.top = c.bottom - h }
        1 -> { out.right = c.left + w; out.top = c.bottom - h }
        2 -> { out.left = c.right - w; out.bottom = c.top + h }
        3 -> { out.right = c.left + w; out.bottom = c.top + h }
    }
    if (out.left < 0 || out.top < 0 || out.right > 1 || out.bottom > 1) return c
    return out
}

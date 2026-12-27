package com.extralife.app.ui.screens

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.extralife.app.R
import com.extralife.app.net.ApiClient
import com.extralife.app.ui.MainViewModel
import com.extralife.app.ui.components.LocalBottomInset

/** Un grupo sin nombre con menos fotos que esto suele ser gente de paso: en el móvil no se muestra (en el PC sí). */
private const val MIN_UNNAMED = 3

/**
 * Personas: el PC reconoce los rostros y los agrupa; el móvil solo pide la lista y las fotos de cada una.
 * Las miniaturas salen de las copias ligeras que ya están en el móvil.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PeopleScreen(vm: MainViewModel, onBack: () -> Unit, onOpen: (Long) -> Unit, onConnect: () -> Unit) {
    val state by vm.people.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    LaunchedEffect(pairing != null) { if (pairing != null) vm.loadPeople() }
    val named = remember(state.people) { state.people.filter { it.name != null } }
    val unnamed = remember(state.people) { state.people.filter { it.name == null && it.photos >= MIN_UNNAMED } }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopAppBar(
            title = { Text(stringResource(R.string.people)) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back_label)) } },
            actions = { if (pairing != null) IconButton(onClick = { vm.loadPeople(refreshFaces = true) }) { Icon(Icons.Outlined.Refresh, stringResource(R.string.people_refresh)) } },
        )
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        if (pairing == null) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.people_needs_pc))
                TextButton(onClick = onConnect) { Text(stringResource(R.string.connect_chip)) }
            }
            return@Column
        }
        LazyVerticalGrid(
            GridCells.Adaptive(104.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = LocalBottomInset.current),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "head") {
                val st = state.status
                val muted = MaterialTheme.colorScheme.onSurfaceVariant
                when {
                    state.error != null -> Text(state.error!!, color = MaterialTheme.colorScheme.error)
                    state.outdatedPc -> Text(stringResource(R.string.people_update_pc))
                    st == null -> Unit
                    !st.enabled && state.people.isEmpty() -> Text(stringResource(R.string.people_enable_on_pc))
                    st.downloading || st.indexing -> Text(
                        stringResource(R.string.people_progress, st.scanned.toInt(), st.total.toInt()),
                        style = MaterialTheme.typography.bodySmall, color = muted)
                    named.isEmpty() && unnamed.isEmpty() -> Text(stringResource(R.string.people_none))
                    else -> Unit
                }
            }
            items(named, key = { it.id }) { p -> PersonCell(vm, p, p.name!!) { onOpen(p.id) } }
            if (unnamed.isNotEmpty()) {
                item(span = { GridItemSpan(maxLineSpan) }, key = "unnamed") {
                    Column(Modifier.padding(top = 12.dp)) {
                        Text(stringResource(R.string.people_who), style = MaterialTheme.typography.titleMedium)
                        Text(stringResource(R.string.people_who_desc), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                items(unnamed, key = { it.id }) { p -> PersonCell(vm, p, stringResource(R.string.people_add_name)) { onOpen(p.id) } }
            }
        }
    }
}

@Composable
private fun PersonCell(vm: MainViewModel, p: ApiClient.Person, label: String, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().clip(MaterialTheme.shapes.medium).clickable(onClick = onClick).padding(vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally) {
        PersonFace(vm, p.id, 88.dp)
        Text(label, Modifier.padding(top = 6.dp), style = MaterialTheme.typography.titleSmall, maxLines = 1,
            overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
            color = if (p.name == null) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface)
        Text(pluralStringResource(R.plurals.people_photos, p.photos.toInt(), p.photos.toInt()),
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Cara de la persona, recortada por el PC. */
@Composable
fun PersonFace(vm: MainViewModel, id: Long, size: Dp) {
    val face by produceState<ImageBitmap?>(vm.cachedFace(id), id) { if (value == null) value = vm.face(id) }
    Box(Modifier.size(size).clip(CircleShape).background(MaterialTheme.colorScheme.surfaceContainerHigh), contentAlignment = Alignment.Center) {
        face?.let { Image(it, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
            ?: Icon(Icons.Outlined.Person, null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Fila de personas con nombre para el buscador. */
@Composable
fun PeopleRow(vm: MainViewModel, onOpen: (Long) -> Unit) {
    val state by vm.people.collectAsStateWithLifecycle()
    val named = remember(state.people) { state.people.filter { it.name != null } }
    if (named.isEmpty()) return
    LazyRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        items(named, key = { it.id }) { p ->
            Column(Modifier.width(68.dp).clip(MaterialTheme.shapes.small).clickable { onOpen(p.id) },
                horizontalAlignment = Alignment.CenterHorizontally) {
                PersonFace(vm, p.id, 60.dp)
                Text(p.name!!, Modifier.padding(top = 4.dp), style = MaterialTheme.typography.labelMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Fotos de una persona. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PersonScreen(vm: MainViewModel, id: Long, onBack: () -> Unit, onOpen: (Long) -> Unit) {
    val state by vm.person.collectAsStateWithLifecycle()
    val people by vm.people.collectAsStateWithLifecycle()
    var naming by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(id) { vm.openPerson(id) }
    // Al unir dos personas, el PC puede devolver otra: se sigue mostrando la resultante
    val current = if (state.requested == id) state else MainViewModel.PersonState(requested = id, id = id, loading = true)
    val name = people.people.firstOrNull { it.id == current.id }?.name

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        TopAppBar(
            title = { Text(name ?: stringResource(R.string.people_who), maxLines = 1, overflow = TextOverflow.Ellipsis) },
            navigationIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, stringResource(R.string.back_label)) } },
            actions = {
                if (name != null) IconButton(onClick = { naming = true }) { Icon(Icons.Outlined.Edit, stringResource(R.string.people_rename)) }
            },
        )
        if (current.loading) LinearProgressIndicator(Modifier.fillMaxWidth())
        LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = LocalBottomInset.current),
            horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "head") {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    if (name == null && !current.loading && current.error == null) {
                        Button(onClick = { naming = true }) { Text(stringResource(R.string.people_add_name)) }
                    }
                    when {
                        current.error != null -> Text(current.error, color = MaterialTheme.colorScheme.error)
                        !current.loading -> Text(pluralStringResource(R.plurals.people_photos, current.photos.size, current.photos.size),
                            style = MaterialTheme.typography.titleMedium)
                    }
                    if (current.missing > 0) Text(
                        pluralStringResource(R.plurals.people_only_pc, current.missing, current.missing),
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            items(current.photos, key = { it.id }) { item -> ResultCell(item) { onOpen(item.id) } }
        }
    }

    if (naming) NameDialog(name.orEmpty(), onDismiss = { naming = false }) { naming = false; vm.renamePerson(current.id, it) }
}

@Composable
private fun NameDialog(initial: String, onDismiss: () -> Unit, onSave: (String) -> Unit) {
    var text by rememberSaveable { mutableStateOf(initial) }
    val ok = text.isNotBlank()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(R.string.people_who)) },
        text = {
            Column {
                OutlinedTextField(text, { text = it.take(60) }, singleLine = true, label = { Text(stringResource(R.string.people_name)) },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Words, imeAction = ImeAction.Done),
                    keyboardActions = KeyboardActions(onDone = { if (ok) onSave(text.trim()) }))
                Text(stringResource(R.string.people_same_name), Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = { onSave(text.trim()) }, enabled = ok) { Text(stringResource(R.string.people_save)) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(android.R.string.cancel)) } },
    )
}

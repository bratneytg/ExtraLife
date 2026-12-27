package com.extralife.app.ui.screens

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TextField
import androidx.compose.material3.TextFieldDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil.compose.AsyncImage
import com.extralife.app.R
import com.extralife.app.data.db.MediaItem
import com.extralife.app.ui.MainViewModel
import com.extralife.app.ui.components.LocalBottomInset
import java.io.File

/**
 * Buscador por contenido. El texto viaja al PC, que compara con el análisis (CLIP) de cada foto y devuelve
 * los ids; las miniaturas salen de las copias ligeras que ya están en el móvil, así que apenas se gastan datos.
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun SearchScreen(vm: MainViewModel, onBack: () -> Unit, onOpen: (Long) -> Unit, onConnect: () -> Unit,
                 onPerson: (Long) -> Unit) {
    val state by vm.search.collectAsStateWithLifecycle()
    val pairing by vm.pairing.collectAsStateWithLifecycle()
    var text by rememberSaveable { mutableStateOf(state.query) }
    val focus = remember { FocusRequester() }
    val keyboard = LocalSoftwareKeyboardController.current
    val suggestions = stringResource(R.string.search_suggestions).split('|')
    LaunchedEffect(Unit) { if (state.query.isEmpty()) focus.requestFocus() }
    LaunchedEffect(pairing != null) { if (pairing != null) vm.loadPeople() }
    fun go(q: String) { text = q; keyboard?.hide(); vm.runSearch(q) }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
        TextField(
            text, { text = it },
            Modifier.fillMaxWidth().padding(8.dp).focusRequester(focus),
            placeholder = { Text(stringResource(R.string.search_hint)) },
            leadingIcon = { IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null) } },
            trailingIcon = {
                if (text.isNotEmpty()) IconButton(onClick = { text = ""; vm.clearSearch(); focus.requestFocus() }) { Icon(Icons.Outlined.Close, null) }
                else Icon(Icons.Outlined.Search, null)
            },
            singleLine = true,
            shape = CircleShape,
            colors = TextFieldDefaults.colors(focusedIndicatorColor = Color.Transparent, unfocusedIndicatorColor = Color.Transparent),
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
            keyboardActions = KeyboardActions(onSearch = { if (text.isNotBlank()) go(text) }),
        )
        if (state.loading) LinearProgressIndicator(Modifier.fillMaxWidth())

        if (pairing == null) {
            Column(Modifier.padding(16.dp)) {
                Text(stringResource(R.string.search_needs_pc))
                TextButton(onClick = onConnect) { Text(stringResource(R.string.connect_chip)) }
            }
            return@Column
        }

        LazyVerticalGrid(
            GridCells.Adaptive(108.dp), Modifier.fillMaxSize(),
            contentPadding = PaddingValues(bottom = LocalBottomInset.current),
            horizontalArrangement = Arrangement.spacedBy(2.dp), verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            item(span = { GridItemSpan(maxLineSpan) }, key = "head") {
                Column(Modifier.padding(horizontal = 12.dp, vertical = 6.dp)) {
                    when {
                        state.error != null -> Text(state.error!!, color = MaterialTheme.colorScheme.error)
                        state.searched && state.results.isEmpty() && !state.loading ->
                            Text(stringResource(R.string.search_none, state.query))
                        state.searched && !state.loading ->
                            Text(stringResource(R.string.search_count, state.results.size, state.query), style = MaterialTheme.typography.titleMedium)
                        !state.searched -> Text(stringResource(R.string.search_desc), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    if (state.searched && state.total > 0 && state.indexed < state.total) {
                        Text(stringResource(R.string.search_progress, state.indexed.toInt(), state.total.toInt()),
                            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    PeopleRow(vm, onPerson)
                    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        suggestions.forEach { s -> AssistChip(onClick = { go(s) }, label = { Text(s) }) }
                    }
                }
            }
            items(state.results, key = { it.id }) { item -> ResultCell(item) { onOpen(item.id) } }
        }
    }
}

@Composable
internal fun ResultCell(item: MediaItem, onClick: () -> Unit) {
    val model: Any? = item.thumbPath?.let(::File)?.takeIf { it.exists() } ?: item.uri
    Box(Modifier.aspectRatio(1f).background(MaterialTheme.colorScheme.surfaceContainerHigh).clickable(onClick = onClick)) {
        AsyncImage(model, item.displayName, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
        if (item.mediaType == "video") {
            Icon(Icons.Filled.PlayCircle, null, Modifier.align(Alignment.BottomEnd).padding(4.dp).size(20.dp), tint = Color.White)
        }
    }
}

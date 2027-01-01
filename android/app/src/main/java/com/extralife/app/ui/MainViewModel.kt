package com.extralife.app.ui

import androidx.compose.ui.graphics.asImageBitmap
import android.app.Application
import com.extralife.app.R
import android.app.PendingIntent
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.Base64
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.extralife.app.ExtraLifeApp
import com.extralife.app.data.db.ItemState
import com.extralife.app.data.db.MediaItem
import com.extralife.app.data.secure.Endpoint
import com.extralife.app.data.secure.Pairing
import com.extralife.app.data.settings.AppSettings
import com.extralife.app.data.settings.DeleteMode
import com.extralife.app.domain.ArchiveRules
import com.extralife.app.domain.RemovalPlan
import com.extralife.app.domain.RemovalRules
import com.extralife.app.domain.Selection
import com.extralife.app.net.ArchivedDevice
import com.extralife.app.net.FolderStat
import com.extralife.app.net.PreflightResponse
import com.extralife.app.net.QrPayload
import com.extralife.app.net.ServerInfo
import com.extralife.app.sync.Restorer
import com.extralife.app.sync.Transfers
import com.extralife.app.sync.WorkScheduler
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.transform
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/** Vista previa antes de archivar: «se archivarán N fotos, se liberarán X MB». */
data class ArchivePreview(
    val items: List<MediaItem>,
    val bytes: Long,
    val server: PreflightResponse?,
    val error: String?,
) {
    val allowed get() = items.isNotEmpty() && server?.allowed == true
}

data class RestorePlan(val items: List<MediaItem>, val bytes: Long, val skippedDuplicates: Int, val phoneFree: Long, val allowed: Boolean)

data class UiState(
    val busy: String? = null,
    val message: String? = null,
    val server: ServerInfo? = null,
    val serverError: String? = null,
    val route: String? = null,
    val preview: ArchivePreview? = null,
    val restorePlan: RestorePlan? = null,
    val restoreProgress: String? = null,
    val recoveryDevices: List<ArchivedDevice> = emptyList(),
    val remoteFolders: List<FolderStat> = emptyList(),
)

@OptIn(ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val g = (app as ExtraLifeApp).graph
    private val safe = kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        com.extralife.app.CrashLog.nonFatal(app, "pantalla", e)
        _ui.update { it.copy(message = e.message ?: e.toString()) }
    }
    private val dao = g.db.media()

    private val _ui = MutableStateFlow(UiState())
    val ui: StateFlow<UiState> = _ui.asStateFlow()

    val settings: StateFlow<AppSettings> = g.settings.flow.stateIn(viewModelScope, SharingStarted.Eagerly, AppSettings())
    /** true cuando los ajustes reales ya se han leído (evita mostrar la sugerencia del PC con valores por defecto). */
    val settingsLoaded: StateFlow<Boolean> = g.settings.flow.map { true }.stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private val _pairing = MutableStateFlow(g.pairing.load())
    val pairing: StateFlow<Pairing?> = _pairing.asStateFlow()

    init {
        // Reanudar transferencias que quedaron en cola (app actualizada, reinicio, trabajo cancelado por el sistema…)
        viewModelScope.launch(safe) {
            // Vídeos verificados sin vídeo reducido (p. ej. liberados antes de la 0.8.0): se crean en segundo plano
            if (_pairing.value != null && dao.videosWithoutPreview().isNotEmpty())
                com.extralife.app.sync.WorkScheduler.makePreviews(getApplication(), g.settings.current())
            if (_pairing.value != null && dao.pendingTransfers() > 0) Transfers.start(getApplication(), userInitiated = true)
        }
    }

    /** Al abrir, la galería empieza en la carpeta de la cámara (como Fotos). */
    val folderFilter = MutableStateFlow<String?>(CAMERA)
    /**
     * Relectura con ritmo máximo: durante una migración cambia un elemento cada pocos milisegundos y releer toda la
     * galería con cada cambio saturaba la CPU del móvil y frenaba la subida. Solo mientras la pantalla lo usa.
     */
    private fun <T> throttled(minMs: Long, query: suspend () -> T) =
        g.db.invalidationTracker.createFlow("media_item")
            .conflate()
            .transform { emit(query()); kotlinx.coroutines.delay(minMs) }

    private val whileVisible = SharingStarted.WhileSubscribed(5_000)
    /** Recién eliminados: desaparecen de la galería al momento, sin esperar a la siguiente relectura. */
    private val hidden = MutableStateFlow(emptySet<Long>())
    val items = folderFilter.flatMapLatest { f -> throttled(1_500) { dao.list(f) } }
        .combine(hidden) { list, gone -> if (gone.isEmpty()) list else list.filterNot { it.id in gone } }
        .stateIn(viewModelScope, whileVisible, emptyList())
    val folders = throttled(3_000) { dao.folderCounts() }.stateIn(viewModelScope, whileVisible, emptyList())
    val summary = throttled(2_000) { dao.stateCounts() }.stateIn(viewModelScope, whileVisible, emptyList())
    val activity = g.db.activity().observe().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun item(id: Long) = dao.observeOne(id)

    fun toast(msg: String?) = _ui.update { it.copy(message = msg) }
    fun consumeRoute() = _ui.update { it.copy(route = null) }

    private fun launchBusy(label: String, block: suspend () -> Unit) = viewModelScope.launch(safe) {
        _ui.update { it.copy(busy = label) }
        try {
            block()
        } catch (e: kotlinx.coroutines.CancellationException) {
            throw e
        } catch (e: Throwable) {
            if (e !is Exception) com.extralife.app.CrashLog.nonFatal(getApplication(), label, e)
            _ui.update { it.copy(message = e.message ?: e.toString()) }
        } finally {
            _ui.update { it.copy(busy = null) }
        }
    }

    // ---------------- Escaneo y servidor ----------------

    /** Escaneo al abrir la app (silencioso) o pedido por el usuario (muestra el resultado). */
    fun scanNowInApp(userRequested: Boolean = false) = launchBusy("Escaneando la galería…") {
        val r = g.scanner.scan(includeVideos = true)
        if (userRequested || r.added > 0) {
            val res = getApplication<Application>().resources
            _ui.update { it.copy(message = res.getQuantityString(R.plurals.scan_result, r.added, r.total, r.added)) }
        }
        WorkScheduler.scanNow(getApplication())
    }

    fun refreshServer(force: Boolean = false) = viewModelScope.launch(safe) {
        if (_pairing.value == null) return@launch
        try {
            if (force) g.api.invalidate()
            val info = g.api.info()
            _ui.update { it.copy(server = info, serverError = null) }
        } catch (e: Exception) {
            _ui.update { it.copy(server = null, serverError = e.message) }
        }
    }

    fun route() = g.api.lastRoute

    // ---------------- Emparejamiento ----------------

    fun pairWithQr(raw: String) = launchBusy("Vinculando con el PC…") {
        require(raw.startsWith("extralife:")) { "Este código QR no es de ExtraLife" }
        val json = String(Base64.decode(raw.removePrefix("extralife:"), Base64.URL_SAFE or Base64.NO_WRAP or Base64.NO_PADDING))
        val qr = g.api.json.decodeFromString(QrPayload.serializer(), json)
        require(qr.x * 1000 > System.currentTimeMillis()) { "El código QR ha caducado; genera otro en el PC" }
        val name = Build.MODEL ?: "Android"
        val (res, used) = g.api.pair(qr, name, "${Build.MANUFACTURER} ${Build.MODEL} (${Build.DEVICE})")
        val p = Pairing(
            serverId = res.serverId, serverName = res.serverName, fingerprint = qr.fp,
            endpoints = qr.e.map { Endpoint(it.t, it.u, it.p) }, deviceId = res.deviceId, token = res.token,
            folderName = res.folderName,
        )
        g.pairing.save(p)
        _pairing.value = p
        g.api.invalidate()
        g.engine.log("PAIRED", "Vinculado con ${res.serverName} vía ${used.type}")
        _ui.update { it.copy(message = "Vinculado con ${res.serverName}", route = "recovery_check") }
        refreshServer(true)
    }

    fun unpair() {
        g.pairing.clear()
        _pairing.value = null
        _ui.update { it.copy(server = null) }
    }

    // ---------------- Archivar ----------------

    fun buildPreview(selection: Selection) = launchBusy("Calculando…") {
        val s = settings.value
        if (selection !is Selection.Manual) g.scanner.scan(includeVideos = true)
        val chosen = ArchiveRules.select(dao.all(), selection, s)
        val bytes = chosen.sumOf { it.size }
        var server: PreflightResponse? = null
        var error: String? = null
        if (!g.io.hasMediaLocation()) {
            error = "Concede el permiso «Ubicación de fotos»: sin él Android quita el GPS y el original no sería idéntico."
        } else if (chosen.isNotEmpty()) {
            try {
                server = g.engine.preflight(chosen)
                if (!server.allowed) error = server.reason ?: "El PC no tiene espacio suficiente"
            } catch (e: Exception) {
                error = "No se pudo comprobar el espacio del PC: ${e.message}"
            }
        }
        _ui.update { it.copy(preview = ArchivePreview(chosen, bytes, server, error)) }
    }

    fun dismissPreview() = _ui.update { it.copy(preview = null) }

    fun confirmArchive() = viewModelScope.launch(safe) {
        val p = _ui.value.preview ?: return@launch
        if (!p.allowed) return@launch
        dao.queue(p.items.map { it.id })
        Transfers.start(getApplication(), userInitiated = true)
        _ui.update { it.copy(preview = null, message = "Archivando ${p.items.size} elementos en segundo plano") }
    }

    fun cancelPending() = Transfers.cancel(getApplication())

    // ---------------- Liberar espacio ----------------

    suspend fun freeableItems(): List<MediaItem> = dao.byState(ItemState.VERIFIED).filter { it.uri != null }

    /**
     * Última comprobación antes de borrar originales del móvil: el PC confirma que cada archivo sigue en su disco
     * con el tamaño correcto. Los que falten NO se borran y vuelven a la cola de subida. Sin conexión con el PC
     * se lanza una excepción y no se libera nada.
     */
    // ---- Búsqueda por contenido (el PC analiza las fotos; el móvil solo envía el texto) ----
    data class SearchState(
        val query: String = "", val loading: Boolean = false, val results: List<MediaItem> = emptyList(),
        val error: String? = null, val indexed: Long = 0, val total: Long = 0, val searched: Boolean = false,
    )
    val search = MutableStateFlow(SearchState())
    private var searchJob: kotlinx.coroutines.Job? = null

    fun runSearch(q: String) {
        val query = q.trim()
        if (query.isEmpty()) return
        searchJob?.cancel()
        search.value = search.value.copy(query = query, loading = true, error = null)
        searchJob = viewModelScope.launch {
            runCatching {
                val res = g.api.search(query)
                val order = res.hits.withIndex().associate { (i, h) -> h.assetId to i }
                val local = res.hits.map { it.assetId }.chunked(500).flatMap { dao.byRemoteAssets(it) }
                    .distinctBy { it.remoteAssetId }.sortedBy { order[it.remoteAssetId] }
                search.value = SearchState(query, false, local, null, res.status.indexed, res.status.total, true)
            }.onFailure { e ->
                if (e is kotlinx.coroutines.CancellationException) throw e
                search.value = search.value.copy(loading = false, searched = true, results = emptyList(),
                    error = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun clearSearch() { searchJob?.cancel(); search.value = SearchState() }

    // ---- Personas (el PC reconoce los rostros; el móvil pide la lista y las fotos de cada una) ----
    data class PeopleState(
        val loading: Boolean = false, val people: List<com.extralife.app.net.ApiClient.Person> = emptyList(),
        val status: com.extralife.app.net.ApiClient.PeopleStatus? = null, val error: String? = null,
        /** El PC tiene una versión sin reconocimiento de personas. */
        val outdatedPc: Boolean = false,
    )
    data class PersonState(
        val requested: Long = 0, val id: Long = 0, val loading: Boolean = false, val photos: List<MediaItem> = emptyList(),
        /** Fotos que están en el PC pero no en la galería de este móvil. */
        val missing: Int = 0, val error: String? = null,
    )
    val people = MutableStateFlow(PeopleState())
    val person = MutableStateFlow(PersonState())
    private var peopleJob: kotlinx.coroutines.Job? = null
    private var personJob: kotlinx.coroutines.Job? = null
    private val faces = java.util.concurrent.ConcurrentHashMap<Long, androidx.compose.ui.graphics.ImageBitmap>()

    /** [refreshFaces]: también vuelve a pedir las caras (pueden haber cambiado de portada en el PC). */
    fun loadPeople(refreshFaces: Boolean = false) {
        if (refreshFaces) faces.clear()
        peopleJob?.cancel()
        people.value = people.value.copy(loading = true, error = null)
        peopleJob = viewModelScope.launch {
            try {
                val res = g.api.people()
                people.value = PeopleState(people = res.people, status = res.status)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                val old = (e as? com.extralife.app.net.ApiException)?.code == 404
                people.value = people.value.copy(loading = false, outdatedPc = old,
                    error = if (old) null else e.message ?: e.javaClass.simpleName)
            }
        }
    }

    /** Al volver del visor se mantiene la persona resultante si el PC unió la que se abrió con otra. */
    fun openPerson(id: Long) {
        val cur = person.value
        loadPerson(if (cur.requested == id && cur.id != 0L) cur.id else id, id)
    }

    /** [requested] es la persona que se abrió; [id], la que se muestra (cambia si el PC une dos personas). */
    private fun loadPerson(id: Long, requested: Long) {
        personJob?.cancel()
        val before = person.value
        person.value = if (before.id == id) before.copy(requested = requested, loading = true, error = null)
            else PersonState(requested = requested, id = id, loading = true)
        personJob = viewModelScope.launch {
            try {
                val ids = g.api.personAssets(id)
                val local = ids.chunked(500).flatMap { dao.byRemoteAssets(it) }.associateBy { it.remoteAssetId }
                val photos = ids.mapNotNull { local[it] }
                person.value = PersonState(requested, id, false, photos, ids.size - photos.size)
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                person.value = person.value.copy(loading = false, error = e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun renamePerson(id: Long, name: String) {
        val requested = person.value.requested
        viewModelScope.launch {
            try {
                val p = g.api.renamePerson(id, name)
                // Se refleja al momento; después se recarga la lista del PC
                people.value = people.value.copy(people = people.value.people.filter { it.id != id && it.id != p.id } + p)
                if (person.value.requested == requested) loadPerson(p.id, requested)
                loadPeople()
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                toast(e.message ?: e.javaClass.simpleName)
            }
        }
    }

    fun cachedFace(id: Long) = faces[id]

    suspend fun face(id: Long): androidx.compose.ui.graphics.ImageBitmap? = faces[id] ?: try {
        // Es un recorte de 160 px: decodificarlo no se nota
        g.api.personFace(id)?.let { android.graphics.BitmapFactory.decodeByteArray(it, 0, it.size) }
            ?.asImageBitmap()?.also { faces[id] = it }
    } catch (e: java.io.IOException) {
        null
    }

    suspend fun verifyOnPc(batch: List<MediaItem>): List<MediaItem> {
        val ids = batch.mapNotNull { it.remoteAssetId }
        val missing = HashSet<Long>()
        ids.chunked(500).forEach { missing += g.api.missingOnPc(it) }
        val (bad, ok) = batch.partition { it.remoteAssetId == null || it.remoteAssetId in missing }
        if (bad.isNotEmpty()) {
            for (i in bad) dao.update(i.copy(state = ItemState.QUEUED, remoteAssetId = null, lastError = "No estaba en el PC: se vuelve a subir"))
            g.engine.log("CHECK", "${bad.size} archivos no estaban en el PC: no se liberan y se vuelven a subir")
            Transfers.start(getApplication(), userInitiated = true)
            toast(getApplication<Application>().resources.getQuantityString(R.plurals.free_missing, bad.size, bad.size))
        }
        return ok
    }

    /** Solicitud del sistema (papelera o borrado) con confirmación del usuario. Solo elementos VERIFIED. */
    fun buildDeleteRequest(items: List<MediaItem>): PendingIntent {
        val uris = items.mapNotNull { it.uri?.let(Uri::parse) }
        val resolver = getApplication<Application>().contentResolver
        return if (settings.value.deleteMode == DeleteMode.TRASH) MediaStore.createTrashRequest(resolver, uris, true)
        else MediaStore.createDeleteRequest(resolver, uris)
    }

    fun onDeleteConfirmed(items: List<MediaItem>) = viewModelScope.launch(safe) {
        var bytes = 0L
        for (i in items) {
            dao.update(i.copy(state = ItemState.FREED, mediaStoreId = null, uri = null))
            bytes += i.size
        }
        g.settings.addFreed(bytes)
        g.engine.log("FREED", "Liberados ${Restorer.human(bytes)} (${items.size} originales ${if (settings.value.deleteMode == DeleteMode.TRASH) "a la papelera" else "eliminados"})")
        _ui.update { it.copy(message = "Espacio liberado: ${Restorer.human(bytes)}") }
    }

    // ---------------- Eliminar (visor y selección múltiple) ----------------

    private data class Removal(val trash: Boolean, val phone: List<MediaItem>, val onlyOnPc: List<MediaItem>, val done: Int = 0)
    private var removal: Removal? = null

    suspend fun itemsById(ids: Collection<Long>): List<MediaItem> = ids.chunked(500).flatMap { dao.getAll(it) }

    fun startRemoval(plan: RemovalPlan, trash: Boolean) { removal = Removal(trash, plan.onPhone, plan.onlyOnPc) }

    /** ¿Quedan archivos del móvil por confirmar con Android? (va por tandas de [DELETE_BATCH]) */
    fun removalHasMore() = removal?.phone?.isNotEmpty() == true

    fun removalRequest(): PendingIntent {
        val r = checkNotNull(removal)
        val uris = r.phone.take(DELETE_BATCH).map { Uri.parse(it.uri) }
        val resolver = getApplication<Application>().contentResolver
        return if (r.trash) MediaStore.createTrashRequest(resolver, uris, true) else MediaStore.createDeleteRequest(resolver, uris)
    }

    /** Android ya ha movido o borrado la tanda. */
    fun removalAccepted() {
        val r = removal ?: return
        val batch = r.phone.take(DELETE_BATCH)
        removal = r.copy(phone = r.phone.drop(DELETE_BATCH), done = r.done + batch.size)
        viewModelScope.launch(safe) { forget(batch) }
    }

    /** Cancelado en el diálogo de Android: lo que falte se queda como estaba. */
    fun cancelRemoval() {
        val r = removal ?: return
        removal = null
        reportRemoval(r)
    }

    /** Último paso: quita las copias ligeras de lo que solo está en el PC, si el PC confirma que conserva el original. */
    fun finishRemoval(onRemoved: () -> Unit) {
        val r = removal ?: return
        removal = null
        if (r.onlyOnPc.isEmpty()) { reportRemoval(r); return }
        val res = getApplication<Application>()
        launchBusy(res.getString(R.string.delete_checking)) {
            val missing = try {
                r.onlyOnPc.mapNotNull { it.remoteAssetId }.chunked(500).flatMap { g.api.missingOnPc(it) }.toSet()
            } catch (e: java.io.IOException) {
                reportRemoval(r, res.getString(R.string.delete_pc_unreachable))
                return@launchBusy
            }
            val safe = RemovalRules.safeToForget(r.onlyOnPc, missing)
            val kept = r.onlyOnPc.size - safe.size
            forget(safe)
            if (safe.isNotEmpty()) onRemoved()
            reportRemoval(r.copy(done = r.done + safe.size),
                if (kept > 0) res.resources.getQuantityString(R.plurals.delete_kept, kept, kept) else null)
        }
    }

    private fun reportRemoval(r: Removal, extra: String? = null) {
        val res = getApplication<Application>().resources
        val text = if (r.done == 0) null else res.getQuantityString(
            if (r.trash) R.plurals.deleted_trash else R.plurals.deleted_permanent, r.done, r.done)
        listOfNotNull(text, extra).joinToString(". ").takeIf { it.isNotEmpty() }?.let { toast(it) }
        if (text != null) viewModelScope.launch(safe) { g.engine.log("DELETED", text) }
    }

    /** Quita los elementos del índice del móvil junto con sus copias ligeras. Nunca toca el archivo del PC. */
    private suspend fun forget(list: List<MediaItem>) {
        if (list.isEmpty()) return
        val ids = list.map { it.id }.toSet()
        hidden.update { it + ids }
        search.update { s -> s.copy(results = s.results.filterNot { it.id in ids }) }
        person.update { s -> s.copy(photos = s.photos.filterNot { it.id in ids }) }
        ids.chunked(500).forEach { dao.delete(it) }
        // Dos archivos idénticos comparten copia ligera (se llama como su hash): solo se borra si ya no la usa nadie
        kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            for (path in list.flatMap { listOfNotNull(it.thumbPath, it.previewPath) }.filter { it.isNotEmpty() }.distinct())
                if (dao.countUsing(path) == 0) java.io.File(path).delete()
        }
    }

    // ---------------- Original / restaurar ----------------

    /**
     * Descarga el original del PC y lo devuelve a la galería del móvil, en su carpeta original y con su nombre y
     * fechas, así que aparece también en Google Fotos y en cualquier otra galería (no solo en ExtraLife).
     */
    fun downloadOriginal(item: MediaItem, onReady: (android.net.Uri) -> Unit = {}) = launchBusy("Descargando original…") {
        val fresh = dao.get(item.id) ?: item
        fresh.uri?.let { onReady(android.net.Uri.parse(it)); return@launchBusy }
        val res = getApplication<Application>()
        val r = g.restorer.restore(fresh)
        onReady(r.uri)
        _ui.update {
            it.copy(message = if (r.folderChanged) res.getString(R.string.restored_other_folder, r.relativePath, fresh.relativePath)
            else res.getString(R.string.restored_in_folder, r.relativePath))
        }
    }

    /** ¿Hace falta «Acceso a todos los archivos» para devolver este elemento a su carpeta exacta? */
    fun needsAllFilesAccess(item: MediaItem) = g.restorer.needsAllFilesAccess(item)
    fun hasAllFilesAccess() = g.restorer.hasAllFilesAccess()
    /** Carpeta donde acabaría sin «Acceso a todos los archivos» (DCIM/Pictures/Movies). */
    fun fallbackFolder(item: MediaItem) = g.restorer.writableRelativePath(item.relativePath, item.mediaType == "video", item.bucket).first

    /** Copia de seguridad de una sola foto o vídeo en el PC (desde el visor). Comprueba antes el espacio del PC. */
    fun backupOne(item: MediaItem) = launchBusy(getApplication<Application>().getString(R.string.backup_checking)) {
        val res = getApplication<Application>()
        if (!g.io.hasMediaLocation()) {
            _ui.update { it.copy(message = res.getString(R.string.backup_need_location)) }
            return@launchBusy
        }
        val fresh = dao.get(item.id) ?: item
        if (fresh.state != ItemState.LOCAL && fresh.state != ItemState.FAILED) {
            _ui.update { it.copy(message = res.getString(R.string.backup_already)) }
            return@launchBusy
        }
        val pre = g.engine.preflight(listOf(fresh))
        if (!pre.allowed) {
            _ui.update { it.copy(message = pre.reason ?: res.getString(R.string.backup_no_space)) }
            return@launchBusy
        }
        dao.queue(listOf(fresh.id))
        val s = g.settings.current()
        if (s.transfersPaused) {
            // Migración en pausa: esta foto se sube sola, sin reanudar el resto de la cola
            com.extralife.app.sync.WorkScheduler.uploadOnly(res, s, listOf(fresh.id))
            _ui.update { it.copy(message = res.getString(R.string.backup_started_alone, fresh.displayName)) }
        } else {
            // Migración en marcha (o sin cola): pasa la primera
            com.extralife.app.sync.ArchiveEngine.prioritize(fresh.id)
            Transfers.start(res, userInitiated = true)
            _ui.update { it.copy(message = res.getString(R.string.backup_started_first, fresh.displayName)) }
        }
    }

    /** Restaurar a la galería: se encola y se procesa en segundo plano (no se corta si cierras la app). */
    fun restoreOne(item: MediaItem) = launchBusy("Restaurando a la galería…") {
        g.restorer.requireSpace(item.size * 2)
        dao.queueRestore(listOf(item.id))
        Transfers.start(getApplication(), userInitiated = true)
        _ui.update { it.copy(message = "Restaurando en segundo plano: ${item.displayName}") }
    }

    // ---------------- Recuperación tras desastre ----------------

    fun loadRecovery() = launchBusy("Consultando el PC…") {
        val devs = g.api.recoveryDevices()
        val folders = g.api.folders()
        _ui.update { it.copy(recoveryDevices = devs, remoteFolders = folders) }
    }

    fun adopt(deviceId: String) = launchBusy("Recuperando la identidad del dispositivo…") {
        g.api.adopt(deviceId)
        val p = _pairing.value!!.copy(deviceId = deviceId)
        g.pairing.save(p)
        _pairing.value = p
        g.engine.log("ADOPTED", "Este móvil ha recuperado el archivo del dispositivo $deviceId")
        loadRecovery()
    }

    /** Descarga el índice del PC (todas las páginas) y planifica qué restaurar sin duplicados. */
    fun planRestore(folders: Set<String>?, from: Long?, to: Long?) = launchBusy("Preparando la restauración…") {
        val all = mutableListOf<com.extralife.app.net.RemoteAsset>()
        var after: Long? = null
        do {
            val page = g.api.assets(null, from, to, after)
            all += page.items
            after = page.nextAfterId
        } while (after != null)
        val filtered = all.filter { folders == null || it.originalRelativePath in folders }
        g.restorer.syncRemoteIndex(filtered)
        val candidates = mutableListOf<MediaItem>()
        var dup = 0
        for (a in filtered) {
            val local = dao.byRemoteAsset(a.id) ?: dao.bySha(a.sha256) ?: continue
            if (local.uri != null || g.restorer.existsInGallery(a.originalRelativePath, a.originalName, a.size)) {
                dup++; continue
            }
            candidates += local.copy(remoteAssetId = a.id, sha256 = a.sha256)
        }
        val bytes = candidates.sumOf { it.size }
        val free = g.io.freeBytes()
        _ui.update { it.copy(restorePlan = RestorePlan(candidates, bytes, dup, free, free > bytes + 500L * 1024 * 1024)) }
    }

    fun dismissRestorePlan() = _ui.update { it.copy(restorePlan = null) }

    fun runRestore() = viewModelScope.launch(safe) {
        val plan = _ui.value.restorePlan ?: return@launch
        if (!plan.allowed) return@launch
        _ui.update { it.copy(restorePlan = null) }
        for (item in plan.items) dao.update(item)
        dao.queueRestore(plan.items.map { it.id })
        Transfers.start(getApplication(), userInitiated = true)
        g.engine.log("RESTORE", "${plan.items.size} fotos en cola para restaurar (${Restorer.human(plan.bytes)})")
        _ui.update { it.copy(message = "Restaurando ${plan.items.size} fotos en segundo plano. Puedes cerrar la app.") }
    }

    fun cancelTransfers() = Transfers.cancel(getApplication())

    suspend fun stream(item: MediaItem) = g.api.stream(item.remoteAssetId!!)

    /** Cuántos vídeos fuera del móvil no tienen todavía vídeo reducido. */
    suspend fun videosWithoutPreview() = dao.videosWithoutPreview().size

    fun makeMissingPreviews() = viewModelScope.launch(safe) {
        dao.retryFailedPreviews()
        com.extralife.app.sync.WorkScheduler.makePreviews(getApplication(), g.settings.current())
        toast(getApplication<Application>().getString(R.string.preview_started))
    }
    /** Pausa la migración sin perder la cola; «Reanudar» sigue donde se quedó. */
    fun pauseTransfers() = Transfers.pause(getApplication())
    fun resumeTransfers() = Transfers.resume(getApplication())

    // ---------------- Sugerencia de conectar el PC ----------------

    fun pcPromptLater() = updateSettings { it.copy(pcPromptLaterUntil = System.currentTimeMillis() + 3L * 86_400_000) }
    fun pcPromptNever() = updateSettings { it.copy(pcPromptNever = true) }

    fun backgroundUnrestricted() = Transfers.isIgnoringBatteryOptimizations(getApplication())

    /** Miniaturas de elementos que solo están en el PC (tras recuperar). */
    fun fetchRemoteThumbs() = viewModelScope.launch(safe) {
        val remote = dao.byState(ItemState.REMOTE_ONLY).filter { it.thumbPath == null && it.remoteAssetId != null }
        for (item in remote.take(500)) {
            val bytes = runCatching { g.api.thumbnail(item.remoteAssetId!!) }.getOrNull() ?: continue
            val path = g.io.saveThumbBytes(bytes, "r_${item.remoteAssetId}.jpg")
            dao.update(item.copy(thumbPath = path))
        }
    }

    // ---------------- Ajustes ----------------

    fun updateSettings(transform: (AppSettings) -> AppSettings) = viewModelScope.launch(safe) { g.settings.update(transform) }

    fun testConnection() = launchBusy("Probando conexión…") {
        g.api.invalidate()
        val info = g.api.info()
        _ui.update { it.copy(server = info, serverError = null, message = "Conectado por ${g.api.lastRoute}: ${info.serverName}") }
    }

    companion object {
        const val CAMERA = "DCIM/Camera/"
        /** Máximo de elementos por solicitud de papelera/borrado de MediaStore (límite de Android: 2000). */
        const val DELETE_BATCH = 1000
        fun isCamera(path: String) = path.equals(CAMERA, ignoreCase = true)
    }
}

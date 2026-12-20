package com.extralife.app

import android.app.Application
import androidx.work.Configuration
import com.extralife.app.data.db.AppDatabase
import com.extralife.app.data.secure.PairingStore
import com.extralife.app.data.settings.SettingsRepository
import com.extralife.app.media.MediaIo
import com.extralife.app.media.MediaScanner
import com.extralife.app.net.ApiClient
import com.extralife.app.sync.ArchiveEngine
import com.extralife.app.sync.Notifications
import com.extralife.app.sync.Restorer
import com.extralife.app.sync.WorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/** Contenedor de dependencias sencillo (sin framework de DI). */
class AppGraph(app: Application) {
    val db = AppDatabase.build(app)
    val settings = SettingsRepository(app)
    val pairing = PairingStore(app)
    val api = ApiClient({ pairing.load() }, { settings.current().let { it.connectionMode to it.customUrl } })
    val io = MediaIo(app)
    val scanner = MediaScanner(app, db.media())
    val mirror = com.extralife.app.media.GalleryMirror(app, db.media(), settings)
    // Al verificar vídeos se lanza (aparte) la creación de sus vídeos reducidos
    val engine = ArchiveEngine(db.media(), db.activity(), api, io, settings,
        onVideosVerified = { scope.launch { com.extralife.app.sync.WorkScheduler.makePreviews(app, settings.current()) } })
    val restorer = Restorer(app, api, db.media(), db.activity(), io)
    val editIo = com.extralife.app.edit.EditIo(app, io, restorer)
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default +
        kotlinx.coroutines.CoroutineExceptionHandler { _, e -> CrashLog.nonFatal(app, "tarea en segundo plano", e) })
}

class ExtraLifeApp : Application(), Configuration.Provider, coil.ImageLoaderFactory {

    /** Coil para toda la app: miniaturas de vídeo (primer fotograma) y cachés generosas para desplazamiento fluido. */
    override fun newImageLoader(): coil.ImageLoader = coil.ImageLoader.Builder(this)
        .components { add(coil.decode.VideoFrameDecoder.Factory()) }
        .memoryCache { coil.memory.MemoryCache.Builder(this).maxSizePercent(0.25).build() }
        .diskCache { coil.disk.DiskCache.Builder().directory(cacheDir.resolve("thumbs_coil")).maxSizeBytes(256L * 1024 * 1024).build() }
        .crossfade(true)
        .build()


    lateinit var graph: AppGraph
        private set

    override val workManagerConfiguration: Configuration
        get() = Configuration.Builder().setMinimumLoggingLevel(android.util.Log.INFO).build()

    @OptIn(FlowPreview::class)
    override fun onCreate() {
        super.onCreate()
        CrashLog.install(this)
        graph = AppGraph(this)
        Notifications.createChannels(this)
        // Reprograma el escaneo periódico cuando cambian los ajustes de automatización.
        graph.scope.launch {
            graph.settings.flow
                .map { listOf(it.autoEnabled, it.scanFrequency, it.wifiOnly, it.chargingOnly, it.connectionMode) to it }
                .distinctUntilChanged { a, b -> a.first == b.first }
                .collect { (_, s) -> WorkScheduler.apply(this@ExtraLifeApp, s) }
        }
        graph.scope.launch { graph.db.activity().prune(System.currentTimeMillis() - 90L * 86_400_000) }
        // Copias ligeras en la galería del sistema: se ajustan solas cuando cambia el estado de algún elemento.
        graph.scope.launch {
            combine(
                graph.db.media().observeMirrorKeys(),
                graph.settings.flow.map { it.showInSystemGallery }.distinctUntilChanged(),
            ) { keys, enabled -> keys to enabled }
                .distinctUntilChanged()
                .debounce(3_000)
                .collect {
                    runCatching { graph.mirror.sync() }
                        .onFailure { e -> CrashLog.nonFatal(this@ExtraLifeApp, "copias en la galería del sistema", e) }
                }
        }
    }
}

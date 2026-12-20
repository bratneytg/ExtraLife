package com.extralife.app.data.settings

import android.content.Context
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

enum class AgeUnit { DAYS, WEEKS, MONTHS }
enum class ScanFrequency(val hours: Long) { HOURS_6(6), HOURS_12(12), DAILY(24), WEEKLY(168) }
enum class DeleteMode { TRASH, DELETE }
/** USB: por el cable (adb reverse al puerto del PC), sin pasar por Wi-Fi ni datos móviles. */
enum class ConnectionMode { AUTO, USB, LAN, TAILSCALE, FUNNEL }
/** Qué archiva el modo automático: toda la galería (con umbral) o un rango de fechas. */
enum class AutoScope { GALLERY, DATE_RANGE }

data class AppSettings(
    // Reglas
    val ageValue: Int = 1,
    val ageUnit: AgeUnit = AgeUnit.MONTHS,
    val autoScope: AutoScope = AutoScope.GALLERY,
    val rangeFrom: Long = 0,
    val rangeTo: Long = 0,
    val includeVideos: Boolean = false,
    val excludeFavorites: Boolean = true,
    val excludedFolders: Set<String> = emptySet(),
    // Automatización
    val autoEnabled: Boolean = false,
    val scanFrequency: ScanFrequency = ScanFrequency.DAILY,
    val wifiOnly: Boolean = true,
    val chargingOnly: Boolean = false,
    val windowEnabled: Boolean = false,
    val windowStartHour: Int = 1,
    val windowEndHour: Int = 7,
    val autoUpload: Boolean = true,
    // Copia ligera
    val thumbSize: Int = 1024,
    val thumbQuality: Int = 80,
    // Copia ligera de los vídeos: lado corto en píxeles del MP4 reducido (0 = solo un fotograma)
    val videoPreviewShortSide: Int = 480,
    /** Muestra las fotos Ultra HDR con su brillo extra (Android 14+). */
    val ultraHdr: Boolean = true,
    /** Publica la copia ligera en Pictures/ExtraLife para que Google Fotos y la galería del sistema la muestren. */
    val showInSystemGallery: Boolean = true,
    // Borrado
    val deleteMode: DeleteMode = DeleteMode.TRASH,
    // Red
    val connectionMode: ConnectionMode = ConnectionMode.AUTO,
    val customUrl: String = "",
    val bandwidthKBps: Int = 0,
    // Estadísticas
    val freedBytesTotal: Long = 0,
    // Sugerencia de conectar el PC: «No, gracias» o «Más tarde» (hasta esa fecha)
    val pcPromptNever: Boolean = false,
    val pcPromptLaterUntil: Long = 0,
    // Apariencia: diseño (AppLook) y modo claro/oscuro (DarkMode)
    val look: String = "NITIDO",
    val darkMode: String = "SYSTEM",
    // Datos móviles para las transferencias que inicia el usuario (el automático usa «Solo con Wi-Fi»)
    val allowMobileData: Boolean = true,
    // Pausa de las transferencias (migración grande): la cola se conserva y se reanuda al quitar la pausa
    val transfersPaused: Boolean = false,
)

private val Context.dataStore by preferencesDataStore(name = "settings")

class SettingsRepository(private val context: Context) {

    private object K {
        val ageValue = intPreferencesKey("ageValue")
        val ageUnit = stringPreferencesKey("ageUnit")
        val autoScope = stringPreferencesKey("autoScope")
        val rangeFrom = longPreferencesKey("rangeFrom")
        val rangeTo = longPreferencesKey("rangeTo")
        val includeVideos = booleanPreferencesKey("includeVideos")
        val excludeFavorites = booleanPreferencesKey("excludeFavorites")
        val excludedFolders = stringSetPreferencesKey("excludedFolders")
        val autoEnabled = booleanPreferencesKey("autoEnabled")
        val scanFrequency = stringPreferencesKey("scanFrequency")
        val wifiOnly = booleanPreferencesKey("wifiOnly")
        val chargingOnly = booleanPreferencesKey("chargingOnly")
        val windowEnabled = booleanPreferencesKey("windowEnabled")
        val windowStart = intPreferencesKey("windowStart")
        val windowEnd = intPreferencesKey("windowEnd")
        val autoUpload = booleanPreferencesKey("autoUpload")
        val thumbSize = intPreferencesKey("thumbSize")
        val thumbQuality = intPreferencesKey("thumbQuality")
        val videoPreview = intPreferencesKey("videoPreviewShortSide")
        val ultraHdr = booleanPreferencesKey("ultraHdr")
        val systemGallery = booleanPreferencesKey("showInSystemGallery")
        val deleteMode = stringPreferencesKey("deleteMode")
        val connectionMode = stringPreferencesKey("connectionMode")
        val customUrl = stringPreferencesKey("customUrl")
        val bandwidth = intPreferencesKey("bandwidthKBps")
        val freed = longPreferencesKey("freedBytesTotal")
        val pcNever = booleanPreferencesKey("pcPromptNever")
        val pcLater = longPreferencesKey("pcPromptLaterUntil")
        val look = stringPreferencesKey("look")
        val darkMode = stringPreferencesKey("darkMode")
        val mobileData = booleanPreferencesKey("allowMobileData")
        val paused = booleanPreferencesKey("transfersPaused")
    }

    val flow: Flow<AppSettings> = context.dataStore.data.map { it.toSettings() }

    suspend fun current(): AppSettings = flow.first()

    suspend fun update(transform: (AppSettings) -> AppSettings) {
        context.dataStore.edit { p ->
            val n = transform(p.toSettings())
            p[K.ageValue] = n.ageValue
            p[K.ageUnit] = n.ageUnit.name
            p[K.autoScope] = n.autoScope.name
            p[K.rangeFrom] = n.rangeFrom
            p[K.rangeTo] = n.rangeTo
            p[K.includeVideos] = n.includeVideos
            p[K.excludeFavorites] = n.excludeFavorites
            p[K.excludedFolders] = n.excludedFolders
            p[K.autoEnabled] = n.autoEnabled
            p[K.scanFrequency] = n.scanFrequency.name
            p[K.wifiOnly] = n.wifiOnly
            p[K.chargingOnly] = n.chargingOnly
            p[K.windowEnabled] = n.windowEnabled
            p[K.windowStart] = n.windowStartHour
            p[K.windowEnd] = n.windowEndHour
            p[K.autoUpload] = n.autoUpload
            p[K.thumbSize] = n.thumbSize
            p[K.thumbQuality] = n.thumbQuality
            p[K.videoPreview] = n.videoPreviewShortSide
            p[K.ultraHdr] = n.ultraHdr
            p[K.systemGallery] = n.showInSystemGallery
            p[K.deleteMode] = n.deleteMode.name
            p[K.connectionMode] = n.connectionMode.name
            p[K.customUrl] = n.customUrl
            p[K.bandwidth] = n.bandwidthKBps
            p[K.freed] = n.freedBytesTotal
            p[K.pcNever] = n.pcPromptNever
            p[K.pcLater] = n.pcPromptLaterUntil
            p[K.look] = n.look
            p[K.darkMode] = n.darkMode
            p[K.mobileData] = n.allowMobileData
            p[K.paused] = n.transfersPaused
        }
    }

    suspend fun addFreed(bytes: Long) = update { it.copy(freedBytesTotal = it.freedBytesTotal + bytes) }

    private fun Preferences.toSettings(): AppSettings {
        val d = AppSettings()
        return AppSettings(
            ageValue = this[K.ageValue] ?: d.ageValue,
            ageUnit = enumOr(this[K.ageUnit], d.ageUnit),
            autoScope = enumOr(this[K.autoScope], d.autoScope),
            rangeFrom = this[K.rangeFrom] ?: d.rangeFrom,
            rangeTo = this[K.rangeTo] ?: d.rangeTo,
            includeVideos = this[K.includeVideos] ?: d.includeVideos,
            excludeFavorites = this[K.excludeFavorites] ?: d.excludeFavorites,
            excludedFolders = this[K.excludedFolders] ?: d.excludedFolders,
            autoEnabled = this[K.autoEnabled] ?: d.autoEnabled,
            scanFrequency = enumOr(this[K.scanFrequency], d.scanFrequency),
            wifiOnly = this[K.wifiOnly] ?: d.wifiOnly,
            chargingOnly = this[K.chargingOnly] ?: d.chargingOnly,
            windowEnabled = this[K.windowEnabled] ?: d.windowEnabled,
            windowStartHour = this[K.windowStart] ?: d.windowStartHour,
            windowEndHour = this[K.windowEnd] ?: d.windowEndHour,
            autoUpload = this[K.autoUpload] ?: d.autoUpload,
            thumbSize = this[K.thumbSize] ?: d.thumbSize,
            thumbQuality = this[K.thumbQuality] ?: d.thumbQuality,
            videoPreviewShortSide = this[K.videoPreview] ?: d.videoPreviewShortSide,
            ultraHdr = this[K.ultraHdr] ?: d.ultraHdr,
            showInSystemGallery = this[K.systemGallery] ?: d.showInSystemGallery,
            deleteMode = enumOr(this[K.deleteMode], d.deleteMode),
            connectionMode = enumOr(this[K.connectionMode], d.connectionMode),
            customUrl = this[K.customUrl] ?: d.customUrl,
            bandwidthKBps = this[K.bandwidth] ?: d.bandwidthKBps,
            freedBytesTotal = this[K.freed] ?: d.freedBytesTotal,
            pcPromptNever = this[K.pcNever] ?: d.pcPromptNever,
            pcPromptLaterUntil = this[K.pcLater] ?: d.pcPromptLaterUntil,
            look = this[K.look] ?: d.look,
            darkMode = this[K.darkMode] ?: d.darkMode,
            allowMobileData = this[K.mobileData] ?: d.allowMobileData,
            transfersPaused = this[K.paused] ?: d.transfersPaused,
        )
    }

    private inline fun <reified E : Enum<E>> enumOr(name: String?, default: E): E =
        name?.let { n -> enumValues<E>().firstOrNull { it.name == n } } ?: default
}

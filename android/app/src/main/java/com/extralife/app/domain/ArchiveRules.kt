package com.extralife.app.domain

import com.extralife.app.data.db.ItemState
import com.extralife.app.data.db.MediaItem
import com.extralife.app.data.settings.AgeUnit
import com.extralife.app.data.settings.AppSettings
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

/** Modos de selección de lo que se archiva. */
sealed interface Selection {
    /** Toda la galería con más antigüedad que el umbral. */
    data object WholeGallery : Selection

    /** Elementos elegidos a mano (no se aplica el umbral, sí las exclusiones de carpeta). */
    data class Manual(val ids: Set<Long>) : Selection

    /** Fecha de captura dentro del rango [from, to] (ms) y más antigua que el umbral. */
    data class DateRange(val from: Long, val to: Long) : Selection
}

/** Reglas puras (sin Android) para poder probarlas con JUnit. */
object ArchiveRules {

    fun cutoffMillis(s: AppSettings, now: Instant = Instant.now(), zone: ZoneId = ZoneId.systemDefault()): Long {
        val z = ZonedDateTime.ofInstant(now, zone)
        val v = s.ageValue.coerceAtLeast(0).toLong()
        return when (s.ageUnit) {
            AgeUnit.DAYS -> z.minusDays(v)
            AgeUnit.WEEKS -> z.minusWeeks(v)
            AgeUnit.MONTHS -> z.minusMonths(v)
        }.toInstant().toEpochMilli()
    }

    fun isExcludedFolder(item: MediaItem, s: AppSettings): Boolean =
        s.excludedFolders.any { ex ->
            val e = ex.trim().trimEnd('/')
            e.isNotEmpty() && (item.relativePath.trimEnd('/').equals(e, ignoreCase = true)
                    || item.relativePath.startsWith("$e/", ignoreCase = true)
                    || item.relativePath.contains("/$e/", ignoreCase = true)
                    || (item.bucket?.equals(e, ignoreCase = true) == true))
        }

    fun select(items: List<MediaItem>, selection: Selection, s: AppSettings, now: Instant = Instant.now()): List<MediaItem> {
        val cutoff = cutoffMillis(s, now)
        return items.filter { item ->
            val archivable = item.state == ItemState.LOCAL || item.state == ItemState.FAILED
            if (!archivable || item.mediaStoreId == null) return@filter false
            if (item.mediaType == "video" && !s.includeVideos && selection !is Selection.Manual) return@filter false
            when (selection) {
                is Selection.Manual -> item.id in selection.ids
                is Selection.WholeGallery -> item.dateTaken in 1..<cutoff && !excluded(item, s)
                is Selection.DateRange -> item.dateTaken in selection.from..selection.to &&
                        item.dateTaken < cutoff && !excluded(item, s)
            }
        }
    }

    private fun excluded(item: MediaItem, s: AppSettings): Boolean =
        (s.excludeFavorites && item.favorite) || isExcludedFolder(item, s)

    /** ¿Estamos dentro de la franja horaria permitida? (admite franjas que cruzan medianoche, p. ej. 23→7) */
    fun inWindow(s: AppSettings, hour: Int): Boolean {
        if (!s.windowEnabled) return true
        val a = s.windowStartHour
        val b = s.windowEndHour
        return if (a == b) true else if (a < b) hour in a until b else hour >= a || hour < b
    }
}

package com.extralife.app

import com.extralife.app.data.db.ItemState
import com.extralife.app.data.db.MediaItem
import com.extralife.app.data.settings.AgeUnit
import com.extralife.app.data.settings.AppSettings
import com.extralife.app.domain.ArchiveRules
import com.extralife.app.domain.Selection
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import java.time.ZoneOffset
import java.time.ZonedDateTime

class ArchiveRulesTest {

    private val now: Instant = ZonedDateTime.of(2026, 12, 19, 12, 0, 0, 0, ZoneOffset.UTC).toInstant()
    private fun daysAgo(d: Long) = now.minusSeconds(d * 86400).toEpochMilli()

    private fun item(id: Long, taken: Long, path: String = "DCIM/Camera/", fav: Boolean = false, type: String = "image",
                     state: ItemState = ItemState.LOCAL) = MediaItem(
        id = id, mediaStoreId = id, uri = "content://media/$id", displayName = "IMG_$id.jpg", relativePath = path,
        bucket = path.trimEnd('/').substringAfterLast('/'), volume = "external_primary", size = 1000, mimeType = "image/jpeg",
        mediaType = type, dateTaken = taken, dateModified = taken / 1000, dateAdded = taken / 1000, width = 1, height = 1,
        orientation = 0, favorite = fav, state = state,
    )

    @Test
    fun umbralPorDefectoUnMes() {
        val s = AppSettings()
        val items = listOf(item(1, daysAgo(10)), item(2, daysAgo(40)), item(3, daysAgo(400)))
        assertEquals(listOf(2L, 3L), ArchiveRules.select(items, Selection.WholeGallery, s, now).map { it.id })
    }

    @Test
    fun umbralEnSemanasYDias() {
        val items = listOf(item(1, daysAgo(3)), item(2, daysAgo(15)))
        assertEquals(listOf(2L), ArchiveRules.select(items, Selection.WholeGallery, AppSettings(ageValue = 2, ageUnit = AgeUnit.WEEKS), now).map { it.id })
        assertEquals(listOf(1L, 2L), ArchiveRules.select(items, Selection.WholeGallery, AppSettings(ageValue = 1, ageUnit = AgeUnit.DAYS), now).map { it.id })
    }

    @Test
    fun exclusionesDeCarpetaFavoritasYVideos() {
        val s = AppSettings(excludedFolders = setOf("WhatsApp"))
        val items = listOf(
            item(1, daysAgo(60), path = "Android/media/com.whatsapp/WhatsApp/Media/WhatsApp Images/"),
            item(2, daysAgo(60), fav = true),
            item(3, daysAgo(60), type = "video"),
            item(4, daysAgo(60)),
        )
        assertEquals(listOf(4L), ArchiveRules.select(items, Selection.WholeGallery, s, now).map { it.id })
    }

    @Test
    fun seleccionManualIgnoraUmbralYSoloEstadoLocal() {
        val items = listOf(item(1, daysAgo(1)), item(2, daysAgo(1), state = ItemState.VERIFIED))
        assertEquals(listOf(1L), ArchiveRules.select(items, Selection.Manual(setOf(1, 2)), AppSettings(), now).map { it.id })
    }

    @Test
    fun rangoDeFechas() {
        val items = listOf(item(1, daysAgo(100)), item(2, daysAgo(200)))
        val r = Selection.DateRange(daysAgo(150), daysAgo(50))
        assertEquals(listOf(1L), ArchiveRules.select(items, r, AppSettings(), now).map { it.id })
    }

    @Test
    fun franjaHorariaQueCruzaMedianoche() {
        val s = AppSettings(windowEnabled = true, windowStartHour = 23, windowEndHour = 7)
        assertTrue(ArchiveRules.inWindow(s, 2))
        assertTrue(ArchiveRules.inWindow(s, 23))
        assertFalse(ArchiveRules.inWindow(s, 12))
    }
}

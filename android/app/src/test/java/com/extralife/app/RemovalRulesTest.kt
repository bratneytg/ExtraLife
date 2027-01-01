package com.extralife.app

import com.extralife.app.data.db.MediaItem
import com.extralife.app.domain.RemovalRules
import org.junit.Assert.assertEquals
import org.junit.Test

class RemovalRulesTest {

    private fun item(id: Long, onPhone: Boolean, asset: Long? = null) = MediaItem(
        id = id, mediaStoreId = id.takeIf { onPhone }, uri = if (onPhone) "content://media/$id" else null,
        displayName = "IMG_$id.jpg", relativePath = "DCIM/Camera/", bucket = "Camera", volume = null, size = 1,
        mimeType = "image/jpeg", mediaType = "image", dateTaken = 0, dateModified = 0, dateAdded = 0,
        width = 1, height = 1, orientation = 0, favorite = false, remoteAssetId = asset,
    )

    @Test
    fun separaLoDelMovilDeLoQueSoloEstaEnElPc() {
        val plan = RemovalRules.plan(listOf(item(1, true), item(2, true, 20), item(3, false, 30), item(1, true)))
        assertEquals(listOf(1L, 2L), plan.onPhone.map { it.id })
        assertEquals(listOf(3L), plan.onlyOnPc.map { it.id })
        assertEquals(1, plan.alsoOnPc)
        assertEquals(3, plan.size)
    }

    @Test
    fun noQuitaLaUnicaCopiaSiElPcNoTieneElOriginal() {
        val items = listOf(item(1, false, 10), item(2, false, 20), item(3, false, null))
        assertEquals(listOf(1L), RemovalRules.safeToForget(items, setOf(20L)).map { it.id })
    }

    @Test
    fun tipoComunAlCompartir() {
        assertEquals("image/jpeg", RemovalRules.commonMimeType(listOf("image/jpeg", "image/jpeg")))
        assertEquals("image/*", RemovalRules.commonMimeType(listOf("image/jpeg", "image/heic")))
        assertEquals("*/*", RemovalRules.commonMimeType(listOf("image/jpeg", "video/mp4")))
    }
}

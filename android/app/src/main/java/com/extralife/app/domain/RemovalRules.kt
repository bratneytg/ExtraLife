package com.extralife.app.domain

import com.extralife.app.data.db.MediaItem

/** Qué implica eliminar una selección. Reglas puras (sin Android) para poder probarlas con JUnit. */
data class RemovalPlan(
    /** Tienen el archivo en el móvil: papelera o borrado definitivo, con la confirmación de Android. */
    val onPhone: List<MediaItem>,
    /** Su original solo está en el PC: del móvil únicamente se puede quitar la copia ligera. */
    val onlyOnPc: List<MediaItem>,
) {
    val size get() = onPhone.size + onlyOnPc.size
    /** De los que están en el móvil, cuántos tienen además copia en el PC. */
    val alsoOnPc get() = onPhone.count { it.remoteAssetId != null }
}

object RemovalRules {
    fun plan(items: List<MediaItem>): RemovalPlan =
        items.distinctBy { it.id }.partition { it.uri != null }.let { (phone, pc) -> RemovalPlan(phone, pc) }

    /**
     * La copia ligera solo se quita si el PC confirma que conserva el original: si no, sería la última copia.
     * [missing] son los ids que el PC dice no tener.
     */
    fun safeToForget(onlyOnPc: List<MediaItem>, missing: Set<Long>): List<MediaItem> =
        onlyOnPc.filter { it.remoteAssetId != null && it.remoteAssetId !in missing }

    /** Tipo MIME común para compartir varios archivos a la vez. */
    fun commonMimeType(types: List<String>): String {
        types.distinct().singleOrNull()?.let { return it }
        return types.map { it.substringBefore('/') }.distinct().singleOrNull()?.let { "$it/*" } ?: "*/*"
    }
}

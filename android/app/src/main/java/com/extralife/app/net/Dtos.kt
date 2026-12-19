package com.extralife.app.net

import kotlinx.serialization.Serializable

@Serializable
data class QrPayload(
    val v: Int,
    val sid: String,
    val n: String,
    val c: String,
    val fp: String,
    val e: List<QrEndpoint>,
    val x: Long,
)

@Serializable
data class QrEndpoint(val t: String, val u: String, val p: Boolean)

@Serializable
data class PairRequest(val code: String, val deviceName: String, val model: String)

@Serializable
data class PairResult(val deviceId: String, val token: String, val serverId: String, val serverName: String,
                      val folderName: String = "")

@Serializable
data class Ping(val app: String, val serverId: String, val version: String)

@Serializable
data class ServerInfo(
    val serverId: String,
    val serverName: String,
    val version: String,
    val deviceId: String,
    val deviceName: String,
    val freeBytes: Long,
    val totalBytes: Long,
    val minFreeBytes: Long,
    val chunkSize: Int,
    val deviceAssets: Long,
    val deviceBytes: Long,
    val receivingPaused: Boolean,
)

@Serializable
data class PreflightItem(val sha256: String? = null, val size: Long)

@Serializable
data class PreflightRequest(val items: List<PreflightItem>)

@Serializable
data class PreflightResponse(
    val totalItems: Int,
    val totalBytes: Long,
    val alreadyStored: List<String>,
    val bytesToUpload: Long,
    val marginBytes: Long,
    val freeBytes: Long,
    val allowed: Boolean,
    val reason: String? = null,
)

@Serializable
data class AssetMetadata(
    val originalName: String,
    val relativePath: String?,
    val volume: String?,
    val mimeType: String?,
    val mediaType: String,
    val dateTaken: Long?,
    val dateModified: Long?,
    val dateAdded: Long?,
    val width: Int?,
    val height: Int?,
    val orientation: Int?,
    val favorite: Boolean,
    val mediaStoreId: Long?,
    val bucketName: String?,
)

@Serializable
data class InitRequest(val sha256: String, val size: Long, val metadata: AssetMetadata)

@Serializable
data class UploadState(
    val status: String,
    val uploadId: String? = null,
    val size: Long,
    val receivedBytes: Long,
    val chunkSize: Int,
    val assetId: Long? = null,
)

@Serializable
data class CompleteResponse(val status: String, val assetId: Long, val sha256: String, val storedPath: String,
                            val duplicate: Boolean)

@Serializable
data class RemoteAsset(
    val id: Long,
    val deviceId: String,
    val sha256: String,
    val size: Long,
    val mimeType: String? = null,
    val mediaType: String? = null,
    val originalRelativePath: String,
    val originalName: String,
    val storedRelPath: String,
    val dateTaken: Long? = null,
    val dateModified: Long? = null,
    val dateAdded: Long? = null,
    val width: Int? = null,
    val height: Int? = null,
    val orientation: Int? = null,
    val favorite: Boolean = false,
    val mediaStoreId: Long? = null,
)

@Serializable
data class AssetPage(val items: List<RemoteAsset>, val nextAfterId: Long? = null)

@Serializable
data class FolderStat(val deviceId: String, val folder: String, val count: Long, val bytes: Long,
                      val minTaken: Long? = null, val maxTaken: Long? = null)

@Serializable
data class ArchivedDevice(val deviceId: String, val name: String, val model: String? = null, val folderName: String,
                          val assets: Long, val bytes: Long, val current: Boolean)

@Serializable
data class AdoptRequest(val deviceId: String)

@Serializable
data class ApiError(val error: String = "", val message: String = "", val receivedBytes: Long? = null)

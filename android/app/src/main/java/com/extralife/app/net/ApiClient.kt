package com.extralife.app.net

import com.extralife.app.data.secure.Endpoint
import com.extralife.app.data.secure.Pairing
import com.extralife.app.data.settings.ConnectionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import java.io.IOException
import java.security.MessageDigest
import java.security.cert.CertificateException
import java.security.cert.X509Certificate
import java.util.concurrent.TimeUnit
import javax.net.ssl.SSLContext
import javax.net.ssl.TrustManager
import javax.net.ssl.X509TrustManager

class ApiException(val code: Int, val error: ApiError) : IOException("${error.error}: ${error.message} (HTTP $code)")

/**
 * Cliente HTTPS del PC.
 * - Endpoints propios (LAN/Tailscale/MagicDNS): se acepta SOLO el certificado cuya huella SHA-256 llegó en el QR.
 * - Funnel: certificado público, validación normal del sistema.
 * Elige automáticamente el primer endpoint que responde y lo recuerda unos minutos.
 */
class ApiClient(private val pairingProvider: () -> Pairing?, private val modeProvider: suspend () -> Pair<ConnectionMode, String>) {

    val json = Json { ignoreUnknownKeys = true; explicitNulls = false }
    private val jsonType = "application/json".toMediaType()
    private val octet = "application/octet-stream".toMediaType()

    private var selected: Endpoint? = null
    private var selectedAt = 0L
    @Volatile var lastRoute: String? = null
        private set

    private val publicClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(120, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .build()

    private var pinnedFor: String? = null
    private var pinnedClient: OkHttpClient? = null

    private fun clientFor(fingerprint: String, pinned: Boolean): OkHttpClient {
        if (!pinned) return publicClient
        pinnedClient?.let { if (pinnedFor == fingerprint) return it }
        val c = pinnedClient(fingerprint, publicClient)
        pinnedClient = c
        pinnedFor = fingerprint
        return c
    }

    // ---------- Emparejamiento (antes de tener token) ----------

    suspend fun pair(qr: QrPayload, deviceName: String, model: String): Pair<PairResult, Endpoint> = withContext(Dispatchers.IO) {
        var lastError: Exception? = null
        for (e in qr.e) {
            val client = clientFor(qr.fp, e.p)
            try {
                val body = json.encodeToString(PairRequest(qr.c, deviceName, model)).toRequestBody(jsonType)
                val res = client.newCall(Request.Builder().url(e.u + "/api/v1/pair").post(body).build()).execute()
                val result: PairResult = parse(res)
                return@withContext result to Endpoint(e.t, e.u, e.p)
            } catch (ex: ApiException) {
                throw ex
            } catch (ex: Exception) {
                lastError = ex
            }
        }
        throw IOException("No se pudo contactar con el PC por ninguna dirección: ${lastError?.message}", lastError)
    }

    // ---------- Selección de endpoint ----------

    suspend fun endpointsInOrder(p: Pairing): List<Endpoint> {
        val (mode, custom) = modeProvider()
        val list = p.endpoints.toMutableList()
        if (custom.isNotBlank()) list += Endpoint("custom", custom.trimEnd('/'), pinned = !custom.contains(".ts.net") || custom.contains(":8443"))
        return when (mode) {
            ConnectionMode.AUTO -> list.sortedBy { order(it.type) }
            ConnectionMode.LAN -> list.filter { it.type == "lan" }
            ConnectionMode.TAILSCALE -> list.filter { it.type == "tailscale" || it.type == "magicdns" }
            ConnectionMode.FUNNEL -> list.filter { it.type == "funnel" || it.type == "custom" }
        }
    }

    private fun order(type: String) = when (type) {
        "lan" -> 0; "tailscale" -> 1; "magicdns" -> 2; "funnel" -> 3; else -> 4
    }

    suspend fun resolve(force: Boolean = false): Pair<Pairing, Endpoint> = withContext(Dispatchers.IO) {
        val p = pairingProvider() ?: throw IOException("El móvil no está vinculado con ningún PC")
        val cached = selected
        if (!force && cached != null && System.currentTimeMillis() - selectedAt < 5 * 60_000) return@withContext p to cached
        val candidates = endpointsInOrder(p)
        for (e in candidates) {
            try {
                val client = clientFor(p.fingerprint, e.pinned).newBuilder()
                    .connectTimeout(3, TimeUnit.SECONDS).readTimeout(5, TimeUnit.SECONDS).build()
                val ping: Ping = parse(client.newCall(Request.Builder().url(e.url + "/api/v1/ping").build()).execute())
                if (ping.serverId == p.serverId) {
                    selected = e
                    selectedAt = System.currentTimeMillis()
                    lastRoute = e.type
                    return@withContext p to e
                }
            } catch (_: Exception) {
                // probar el siguiente
            }
        }
        selected = null
        lastRoute = null
        throw IOException("PC no disponible (probadas ${candidates.size} direcciones). ¿Estás en casa o con Tailscale activo?")
    }

    fun invalidate() {
        selected = null
    }

    private suspend fun call(build: (base: String) -> Request.Builder): Response {
        val (p, e) = resolve()
        val req = build(e.url).header("Authorization", "Bearer ${p.token}").build()
        return try {
            clientFor(p.fingerprint, e.pinned).newCall(req).execute()
        } catch (io: IOException) {
            invalidate()
            throw io
        }
    }

    private inline fun <reified T> parse(res: Response): T = res.use {
        val text = it.body?.string().orEmpty()
        if (!it.isSuccessful) {
            val err = runCatching { json.decodeFromString<ApiError>(text) }.getOrElse { ApiError("HTTP", text.take(200)) }
            throw ApiException(it.code, err)
        }
        json.decodeFromString<T>(text)
    }

    // ---------- API ----------

    suspend fun info(): ServerInfo = withContext(Dispatchers.IO) { parse(call { Request.Builder().url("$it/api/v1/server/info") }) }

    suspend fun preflight(items: List<PreflightItem>): PreflightResponse = withContext(Dispatchers.IO) {
        val body = json.encodeToString(PreflightRequest(items)).toRequestBody(jsonType)
        parse(call { Request.Builder().url("$it/api/v1/uploads/preflight").post(body) })
    }

    suspend fun initUpload(req: InitRequest): UploadState = withContext(Dispatchers.IO) {
        val body = json.encodeToString(req).toRequestBody(jsonType)
        parse(call { Request.Builder().url("$it/api/v1/uploads").post(body) })
    }

    suspend fun putChunk(uploadId: String, offset: Long, body: RequestBody, chunkSha: String): UploadState =
        withContext(Dispatchers.IO) {
            parse(call {
                Request.Builder().url("$it/api/v1/uploads/$uploadId/chunks?offset=$offset")
                    .header("X-Chunk-SHA256", chunkSha).put(body)
            })
        }

    suspend fun complete(uploadId: String): CompleteResponse = withContext(Dispatchers.IO) {
        parse(call { Request.Builder().url("$it/api/v1/uploads/$uploadId/complete").post(ByteArray(0).toRequestBody(null)) })
    }

    suspend fun assets(folder: String?, from: Long?, to: Long?, afterId: Long?): AssetPage = withContext(Dispatchers.IO) {
        parse(call { base ->
            val q = buildList {
                folder?.let { add("folder=" + java.net.URLEncoder.encode(it, "UTF-8")) }
                from?.let { add("from=$it") }
                to?.let { add("to=$it") }
                afterId?.let { add("afterId=$it") }
                add("limit=1000")
            }.joinToString("&")
            Request.Builder().url("$base/api/v1/assets?$q")
        })
    }

    suspend fun folders(): List<FolderStat> = withContext(Dispatchers.IO) {
        parse(call { Request.Builder().url("$it/api/v1/assets/folders") })
    }

    suspend fun recoveryDevices(): List<ArchivedDevice> = withContext(Dispatchers.IO) {
        parse(call { Request.Builder().url("$it/api/v1/recovery/devices") })
    }

    suspend fun adopt(deviceId: String): Unit = withContext(Dispatchers.IO) {
        val body = json.encodeToString(AdoptRequest(deviceId)).toRequestBody(jsonType)
        call { Request.Builder().url("$it/api/v1/recovery/adopt").post(body) }.use {
            if (!it.isSuccessful) throw ApiException(it.code, runCatching {
                json.decodeFromString<ApiError>(it.body?.string().orEmpty())
            }.getOrElse { ApiError("HTTP", "") })
        }
    }

    /** Descarga (con Range desde [offset]) el original; el llamante consume y cierra la respuesta. */
    suspend fun download(assetId: Long, offset: Long): Response = withContext(Dispatchers.IO) {
        val res = call { base ->
            Request.Builder().url("$base/api/v1/assets/$assetId/content").apply {
                if (offset > 0) header("Range", "bytes=$offset-")
            }
        }
        if (!res.isSuccessful) {
            val text = res.body?.string().orEmpty()
            res.close()
            throw ApiException(res.code, runCatching { json.decodeFromString<ApiError>(text) }.getOrElse { ApiError("HTTP", text) })
        }
        res
    }

    suspend fun thumbnail(assetId: Long): ByteArray? = withContext(Dispatchers.IO) {
        runCatching {
            call { Request.Builder().url("$it/api/v1/assets/$assetId/thumbnail") }.use { r ->
                if (r.isSuccessful) r.body?.bytes() else null
            }
        }.getOrNull()
    }

    val octetType get() = octet

    companion object {
        fun sha256Hex(bytes: ByteArray): String =
            MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }

        /** Cliente que solo confía en el certificado con la huella indicada (pinning, sin CA). */
        fun pinnedClient(fingerprint: String, base: OkHttpClient): OkHttpClient {
            val tm = object : X509TrustManager {
                override fun checkClientTrusted(chain: Array<out X509Certificate>?, authType: String?) =
                    throw CertificateException("No se usan certificados de cliente")

                override fun checkServerTrusted(chain: Array<out X509Certificate>?, authType: String?) {
                    val leaf = chain?.firstOrNull() ?: throw CertificateException("Sin certificado")
                    val fp = sha256Hex(leaf.encoded)
                    if (!fp.equals(fingerprint, ignoreCase = true)) {
                        throw CertificateException("Huella del certificado distinta: posible suplantación")
                    }
                }

                override fun getAcceptedIssuers(): Array<X509Certificate> = emptyArray()
            }
            val ctx = SSLContext.getInstance("TLS").apply { init(null, arrayOf<TrustManager>(tm), null) }
            return base.newBuilder()
                .sslSocketFactory(ctx.socketFactory, tm)
                // La identidad la garantiza la huella fijada, no el nombre del host (IP 192.168.x / 100.x).
                .hostnameVerifier { _, _ -> true }
                .build()
        }
    }
}

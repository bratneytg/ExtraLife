package com.extralife.app.net

import com.extralife.app.data.secure.Endpoint
import com.extralife.app.data.secure.Pairing
import com.extralife.app.data.settings.ConnectionMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import okhttp3.HttpUrl.Companion.toHttpUrl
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
    private var selectedMode: ConnectionMode? = null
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
        // También por cable: si el móvil está conectado al PC por USB, se vincula sin red.
        val port = qr.e.firstOrNull { it.p }?.u?.let { runCatching { java.net.URI(it).port }.getOrNull() }?.takeIf { it > 0 } ?: 8443
        val candidates = qr.e + QrEndpoint("usb", "https://127.0.0.1:$port", true)
        for (e in candidates) {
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
        list += usbEndpoint(p)
        return when (mode) {
            ConnectionMode.AUTO -> list.sortedBy { order(it.type) }
            ConnectionMode.USB -> list.filter { it.type == "usb" }
            ConnectionMode.LAN -> list.filter { it.type == "lan" }
            ConnectionMode.TAILSCALE -> list.filter { it.type == "tailscale" || it.type == "magicdns" }
            ConnectionMode.FUNNEL -> list.filter { it.type == "funnel" || it.type == "custom" }
        }
    }

    // El cable va primero: si no está conectado, 127.0.0.1 rechaza al instante y se prueba lo siguiente.
    private fun order(type: String) = when (type) {
        "usb" -> 0; "lan" -> 1; "tailscale" -> 2; "magicdns" -> 3; "funnel" -> 4; else -> 5
    }

    /**
     * Cable USB: el PC ejecuta `adb reverse tcp:PUERTO tcp:PUERTO`, así que el puerto local del móvil llega al
     * servidor por el cable. El tráfico no sale por ninguna red (ni Wi-Fi ni datos) y va cifrado con la misma
     * huella fijada que las demás rutas.
     */
    private fun usbEndpoint(p: Pairing): Endpoint {
        val port = p.endpoints.firstOrNull { it.pinned }?.url?.let { runCatching { java.net.URI(it).port }.getOrNull() }
            ?.takeIf { it > 0 } ?: 8443
        return Endpoint("usb", "https://127.0.0.1:$port", pinned = true)
    }

    suspend fun resolve(force: Boolean = false): Pair<Pairing, Endpoint> = withContext(Dispatchers.IO) {
        val p = pairingProvider() ?: throw IOException("El móvil no está vinculado con ningún PC")
        val cached = selected
        val mode = modeProvider().first
        if (!force && cached != null && mode == selectedMode && System.currentTimeMillis() - selectedAt < 5 * 60_000) return@withContext p to cached
        selectedMode = mode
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
        val failedMode = modeProvider().first
        throw IOException(if (failedMode == ConnectionMode.USB) "PC no disponible por cable: conecta el USB (con depuración USB activada) y abre ExtraLife en el PC"
            else "PC no disponible (probadas ${candidates.size} direcciones). ¿Estás en casa, con Tailscale activo o con el cable conectado?")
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

    @kotlinx.serialization.Serializable
    data class CheckRequest(val ids: List<Long>)

    @kotlinx.serialization.Serializable
    data class CheckResponse(val missing: List<Long>)

    /** Ids cuyos archivos NO están de verdad en el disco del PC (falta el archivo o el tamaño no coincide). */
    suspend fun missingOnPc(ids: List<Long>): List<Long> = withContext(Dispatchers.IO) {
        val body = json.encodeToString(CheckRequest(ids)).toRequestBody(jsonType)
        parse<CheckResponse>(call { Request.Builder().url("$it/api/v1/assets/check").post(body) }).missing
    }

    @kotlinx.serialization.Serializable
    data class SearchHit(val assetId: Long, val score: Float)
    @kotlinx.serialization.Serializable
    data class SearchStatus(val ready: Boolean = false, val indexed: Long = 0, val total: Long = 0, val indexing: Boolean = false)
    @kotlinx.serialization.Serializable
    data class SearchResponse(val query: String, val hits: List<SearchHit>, val status: SearchStatus)

    /** Búsqueda por contenido: solo viaja el texto; el análisis de las fotos se hace en el PC. */
    suspend fun search(q: String): SearchResponse = withContext(Dispatchers.IO) {
        parse(call { base ->
            Request.Builder().url(base.toHttpUrl().newBuilder().addPathSegments("api/v1/search")
                .addQueryParameter("q", q).addQueryParameter("limit", "300").build())
        })
    }

    /** Persona reconocida por el PC; sin nombre mientras nadie se lo haya puesto. */
    @kotlinx.serialization.Serializable
    data class Person(val id: Long, val name: String? = null, val photos: Long = 0)
    @kotlinx.serialization.Serializable
    data class PeopleStatus(val enabled: Boolean = false, val downloading: Boolean = false, val indexing: Boolean = false,
                            val scanned: Long = 0, val total: Long = 0)
    @kotlinx.serialization.Serializable
    data class PeopleResponse(val status: PeopleStatus, val people: List<Person>)
    @kotlinx.serialization.Serializable
    data class PersonAssets(val assetIds: List<Long>)
    @kotlinx.serialization.Serializable
    data class PersonName(val name: String)

    suspend fun people(): PeopleResponse = withContext(Dispatchers.IO) { parse(call { Request.Builder().url("$it/api/v1/people") }) }

    /** Fotos de este móvil donde sale la persona, de la más reciente a la más antigua. */
    suspend fun personAssets(id: Long): List<Long> = withContext(Dispatchers.IO) {
        parse<PersonAssets>(call { Request.Builder().url("$it/api/v1/people/$id/assets") }).assetIds
    }

    /** Si ya hay otra persona con ese nombre, el PC las une y devuelve la resultante. */
    suspend fun renamePerson(id: Long, name: String): Person = withContext(Dispatchers.IO) {
        val body = json.encodeToString(PersonName(name)).toRequestBody(jsonType)
        parse(call { Request.Builder().url("$it/api/v1/people/$id").put(body) })
    }

    suspend fun personFace(id: Long): ByteArray? = withContext(Dispatchers.IO) {
        call { Request.Builder().url("$it/api/v1/people/$id/face") }.use { r -> if (r.isSuccessful) r.body?.bytes() else null }
    }

    /** Para reproducir un original del PC sin descargarlo: cliente con huella fijada, URL y token. */
    data class Stream(val client: OkHttpClient, val url: String, val token: String)

    suspend fun stream(assetId: Long): Stream = withContext(Dispatchers.IO) {
        val (p, e) = resolve()
        Stream(clientFor(p.fingerprint, e.pinned), "${e.url}/api/v1/assets/$assetId/content", p.token)
    }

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

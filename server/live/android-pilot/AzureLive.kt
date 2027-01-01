package app.withfam.mobile

import android.util.Log
import com.google.android.gms.tasks.Tasks
import com.google.firebase.FirebaseApp
import kotlinx.coroutines.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.*
import okhttp3.*
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.IOException
import java.net.InetAddress
import java.security.KeyStore
import java.security.cert.CertificateFactory
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.net.ssl.*

internal fun latestLivePin(legacy: Pin?, live: Pin?, now: Long): Pin? {
    val newest = if (live != null && (legacy == null || live.time > legacy.time)) live else legacy
    return newest?.takeIf { now - it.time.toEpochMilli() in -10000L until 900000L }
}

internal object AzureLive {
    @Volatile private var viewerUntil = 0L
    fun hasViewer() = android.os.SystemClock.elapsedRealtime() < viewerUntil

    private const val host = "withfam-live.test"
    private val client by lazy {
        val store = KeyStore.getInstance(KeyStore.getDefaultType()).apply { load(null, null) }
        FirebaseApp.getInstance().applicationContext.resources.openRawResource(R.raw.withfam_test).use {
            store.setCertificateEntry("azure", CertificateFactory.getInstance("X.509").generateCertificate(it))
        }
        val factory = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        factory.init(store)
        val trust = factory.trustManagers.single() as X509TrustManager
        val tls = SSLContext.getInstance("TLS").apply { init(null, arrayOf(trust), null) }
        OkHttpClient.Builder().sslSocketFactory(tls.socketFactory, trust)
            .dns(object : Dns {
                override fun lookup(hostname: String): List<InetAddress> {
                    require(hostname == host)
                    return listOf(InetAddress.getByName("20.205.47.8"))
                }
            }).followRedirects(false).followSslRedirects(false)
            .connectTimeout(6, TimeUnit.SECONDS).callTimeout(12, TimeUnit.SECONDS)
            .pingInterval(20, TimeUnit.SECONDS).build()
    }

    private fun request(user: String, path: String): Request.Builder {
        val account = CheckInApi.auth.currentUser?.takeIf { it.uid == user } ?: throw IOException()
        val token = Tasks.await(account.getIdToken(false), 6, TimeUnit.SECONDS).token ?: throw IOException()
        return Request.Builder().url("https://$host/wf-live/$path").header("Authorization", "Bearer $token")
    }

    // Called on IO. Never queue offline fixes for later replay.
    fun publish(owner: String, viewer: String, fix: Map<String, Any>, time: Long) {
        if (!BuildConfig.DEBUG) return
        try {
            val body = JSONObject(fix.filterKeys { it != "received" && it != "time" })
                .put("fixed", time).put("viewer", viewer).toString()
            val req = request(owner, "point").post(body.toRequestBody("application/json".toMediaType())).build()
            client.newCall(req).enqueue(object : Callback {
                override fun onFailure(call: Call, e: IOException) { Log.w("AzureLive", e.javaClass.simpleName) }
                override fun onResponse(call: Call, response: Response) {
                    response.use {
                        if (it.isSuccessful && it.header("X-Live-Viewer") == "1") {
                            viewerUntil = android.os.SystemClock.elapsedRealtime() + 30000L
                        }
                        Log.d("AzureLive", "Publish ${it.code}")
                    }
                }
            })
        } catch (e: Exception) { Log.w("AzureLive", e.javaClass.simpleName) }
    }

    fun watch(viewer: String, owner: String, id: UUID): Flow<Pin?> {
        if (!BuildConfig.DEBUG) return flowOf(null)
        var failures = 0
        return callbackFlow<Pin?> {
            val req = request(viewer, "watch?owner=$owner&id=$id").build()
            val socket = client.newWebSocket(req, object : WebSocketListener() {
                override fun onOpen(webSocket: WebSocket, response: Response) {
                    failures = 0
                }
                override fun onMessage(webSocket: WebSocket, text: String) {
                    val d = JSONObject(text)
                    fun number(key: String) = d.optDouble(key).takeIf { it.isFinite() }
                    trySend(Pin(owner, d.getDouble("lat"), d.getDouble("lon"), d.getDouble("accuracy"),
                        Instant.ofEpochMilli(d.getLong("fixed")), number("speed"), number("heading"),
                        travel = Travel.entries.find { it.name == d.optString("travel") }))
                    Log.d("AzureLive", "Received live fix")
                }
                override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                    Log.w("AzureLive", "Watch ${response?.code} ${t.javaClass.simpleName}")
                    close(IOException())
                }
                override fun onClosing(webSocket: WebSocket, code: Int, reason: String) { close(IOException()) }
            })
            awaitClose { socket.cancel() }
        }.flowOn(Dispatchers.IO).retryWhen { _, _ ->
            emit(null)
            delay(1000L shl (failures++).coerceAtMost(4))
            CheckInApi.auth.currentUser?.uid == viewer
        }.onStart { emit(null) }
    }
}

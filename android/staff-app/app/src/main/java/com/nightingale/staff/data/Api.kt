package com.nightingale.staff.data

import com.google.gson.Gson
import com.google.gson.GsonBuilder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.util.concurrent.TimeUnit

/** 서버 호출 실패. code는 HTTP 상태(네트워크 오류면 -1). 409면 초안 동시 수정 충돌 */
class ApiException(val code: Int, message: String) : Exception(message)

/** WebSocket이 끊긴 이유. 4401이면 토큰 만료 → 같은 토큰으로 재연결하지 말고 다시 로그인 */
class SocketClosedException(val code: Int, reason: String) : Exception("WebSocket closed $code $reason")

/**
 * 앱이 쓰는 서버 기능. 실서버(RemoteApi)와 앱 안의 가짜 서버(FakeApi)가 같은 모양으로 구현한다.
 * 경로는 웹 대시보드 endpoints.ts와 같다. 방문·오늘 기록은 앱 전용이라 임시 경로다.
 */
interface NightingaleApi {
    suspend fun login(req: LoginRequest): LoginResponse
    suspend fun snapshot(wardId: String): WardSnapshot
    suspend fun pending(wardId: String): PendingList
    suspend fun draft(draftId: String): Draft
    suspend fun updateDraft(draftId: String, body: DraftUpdate): Draft
    suspend fun confirmDraft(draftId: String, body: DraftConfirm): Draft
    suspend fun startVisit(body: VisitStartRequest): Visit            // 임시: POST /api/visits
    suspend fun endVisit(visitId: String, body: VisitEndRequest): Visit // 임시: POST /api/visits/{id}/end
    suspend fun todayVisits(emrPatientId: String): List<Visit>        // 임시: GET /api/patients/{id}/visits?date=today
    suspend fun todayDrafts(emrPatientId: String): List<Draft>        // 임시: GET /api/patients/{id}/drafts?date=today
    /** 병동 실시간 구독. 연결이 끊기면 Flow가 예외로 끝난다(SocketClosedException) */
    fun messages(wardId: String): Flow<Envelope>
}

val gson: Gson = GsonBuilder().create()

/** 실서버. baseUrl 예: http://192.168.0.10:8080 */
class RemoteApi(private val baseUrl: String, private val token: String?) : NightingaleApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    private val json = "application/json; charset=utf-8".toMediaType()

    private fun req(path: String): Request.Builder {
        val b = Request.Builder().url(baseUrl.trimEnd('/') + path)
        if (!token.isNullOrBlank()) b.header("Authorization", "Bearer $token")
        return b
    }

    private suspend inline fun <reified T> call(request: Request): T = withContext(Dispatchers.IO) {
        val res: Response = try {
            client.newCall(request).execute()
        } catch (e: Exception) {
            throw ApiException(-1, "연결 실패: ${e.message}")
        }
        res.use {
            val body = it.body?.string().orEmpty()
            if (!it.isSuccessful) throw ApiException(it.code, "HTTP ${it.code}: ${body.take(200)}")
            if (T::class == Unit::class) Unit as T else gson.fromJson(body, T::class.java)
        }
    }

    private suspend inline fun <reified T> get(path: String): T = call(req(path).get().build())
    private suspend inline fun <reified T> post(path: String, body: Any?): T =
        call(req(path).post(gson.toJson(body ?: emptyMap<String, Any>()).toRequestBody(json)).build())
    private suspend inline fun <reified T> put(path: String, body: Any): T =
        call(req(path).put(gson.toJson(body).toRequestBody(json)).build())

    override suspend fun login(req: LoginRequest): LoginResponse = post("/api/auth/login", req)
    override suspend fun snapshot(wardId: String): WardSnapshot = get("/api/wards/$wardId/snapshot")
    override suspend fun pending(wardId: String): PendingList = get("/api/wards/$wardId/pending")
    override suspend fun draft(draftId: String): Draft = get("/api/drafts/$draftId")
    override suspend fun updateDraft(draftId: String, body: DraftUpdate): Draft = put("/api/drafts/$draftId", body)
    override suspend fun confirmDraft(draftId: String, body: DraftConfirm): Draft = post("/api/drafts/$draftId/confirm", body)
    override suspend fun startVisit(body: VisitStartRequest): Visit = post("/api/visits", body)
    override suspend fun endVisit(visitId: String, body: VisitEndRequest): Visit = post("/api/visits/$visitId/end", body)
    override suspend fun todayVisits(emrPatientId: String): List<Visit> =
        gson.fromJson(get<String>("/api/patients/$emrPatientId/visits?date=today"), Array<Visit>::class.java).toList()
    override suspend fun todayDrafts(emrPatientId: String): List<Draft> =
        gson.fromJson(get<String>("/api/patients/$emrPatientId/drafts?date=today"), Array<Draft>::class.java).toList()

    /**
     * WebSocket. 토큰은 URL이 아니라 서브프로토콜로 보낸다(backend README: ['bearer', accessToken]).
     * OkHttp에서는 Sec-WebSocket-Protocol 헤더에 "bearer, <token>"을 넣으면 같은 결과다.
     */
    override fun messages(wardId: String): Flow<Envelope> = callbackFlow {
        val wsUrl = baseUrl.trimEnd('/').replaceFirst("http", "ws") + "/ws/wards/$wardId"
        val b = Request.Builder().url(wsUrl)
        if (!token.isNullOrBlank()) b.header("Sec-WebSocket-Protocol", "bearer, $token")
        val socket = client.newWebSocket(b.build(), object : WebSocketListener() {
            override fun onMessage(webSocket: WebSocket, text: String) {
                val env = try { gson.fromJson(text, Envelope::class.java) } catch (_: Exception) { null }
                if (env?.type != null) trySend(env)
            }
            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                close(SocketClosedException(code, reason))
            }
            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                close(ApiException(response?.code ?: -1, "WebSocket 실패: ${t.message}"))
            }
        })
        awaitClose { socket.close(1000, "bye") }
    }
}

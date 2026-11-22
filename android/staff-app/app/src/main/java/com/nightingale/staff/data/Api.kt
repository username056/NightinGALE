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
import okhttp3.RequestBody.Companion.asRequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import java.io.File
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.TimeUnit

/**
 * 서버 호출 실패.
 * @param code HTTP 상태(네트워크 오류면 -1, 서버에 아직 없는 기능이면 501)
 * @param errorCode ProblemDetail의 업무 오류 코드. 예: CHARTING_AUDIO_DELETED
 */
class ApiException(val code: Int, val errorCode: String?, message: String) : Exception(message) {
    constructor(code: Int, message: String) : this(code, null, message)
}

internal data class ApiProblem(val errorCode: String?, val message: String)

/** RFC 9457 ProblemDetail을 화면 문구와 분기 가능한 업무 코드로 나눈다. 예전/비정상 응답도 HTTP 문구로 안전하게 남긴다. */
internal fun parseApiProblem(httpStatus: Int, body: String): ApiProblem = try {
    val o = gson.fromJson(body, com.google.gson.JsonObject::class.java)
    val detail = o?.get("detail")?.takeUnless { it.isJsonNull }?.asString
    val errorCode = o?.get("code")?.takeUnless { it.isJsonNull }?.asString
    ApiProblem(errorCode, detail?.let { it + (errorCode?.let { code -> " ($code)" } ?: "") } ?: "HTTP $httpStatus: ${body.take(200)}")
} catch (_: Exception) {
    ApiProblem(null, "HTTP $httpStatus: ${body.take(200)}")
}

/** WebSocket이 끊긴 이유. 4401이면 토큰 만료 → 같은 토큰으로 재연결하지 말고 다시 로그인 */
class SocketClosedException(val code: Int, reason: String) : Exception("WebSocket closed $code $reason")

/**
 * 앱이 쓰는 서버 기능. 실서버(RemoteApi)와 앱 안의 가짜 서버(FakeApi)가 같은 모양으로 구현한다.
 * 실서버에 없는 것(스냅샷·미처리·초안 확정·방문 목록)은 RemoteApi가 빈 값이나 501로 답한다. 자세한 대조는
 * docs/안드로이드/백엔드_연동_조사.md.
 */
interface NightingaleApi {
    suspend fun login(req: LoginRequest): LoginResponse
    /** 병동 초기 상태. 실서버는 장치 목록 + 환자 상세로 만든다(명단 API가 생기면 교체) */
    suspend fun snapshot(wardId: String): WardSnapshot
    suspend fun pending(wardId: String): PendingList
    suspend fun draft(draftId: String): Draft
    suspend fun updateDraft(draftId: String, body: DraftUpdate): Draft
    suspend fun confirmDraft(draftId: String, body: DraftConfirm): Draft
    suspend fun startVisit(body: VisitStartRequest): Visit            // POST /api/visits
    suspend fun endVisit(visitId: String, body: VisitEndRequest): Visit // POST /api/visits/{id}/end
    suspend fun todayVisits(emrPatientId: String): List<Visit>        // 실서버에 아직 없음 → 빈 목록
    suspend fun todayDrafts(emrPatientId: String): List<Draft>        // GET /api/drafts?emrPatientId=&date=오늘
    suspend fun createAudioUpload(body: AudioUploadCreateRequest): AudioUploadCreateResponse // POST /api/audio-assets
    /** 발급받은 주소로 파일을 직접 올린다. 서버를 거치지 않는다 */
    suspend fun uploadAudio(url: String, headers: Map<String, String>, file: File)
    suspend fun completeAudioUpload(audioAssetId: String, body: AudioUploadCompleteRequest): AudioAssetResponse
    /** 서버 STT(GMS whisper-1). READY 음성만. 수십 초 걸릴 수 있다. POST /api/audio-assets/{id}/transcription */
    suspend fun transcribeAudio(audioAssetId: String): TranscriptionResponse
    /** 서버 처리 접수(B). body 는 /api/captures 본문에서 utterances 대신 speakerTurns·nurseSimilarity. POST /api/captures/server-jobs (202) */
    suspend fun submitServerCapture(body: String): ServerCaptureJob
    /** 서버 처리 접수 상태. GET /api/captures/server-jobs/{jobId} */
    suspend fun serverCaptureJob(jobId: String): ServerCaptureJob
    /** body 는 CaptureResult.toJson() 에 앱이 채우는 값을 더한 JSON. POST /api/captures (202) */
    suspend fun submitCapture(body: String): CaptureCreateResponse
    /** 접수 뒤 초안이 만들어졌는지. 아직이면 null. GET /api/captures/{id}/draft */
    suspend fun captureDraft(captureId: String): String?
    /** 경보 현장 확인. result: 낙상 계열은 FALL / NOT_FALL, 위험 구역 접근은 CHECKED. POST /api/alerts/{id}/confirm */
    suspend fun confirmAlert(alertId: String, result: String): AlertConfirmResponse
    /** 병동 경보 전체(열린 것 + 확인·종료된 것) 최신순. GET /api/alerts. 앱을 켤 때 열린 경보·경보 내역을 채운다 */
    suspend fun alerts(): List<SafetyEvent>
    /** 병동 실시간 구독. 연결이 끊기면 Flow가 예외로 끝난다(SocketClosedException) */
    fun messages(wardId: String): Flow<Envelope>
}

val gson: Gson = GsonBuilder().create()

/** 오늘 날짜(병원 시간대). 서버 초안 목록의 date 형식 */
fun todaySeoul(): String = LocalDate.now(ZoneId.of("Asia/Seoul")).toString()

// 서버 방문 응답. 방문 저장은 서버에서 아직 예시 응답이라 환자가 비어 올 수 있다
private class VisitStartBody(val visitId: String, val patientId: String?)
private class VisitEndBody(val endedAt: String)   // 서버는 종료 시각만 받는다

/**
 * 실서버. baseUrl 예: https://server.example.com
 * @param extraPatientIds 장치 목록에 환자 연결이 없어도 상세를 받아 올 환자 ID(명단 API가 생기기 전 임시, Settings.patientIds)
 */
class RemoteApi(private val baseUrl: String, private val token: String?, private val extraPatientIds: List<String> = emptyList()) : NightingaleApi {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()
    /** 서버 STT 는 30분 녹음에 수십 초 걸린다. 서버 제한시간(120s)보다 조금 길게 */
    private val sttClient = client.newBuilder().readTimeout(150, TimeUnit.SECONDS).build()
    private val json = "application/json; charset=utf-8".toMediaType()

    private fun req(path: String): Request.Builder {
        val b = Request.Builder().url(baseUrl.trimEnd('/') + path)
        if (!token.isNullOrBlank()) b.header("Authorization", "Bearer $token")
        return b
    }

    private suspend inline fun <reified T> call(request: Request, http: OkHttpClient = client): T = withContext(Dispatchers.IO) {
        val res: Response = try {
            http.newCall(request).execute()
        } catch (e: Exception) {
            throw ApiException(-1, "연결 실패: ${e.message}")
        }
        res.use {
            val body = it.body?.string().orEmpty()
            if (!it.isSuccessful) {
                val problem = parseApiProblem(it.code, body)
                throw ApiException(it.code, problem.errorCode, problem.message)
            }
            when (T::class) {
                Unit::class -> Unit as T
                String::class -> body as T          // 배열 응답은 호출한 쪽이 직접 변환한다(getList)
                else -> gson.fromJson(body, T::class.java)
            }
        }
    }

    private suspend inline fun <reified T> get(path: String): T = call(req(path).get().build())
    private suspend inline fun <reified T> post(path: String, body: Any?): T =
        call(req(path).post(gson.toJson(body ?: emptyMap<String, Any>()).toRequestBody(json)).build())
    private suspend inline fun <reified T> patch(path: String, body: Any): T =
        call(req(path).patch(gson.toJson(body).toRequestBody(json)).build())
    private suspend inline fun <reified T> getList(path: String): List<T> =
        withContext(Dispatchers.IO) {
            val text: String = call(req(path).get().build())
            gson.fromJson(text, com.google.gson.reflect.TypeToken.getParameterized(List::class.java, T::class.java).type)
        }

    override suspend fun login(req: LoginRequest): LoginResponse = post("/api/auth/login", req)

    /**
     * 병동 환자 명단 API(POS-06)가 아직 없어 장치 목록(태그–환자 연결 포함)으로 환자를 찾고 한 명씩 상세를 받는다.
     * 도면은 서버에 없으므로 null(앱 내장 map_ward.json 사용). 위치·열린 경보는 WebSocket으로 받는다.
     */
    override suspend fun snapshot(wardId: String): WardSnapshot {
        val devices: List<DeviceDto> = try { getList("/api/wards/$wardId/devices") } catch (e: ApiException) { emptyList() }
        val tags = devices.filter { it.kind == "patient_tag" }
        val ids = (tags.mapNotNull { it.emrPatientId } + extraPatientIds).distinct()
        val patients = ids.mapNotNull { pid ->
            val p: PatientDetailDto = try { get("/api/patients/$pid") } catch (e: ApiException) { return@mapNotNull null }
            if (p.status != null && p.status != "ADMITTED") return@mapNotNull null   // 퇴원 환자 제외
            val tagCode = tags.firstOrNull { it.emrPatientId == pid }?.deviceId ?: p.tagId
            val tag = tags.firstOrNull { it.deviceId == tagCode }
            Patient(
                emrPatientId = p.emrPatientId, name = p.name, zoneId = null,
                roomLabel = p.roomName ?: "", bedLabel = p.bedNo?.let { "${it}번 침상" } ?: "",
                fallHighRisk = p.fallHighRisk, tagId = tagCode, tagUwbAddress = tag?.uwbAddress,
            )
        }
        return WardSnapshot(
            wardId = wardId, wardName = wardId, seq = 0, layout = null,
            patients = patients,
            devices = devices.map { DeviceStatus(it.deviceId, it.kind, it.deviceId, it.online, it.battery, it.lastSeenAt) },
        )
    }

    override suspend fun pending(wardId: String): PendingList = get("/api/wards/$wardId/pending")   // S15P31C101-593

    override suspend fun draft(draftId: String): Draft = get<DraftReviewDto>("/api/drafts/$draftId").toDraft()

    override suspend fun updateDraft(draftId: String, body: DraftUpdate): Draft {
        val fields = listOf(
            DraftFieldValue("focus", body.focus), DraftFieldValue("data", body.data),
            DraftFieldValue("action", body.action), DraftFieldValue("response", body.response),
        )
        patch<DraftUpdateResponse>("/api/drafts/$draftId/fields", DraftFieldsUpdateRequest(body.version, fields))
        return draft(draftId)
    }

    override suspend fun confirmDraft(draftId: String, body: DraftConfirm): Draft =
        throw ApiException(501, "서버에 초안 확정 API가 아직 없습니다. 확정은 대시보드(웹)에서 합니다")

    override suspend fun startVisit(body: VisitStartRequest): Visit {
        val r = post<VisitStartBody>("/api/visits", body)
        return Visit(r.visitId, r.patientId.orEmpty(), "", body.startedAt, null, "uwb")
    }
    override suspend fun endVisit(visitId: String, body: VisitEndRequest): Visit {
        post<Unit>("/api/visits/$visitId/end", VisitEndBody(body.endedAt))
        return Visit(visitId, "", "", "", body.endedAt, "uwb")
    }
    override suspend fun createAudioUpload(body: AudioUploadCreateRequest): AudioUploadCreateResponse = post("/api/audio-assets", body)
    override suspend fun uploadAudio(url: String, headers: Map<String, String>, file: File) {
        val b = Request.Builder().url(url).put(file.asRequestBody(null)) // Content-Type 은 서명된 헤더를 그대로 쓴다
        headers.forEach { (k, v) -> b.header(k, v) }
        call<Unit>(b.build())
    }
    override suspend fun completeAudioUpload(audioAssetId: String, body: AudioUploadCompleteRequest): AudioAssetResponse =
        post("/api/audio-assets/$audioAssetId/complete", body)
    override suspend fun transcribeAudio(audioAssetId: String): TranscriptionResponse =
        call(req("/api/audio-assets/$audioAssetId/transcription").post("{}".toRequestBody(json)).build(), sttClient)
    override suspend fun submitServerCapture(body: String): ServerCaptureJob =
        call(req("/api/captures/server-jobs").post(body.toRequestBody(json)).build())
    override suspend fun serverCaptureJob(jobId: String): ServerCaptureJob = get("/api/captures/server-jobs/$jobId")
    override suspend fun submitCapture(body: String): CaptureCreateResponse =
        call(req("/api/captures").post(body.toRequestBody(json)).build())
    override suspend fun captureDraft(captureId: String): String? =
        get<CaptureDraftResponse>("/api/captures/$captureId/draft").draftId
    override suspend fun confirmAlert(alertId: String, result: String): AlertConfirmResponse =
        post("/api/alerts/$alertId/confirm", AlertConfirmRequest(result))
    override suspend fun alerts(): List<SafetyEvent> =
        get<AlertPageDto>("/api/alerts?page=0&size=100").items.map { it.toEvent() }

    override suspend fun todayVisits(emrPatientId: String): List<Visit> = emptyList()   // 서버에 방문 조회 API 없음(424)
    override suspend fun todayDrafts(emrPatientId: String): List<Draft> =
        getList<DraftSummaryDto>("/api/drafts?emrPatientId=$emrPatientId&date=${todaySeoul()}").map { it.toDraft(emrPatientId) }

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
                val code = response?.code ?: -1
                val why = when (code) {
                    401 -> "토큰 없음·만료 (다시 로그인)"
                    403 -> "다른 병동의 토큰"
                    else -> t.message
                }
                close(ApiException(code, "WebSocket 실패: $why"))
            }
        })
        awaitClose { socket.close(1000, "bye") }
    }
}

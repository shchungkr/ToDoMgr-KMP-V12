package com.done.app.data

import com.done.app.model.DDayModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.FormBody
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.InetAddress
import java.net.ServerSocket
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.prefs.Preferences
import java.util.concurrent.TimeUnit

/**
 * 구글 캘린더 연동 (데스크탑 앱용 OAuth + Calendar API v3)
 *
 * - 인증: 데스크탑 앱 OAuth 클라이언트 + PKCE + 로컬 루프백(127.0.0.1:임의포트)
 * - 범위: calendar.events (일정 읽기/쓰기만)
 * - 저장: Java Preferences (com/done/todomgr/gcal) — 클라이언트 ID/비밀, 캘린더 ID, 리프레시 토큰
 * - 일정 ID는 DDayModel.googleEventId 에 저장되어 Dropbox JSON으로 기기 간 공유됨
 */
class GoogleCalendarService {

    companion object {
        /** 구글 콘솔에서 만든 "ToDoMgr Desktop" 클라이언트 ID (비밀 아님) */
        const val DEFAULT_CLIENT_ID =
            "136829820393-342r3kf7h2lpe6s480qj6hufceqni1dj.apps.googleusercontent.com"
        /** 예전 기본 클라이언트 ID: 설정에 이 값이 저장돼 있으면 새 기본값으로 대체한다 */
        private const val OLD_CLIENT_ID =
            "136829820393-4bga7vir6eba3tq5rn94agvtmal59utp.apps.googleusercontent.com"
        private const val SCOPE = "https://www.googleapis.com/auth/calendar.events"
        private const val AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
        private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
        private const val API_BASE = "https://www.googleapis.com/calendar/v3/calendars"
    }

    private val prefs = Preferences.userRoot().node("com/done/todomgr/gcal")
    private val http = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()
    private val jsonType = "application/json; charset=utf-8".toMediaType()

    @Volatile private var accessToken: String? = null
    @Volatile private var accessExpiresAt: Long = 0L

    /** 사용 중 리프레시 토큰이 거부되면 true (UI 가 "다시 연결" 창을 띄우는 신호). 연결 성공 시 false */
    private val _expired = kotlinx.coroutines.flow.MutableStateFlow(false)
    val expired: kotlinx.coroutines.flow.StateFlow<Boolean> = _expired
    fun dismissExpired() { _expired.value = false }

    // ── 설정 ───────────────────────────────────────────────
    var clientId: String
        get() = prefs.get("client_id", DEFAULT_CLIENT_ID).let { if (it.isBlank() || it == OLD_CLIENT_ID) DEFAULT_CLIENT_ID else it }
        set(v) { prefs.put("client_id", v.trim()) }
    var clientSecret: String
        get() = prefs.get("client_secret", "")
        set(v) { prefs.put("client_secret", v.trim()) }
    var calendarId: String
        get() = prefs.get("calendar_id", "primary").ifBlank { "primary" }
        set(v) { prefs.put("calendar_id", v.trim().ifBlank { "primary" }) }
    private var refreshToken: String
        get() = prefs.get("refresh_token", "")
        set(v) { if (v.isEmpty()) prefs.remove("refresh_token") else prefs.put("refresh_token", v) }

    val isConfigured: Boolean get() = clientId.isNotBlank() && clientSecret.isNotBlank()
    val isConnected: Boolean get() = refreshToken.isNotBlank()

    /**
     * 앱 시작 시 호출: 저장된 연결이 만료됐는지 확인한다.
     * 리프레시 토큰이 거부(invalid_grant)되면 true. 네트워크 오류 등 판단할 수 없으면 false.
     */
    suspend fun isExpired(): Boolean = withContext(Dispatchers.IO) {
        if (!isConnected) return@withContext false
        try { token(); false } catch (_: Exception) { !isConnected }   // invalid_grant 이면 token() 이 토큰을 지움
    }

    fun disconnect() {
        refreshToken = ""
        accessToken = null
        accessExpiresAt = 0L
    }

    // ── 로그인 (브라우저 → 로컬 루프백으로 code 수신) ─────────────
    /**
     * 브라우저로 구글 로그인 페이지를 열고, 승인 결과(code)를 받아 리프레시 토큰을 저장한다.
     * @param onUrl 브라우저를 열 수 없을 때를 대비해 인증 URL을 UI에 전달 (복사용)
     * @return 성공 시 null, 실패 시 사용자에게 보여줄 메시지
     */
    suspend fun connect(onUrl: (String) -> Unit = {}): String? = withContext(Dispatchers.IO) {
        if (!isConfigured) return@withContext "클라이언트 ID와 보안 비밀을 먼저 입력해주세요"
        val verifier = randomUrlSafe(64)
        val challenge = Base64.getUrlEncoder().withoutPadding()
            .encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII)))
        val state = randomUrlSafe(16)

        val server = try {
            ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        } catch (e: Exception) {
            return@withContext "로컬 포트를 열 수 없어요: ${e.message}"
        }
        server.use { ss ->
            val redirect = "http://127.0.0.1:${ss.localPort}"
            val url = AUTH_URL + "?" + listOf(
                "client_id" to clientId,
                "redirect_uri" to redirect,
                "response_type" to "code",
                "scope" to SCOPE,
                "code_challenge" to challenge,
                "code_challenge_method" to "S256",
                "access_type" to "offline",
                "prompt" to "consent",
                "state" to state
            ).joinToString("&") { (k, v) -> "$k=${enc(v)}" }
            onUrl(url)
            val opened = runCatching {
                if (java.awt.Desktop.isDesktopSupported() &&
                    java.awt.Desktop.getDesktop().isSupported(java.awt.Desktop.Action.BROWSE)) {
                    java.awt.Desktop.getDesktop().browse(URI(url)); true
                } else false
            }.getOrDefault(false)
            if (!opened) return@withContext "브라우저를 열 수 없어요. 표시된 주소를 복사해 직접 열어주세요"

            // 최대 3분 대기
            val params = withTimeoutOrNull(180_000L) {
                runCatching {
                    ss.soTimeout = 180_000
                    ss.accept().use { sock ->
                        val line = sock.getInputStream().bufferedReader(Charsets.UTF_8).readLine().orEmpty()
                        val query = line.substringAfter("?", "").substringBefore(" ")
                        val map = query.split("&").filter { it.contains("=") }.associate {
                            it.substringBefore("=") to URLDecoder.decode(it.substringAfter("="), "UTF-8")
                        }
                        val ok = map["code"] != null && map["state"] == state
                        val body = if (ok)
                            "<html><head><meta charset=\"utf-8\"></head><body style=\"font-family:sans-serif;text-align:center;margin-top:80px\">" +
                                "<h2>ToDoMgr 구글 캘린더 연결 완료</h2><p>이 창은 닫아도 됩니다.</p></body></html>"
                        else
                            "<html><head><meta charset=\"utf-8\"></head><body style=\"font-family:sans-serif;text-align:center;margin-top:80px\">" +
                                "<h2>연결에 실패했어요</h2><p>앱으로 돌아가 다시 시도해주세요.</p></body></html>"
                        val bytes = body.toByteArray(Charsets.UTF_8)
                        sock.getOutputStream().apply {
                            write(("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\n" +
                                "Content-Length: ${bytes.size}\r\nConnection: close\r\n\r\n").toByteArray())
                            write(bytes); flush()
                        }
                        map
                    }
                }.getOrNull()
            } ?: return@withContext "로그인 시간이 초과됐어요. 다시 시도해주세요"

            val err = params["error"]
            if (err != null) {
                return@withContext if (err == "access_denied")
                    "접근이 거부됐어요. 구글 콘솔 '대상'의 테스트 사용자에 본인 계정이 있는지 확인해주세요"
                else "구글 로그인 오류: $err"
            }
            val code = params["code"]
            if (code == null || params["state"] != state) return@withContext "로그인 응답이 올바르지 않아요"

            val form = FormBody.Builder()
                .add("code", code).add("client_id", clientId).add("client_secret", clientSecret)
                .add("redirect_uri", redirect).add("grant_type", "authorization_code")
                .add("code_verifier", verifier).build()
            val resp = runCatching { http.newCall(Request.Builder().url(TOKEN_URL).post(form).build()).execute() }
                .getOrElse { return@withContext "네트워크 오류: ${it.message}" }
            resp.use { r ->
                val text = r.body?.string().orEmpty()
                val o = runCatching { JSONObject(text) }.getOrNull() ?: JSONObject()
                if (!r.isSuccessful) return@withContext "토큰 발급 실패: ${o.optString("error_description", o.optString("error", "HTTP ${r.code}"))}"
                val rt = o.optString("refresh_token", "")
                if (rt.isBlank()) return@withContext "리프레시 토큰을 받지 못했어요. 구글 계정의 앱 접근 권한을 삭제한 뒤 다시 연결해주세요"
                refreshToken = rt
                _expired.value = false
                accessToken = o.optString("access_token", "").ifBlank { null }
                accessExpiresAt = System.currentTimeMillis() + o.optLong("expires_in", 3600L) * 1000L
            }
            null
        }
    }

    // ── 일정 추가/수정/삭제 ──────────────────────────────────
    /**
     * 일정을 구글 캘린더에 저장한다. ev.googleEventId 가 있으면 수정, 없으면 추가.
     * @return 성공 시 구글 일정 ID
     */
    suspend fun upsertEvent(ev: DDayModel): Result<String> = withContext(Dispatchers.IO) {
        runCatching {
            val body = buildEventBody(ev) ?: error("시작일이 있어야 캘린더에 넣을 수 있어요")
            val token = token()
            val existing = ev.googleEventId
            if (!existing.isNullOrBlank()) {
                val r = call("PATCH", "$base/${enc(existing)}", token, body)
                if (r.first in 200..299) return@runCatching JSONObject(r.second).getString("id")
                // 캘린더에서 이미 지워진 일정이면 새로 만든다
                if (r.first != 404 && r.first != 410) error(apiError(r))
            }
            val r = call("POST", base, token, body)
            if (r.first !in 200..299) error(apiError(r))
            JSONObject(r.second).getString("id")
        }
    }

    suspend fun deleteEvent(eventId: String): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            val r = call("DELETE", "$base/${enc(eventId)}", token(), null)
            if (r.first !in 200..299 && r.first != 404 && r.first != 410) error(apiError(r))
        }
    }

    private val base: String get() = "$API_BASE/${enc(calendarId)}/events"

    // ── 할일·체크리스트 표시 (앱 → 구글 한 방향) ─────────────────
    /** 고정 일정 ID: 구글 규칙(a~v, 0~9)에 맞게 "tdm" + t(할일)/c(체크리스트) + 앱 id (안드로이드와 같음) */
    fun mirrorId(kind: Char, id: Long) = "tdm$kind$id"
    /** 할일·체크리스트에서 올린 일정인지 (가져오기에서 건너뜀) */
    fun isMirrorId(gid: String?) = gid?.startsWith("tdm") == true

    /**
     * 할일·체크리스트 → 구글 일정 본문. 마감일이 없으면 null.
     * 시간이 있으면 그 시각 30분짜리, 없으면 종일. 시작일~마감일 기간이면 항상 기간(종일) + 시간은 제목에 "(~12/17 08:00)".
     * 제목 앞에 ☐(미완료)/☑(완료) — 완료해도 지우지 않고 ☑ 로 남김
     */
    fun mirrorBody(title: String, done: Boolean, note: String, startDate: String?, dueDate: String?, dueTime: String?): JSONObject? {
        val due = dueDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() } ?: return null
        val start = startDate?.let { runCatching { LocalDate.parse(it) }.getOrNull() }?.takeIf { !it.isAfter(due) } ?: due
        val startObj = JSONObject(); val endObj = JSONObject()
        val tm = dueTime?.takeIf { it.isNotBlank() }?.let { runCatching { java.time.LocalTime.parse(it) }.getOrNull() }
        val dFmt = java.time.format.DateTimeFormatter.ISO_LOCAL_DATE
        val iso = java.time.format.DateTimeFormatter.ISO_LOCAL_DATE_TIME
        // 시작일~마감일 기간이면 시간이 있어도 기간(종일)으로 올리고, 마감 날짜·시각은 제목에 "(~12/17 08:00)"
        val isRange = start.isBefore(due)
        val suffix = if (isRange && tm != null) " (~${due.monthValue}/${due.dayOfMonth} %02d:%02d)".format(tm.hour, tm.minute) else ""
        if (tm == null || isRange) {
            startObj.put("date", start.format(dFmt))
            endObj.put("date", due.plusDays(1).format(dFmt))
        } else {
            val s = java.time.LocalDateTime.of(due, tm); val zone = ZoneId.systemDefault().id
            startObj.put("dateTime", s.format(iso)).put("timeZone", zone)
            endObj.put("dateTime", s.plusMinutes(30).format(iso)).put("timeZone", zone)
        }
        return JSONObject().apply {
            put("summary", (if (done) "☑ " else "☐ ") + title + suffix)
            put("description", note)
            put("start", startObj); put("end", endObj)
            put("transparency", "transparent")   // 할일은 "바쁨"으로 잡지 않음
            // 구글 캘린더 알림은 끔 — 알림은 앱이 맡음 (완료 여부·30분 후 다시·지연 알림)
            put("reminders", JSONObject().put("useDefault", false).put("overrides", org.json.JSONArray()))
        }
    }

    /** 고정 ID 로 올림: 있으면 덮어쓰고, 지워진 적 있으면 되살리고, 없으면 새로 만듦 */
    suspend fun putMirror(eventId: String, body: JSONObject): Result<Unit> = withContext(Dispatchers.IO) {
        runCatching {
            body.put("id", eventId); body.put("status", "confirmed")
            val token = token()
            var r = call("PUT", "$base/${enc(eventId)}", token, body)
            if (r.first == 404) r = call("POST", base, token, body)
            if (r.first !in 200..299) error(apiError(r))
        }
    }

    // ── 일정 읽어오기 ──────────────────────────────────────
    /** 구글 캘린더 일정 1건 (앱 일정 형식으로 변환한 값). endDate는 마지막 날(포함) */
    data class GEvent(
        val id: String, val title: String, val note: String?,
        val startDate: String, val startTime: String?,
        val endDate: String, val endTime: String?,
        val timeZone: String? = null      // 시간 지정 일정의 시간대 (IANA)
    )

    /**
     * [from]~[toInclusive] 기간에 걸치는 일정 목록 (반복 일정은 날짜별로 펼쳐서, 취소된 일정 제외)
     */
    suspend fun listEvents(from: LocalDate, toInclusive: LocalDate): Result<List<GEvent>> = withContext(Dispatchers.IO) {
        runCatching {
            val zone = ZoneId.systemDefault()
            // RFC3339 (초까지 포함 필수): toString()은 자정이면 초를 생략해서 400 Bad Request가 났음
            val rfc = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX")
            val tMin = from.atStartOfDay(zone).format(rfc)
            val tMax = toInclusive.plusDays(1).atStartOfDay(zone).format(rfc)
            val token = token()
            val out = mutableListOf<GEvent>()
            var pageToken: String? = null
            var guard = 0
            do {
                val url = "$base?singleEvents=true&orderBy=startTime&maxResults=250" +
                    "&timeMin=${enc(tMin)}&timeMax=${enc(tMax)}" +
                    (pageToken?.let { "&pageToken=${enc(it)}" } ?: "")
                val r = call("GET", url, token, null)
                if (r.first !in 200..299) error(apiError(r))
                val o = JSONObject(r.second)
                val items = o.optJSONArray("items")
                if (items != null) for (i in 0 until items.length()) {
                    parseEvent(items.getJSONObject(i), zone)?.let { out.add(it) }
                }
                pageToken = o.optString("nextPageToken", "").takeIf { it.isNotBlank() }
            } while (pageToken != null && ++guard < 20)
            out
        }
    }

    private fun parseEvent(e: JSONObject, zone: ZoneId): GEvent? {
        if (e.optString("status") == "cancelled") return null
        val id = e.optString("id").takeIf { it.isNotBlank() } ?: return null
        val s = e.optJSONObject("start") ?: return null
        val en = e.optJSONObject("end")
        val hm = DateTimeFormatter.ofPattern("HH:mm")
        val title = e.optString("summary", "").ifBlank { "(제목 없음)" }
        val note = e.optString("description", "").takeIf { it.isNotBlank() }
        val sDate = s.optString("date", "")
        return if (sDate.isNotBlank()) {
            // 종일 일정: end.date 는 다음날(미포함)
            val eDate = en?.optString("date", "")?.takeIf { it.isNotBlank() }
                ?.let { LocalDate.parse(it).minusDays(1) } ?: LocalDate.parse(sDate)
            val last = if (eDate.isBefore(LocalDate.parse(sDate))) LocalDate.parse(sDate) else eDate
            GEvent(id, title, note, sDate, null, last.toString(), null)
        } else {
            // 일정 자체의 시간대(start.timeZone)가 있으면 그 시간대의 시각으로, 없으면 기기 시간대로
            val evZone = s.optString("timeZone", "").takeIf { it.isNotBlank() }
                ?.let { runCatching { ZoneId.of(it) }.getOrNull() } ?: zone
            val sdt = java.time.OffsetDateTime.parse(s.optString("dateTime")).atZoneSameInstant(evZone).toLocalDateTime()
            val edt = en?.optString("dateTime", "")?.takeIf { it.isNotBlank() }
                ?.let { java.time.OffsetDateTime.parse(it).atZoneSameInstant(evZone).toLocalDateTime() } ?: sdt.plusHours(1)
            GEvent(id, title, note, sdt.toLocalDate().toString(), sdt.format(hm),
                edt.toLocalDate().toString(), edt.format(hm), evZone.id)
        }
    }

    /** 시작시간이 없으면 종일(end.date = 마지막날+1). 있으면 시간 일정, 종료가 없거나 시작 이전이면 +1시간 */
    private fun buildEventBody(e: DDayModel): JSONObject? {
        val startDateStr = e.startDate?.takeIf { it.isNotBlank() } ?: e.dday
        if (startDateStr.isBlank()) return null
        val zone = runCatching { ZoneId.of(e.zoneId) }.getOrDefault(ZoneId.systemDefault())   // 일정 시간대 기준으로 등록
        val dFmt = DateTimeFormatter.ISO_LOCAL_DATE
        val iso = DateTimeFormatter.ISO_LOCAL_DATE_TIME
        val sd = LocalDate.parse(startDateStr)
        val ed = LocalDate.parse(e.dday).let { if (it.isBefore(sd)) sd else it }
        val startObj = JSONObject(); val endObj = JSONObject()
        val st = e.startTime?.takeIf { it.isNotBlank() }?.let { LocalTime.parse(it) }
        if (st == null) {
            startObj.put("date", sd.format(dFmt)).put("dateTime", JSONObject.NULL).put("timeZone", JSONObject.NULL)
            endObj.put("date", ed.plusDays(1).format(dFmt)).put("dateTime", JSONObject.NULL).put("timeZone", JSONObject.NULL)
        } else {
            val s = LocalDateTime.of(sd, st)
            val et = e.endTime?.takeIf { it.isNotBlank() }?.let { LocalTime.parse(it) }
            var en = LocalDateTime.of(ed, et ?: st)
            if (et == null || !en.isAfter(s)) en = s.plusHours(1)
            val fixed = com.done.app.util.EventZones.fixedOffset(e.zoneId)
            if (fixed != null) {
                // 30·45분 단위 고정 오프셋: 시간대 이름 없이 시각에 오프셋을 붙여 보냄
                val ofs = DateTimeFormatter.ISO_OFFSET_DATE_TIME
                startObj.put("dateTime", s.atOffset(fixed).format(ofs)).put("timeZone", JSONObject.NULL).put("date", JSONObject.NULL)
                endObj.put("dateTime", en.atOffset(fixed).format(ofs)).put("timeZone", JSONObject.NULL).put("date", JSONObject.NULL)
            } else {
            startObj.put("dateTime", s.format(iso)).put("timeZone", zone.id).put("date", JSONObject.NULL)
            endObj.put("dateTime", en.format(iso)).put("timeZone", zone.id).put("date", JSONObject.NULL)
            }
        }
        return JSONObject().apply {
            put("summary", e.title); put("description", e.note)
            put("start", startObj); put("end", endObj)
        }
    }

    // ── HTTP 공통 ──────────────────────────────────────────
    private fun call(method: String, url: String, token: String, body: JSONObject?): Pair<Int, String> {
        val rb = body?.toString()?.toRequestBody(jsonType)
        val req = Request.Builder().url(url).header("Authorization", "Bearer $token")
            .method(method, rb ?: if (method == "POST" || method == "PATCH") "".toRequestBody(jsonType) else null)
            .build()
        http.newCall(req).execute().use { r -> return r.code to (r.body?.string().orEmpty()) }
    }

    private fun apiError(r: Pair<Int, String>): String {
        val msg = runCatching { JSONObject(r.second).getJSONObject("error").optString("message") }.getOrDefault("")
        return when (r.first) {
            401 -> "구글 인증이 만료됐어요. 설정에서 다시 연결해주세요"
            403 -> "캘린더 접근 권한이 없어요${if (msg.isNotBlank()) " ($msg)" else ""}"
            404 -> "캘린더를 찾을 수 없어요. 설정의 캘린더 ID를 확인해주세요"
            else -> "구글 캘린더 오류 ${r.first}${if (msg.isNotBlank()) ": $msg" else ""}"
        }
    }

    /** 유효한 액세스 토큰 (필요하면 리프레시) */
    private fun token(): String {
        val cur = accessToken
        if (cur != null && System.currentTimeMillis() < accessExpiresAt - 60_000L) return cur
        if (refreshToken.isBlank()) error("구글 계정이 연결되지 않았어요. 설정에서 연결해주세요")
        val form = FormBody.Builder()
            .add("client_id", clientId).add("client_secret", clientSecret)
            .add("refresh_token", refreshToken).add("grant_type", "refresh_token").build()
        http.newCall(Request.Builder().url(TOKEN_URL).post(form).build()).execute().use { r ->
            val o = runCatching { JSONObject(r.body?.string().orEmpty()) }.getOrNull() ?: JSONObject()
            if (!r.isSuccessful) {
                if (o.optString("error") == "invalid_grant" || o.optString("error") == "unauthorized_client") {
                    // 테스트 상태 앱은 리프레시 토큰이 7일 후 만료됨 (클라이언트 ID 가 바뀐 경우도 동일)
                    refreshToken = ""; accessToken = null
                    _expired.value = true
                    error("구글 로그인이 만료됐어요. 설정에서 다시 연결해주세요")
                }
                error("토큰 갱신 실패: ${o.optString("error_description", o.optString("error", "HTTP ${r.code}"))}")
            }
            val t = o.getString("access_token")
            accessToken = t
            accessExpiresAt = System.currentTimeMillis() + o.optLong("expires_in", 3600L) * 1000L
            return t
        }
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")
    private fun randomUrlSafe(bytes: Int): String {
        val b = ByteArray(bytes); SecureRandom().nextBytes(b)
        return Base64.getUrlEncoder().withoutPadding().encodeToString(b)
    }
}

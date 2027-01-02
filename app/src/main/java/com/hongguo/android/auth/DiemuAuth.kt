// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android.auth

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.hongguo.android.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.net.URI
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/*
 * 下一包（叠幕独立账号）：Supabase Auth REST + PKCE + Custom Tabs（零重型 SDK）。
 *  - 支持 Google / GitHub OAuth（打开 {SUPABASE_URL}/auth/v1/authorize?provider=...&redirect_to=diemu://auth/callback&code_challenge=...），
 *    以及邮箱 + 密码 登录 / 注册（POST /auth/v1/token?grant_type=password 与 POST /auth/v1/signup）；
 *  - PKCE：code_verifier（43 位 base64url 随机串）+ S256 code_challenge；state 随机并校验；
 *  - session token 用 Android Keystore AES/GCM 加密后存本地 SharedPreferences，过期前自动用 refresh_token 刷新；
 *  - SUPABASE_URL / SUPABASE_ANON_KEY 只从 local.properties 注入 BuildConfig；未配置时 UI 友好提示、按钮不崩。
 * 纯函数（PKCE、回调地址校验、会话 JSON 解析）便于单测，见 DiemuAuthTest。
 */

// ---------------- PKCE / 回调校验 ----------------

data class PkcePair(val verifier: String, val challenge: String, val state: String)

object DiemuPkce {
    const val REDIRECT_URI = "diemu://auth/callback"
    private const val VERIFIER_BYTES = 32

    private fun b64Url(bytes: ByteArray): String = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes)

    /** code_verifier：32 字节随机数 → 43 位 base64url（RFC 7636 要求 43–128 位、[A-Za-z0-9-._~]）。 */
    fun generateVerifier(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(VERIFIER_BYTES)
        random.nextBytes(bytes)
        return b64Url(bytes)
    }

    /** code_challenge = BASE64URL(SHA-256(ASCII(code_verifier)))，无填充（S256）。纯函数。 */
    fun challengeS256(verifier: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        return b64Url(digest)
    }

    fun generateState(random: SecureRandom = SecureRandom()): String {
        val bytes = ByteArray(16)
        random.nextBytes(bytes)
        return b64Url(bytes)
    }

    fun newPair(random: SecureRandom = SecureRandom()): PkcePair {
        val verifier = generateVerifier(random)
        return PkcePair(verifier, challengeS256(verifier), generateState(random))
    }

    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8")

    /** Supabase authorize 地址：{SUPABASE_URL}/auth/v1/authorize?provider=...&redirect_to=diemu://auth/callback&code_challenge=...&code_challenge_method=s256。纯函数。 */
    fun authorizeUrl(supabaseUrl: String, provider: String, codeChallenge: String, state: String = "", redirectTo: String = REDIRECT_URI): String {
        val base = supabaseUrl.trim().trimEnd('/')
        val sb = StringBuilder("$base/auth/v1/authorize?provider=${enc(provider.trim())}")
            .append("&redirect_to=${enc(redirectTo)}")
            .append("&code_challenge=${enc(codeChallenge)}")
            .append("&code_challenge_method=s256")
        if (state.isNotBlank()) sb.append("&state=${enc(state)}")
        return sb.toString()
    }
}

/** 深链回调解析结果。 */
data class AuthCallback(
    val code: String? = null,
    val error: String? = null,
    val errorDescription: String? = null,
    val state: String? = null,
)

/**
 * 校验并解析 `diemu://auth/callback?...`：
 *  - 只接受 scheme=diemu、host=auth、path=/callback（其他地址一律拒绝，防开放重定向 / 误接外部链接）；
 *  - `error` / `error_description` → 失败；没有 `code` → 失败；
 *  - 给了 expectedState 且回调里带了 state，则必须一致。纯函数（用 java.net.URI，JVM 单测可用）。
 */
fun parseAuthCallback(rawUri: String, expectedState: String? = null): Result<AuthCallback> = runCatching {
    val uri = try { URI(rawUri.trim()) } catch (e: Exception) { throw IllegalArgumentException("不是叠幕登录回调地址") }
    val scheme = uri.scheme.orEmpty().lowercase()
    val host = uri.host.orEmpty().lowercase()
    val path = uri.path.orEmpty()
    if (scheme != "diemu" || host != "auth" || path != "/callback") throw IllegalArgumentException("不是叠幕登录回调地址")
    val params = HashMap<String, String>()
    uri.rawQuery.orEmpty().split('&').filter { it.isNotBlank() }.forEach { part ->
        val idx = part.indexOf('=')
        val k = if (idx >= 0) part.substring(0, idx) else part
        val v = if (idx >= 0) part.substring(idx + 1) else ""
        params[URLDecoder.decode(k, "UTF-8")] = URLDecoder.decode(v, "UTF-8")
    }
    val error = params["error"]?.takeIf { it.isNotBlank() }
    val errorDescription = params["error_description"]?.takeIf { it.isNotBlank() }
    if (error != null) throw IllegalArgumentException("登录失败：${errorDescription ?: error}")
    val code = params["code"]?.trim().orEmpty()
    if (code.isEmpty()) throw IllegalArgumentException("登录回调里没有授权码（code）")
    val state = params["state"]?.trim()?.takeIf { it.isNotEmpty() }
    if (expectedState != null && expectedState.isNotBlank() && state != null && state != expectedState) {
        throw IllegalArgumentException("登录校验失败（state 不匹配），请重新发起登录")
    }
    AuthCallback(code = code, error = error, errorDescription = errorDescription, state = state)
}

// ---------------- 会话 / 加密存储 ----------------

data class DiemuSession(
    val accessToken: String,
    val refreshToken: String = "",
    val expiresAt: Long = 0L,
    val userId: String = "",
    val email: String = "",
    val nickname: String = "",
    val provider: String = "",
    /** 头像地址：Google OAuth 常见 `picture`，GitHub 常见 `avatar_url`；没有时为空串。 */
    val avatarUrl: String = "",
) {
    val displayName: String get() = nickname.ifBlank { email.substringBefore('@') }.ifBlank { "叠幕用户" }

    fun toJson(): JSONObject = JSONObject()
        .put("access_token", accessToken)
        .put("refresh_token", refreshToken)
        .put("expires_at", expiresAt)
        .put("user_id", userId)
        .put("email", email)
        .put("nickname", nickname)
        .put("provider", provider)
        .put("avatar_url", avatarUrl)

    companion object {
        fun fromJson(o: JSONObject): DiemuSession? {
            val access = o.optString("access_token").trim()
            if (access.isEmpty()) return null
            return DiemuSession(
                accessToken = access,
                refreshToken = o.optString("refresh_token").trim(),
                expiresAt = o.optLong("expires_at", 0L),
                userId = o.optString("user_id").trim(),
                email = o.optString("email").trim(),
                nickname = o.optString("nickname").trim(),
                provider = o.optString("provider").trim(),
                // 旧版保存的会话没有该字段：optString 缺省为空串，不崩。
                avatarUrl = o.optString("avatar_url").trim(),
            )
        }
    }
}

/**
 * 从 Supabase 用户对象（`user` 或 `/auth/v1/user` 响应）的 `user_metadata` 里取头像地址：
 * 优先 `avatar_url`（GitHub / Supabase 通用），其次 `picture`（Google OAuth），再次顶层 `avatar_url`。
 */
fun parseAvatarUrl(user: JSONObject?): String {
    if (user == null) return ""
    val meta = user.optJSONObject("user_metadata")
    val candidates = listOf(
        meta?.optString("avatar_url").orEmpty(),
        meta?.optString("picture").orEmpty(),
        user.optString("avatar_url").orEmpty(),
        user.optString("picture").orEmpty(),
    )
    return candidates.firstOrNull { it.trim().isNotEmpty() }?.trim().orEmpty()
}

/** 解析 Supabase token 响应的 JSON（password / pkce / refresh 共用）。纯函数。 */
fun parseSessionResponse(text: String, now: Long, provider: String = ""): DiemuSession? {
    val o = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return null
    val access = o.optString("access_token").trim()
    if (access.isEmpty()) return null
    val expiresIn = o.optLong("expires_in", 3600L).coerceAtLeast(0L)
    val expiresAt = o.optLong("expires_at", 0L).takeIf { it > 0L } ?: (now + expiresIn * 1000L)
    val user = o.optJSONObject("user")
    val meta = user?.optJSONObject("user_metadata")
    val email = user?.optString("email").orEmpty().trim()
    val nickname = listOf(
        meta?.optString("full_name").orEmpty(), meta?.optString("name").orEmpty(),
        meta?.optString("preferred_username").orEmpty(), meta?.optString("user_name").orEmpty(),
    ).map { it.trim() }.firstOrNull { it.isNotEmpty() } ?: email.substringBefore('@')
    return DiemuSession(
        accessToken = access,
        refreshToken = o.optString("refresh_token").trim(),
        expiresAt = expiresAt,
        userId = user?.optString("id").orEmpty().trim(),
        email = email,
        nickname = nickname,
        provider = provider,
        avatarUrl = parseAvatarUrl(user),
    )
}

/** session token 的加解密接口（真机用 Android Keystore AES/GCM；单测可注入内存实现）。 */
interface TokenCipher {
    fun encrypt(plain: String): String
    fun decrypt(encoded: String): String?
}

/** Android Keystore AES/GCM：密钥不出 Keystore，本地只存 IV + 密文（Base64）。 */
class AndroidKeystoreCipher : TokenCipher {
    private val alias = "diemu_auth_token_key"

    private fun key(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getKey(alias, null) as? SecretKey)?.let { return it }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    override fun encrypt(plain: String): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
        return Base64.getEncoder().encodeToString(iv + ciphertext)
    }

    override fun decrypt(encoded: String): String? = runCatching {
        val all = Base64.getDecoder().decode(encoded)
        if (all.size <= 12) return null
        val iv = all.copyOfRange(0, 12)
        val data = all.copyOfRange(12, all.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, iv))
        String(cipher.doFinal(data), Charsets.UTF_8)
    }.getOrNull()
}

/** 本地会话存储：session 与 PKCE 待办都加密后写 SharedPreferences。 */
class DiemuSessionStore(private val prefs: SharedPreferences, private val cipher: TokenCipher) {
    fun load(): DiemuSession? {
        val enc = prefs.getString(KEY_SESSION, null) ?: return null
        val plain = cipher.decrypt(enc) ?: return null
        val o = runCatching { JSONObject(plain) }.getOrNull() ?: return null
        return DiemuSession.fromJson(o)
    }

    fun save(session: DiemuSession) {
        val enc = runCatching { cipher.encrypt(session.toJson().toString()) }.getOrNull() ?: return
        prefs.edit().putString(KEY_SESSION, enc).apply()
    }

    fun clear() {
        prefs.edit().remove(KEY_SESSION).apply()
    }

    data class Pending(val provider: String, val verifier: String, val state: String)

    fun savePending(pending: Pending) {
        val plain = JSONObject().put("provider", pending.provider).put("verifier", pending.verifier).put("state", pending.state).toString()
        val enc = runCatching { cipher.encrypt(plain) }.getOrNull() ?: return
        prefs.edit().putString(KEY_PENDING, enc).apply()
    }

    fun takePending(): Pending? {
        val enc = prefs.getString(KEY_PENDING, null) ?: return null
        prefs.edit().remove(KEY_PENDING).apply()
        val plain = cipher.decrypt(enc) ?: return null
        val o = runCatching { JSONObject(plain) }.getOrNull() ?: return null
        val verifier = o.optString("verifier")
        if (verifier.isEmpty()) return null
        return Pending(o.optString("provider"), verifier, o.optString("state"))
    }

    fun clearPending() {
        prefs.edit().remove(KEY_PENDING).apply()
    }

    companion object {
        const val FILE = "diemu_auth"
        const val KEY_SESSION = "session"
        const val KEY_PENDING = "pending_oauth"
    }
}

// ---------------- Auth 客户端（Supabase REST） ----------------

data class DiemuAuthUiState(
    val configured: Boolean = false,
    val session: DiemuSession? = null,
    val loading: Boolean = false,
    val message: String? = null,
    val isError: Boolean = false,
    /** 正在等浏览器回调（Custom Tabs 已打开）。 */
    val awaitingBrowser: Boolean = false,
)

class DiemuAuthManager(
    private val baseUrl: String,
    private val anonKey: String,
    private val http: OkHttpClient,
    private val store: DiemuSessionStore?,
    private val now: () -> Long = { System.currentTimeMillis() },
) {
    val configured: Boolean get() = baseUrl.isNotBlank() && anonKey.isNotBlank()

    private val _state = MutableStateFlow(DiemuAuthUiState(configured = configured, session = store?.load()))
    val state: StateFlow<DiemuAuthUiState> = _state.asStateFlow()

    private fun api(pathAndQuery: String): String = baseUrl.trim().trimEnd('/') + pathAndQuery

    private fun update(block: (DiemuAuthUiState) -> DiemuAuthUiState) { _state.value = block(_state.value) }

    fun consumeMessage() { update { it.copy(message = null, isError = false) } }

    /** 页面层（如浏览器打不开、未配置时的提示）把提示写进同一状态，供界面展示。 */
    fun report(message: String, isError: Boolean = false) {
        update { it.copy(message = message, isError = isError, awaitingBrowser = false) }
    }

    private fun errorText(text: String, code: Int): String {
        val o = runCatching { JSONObject(text) }.getOrNull()
        val raw = listOf(
            o?.optString("error_description").orEmpty(), o?.optString("msg").orEmpty(),
            o?.optString("message").orEmpty(), o?.optString("error").orEmpty(), o?.optString("error_code").orEmpty(),
        ).map { it.trim() }.firstOrNull { it.isNotEmpty() }.orEmpty()
        return when {
            raw.contains("Invalid login credentials", true) -> "邮箱或密码不正确"
            raw.contains("Email not confirmed", true) -> "邮箱还没验证，请先查收验证邮件"
            raw.contains("User already registered", true) || raw.contains("already been registered", true) -> "这个邮箱已经注册过了，直接登录即可"
            raw.contains("Password should be", true) -> "密码太短（至少 6 位）"
            raw.contains("Unable to validate email", true) || raw.contains("invalid email", true) -> "邮箱格式不对"
            raw.contains("rate limit", true) || raw.contains("too many", true) -> "请求太频繁，稍后再试"
            raw.contains("provider is not enabled", true) -> "Supabase 后台还没启用这个登录方式"
            raw.isNotEmpty() -> raw.take(120)
            code == 401 -> "未授权（请检查 Supabase Anon Key）"
            else -> "请求失败（HTTP $code）"
        }
    }

    private fun postJson(pathAndQuery: String, body: JSONObject, bearer: String? = null): Pair<Int, String> {
        val token = bearer ?: anonKey
        val request = Request.Builder().url(api(pathAndQuery))
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $token")
            .header("Content-Type", "application/json")
            .post(body.toString().toRequestBody("application/json".toMediaType()))
            .build()
        http.newCall(request).execute().use { r -> return r.code to r.body?.string().orEmpty() }
    }

    private fun getJson(pathAndQuery: String, bearer: String): Pair<Int, String> {
        val request = Request.Builder().url(api(pathAndQuery))
            .header("apikey", anonKey)
            .header("Authorization", "Bearer $bearer")
            .get()
            .build()
        http.newCall(request).execute().use { r -> return r.code to r.body?.string().orEmpty() }
    }

    private fun finishSession(session: DiemuSession) {
        store?.save(session)
        update { it.copy(session = session, loading = false, awaitingBrowser = false) }
    }

    /** 生成 PKCE 并保存待办，返回要交给 Custom Tabs / 外部浏览器打开的 authorize 地址。 */
    fun beginOAuth(provider: String): String? {
        if (!configured) return null
        val pair = DiemuPkce.newPair()
        store?.savePending(DiemuSessionStore.Pending(provider.trim(), pair.verifier, pair.state))
        update { it.copy(message = null, isError = false, awaitingBrowser = true) }
        return DiemuPkce.authorizeUrl(baseUrl, provider, pair.challenge, pair.state)
    }

    /** 处理浏览器回来的 `diemu://auth/callback?...`：校验地址 / state → 用 code_verifier 换 session。 */
    suspend fun handleCallback(rawUri: String): Boolean {
        val pending = store?.takePending()
        val expectedState = pending?.state?.takeIf { it.isNotBlank() }
        val parsed = parseAuthCallback(rawUri, expectedState)
        val callback = parsed.getOrElse { e ->
            update { it.copy(awaitingBrowser = false, loading = false, message = e.message ?: "登录回调无效", isError = true) }
            return false
        }
        if (!configured) {
            update { it.copy(awaitingBrowser = false, message = CONFIG_HINT, isError = true) }
            return false
        }
        if (pending == null) {
            update { it.copy(awaitingBrowser = false, message = "登录请求已过期，请重新发起", isError = true) }
            return false
        }
        update { it.copy(awaitingBrowser = false, loading = true, message = null, isError = false) }
        val body = JSONObject().put("auth_code", callback.code).put("code_verifier", pending.verifier)
        return withContext(Dispatchers.IO) {
            try {
                val (code, text) = postJson("/auth/v1/token?grant_type=pkce", body)
                if (code !in 200..299) {
                    update { it.copy(loading = false, message = errorText(text, code), isError = true) }
                    return@withContext false
                }
                val session = parseSessionResponse(text, now(), pending.provider)
                if (session == null) {
                    update { it.copy(loading = false, message = "登录响应里没有会话令牌", isError = true) }
                    return@withContext false
                }
                finishSession(session)
                update { it.copy(message = "已登录叠幕账号", isError = false) }
                true
            } catch (e: Exception) {
                update { it.copy(loading = false, message = "网络错误：${e.message ?: "连接失败"}", isError = true) }
                false
            }
        }
    }

    suspend fun signInWithEmail(email: String, password: String) {
        val mail = email.trim()
        if (!configured) { update { it.copy(message = CONFIG_HINT, isError = true) }; return }
        if (mail.isEmpty() || password.isEmpty()) { update { it.copy(message = "请填写邮箱和密码", isError = true) }; return }
        update { it.copy(loading = true, message = null, isError = false) }
        withContext(Dispatchers.IO) {
            try {
                val (code, text) = postJson("/auth/v1/token?grant_type=password", JSONObject().put("email", mail).put("password", password))
                if (code !in 200..299) {
                    update { it.copy(loading = false, message = errorText(text, code), isError = true) }
                    return@withContext
                }
                val session = parseSessionResponse(text, now(), "email")
                if (session == null) { update { it.copy(loading = false, message = "登录响应里没有会话令牌", isError = true) }; return@withContext }
                finishSession(session)
                update { it.copy(message = "登录成功", isError = false) }
            } catch (e: Exception) {
                update { it.copy(loading = false, message = "网络错误：${e.message ?: "连接失败"}", isError = true) }
            }
        }
    }

    suspend fun signUpWithEmail(email: String, password: String) {
        val mail = email.trim()
        if (!configured) { update { it.copy(message = CONFIG_HINT, isError = true) }; return }
        if (mail.isEmpty() || password.isEmpty()) { update { it.copy(message = "请填写邮箱和密码", isError = true) }; return }
        if (password.length < 6) { update { it.copy(message = "密码至少 6 位", isError = true) }; return }
        update { it.copy(loading = true, message = null, isError = false) }
        withContext(Dispatchers.IO) {
            try {
                val (code, text) = postJson("/auth/v1/signup", JSONObject().put("email", mail).put("password", password))
                if (code !in 200..299) {
                    update { it.copy(loading = false, message = errorText(text, code), isError = true) }
                    return@withContext
                }
                val session = parseSessionResponse(text, now(), "email")
                if (session != null) {
                    finishSession(session)
                    update { it.copy(message = "注册成功，已登录", isError = false) }
                } else {
                    update { it.copy(loading = false, message = "注册成功，请查收验证邮件后再登录", isError = false) }
                }
            } catch (e: Exception) {
                update { it.copy(loading = false, message = "网络错误：${e.message ?: "连接失败"}", isError = true) }
            }
        }
    }

    /** 过期前（60 秒内）用 refresh_token 自动续期；失败清掉本地会话并提示重新登录。 */
    suspend fun refreshIfNeeded(force: Boolean = false): DiemuSession? {
        val current = _state.value.session ?: return null
        val fresh = current.expiresAt > now() + 60_000L
        if (!force && fresh) return current
        if (!configured || current.refreshToken.isBlank()) return current
        return withContext(Dispatchers.IO) {
            try {
                val (code, text) = postJson("/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", current.refreshToken))
                if (code !in 200..299) {
                    // refresh token 也失效了：清本地会话，让用户重新登录。
                    store?.clear()
                    update { it.copy(session = null, message = "登录已过期，请重新登录", isError = true) }
                    return@withContext null
                }
                val next = parseSessionResponse(text, now(), current.provider)
                if (next == null) return@withContext current
                // Supabase 刷新响应可能不重复带 user：沿用旧的用户信息。
                val merged = next.copy(
                    email = next.email.ifBlank { current.email },
                    nickname = next.nickname.ifBlank { current.nickname },
                    userId = next.userId.ifBlank { current.userId },
                    refreshToken = next.refreshToken.ifBlank { current.refreshToken },
                    avatarUrl = next.avatarUrl.ifBlank { current.avatarUrl },
                )
                finishSession(merged)
                merged
            } catch (e: Exception) {
                current
            }
        }
    }

    /**
     * 旧版已保存的 session 没有 avatars：静默拉一次 `/auth/v1/user` 取 `user_metadata` 头像并回写本地。
     * 未配置 / 未登录 / 已有头像 / 请求失败都原样返回，不打扰用户。
     */
    suspend fun fetchMissingAvatar(): DiemuSession? {
        val current = _state.value.session ?: return null
        if (current.avatarUrl.isNotBlank() || !configured || current.accessToken.isBlank()) return current
        return withContext(Dispatchers.IO) {
            try {
                val (code, text) = getJson("/auth/v1/user", current.accessToken)
                if (code !in 200..299) return@withContext current
                val user = runCatching { JSONObject(text.trim()) }.getOrNull() ?: return@withContext current
                val avatar = parseAvatarUrl(user)
                if (avatar.isBlank()) return@withContext current
                val updated = current.copy(avatarUrl = avatar)
                if (_state.value.session?.accessToken == current.accessToken) finishSession(updated)
                updated
            } catch (e: Exception) {
                current
            }
        }
    }

    suspend fun signOut() {
        val current = _state.value.session
        update { it.copy(loading = true) }
        if (configured && current != null) {
            withContext(Dispatchers.IO) {
                runCatching { postJson("/auth/v1/logout", JSONObject(), bearer = current.accessToken) }
            }
        }
        store?.clear()
        store?.clearPending()
        update { it.copy(session = null, loading = false, message = "已退出叠幕账号", isError = false) }
    }

    /**
     * 账号与安全 → 删除账号。
     * 没有连上叠幕云端（未配置 Supabase 服务地址/Key）时只给温和提示，不改动本地会话、不崩溃；
     * 已连接时 Supabase Auth 不带自助删除接口（需要服务端能力），同样只给提示并保留登录状态。
     * 返回提示文案，界面用 Snackbar 展示；同时写进 state.message 保持一致。
     */
    fun requestAccountDeletion(): String {
        val message = when {
            !configured -> "当前未连接叠幕云端，删除账号暂不可用；本地登录状态保持不变。"
            _state.value.session == null -> "当前没有登录叠幕账号。"
            else -> "删除账号需要叠幕云端确认，当前版本暂不支持自助删除；账号与登录状态保持不变。"
        }
        update { it.copy(message = message, isError = false) }
        return message
    }

    companion object {
        const val CONFIG_HINT = "此版本暂不支持登录"
    }
}

/** 进程内单例：从 BuildConfig 取 SUPABASE_URL / SUPABASE_ANON_KEY（来自本机 local.properties）。 */
object DiemuAuth {
    @Volatile private var instance: DiemuAuthManager? = null

    fun get(context: Context): DiemuAuthManager = instance ?: synchronized(this) {
        instance ?: build(context.applicationContext).also { instance = it }
    }

    private fun build(app: Context): DiemuAuthManager {
        val prefs = app.getSharedPreferences(DiemuSessionStore.FILE, Context.MODE_PRIVATE)
        val http = OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .callTimeout(20, TimeUnit.SECONDS)
            .build()
        return DiemuAuthManager(
            baseUrl = BuildConfig.SUPABASE_URL,
            anonKey = BuildConfig.SUPABASE_ANON_KEY,
            http = http,
            store = DiemuSessionStore(prefs, AndroidKeystoreCipher()),
        )
    }
}

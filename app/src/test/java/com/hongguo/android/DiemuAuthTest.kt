package com.hongguo.android

import com.hongguo.android.auth.DiemuAuthManager
import com.hongguo.android.auth.DiemuPkce
import com.hongguo.android.auth.DiemuSession
import com.hongguo.android.auth.parseAuthCallback
import com.hongguo.android.auth.parseAvatarUrl
import com.hongguo.android.auth.parseSessionResponse
import org.json.JSONObject
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** 下一包：DiemuAuth 的 PKCE code_verifier / code_challenge 生成、redirect URL 校验与会话解析。 */
class DiemuAuthTest {
    @Test fun pkceChallengeMatchesRfc7636VectorAndVerifierIsValid() {
        // RFC 7636 附录 B 的示例向量。
        val verifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        assertEquals("E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM", DiemuPkce.challengeS256(verifier))

        val generated = DiemuPkce.generateVerifier()
        assertEquals(43, generated.length)
        assertTrue(generated.all { it.isLetterOrDigit() || it == '-' || it == '_' })
        assertFalse(generated == DiemuPkce.generateVerifier())

        val pair = DiemuPkce.newPair()
        assertEquals(DiemuPkce.challengeS256(pair.verifier), pair.challenge)
        assertTrue(pair.challenge.length == 43 && !pair.challenge.contains('='))
        assertTrue(pair.state.isNotBlank() && pair.state.length >= 16)
        assertEquals("diemu://auth/callback", DiemuPkce.REDIRECT_URI)
    }

    @Test fun authorizeUrlCarriesProviderRedirectPkceAndState() {
        val url = DiemuPkce.authorizeUrl("https://demo.supabase.co/", "google", "CHALLENGE_123", "STATE_456")
        assertTrue(url.startsWith("https://demo.supabase.co/auth/v1/authorize?"))
        assertTrue(url.contains("provider=google"))
        assertTrue(url.contains("redirect_to=diemu%3A%2F%2Fauth%2Fcallback"))
        assertTrue(url.contains("code_challenge=CHALLENGE_123"))
        assertTrue(url.contains("code_challenge_method=s256"))
        assertTrue(url.contains("state=STATE_456"))
        val github = DiemuPkce.authorizeUrl("https://demo.supabase.co", "github", "C")
        assertTrue(github.contains("provider=github"))
        assertTrue(!github.contains("state="))
    }

    @Test fun callbackValidationAcceptsOnlyDiemuAuthCallback() {
        val ok = parseAuthCallback("diemu://auth/callback?code=abc123&state=s1", expectedState = "s1")
        assertTrue(ok.isSuccess)
        assertEquals("abc123", ok.getOrNull()?.code)
        assertEquals("s1", ok.getOrNull()?.state)

        // 回调里没带 state（Supabase PKCE 只回 code）也接受，PKCE verifier 绑定同样防重放。
        val noState = parseAuthCallback("diemu://auth/callback?code=abc123", expectedState = "s1")
        assertTrue(noState.isSuccess)
        // 没给 expectedState 时任何 state 都接受。
        assertTrue(parseAuthCallback("diemu://auth/callback?code=x&state=other").isSuccess)

        // 只接受 scheme=diemu、host=auth、path=/callback。
        listOf(
            "https://evil.example/callback?code=abc",
            "http://auth/callback?code=abc",
            "diemu://evil/callback?code=abc",
            "diemu://auth/other?code=abc",
            "diemu://auth/callback/login?code=abc",
            "not a uri",
        ).forEach { uri ->
            val r = parseAuthCallback(uri)
            assertTrue("应拒绝 $uri", r.isFailure)
            assertTrue(r.exceptionOrNull()?.message.orEmpty().contains("不是叠幕登录回调地址"))
        }

        // 没有 code → 失败；error → 失败并带描述。
        assertTrue(parseAuthCallback("diemu://auth/callback?state=s1").isFailure)
        val err = parseAuthCallback("diemu://auth/callback?error=access_denied&error_description=User%20cancelled")
        assertTrue(err.isFailure)
        assertTrue(err.exceptionOrNull()?.message.orEmpty().contains("User cancelled"))
        // state 不匹配 → 失败。
        val mismatch = parseAuthCallback("diemu://auth/callback?code=abc&state=wrong", expectedState = "s1")
        assertTrue(mismatch.isFailure)
        assertTrue(mismatch.exceptionOrNull()?.message.orEmpty().contains("state"))
    }

    @Test fun sessionResponseParsingAndDisplayName() {
        val json = """
            {"access_token":"at-123","refresh_token":"rt-456","expires_in":3600,"token_type":"bearer",
             "user":{"id":"u-1","email":"nihaox@example.com","user_metadata":{"full_name":"NiHaoX"}}}
        """.trimIndent()
        val session = parseSessionResponse(json, now = 1_000_000L, provider = "google")
        assertNotNull(session)
        assertEquals("at-123", session!!.accessToken)
        assertEquals("rt-456", session.refreshToken)
        assertEquals(1_000_000L + 3_600_000L, session.expiresAt)
        assertEquals("u-1", session.userId)
        assertEquals("nihaox@example.com", session.email)
        assertEquals("NiHaoX", session.nickname)
        assertEquals("google", session.provider)
        assertEquals("NiHaoX", session.displayName)

        // 没有 metadata 时用邮箱前缀；expires_at 优先于 expires_in；缺 access_token 返回 null。
        val mailOnly = parseSessionResponse("""{"access_token":"a","expires_at":999,"user":{"email":"a@b.c"}}""", now = 5)
        assertEquals(999L, mailOnly!!.expiresAt)
        assertEquals("a", mailOnly.displayName)
        assertNull(parseSessionResponse("""{"user":{"email":"a@b.c"}}""", now = 5))
        assertNull(parseSessionResponse("not json", now = 5))
        assertEquals("默认", DiemuSession("a").copy(nickname = "默认").displayName)
    }

    @Test fun avatarUrlParsesFromGooglePictureAndGithubAvatarUrlAndOldSessionsStayCompatible() {
        // Google OAuth：user_metadata.picture。
        val google = parseSessionResponse(
            """{"access_token":"a","user":{"id":"u1","email":"g@example.com","user_metadata":{"name":"G User","picture":"https://lh3.googleusercontent.com/a/photo.jpg"}}}""",
            now = 1_000L,
            provider = "google",
        )
        assertEquals("https://lh3.googleusercontent.com/a/photo.jpg", google!!.avatarUrl)
        // GitHub OAuth：user_metadata.avatar_url。
        val github = parseSessionResponse(
            """{"access_token":"b","user":{"id":"u2","email":"gh@example.com","user_metadata":{"user_name":"octo","avatar_url":"https://avatars.githubusercontent.com/u/1?v=4"}}}""",
            now = 1_000L,
            provider = "github",
        )
        assertEquals("https://avatars.githubusercontent.com/u/1?v=4", github!!.avatarUrl)
        // avatar_url 优先于 picture（两者同时存在，如 Supabase Google 身份）。
        val both = parseAvatarUrl(JSONObject("""{"user_metadata":{"avatar_url":"https://a/avatar.png","picture":"https://a/pic.png"}}"""))
        assertEquals("https://a/avatar.png", both)
        // 无头像字段时为空串，不报错。
        val none = parseSessionResponse("""{"access_token":"c","user":{"email":"n@example.com","user_metadata":{}}}""", now = 1_000L)
        assertEquals("", none!!.avatarUrl)
        // 旧版已保存的 session 没有 avatar_url：fromJson 缺省空串不崩；序列化往返保留头像。
        val legacy = DiemuSession.fromJson(JSONObject("""{"access_token":"x","email":"e@x.com"}"""))
        assertNotNull(legacy)
        assertEquals("", legacy!!.avatarUrl)
        val restored = DiemuSession.fromJson(JSONObject(DiemuSession("x", avatarUrl = "https://cdn.example/p.png").toJson().toString()))
        assertEquals("https://cdn.example/p.png", restored!!.avatarUrl)
        // /auth/v1/user 响应直接就是 user 对象。
        assertEquals("https://cdn.example/pic.png", parseAvatarUrl(JSONObject("""{"id":"u","user_metadata":{"avatar_url":"https://cdn.example/pic.png"}}""")))
    }

    @Test fun unconfiguredManagerShowsFriendlyHintAndNeverCrashes() = runBlocking {
        val manager = DiemuAuthManager("", "", OkHttpClient(), store = null)
        assertFalse(manager.configured)
        assertFalse(manager.state.value.configured)
        assertNull(manager.state.value.session)
        assertNull(manager.beginOAuth("google"))

        manager.signInWithEmail("a@b.c", "123456")
        assertEquals(DiemuAuthManager.CONFIG_HINT, manager.state.value.message)
        assertTrue(manager.state.value.isError)
        assertFalse(manager.state.value.loading)

        manager.signUpWithEmail("a@b.c", "123456")
        assertEquals(DiemuAuthManager.CONFIG_HINT, manager.state.value.message)
        assertFalse(manager.state.value.loading)

        val handled = manager.handleCallback("diemu://auth/callback?code=abc")
        assertFalse(handled)
        assertEquals(DiemuAuthManager.CONFIG_HINT, manager.state.value.message)
        assertFalse(manager.state.value.loading)

        manager.report("没有可用的浏览器", isError = true)
        assertEquals("没有可用的浏览器", manager.state.value.message)
        manager.consumeMessage()
        assertNull(manager.state.value.message)
    }

    @Test fun accountDeletionWithoutCloudGivesGentleHintAndKeepsSession() = runBlocking {
        val manager = DiemuAuthManager("", "", OkHttpClient(), store = null)
        assertFalse(manager.configured)
        val message = manager.requestAccountDeletion()
        assertTrue(message.contains("未连接叠幕云端"))
        assertTrue(message.contains("本地登录状态保持不变"))
        assertEquals(message, manager.state.value.message)
        assertFalse(manager.state.value.isError)
        assertNull(manager.state.value.session)
        assertFalse(manager.state.value.loading)
    }
}

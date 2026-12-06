package eu.kanade.tachiyomi.source.online

import android.content.Context
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper.Companion.classifyHttpFailure
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper.RefreshOutcome
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.longs.shouldBeGreaterThan
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.every
import io.mockk.justRun
import io.mockk.mockk
import io.mockk.slot
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.RequestBody
import okhttp3.Response
import okhttp3.ResponseBody
import okio.Buffer
import okio.BufferedSource
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.nekomanga.constants.MdConstants
import org.nekomanga.domain.site.MangaDexPreferences
import tachiyomi.core.network.HttpException
import tachiyomi.core.preference.InMemoryPreferenceStore

class MangaDexLoginHelperTest {

    private lateinit var preferenceStore: InMemoryPreferenceStore
    private lateinit var preferences: MangaDexPreferences
    private lateinit var okHttpClient: OkHttpClient
    private lateinit var networkHelper: NetworkHelper
    private lateinit var context: Context
    private lateinit var loginHelper: MangaDexLoginHelper

    @Before
    fun setUp() {
        preferenceStore = InMemoryPreferenceStore()
        preferences = MangaDexPreferences(preferenceStore)
        okHttpClient = mockk()
        networkHelper = mockk { every { client } returns okHttpClient }
        context = mockk(relaxed = true)
        loginHelper =
            MangaDexLoginHelper(
                networkHelper = networkHelper,
                preferences = preferences,
                context = context,
            )
    }

    @After
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `HTTP 400 classifies as persistent`() {
        val outcome = classifyHttpFailure(400)

        outcome.shouldBeInstanceOf<RefreshOutcome.Persistent>()
        (outcome.cause as HttpException).code shouldBe 400
    }

    @Test
    fun `HTTP 401 classifies as persistent`() {
        val outcome = classifyHttpFailure(401)

        outcome.shouldBeInstanceOf<RefreshOutcome.Persistent>()
    }

    @Test
    fun `HTTP 403 classifies as persistent`() {
        val outcome = classifyHttpFailure(403)

        outcome.shouldBeInstanceOf<RefreshOutcome.Persistent>()
    }

    @Test
    fun `HTTP 500 classifies as transient`() {
        val outcome = classifyHttpFailure(500)

        outcome.shouldBeInstanceOf<RefreshOutcome.Transient>()
        (outcome.cause as HttpException).code shouldBe 500
    }

    @Test
    fun `HTTP 502 classifies as transient`() {
        val outcome = classifyHttpFailure(502)

        outcome.shouldBeInstanceOf<RefreshOutcome.Transient>()
    }

    @Test
    fun `HTTP 503 classifies as transient`() {
        val outcome = classifyHttpFailure(503)

        outcome.shouldBeInstanceOf<RefreshOutcome.Transient>()
    }

    @Test
    fun `HTTP 599 classifies as transient`() {
        val outcome = classifyHttpFailure(599)

        outcome.shouldBeInstanceOf<RefreshOutcome.Transient>()
    }

    @Test
    fun `HTTP 429 classifies as transient`() {
        val outcome = classifyHttpFailure(429)

        outcome.shouldBeInstanceOf<RefreshOutcome.Transient>()
        (outcome.cause as HttpException).code shouldBe 429
    }

    @Test
    fun `HTTP 600 classifies as persistent`() {
        // Out of the 5xx range; treat as protocol error.
        val outcome = classifyHttpFailure(600)

        outcome.shouldBeInstanceOf<RefreshOutcome.Persistent>()
    }

    @Test
    fun `given valid stored codeVerifier and HTTP 200 response when login is called then saves tokens clears unexpectedLogout closes response and returns true`() =
        runTest {
            // Given
            val verifier = "valid_pkce_code_verifier_0123456789abcdef_GHIJKLMN"
            preferences.codeVerifier().set(verifier)
            preferences.unexpectedLogout().set(true)

            val requestSlot = slot<Request>()
            val call = mockk<Call>()
            val responseBody =
                TrackableResponseBody(
                    """{"access_token":"new_session_token","refresh_token":"new_refresh_token"}""",
                )
            every { okHttpClient.newCall(capture(requestSlot)) } answers
                {
                    val req = requestSlot.captured
                    every { call.enqueue(any()) } answers
                        {
                            firstArg<Callback>()
                                .onResponse(call, buildResponse(req, 200, "OK", responseBody))
                        }
                    call
                }

            // When
            val succeeded = loginHelper.login("auth_code_123")

            // Then
            succeeded shouldBe true
            responseBody.closed shouldBe true
            preferences.refreshToken().get() shouldBe "new_refresh_token"
            preferences.sessionToken().get() shouldBe "new_session_token"
            preferences.lastRefreshTime().get() shouldBeGreaterThan 0L
            preferences.unexpectedLogout().get() shouldBe false

            val capturedRequest = requestSlot.captured
            capturedRequest.method shouldBe "POST"
            capturedRequest.url.toString() shouldBe
                MdConstants.Api.baseAuthUrl + MdConstants.Api.token
            val formFields = capturedRequest.body.asFormMap()
            formFields["client_id"] shouldBe MdConstants.Login.clientId
            formFields["grant_type"] shouldBe MdConstants.Login.authorizationCode
            formFields["code"] shouldBe "auth_code_123"
            formFields["code_verifier"] shouldBe verifier
            formFields["redirect_uri"] shouldBe MdConstants.Login.redirectUri
        }

    @Test
    fun `given empty codeVerifier when login is called then skips network call preserves existing tokens and returns false`() =
        runTest {
            // Given
            preferences.setTokens(refresh = "existing_refresh", session = "existing_session")
            preferences.mangaDexUserName().set("existing_user")
            preferences.codeVerifier().delete()

            // When
            val succeeded = loginHelper.login("auth_code_123")

            // Then
            succeeded shouldBe false
            verify(exactly = 0) { okHttpClient.newCall(any()) }
            preferences.refreshToken().get() shouldBe "existing_refresh"
            preferences.sessionToken().get() shouldBe "existing_session"
            preferences.mangaDexUserName().get() shouldBe "existing_user"
        }

    @Test
    fun `given whitespace codeVerifier when login is called then skips network call preserves existing tokens and returns false`() =
        runTest {
            // Given
            preferences.setTokens(refresh = "existing_refresh", session = "existing_session")
            preferences.mangaDexUserName().set("existing_user")
            preferences.codeVerifier().set("   \t\n  ")

            // When
            val succeeded = loginHelper.login("auth_code_123")

            // Then
            succeeded shouldBe false
            verify(exactly = 0) { okHttpClient.newCall(any()) }
            preferences.refreshToken().get() shouldBe "existing_refresh"
            preferences.sessionToken().get() shouldBe "existing_session"
            preferences.mangaDexUserName().get() shouldBe "existing_user"
        }

    @Test
    fun `given HTTP 400 error response when login is called then deletes only codeVerifier preserves existing tokens closes response and returns false`() =
        runTest {
            // Given
            preferences.setTokens(refresh = "existing_refresh", session = "existing_session")
            preferences.mangaDexUserName().set("existing_user")
            preferences.codeVerifier().set("pkce_verifier_to_clear")

            val call = mockk<Call>()
            val responseBody = TrackableResponseBody("""{"error":"invalid_grant"}""")
            every { okHttpClient.newCall(any()) } answers
                {
                    val req = firstArg<Request>()
                    every { call.enqueue(any()) } answers
                        {
                            firstArg<Callback>()
                                .onResponse(
                                    call,
                                    buildResponse(req, 400, "Bad Request", responseBody),
                                )
                        }
                    call
                }

            // When
            val succeeded = loginHelper.login("invalid_auth_code")

            // Then
            succeeded shouldBe false
            responseBody.closed shouldBe true
            preferences.codeVerifier().get() shouldBe ""
            preferences.refreshToken().get() shouldBe "existing_refresh"
            preferences.sessionToken().get() shouldBe "existing_session"
            preferences.mangaDexUserName().get() shouldBe "existing_user"
        }

    @Test
    fun `given CancellationException when login is called then rethrows CancellationException and does not invalidate or delete tokens`() =
        runTest {
            // Given
            preferences.setTokens(refresh = "existing_refresh", session = "existing_session")
            preferences.mangaDexUserName().set("existing_user")
            preferences.codeVerifier().set("active_pkce_verifier")

            val spiedHelper = spyk(loginHelper)
            val call = mockk<Call>()
            every { okHttpClient.newCall(any()) } returns call
            every { call.enqueue(any()) } throws CancellationException("Login cancelled")

            // When / Then
            shouldThrow<CancellationException> { spiedHelper.login("auth_code_123") }

            verify(exactly = 0) { spiedHelper.invalidate() }
            preferences.refreshToken().get() shouldBe "existing_refresh"
            preferences.sessionToken().get() shouldBe "existing_session"
            preferences.mangaDexUserName().get() shouldBe "existing_user"
            preferences.codeVerifier().get() shouldBe "active_pkce_verifier"
        }

    @Test
    fun `given coroutine cancelled while awaiting network call when login is in flight then cancels call without wiping tokens or codeVerifier`() =
        runTest {
            // Given
            preferences.setTokens(refresh = "existing_refresh", session = "existing_session")
            preferences.mangaDexUserName().set("existing_user")
            preferences.codeVerifier().set("active_pkce_verifier")

            val spiedHelper = spyk(loginHelper)
            val enqueued = CompletableDeferred<Unit>()
            val call = mockk<Call>()
            every { okHttpClient.newCall(any()) } returns call
            justRun { call.cancel() }
            every { call.enqueue(any()) } answers { enqueued.complete(Unit) }

            // When
            val job = launch { spiedHelper.login("auth_code_123") }
            enqueued.await()
            job.cancel()
            job.join()

            // Then
            job.isCancelled shouldBe true
            verify(exactly = 1) { call.cancel() }
            verify(exactly = 0) { spiedHelper.invalidate() }
            preferences.refreshToken().get() shouldBe "existing_refresh"
            preferences.sessionToken().get() shouldBe "existing_session"
            preferences.mangaDexUserName().get() shouldBe "existing_user"
            preferences.codeVerifier().get() shouldBe "active_pkce_verifier"
        }

    @Test
    fun `given IOException network failure when login is called then returns false without wiping existing valid session tokens`() =
        runTest {
            // Given
            preferences.setTokens(refresh = "existing_refresh", session = "existing_session")
            preferences.mangaDexUserName().set("existing_user")
            preferences.codeVerifier().set("pkce_verifier_123")

            val call = mockk<Call>()
            every { okHttpClient.newCall(any()) } returns call
            every { call.enqueue(any()) } answers
                {
                    firstArg<Callback>().onFailure(call, IOException("Network unreachable"))
                }

            // When
            val succeeded = loginHelper.login("auth_code_123")

            // Then
            succeeded shouldBe false
            preferences.refreshToken().get() shouldBe "existing_refresh"
            preferences.sessionToken().get() shouldBe "existing_session"
            preferences.mangaDexUserName().get() shouldBe "existing_user"
        }

    @Test
    fun `given malformed JSON on HTTP 200 when login is called then closes response preserves existing tokens and returns false`() =
        runTest {
            // Given
            preferences.setTokens(refresh = "existing_refresh", session = "existing_session")
            preferences.mangaDexUserName().set("existing_user")
            preferences.codeVerifier().set("pkce_verifier_123")

            val call = mockk<Call>()
            val responseBody = TrackableResponseBody("""{"unexpected":"json"}""")
            every { okHttpClient.newCall(any()) } answers
                {
                    val req = firstArg<Request>()
                    every { call.enqueue(any()) } answers
                        {
                            firstArg<Callback>()
                                .onResponse(call, buildResponse(req, 200, "OK", responseBody))
                        }
                    call
                }

            // When
            val succeeded = loginHelper.login("auth_code_123")

            // Then
            succeeded shouldBe false
            responseBody.closed shouldBe true
            preferences.codeVerifier().get() shouldBe ""
            preferences.refreshToken().get() shouldBe "existing_refresh"
            preferences.sessionToken().get() shouldBe "existing_session"
            preferences.mangaDexUserName().get() shouldBe "existing_user"
        }

    private fun buildResponse(
        request: Request,
        code: Int,
        message: String,
        body: ResponseBody,
    ): Response {
        return Response.Builder()
            .request(request)
            .protocol(Protocol.HTTP_1_1)
            .code(code)
            .message(message)
            .body(body)
            .build()
    }

    private fun RequestBody?.asFormMap(): Map<String, String> {
        val formBody = this as FormBody
        return (0 until formBody.size).associate { index ->
            formBody.name(index) to formBody.value(index)
        }
    }

    private class TrackableResponseBody(
        content: String,
        private val mediaType: MediaType? = "application/json; charset=utf-8".toMediaType(),
    ) : ResponseBody() {
        private val buffer = Buffer().writeUtf8(content)

        var closed: Boolean = false
            private set

        override fun contentType(): MediaType? = mediaType

        override fun contentLength(): Long = buffer.size

        override fun source(): BufferedSource = buffer

        override fun close() {
            closed = true
            super.close()
        }
    }
}

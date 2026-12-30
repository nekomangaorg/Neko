package org.nekomanga.domain.site

import android.net.Uri
import android.util.Base64 as AndroidBase64
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldMatch
import io.kotest.matchers.string.shouldNotContain
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkAll
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.nekomanga.constants.MdConstants
import tachiyomi.core.preference.InMemoryPreferenceStore

class MangaDexPreferencesTest {

    private lateinit var preferenceStore: InMemoryPreferenceStore
    private lateinit var mangaDexPreferences: MangaDexPreferences

    @BeforeEach
    fun setUp() {
        preferenceStore = InMemoryPreferenceStore()
        mangaDexPreferences = MangaDexPreferences(preferenceStore)
        stubAndroidBase64AndUri()
    }

    @AfterEach
    fun tearDown() {
        unmockkAll()
    }

    @Test
    fun `given empty preference store when codeVerifier get is called then returns empty string without auto-generating`() {
        // Given
        val verifierPref = mangaDexPreferences.codeVerifier()

        // When
        val firstRead = verifierPref.get()
        val secondRead = mangaDexPreferences.codeVerifier().get()

        // Then
        firstRead shouldBe ""
        secondRead shouldBe ""
        val recorded = preferenceStore.recordedPreference<String>(CODE_VERIFIER_KEY)!!
        recorded.isSet() shouldBe false
        recorded.setCallCount shouldBe 0
        recorded.setAndCommitCallCount shouldBe 0
    }

    @Test
    fun `when generateCodeVerifier is called then produces RFC 7636 compliant verifier and commits synchronously`() {
        // Given / When
        val verifier = mangaDexPreferences.generateCodeVerifier()

        // Then
        verifier.length shouldBeInRange 43..128
        verifier shouldMatch RFC_7636_BASE64URL_REGEX
        verifier shouldNotContain "="
        verifier shouldNotContain "+"
        verifier shouldNotContain "/"
        verifier shouldNotContain "\n"
        verifier shouldNotContain "\r"
        verifier shouldNotContain " "

        val recorded = preferenceStore.recordedPreference<String>(CODE_VERIFIER_KEY)!!
        recorded.setAndCommitCallCount shouldBe 1
        recorded.setCallCount shouldBe 0
        mangaDexPreferences.codeVerifier().get() shouldBe verifier
    }

    @Test
    fun `given synchronous commit fails when generateCodeVerifier is called then still returns valid verifier`() {
        // Given
        preferenceStore.commitSucceeds = false

        // When
        val verifier = mangaDexPreferences.generateCodeVerifier()

        // Then
        verifier.length shouldBeInRange 43..128
        verifier shouldMatch RFC_7636_BASE64URL_REGEX
        val recorded = preferenceStore.recordedPreference<String>(CODE_VERIFIER_KEY)!!
        recorded.setAndCommitCallCount shouldBe 1
    }

    @Test
    fun `when generateCodeVerifier is called multiple times then rotates to distinct persisted verifiers`() {
        // Given / When
        val firstVerifier = mangaDexPreferences.generateCodeVerifier()
        val secondVerifier = mangaDexPreferences.generateCodeVerifier()

        // Then
        firstVerifier shouldNotBe secondVerifier
        mangaDexPreferences.codeVerifier().get() shouldBe secondVerifier
        preferenceStore
            .recordedPreference<String>(CODE_VERIFIER_KEY)!!
            .setAndCommitCallCount shouldBe 2
    }

    @Test
    fun `given stored tokens and verifier when removeTokens is called then deletes tokens and verifier without regenerating`() {
        // Given
        mangaDexPreferences.setTokens(refresh = "refresh_tok", session = "session_tok")
        mangaDexPreferences.generateCodeVerifier()

        // When
        mangaDexPreferences.removeTokens()

        // Then
        mangaDexPreferences.sessionToken().get() shouldBe ""
        mangaDexPreferences.refreshToken().get() shouldBe ""
        mangaDexPreferences.lastRefreshTime().get() shouldBe 0L
        mangaDexPreferences.codeVerifier().get() shouldBe ""
        preferenceStore
            .recordedPreference<String>(CODE_VERIFIER_KEY)!!
            .setAndCommitCallCount shouldBe 1
    }

    @Test
    fun `given generated verifier when MdConstants Login authUrl is built then embeds matching S256 challenge and never empty-string SHA-256`() {
        // Given
        val verifier = mangaDexPreferences.generateCodeVerifier()
        val expectedChallenge = sha256Base64UrlNoPad(verifier)

        // When
        val authUrl = MdConstants.Login.authUrl(verifier)
        val parsedUrl = authUrl.toHttpUrl()

        // Then
        parsedUrl.scheme shouldBe "https"
        parsedUrl.host shouldBe "auth.mangadex.org"
        parsedUrl.encodedPath shouldBe MdConstants.Api.login
        parsedUrl.queryParameter("client_id") shouldBe MdConstants.Login.clientId
        parsedUrl.queryParameter("response_type") shouldBe "code"
        parsedUrl.queryParameter("redirect_uri") shouldBe MdConstants.Login.redirectUri
        parsedUrl.queryParameter("code_challenge_method") shouldBe "S256"

        val actualChallenge = parsedUrl.queryParameter("code_challenge")!!
        actualChallenge shouldBe expectedChallenge
        actualChallenge shouldNotBe EMPTY_STRING_SHA256_CHALLENGE
        actualChallenge shouldNotContain "="
        actualChallenge shouldNotContain "+"
        actualChallenge shouldNotContain "/"
        actualChallenge shouldNotContain "\n"
    }

    @Test
    fun `given RFC 7636 Appendix B verifier when MdConstants Login authUrl is built then embeds exact RFC S256 challenge`() {
        // Given
        val rfcVerifier = "dBjftJeZ4CVP-mB92K27uhbUJU1p1r_wW1gFWFOEjXk"
        val rfcExpectedChallenge = "E9Melhoa2OwvFrEMTJguCHaoeK1t8URWbuGJSstw-cM"

        // When
        val authUrl = MdConstants.Login.authUrl(rfcVerifier)
        val parsedUrl = authUrl.toHttpUrl()

        // Then
        parsedUrl.queryParameter("code_challenge") shouldBe rfcExpectedChallenge
        parsedUrl.queryParameter("code_challenge") shouldNotBe EMPTY_STRING_SHA256_CHALLENGE
    }

    private fun sha256Base64UrlNoPad(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray())
        return Base64.getUrlEncoder().withoutPadding().encodeToString(digest)
    }

    private fun stubAndroidBase64AndUri() {
        mockkStatic(AndroidBase64::class)
        every { AndroidBase64.encodeToString(any(), any()) } answers
            {
                val input = firstArg<ByteArray>()
                val flags = secondArg<Int>()
                val baseEncoder =
                    if ((flags and AndroidBase64.URL_SAFE) != 0) {
                        Base64.getUrlEncoder()
                    } else {
                        Base64.getEncoder()
                    }
                val encoder =
                    if ((flags and AndroidBase64.NO_PADDING) != 0) {
                        baseEncoder.withoutPadding()
                    } else {
                        baseEncoder
                    }
                val encoded = encoder.encodeToString(input)
                if ((flags and AndroidBase64.NO_WRAP) != 0) encoded else "$encoded\n"
            }

        mockkStatic(Uri::class)
        every { Uri.parse(any()) } answers
            {
                val rawUri = firstArg<String>()
                val parsedUri = mockk<Uri>()
                every { parsedUri.toString() } returns rawUri
                every { parsedUri.buildUpon() } answers
                    {
                        val builder = mockk<Uri.Builder>()
                        val queryParams = mutableListOf<Pair<String, String>>()
                        every { builder.appendQueryParameter(any(), any()) } answers
                            {
                                queryParams += firstArg<String>() to secondArg<String>()
                                builder
                            }
                        every { builder.build() } answers
                            {
                                val built =
                                    if (queryParams.isEmpty()) {
                                        rawUri
                                    } else {
                                        val query =
                                            queryParams.joinToString("&") { (key, value) ->
                                                val encodedKey =
                                                    URLEncoder.encode(
                                                        key,
                                                        StandardCharsets.UTF_8.name(),
                                                    )
                                                val encodedVal =
                                                    URLEncoder.encode(
                                                        value,
                                                        StandardCharsets.UTF_8.name(),
                                                    )
                                                "$encodedKey=$encodedVal"
                                            }
                                        "$rawUri?$query"
                                    }
                                mockk<Uri>().also { builtUri ->
                                    every { builtUri.toString() } returns built
                                }
                            }
                        builder
                    }
                parsedUri
            }
    }

    private companion object {
        const val CODE_VERIFIER_KEY = "mangadex_code_verifier"
        const val EMPTY_STRING_SHA256_CHALLENGE = "47DEQpj8HBSa-_TImW-5JCeuQeRkm5NMpJWZG3hSuFU"
        val RFC_7636_BASE64URL_REGEX = Regex("^[A-Za-z0-9_-]{43,128}$")
    }
}

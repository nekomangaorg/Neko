package eu.kanade.tachiyomi.ui.setting

import android.content.Context
import android.net.Uri
import android.util.Base64 as AndroidBase64
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.online.MangaDexLoginHelper
import io.kotest.assertions.throwables.shouldThrow
import io.kotest.matchers.ints.shouldBeInRange
import io.kotest.matchers.nulls.shouldBeNull
import io.kotest.matchers.nulls.shouldNotBeNull
import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import io.kotest.matchers.string.shouldMatch
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.spyk
import io.mockk.unmockkAll
import io.mockk.verify
import java.net.URLEncoder
import java.nio.charset.StandardCharsets
import java.security.MessageDigest
import java.util.Base64
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.HttpUrl.Companion.toHttpUrl
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.nekomanga.data.database.repository.BrowseFilterRepository
import org.nekomanga.domain.site.MangaDexPreferences
import tachiyomi.core.preference.InMemoryPreferenceStore
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.InjektScope
import uy.kohesive.injekt.registry.default.DefaultRegistrar

class MangaDexSettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var preferenceStore: InMemoryPreferenceStore
    private lateinit var mangaDexPreferences: MangaDexPreferences
    private lateinit var networkHelper: NetworkHelper
    private lateinit var context: Context
    private lateinit var mangaDexLoginHelper: MangaDexLoginHelper
    private lateinit var browseFilterRepository: BrowseFilterRepository

    @Before
    fun setUp() {
        Injekt = InjektScope(DefaultRegistrar())
        Dispatchers.setMain(testDispatcher)
        stubAndroidBase64AndUri()

        preferenceStore = InMemoryPreferenceStore()
        mangaDexPreferences = MangaDexPreferences(preferenceStore)
        networkHelper = mockk(relaxed = true)
        context = mockk(relaxed = true)
        mangaDexLoginHelper =
            MangaDexLoginHelper(
                networkHelper = networkHelper,
                preferences = mangaDexPreferences,
                context = context,
            )
        browseFilterRepository = mockk(relaxed = true)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
        unmockkAll()
        Injekt = InjektScope(DefaultRegistrar())
    }

    @Test
    fun `given invalidated session and deleted codeVerifier when createLoginUrl is called then generates and persists fresh verifier matching challenge`() =
        runTest(testDispatcher) {
            // Given — simulate previous session invalidated (poison-loop repro from #3632)
            mangaDexPreferences.setTokens(refresh = "old_refresh", session = "old_session")
            val oldVerifier = mangaDexPreferences.generateCodeVerifier()
            mangaDexLoginHelper.invalidate()
            mangaDexPreferences.codeVerifier().delete()
            mangaDexPreferences.codeVerifier().get() shouldBe ""

            val viewModel =
                MangaDexSettingsViewModel(
                    mangaDexLoginHelper = mangaDexLoginHelper,
                    mangaDexPreference = mangaDexPreferences,
                    browseFilterRepository = browseFilterRepository,
                )

            // When
            val authUrl = viewModel.createLoginUrl()

            // Then
            authUrl.shouldNotBeNull()
            val persistedVerifier = mangaDexPreferences.codeVerifier().get()
            persistedVerifier.length shouldBeInRange 43..128
            persistedVerifier shouldMatch RFC_7636_BASE64URL_REGEX
            persistedVerifier shouldNotBe oldVerifier

            val parsedUrl = authUrl.toHttpUrl()
            val challenge = parsedUrl.queryParameter("code_challenge").shouldNotBeNull()
            challenge shouldBe sha256Base64UrlNoPad(persistedVerifier)
            challenge shouldNotBe EMPTY_STRING_SHA256_CHALLENGE
            parsedUrl.queryParameter("code_challenge_method") shouldBe "S256"
        }

    @Test
    fun `given multiple invalidate cycles when createLoginUrl is called again then generates fresh verifier each time`() =
        runTest(testDispatcher) {
            // Given
            val viewModel =
                MangaDexSettingsViewModel(
                    mangaDexLoginHelper = mangaDexLoginHelper,
                    mangaDexPreference = mangaDexPreferences,
                    browseFilterRepository = browseFilterRepository,
                )

            // When — cycle 1
            mangaDexLoginHelper.invalidate()
            val firstUrl = viewModel.createLoginUrl().shouldNotBeNull()
            val firstVerifier = mangaDexPreferences.codeVerifier().get()

            // And — cycle 2 after OAuth failure invalidation
            mangaDexLoginHelper.invalidate()
            mangaDexPreferences.codeVerifier().get() shouldBe ""
            val secondUrl = viewModel.createLoginUrl().shouldNotBeNull()
            val secondVerifier = mangaDexPreferences.codeVerifier().get()

            // Then
            secondVerifier shouldNotBe ""
            secondVerifier shouldNotBe firstVerifier
            firstUrl.toHttpUrl().queryParameter("code_challenge") shouldBe
                sha256Base64UrlNoPad(firstVerifier)
            val secondChallenge =
                secondUrl.toHttpUrl().queryParameter("code_challenge").shouldNotBeNull()
            secondChallenge shouldBe sha256Base64UrlNoPad(secondVerifier)
            secondChallenge shouldNotBe EMPTY_STRING_SHA256_CHALLENGE
        }

    @Test
    fun `given createLoginUrl is in flight when concurrent createLoginUrl is invoked then returns null and resets guard afterward`() =
        runTest(testDispatcher) {
            // Given
            val enteredGeneration = CompletableDeferred<Unit>()
            val releaseGeneration = CountDownLatch(1)
            val spiedPreferences = spyk(mangaDexPreferences)

            var shouldBlockFirstCall = true
            every { spiedPreferences.generateCodeVerifier() } answers
                {
                    if (shouldBlockFirstCall) {
                        shouldBlockFirstCall = false
                        enteredGeneration.complete(Unit)
                        releaseGeneration.await(5, TimeUnit.SECONDS)
                    }
                    callOriginal()
                }

            val viewModel =
                MangaDexSettingsViewModel(
                    mangaDexLoginHelper = mangaDexLoginHelper,
                    mangaDexPreference = spiedPreferences,
                    browseFilterRepository = browseFilterRepository,
                )

            // When — first call enters generateCodeVerifier on IO thread
            val firstCall = async { viewModel.createLoginUrl() }
            enteredGeneration.await()

            // Concurrent / double-tap calls while firstCall is in-flight
            val secondResult = viewModel.createLoginUrl()
            val thirdResult = viewModel.createLoginUrl()

            releaseGeneration.countDown()
            val firstResult = firstCall.await()

            // Subsequent call after firstCall completes
            val postCompletionResult = viewModel.createLoginUrl()

            // Then
            secondResult.shouldBeNull()
            thirdResult.shouldBeNull()
            firstResult.shouldNotBeNull()
            postCompletionResult.shouldNotBeNull()
            verify(exactly = 2) { spiedPreferences.generateCodeVerifier() }
        }

    @Test
    fun `given generateCodeVerifier throws exception when createLoginUrl fails then resets guard so subsequent retry succeeds`() =
        runTest(testDispatcher) {
            // Given
            val spiedPreferences = spyk(mangaDexPreferences)
            var failOnce = true
            every { spiedPreferences.generateCodeVerifier() } answers
                {
                    if (failOnce) {
                        failOnce = false
                        throw IllegalStateException("Storage failure")
                    }
                    callOriginal()
                }

            val viewModel =
                MangaDexSettingsViewModel(
                    mangaDexLoginHelper = mangaDexLoginHelper,
                    mangaDexPreference = spiedPreferences,
                    browseFilterRepository = browseFilterRepository,
                )

            // When / Then — first call propagates failure
            shouldThrow<IllegalStateException> { viewModel.createLoginUrl() }

            // And — retry is not deadlocked by AtomicBoolean guard
            val retryUrl = viewModel.createLoginUrl()
            retryUrl.shouldNotBeNull()
            val retryVerifier = mangaDexPreferences.codeVerifier().get()
            retryUrl.toHttpUrl().queryParameter("code_challenge") shouldBe
                sha256Base64UrlNoPad(retryVerifier)
        }

    @Test
    fun `given preference flows update when observing state then updates isLoggedIn and blocked sets`() =
        runTest(testDispatcher) {
            // Given
            val viewModel =
                MangaDexSettingsViewModel(
                    mangaDexLoginHelper = mangaDexLoginHelper,
                    mangaDexPreference = mangaDexPreferences,
                    browseFilterRepository = browseFilterRepository,
                )
            advanceUntilIdle()
            viewModel.state.value.isLoggedIn shouldBe false

            // When
            mangaDexPreferences.setTokens(refresh = "refresh_1", session = "session_1")
            mangaDexPreferences.blockedGroups().set(setOf("group-a"))
            mangaDexPreferences.blockedUploaders().set(setOf("uploader-b"))
            advanceUntilIdle()

            // Then
            viewModel.state.value.isLoggedIn shouldBe true
            viewModel.state.value.blockedGroups shouldBe setOf("group-a")
            viewModel.state.value.blockedUploaders shouldBe setOf("uploader-b")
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
        const val EMPTY_STRING_SHA256_CHALLENGE = "47DEQpj8HBSa-_TImW-5JCeuQeRkm5NMpJWZG3hSuFU"
        val RFC_7636_BASE64URL_REGEX = Regex("^[A-Za-z0-9_-]{43,128}$")
    }
}

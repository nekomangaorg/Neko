package eu.kanade.tachiyomi.source.online.merged.projectsuki

import com.github.michaelbull.result.get
import eu.kanade.tachiyomi.network.NetworkHelper
import eu.kanade.tachiyomi.source.model.SChapter
import io.kotest.matchers.shouldBe
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.nekomanga.testing.InjektResetExtension
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.addSingleton

@ExtendWith(InjektResetExtension::class)
class ProjectSukiTest {

    private lateinit var projectSuki: ProjectSuki
    private var bookPage = ""

    @BeforeEach
    fun setup() {
        val fakeSite =
            OkHttpClient.Builder()
                .addInterceptor { chain ->
                    Response.Builder()
                        .request(chain.request())
                        .protocol(Protocol.HTTP_1_1)
                        .code(200)
                        .message("OK")
                        .body(bookPage.toResponseBody("text/html".toMediaType()))
                        .build()
                }
                .build()
        Injekt.addSingleton(
            mockk<NetworkHelper>(relaxed = true) { every { client } returns fakeSite },
        )
        projectSuki = ProjectSuki()
    }

    @Test
    fun `given a decimal chapter number when the chapters load then the number keeps its decimals`() =
        runTest {
            val chapters =
                loadChapters(
                    "Chapter 6 - The End",
                    "Chapter 5.5 - Extra",
                    "Chapter 4.5",
                    "Chapter 4",
                )

            chapters.map { it.chapter_txt } shouldBe listOf("Ch.6", "Ch.5.5", "Ch.4.5", "Ch.4")
            chapters.map { it.name } shouldBe
                listOf("Ch.6 - The End", "Ch.5.5 - Extra", "Ch.4.5", "Ch.4")
        }

    @Test
    fun `given a chapter title without a number when the chapters load then the title is the name`() =
        runTest {
            val chapter = loadChapters("Prologue").single()

            chapter.chapter_txt shouldBe ""
            chapter.name shouldBe "Prologue"
        }

    /** Loads a book page that has a chapter for each of the [titles]. */
    private suspend fun loadChapters(vararg titles: String): List<SChapter> {
        val rows =
            titles.withIndex().joinToString("") { (i, title) ->
                """<tr><td><a href="/read/1/$i/1">$title</a></td><td>A</td><td></td></tr>"""
            }
        bookPage =
            """
            <table>
              <thead><tr><th>Chapter</th><th>Group</th><th>Added</th></tr></thead>
              <tbody>$rows</tbody>
            </table>
            """
        return projectSuki.fetchChapters("/book/1").get().orEmpty().map { it.first }
    }
}

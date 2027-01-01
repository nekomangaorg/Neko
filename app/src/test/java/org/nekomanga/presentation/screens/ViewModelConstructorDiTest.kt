package org.nekomanga.presentation.screens

import androidx.lifecycle.ViewModel
import eu.kanade.tachiyomi.ui.main.MainActivityViewModel
import io.kotest.matchers.shouldBe
import java.lang.reflect.Modifier
import java.util.stream.Stream
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.MethodSource
import org.nekomanga.presentation.screens.about.AboutViewModel
import org.nekomanga.presentation.screens.browse.BrowseViewModel
import org.nekomanga.presentation.screens.deepLink.DeepLinkViewModel
import org.nekomanga.presentation.screens.feed.FeedViewModel
import org.nekomanga.presentation.screens.library.LibraryViewModel
import org.nekomanga.presentation.screens.stats.StatsViewModel

class ViewModelConstructorDiTest {

    @ParameterizedTest(name = "{0} declares a public zero-arg JVM constructor")
    @MethodSource("jvmOverloadsViewModels")
    fun `given JvmOverloads ViewModel when inspecting declared constructors then public zero-arg constructor exists`(
        viewModelClass: Class<out ViewModel>,
    ) {
        // Given & When
        val zeroArgConstructor = viewModelClass.getDeclaredConstructor()

        // Then
        Modifier.isPublic(zeroArgConstructor.modifiers) shouldBe true
    }

    companion object {
        @JvmStatic
        fun jvmOverloadsViewModels(): Stream<Class<out ViewModel>> =
            Stream.of(
                LibraryViewModel::class.java,
                FeedViewModel::class.java,
                BrowseViewModel::class.java,
                StatsViewModel::class.java,
                AboutViewModel::class.java,
                DeepLinkViewModel::class.java,
                MainActivityViewModel::class.java,
            )
    }
}

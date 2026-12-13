package org.nekomanga.usecases.library

import android.app.Application
import android.content.Context
import eu.kanade.tachiyomi.data.database.models.Category
import eu.kanade.tachiyomi.data.library.LibraryUpdateJob
import org.nekomanga.domain.category.CategoryItem
import org.nekomanga.domain.category.toDbCategory
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get

class UpdateLibraryUseCase(
    context: Context = Injekt.get<Application>(),
    private val startLibraryUpdate: suspend (Context, Category?, List<Long>?) -> Boolean =
        { ctx, category, mangaIds ->
            LibraryUpdateJob.startNow(ctx, category, mangaIds)
        },
    private val stop: suspend (Context) -> Unit = { ctx -> LibraryUpdateJob.stop(ctx) },
) {
    private val appContext: Context = context.applicationContext ?: context

    suspend operator fun invoke(): Boolean {
        return startLibraryUpdate(appContext, null, null)
    }

    suspend operator fun invoke(
        categoryItem: CategoryItem,
        mangaIds: List<Long>? = null,
    ): Boolean {
        if (categoryItem.isDynamic) {
            if (mangaIds.isNullOrEmpty()) return false
            return startLibraryUpdate(appContext, null, mangaIds)
        }
        return startLibraryUpdate(appContext, categoryItem.toDbCategory(), null)
    }

    suspend fun stop() {
        stop.invoke(appContext)
    }
}

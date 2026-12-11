package org.nekomanga.presentation.screens.reader

import android.content.Context
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Crop
import androidx.compose.material.icons.filled.CropFree
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import eu.kanade.tachiyomi.ui.reader.chapter.ReaderChapterItem
import eu.kanade.tachiyomi.util.chapter.ChapterUtil
import java.text.DecimalFormat
import java.text.DecimalFormatSymbols
import org.nekomanga.R
import org.nekomanga.constants.Constants
import org.nekomanga.presentation.components.icons.BookOpenVariant
import org.nekomanga.presentation.components.icons.FormatListNumbered
import org.nekomanga.presentation.components.icons.OpenInWebview
import org.nekomanga.presentation.components.icons.Palette
import org.nekomanga.presentation.components.icons.ReaderDefault
import org.nekomanga.presentation.components.icons.ScreenRotation
import org.nekomanga.presentation.components.icons.Tune
import org.nekomanga.presentation.components.icons.ViewComments

@Immutable
data class ReaderChaptersSheetUiState(
    val chapters: List<ReaderChapterRowUiModel> = emptyList(),
    val quickActions: List<ReaderQuickActionUiModel> = emptyList(),
    val currentChapterIndex: Int = -1,
    val isLoading: Boolean = false,
    val loadingChapterId: Long? = null,
)

@Immutable
data class ReaderChapterRowUiModel(
    val id: Long,
    val formattedTitle: String,
    val formattedSubtitle: String?,
    val isCurrent: Boolean,
    val isRead: Boolean,
    val isBookmarked: Boolean,
    val textColor: Color? = null,
    val bookmarkColor: Color? = null,
    val language: String? = null,
)

enum class ReaderQuickActionId {
    Chapters,
    Comments,
    WebView,
    ReadingMode,
    Rotation,
    CropBorders,
    Grayscale,
    DoublePage,
    ShiftPage,
    DisplayOptions,
}

@Immutable
data class ReaderQuickActionUiModel(
    val id: ReaderQuickActionId,
    val icon: ReaderButtonIcon,
    @param:StringRes val tooltipRes: Int,
    val toggleStyle: ButtonToggleStyle = ButtonToggleStyle.None,
    val isToggled: Boolean = false,
    val isEnabled: Boolean = true,
) {
    constructor(
        id: ReaderQuickActionId,
        @DrawableRes iconRes: Int,
        @StringRes tooltipRes: Int,
        toggleStyle: ButtonToggleStyle = ButtonToggleStyle.None,
        isToggled: Boolean = false,
        isEnabled: Boolean = true,
    ) : this(
        id = id,
        icon = ReaderButtonIcon.Resource(iconRes),
        tooltipRes = tooltipRes,
        toggleStyle = toggleStyle,
        isToggled = isToggled,
        isEnabled = isEnabled,
    )

    constructor(
        id: ReaderQuickActionId,
        iconVector: ImageVector,
        @StringRes tooltipRes: Int,
        toggleStyle: ButtonToggleStyle = ButtonToggleStyle.None,
        isToggled: Boolean = false,
        isEnabled: Boolean = true,
    ) : this(
        id = id,
        icon = ReaderButtonIcon.Vector(iconVector),
        tooltipRes = tooltipRes,
        toggleStyle = toggleStyle,
        isToggled = isToggled,
        isEnabled = isEnabled,
    )

    val iconRes: Int
        get() = (icon as? ReaderButtonIcon.Resource)?.id ?: 0

    val iconVector: ImageVector?
        get() = (icon as? ReaderButtonIcon.Vector)?.imageVector
}

sealed interface ReaderChaptersAction {
    data class SelectChapter(val chapterId: Long) : ReaderChaptersAction

    data class ToggleBookmark(val chapterId: Long) : ReaderChaptersAction

    data class QuickActionClick(val actionId: ReaderQuickActionId) : ReaderChaptersAction

    data object Dismiss : ReaderChaptersAction
}

fun buildReaderChaptersQuickActions(
    isChaptersVisible: Boolean = true,
    isCommentsVisible: Boolean = true,
    isWebViewVisible: Boolean = true,
    isReadingModeVisible: Boolean = false,
    readingModeIcon: ReaderButtonIcon = ReaderButtonIcon.Vector(ReaderDefault),
    isRotationVisible: Boolean = false,
    rotationIcon: ReaderButtonIcon = ReaderButtonIcon.Vector(ScreenRotation),
    isCropBordersVisible: Boolean = false,
    cropBorders: Boolean = false,
    isGrayscaleVisible: Boolean = false,
    grayscale: Boolean = false,
    isDoublePageVisible: Boolean = false,
    doublePageIcon: ReaderButtonIcon = ReaderButtonIcon.Vector(BookOpenVariant),
    isShiftPageVisible: Boolean = false,
    shiftPageIconRes: Int = R.drawable.ic_page_next_outline_24dp,
    isDisplayOptionsVisible: Boolean = true,
): List<ReaderQuickActionUiModel> {
    val actions = mutableListOf<ReaderQuickActionUiModel>()
    if (isChaptersVisible) {
        actions.add(
            ReaderQuickActionUiModel(
                id = ReaderQuickActionId.Chapters,
                iconVector = FormatListNumbered,
                tooltipRes = R.string.chapters,
            ),
        )
    }
    if (isCommentsVisible) {
        actions.add(
            ReaderQuickActionUiModel(
                id = ReaderQuickActionId.Comments,
                iconVector = ViewComments,
                tooltipRes = R.string.comments,
            ),
        )
    }
    if (isWebViewVisible) {
        actions.add(
            ReaderQuickActionUiModel(
                id = ReaderQuickActionId.WebView,
                iconVector = OpenInWebview,
                tooltipRes = R.string.open_in_webview,
            ),
        )
    }
    if (isReadingModeVisible) {
        actions.add(
            ReaderQuickActionUiModel(
                id = ReaderQuickActionId.ReadingMode,
                icon = readingModeIcon,
                tooltipRes = R.string.reading_mode,
            ),
        )
    }
    if (isRotationVisible) {
        actions.add(
            ReaderQuickActionUiModel(
                id = ReaderQuickActionId.Rotation,
                icon = rotationIcon,
                tooltipRes = R.string.rotation,
            ),
        )
    }
    if (isCropBordersVisible) {
        actions.add(
            ReaderQuickActionUiModel(
                id = ReaderQuickActionId.CropBorders,
                iconVector = if (cropBorders) Icons.Default.CropFree else Icons.Default.Crop,
                tooltipRes = R.string.crop_borders,
                toggleStyle = ButtonToggleStyle.PrimaryWhenToggled,
                isToggled = cropBorders,
            ),
        )
    }
    if (isGrayscaleVisible) {
        actions.add(
            ReaderQuickActionUiModel(
                id = ReaderQuickActionId.Grayscale,
                iconVector = Palette,
                tooltipRes = R.string.grayscale_toggle,
                toggleStyle = ButtonToggleStyle.PrimaryWhenToggled,
                isToggled = grayscale,
            ),
        )
    }
    if (isDoublePageVisible) {
        actions.add(
            ReaderQuickActionUiModel(
                id = ReaderQuickActionId.DoublePage,
                icon = doublePageIcon,
                tooltipRes = R.string.double_pages,
            ),
        )
    }
    if (isShiftPageVisible) {
        actions.add(
            ReaderQuickActionUiModel(
                id = ReaderQuickActionId.ShiftPage,
                iconRes = shiftPageIconRes,
                tooltipRes = R.string.shift_one_page_over,
            ),
        )
    }
    if (isDisplayOptionsVisible) {
        actions.add(
            ReaderQuickActionUiModel(
                id = ReaderQuickActionId.DisplayOptions,
                iconVector = Tune,
                tooltipRes = R.string.display_options,
            ),
        )
    }
    return actions
}

private val chapterDecimalFormat = ThreadLocal.withInitial {
    DecimalFormat("#.###", DecimalFormatSymbols().apply { decimalSeparator = '.' })
}

fun ReaderChapterItem.toReaderChapterRowUiModel(
    context: Context,
    hideChapterTitles: Boolean = false,
    textColor: Color? = null,
    bookmarkColor: Color? = null,
): ReaderChapterRowUiModel {
    val titleText =
        if (hideChapterTitles) {
            val number = chapterDecimalFormat.get().format(this.chapter_number.toDouble())
            context.getString(R.string.chapter_, number)
        } else {
            this.name
        }

    val statuses = mutableListOf<String>()
    ChapterUtil.relativeDate(this.chapter)?.let { statuses.add(it) }
    this.scanlator?.takeIf { it.isNotBlank() }?.let { statuses.add(it) }
    val subtitleText = statuses.joinToString(Constants.SEPARATOR).ifBlank { null }

    val rawLanguage = this.chapter.language
    val language =
        if (
            !rawLanguage.isNullOrBlank() &&
                !rawLanguage.equals("english", true) &&
                !rawLanguage.equals("en", true)
        ) {
            rawLanguage
        } else {
            null
        }

    return ReaderChapterRowUiModel(
        id = this.chapter.id ?: 0L,
        formattedTitle = titleText,
        formattedSubtitle = subtitleText,
        isCurrent = this.isCurrent,
        isRead = this.chapter.read,
        isBookmarked = this.chapter.bookmark,
        textColor = textColor,
        bookmarkColor = bookmarkColor,
        language = language,
    )
}

package org.nekomanga.domain.snackbar

import android.content.Context
import androidx.annotation.StringRes

/** Pure domain duration for snackbar display, independent of Material 3. */
enum class SnackbarDuration {
    Short,
    Long,
    Indefinite,
}

data class SnackbarState(
    val message: String? = null,
    @param:StringRes val messageRes: Int? = null,
    @param:StringRes val fieldRes: Int? = null,
    @param:StringRes val prefixRes: Int? = null,
    val snackBarColor: SnackbarColor? = null,
    val actionLabel: String? = null,
    val snackbarDuration: SnackbarDuration = SnackbarDuration.Short,
    @param:StringRes val actionLabelRes: Int? = null,
    val action: (() -> Unit)? = null,
    val dismissAction: (() -> Unit)? = null,
) {
    fun getFormattedMessage(context: Context): String {
        val prefix =
            when (prefixRes == null) {
                true -> ""
                false -> context.getString(prefixRes)
            }

        val message =
            when {
                this.message != null && this.messageRes != null && this.fieldRes != null ->
                    context.getString(this.messageRes, context.getString(this.fieldRes)) +
                        this.message
                this.message != null && this.messageRes != null ->
                    context.getString(this.messageRes, this.message)
                this.messageRes != null && this.fieldRes != null ->
                    context.getString(this.messageRes, context.getString(this.fieldRes))
                this.message != null -> this.message
                this.messageRes != null -> context.getString(this.messageRes)
                else -> ""
            }

        return prefix + message
    }

    fun getFormattedActionLabel(context: Context): String? {
        return when {
            this.actionLabel != null -> this.actionLabel
            this.actionLabelRes != null -> context.getString(this.actionLabelRes)
            else -> null
        }
    }
}

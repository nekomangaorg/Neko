package org.nekomanga.presentation.components.sheets

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedCard
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import eu.kanade.tachiyomi.data.external.ExternalLink
import eu.kanade.tachiyomi.data.external.ExternalLinkLogo
import jp.wasabeef.gap.Gap
import org.nekomanga.presentation.components.icons.toImageVector
import org.nekomanga.presentation.components.theme.ThemeColorState
import org.nekomanga.presentation.theme.Size

@Composable
fun ExternalLinksSheet(
    themeColorState: ThemeColorState,
    externalLinks: List<ExternalLink>,
    onLinkClick: (String, String) -> Unit,
) {
    CompositionLocalProvider(
        LocalRippleConfiguration provides themeColorState.rippleConfiguration,
    ) {
        BaseSheet(themeColor = themeColorState) {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = Size.small),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(Size.small),
            ) {
                externalLinks.chunked(2).forEach {
                    Row(
                        modifier = if (it.size == 1) Modifier else Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Size.small),
                    ) {
                        it.forEach { externalLink ->
                            LinkCard(
                                modifier = if (it.size > 1) Modifier.weight(1f) else Modifier,
                                externalLink = externalLink,
                                onLinkClick = onLinkClick,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LinkCard(
    modifier: Modifier = Modifier,
    externalLink: ExternalLink,
    onLinkClick: (String, String) -> Unit,
) {
    OutlinedCard(
        onClick = { onLinkClick(externalLink.getUrl(), externalLink.name) },
        modifier = modifier.height(Size.huge),
        colors = CardDefaults.outlinedCardColors(containerColor = Color(externalLink.logoColor)),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxHeight()) {
            val logo = externalLink.logo
            val hasLogo =
                externalLink.showLogo &&
                    when (logo) {
                        is ExternalLinkLogo.Vector -> true
                        is ExternalLinkLogo.Resource -> logo.id != 0
                        ExternalLinkLogo.None -> false
                    }
            if (hasLogo) {
                Gap(Size.small)
                val logoModifier =
                    Modifier.size(Size.largePlus).padding(top = Size.tiny, bottom = Size.tiny)
                when (logo) {
                    is ExternalLinkLogo.Vector -> {
                        Image(
                            imageVector = logo.icon.toImageVector(),
                            contentDescription = null,
                            modifier = logoModifier,
                        )
                    }
                    is ExternalLinkLogo.Resource -> {
                        Image(
                            painter = painterResource(id = logo.id),
                            contentDescription = null,
                            modifier = logoModifier,
                        )
                    }
                    ExternalLinkLogo.None -> Unit
                }
                Gap(Size.small)
            } else {
                Gap(Size.smedium)
            }
            Text(
                text = externalLink.name,
                style =
                    MaterialTheme.typography.bodyMedium.copy(
                        color = Color(externalLink.onLogoColor),
                    ),
            )
            Gap(Size.smedium)
        }
    }
}

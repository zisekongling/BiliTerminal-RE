package com.RobinNotBad.BiliClient.activity.settings

import com.RobinNotBad.BiliClient.R
import com.RobinNotBad.BiliClient.ui.appearance.theme.ActiveThemeConfig
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeDefinition
import com.RobinNotBad.BiliClient.ui.appearance.theme.ThemeSource

/** Persisted and temporary selections are deliberately separate everywhere in the library. */
internal class ThemeLibraryPresentation(themes: List<ThemeDefinition>, config: ActiveThemeConfig) {
    val saved = themes.find { it.manifest.id == config.activeThemeId }
    val trying = config.trial?.let { trial -> themes.find { it.manifest.id == trial.candidateThemeId } }
    val choices = themes.sortedBy { if (it.manifest.source == ThemeSource.BUILTIN) 1 else 0 }

    companion object {
        fun sourceLabel(theme: ThemeDefinition): Int = when (theme.manifest.source) {
            ThemeSource.IMPORTED -> R.string.text_theme_tag_imported
            ThemeSource.USER_LOCAL -> R.string.text_theme_library_local
            ThemeSource.BUILTIN -> when {
                theme.legacySchemeKey != null -> R.string.text_theme_library_builtin_colors
                theme.legacyUiStyleKey != null -> R.string.text_theme_library_builtin_style
                else -> R.string.text_theme_tag_builtin
            }
        }
    }
}

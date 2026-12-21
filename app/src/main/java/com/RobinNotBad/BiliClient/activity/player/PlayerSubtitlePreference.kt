package com.RobinNotBad.BiliClient.activity.player

/** 同一互动观看的显式字幕选择；具体字幕轨、URL 和游标仍然属于各自的 CID。 */
internal class PlayerSubtitlePreference {
    sealed interface Choice {
        data object Off : Choice
        data class Track(val language: String, val isAi: Boolean) : Choice {
            fun matches(label: String?, ai: Boolean): Boolean =
                language.isNotBlank() && label?.trim() == language && ai == isAi
        }
    }

    var choice: Choice? = null
        private set
    var hasExplicitChoiceOnSource = false
        private set
    private var continuingInteraction = false
    private var pickerShown = false

    val carriedChoice: Choice?
        get() = if (continuingInteraction) choice else null

    val mayPromptAutomatically: Boolean
        get() = !pickerShown && choice == null

    fun resetSource(interactionBranch: Boolean) {
        continuingInteraction = interactionBranch
        hasExplicitChoiceOnSource = false
        if (!interactionBranch) {
            choice = null
            pickerShown = false
        }
    }

    fun notePickerShown() { pickerShown = true }

    fun choose(language: String?, isAi: Boolean, off: Boolean) {
        hasExplicitChoiceOnSource = true
        choice = if (off) Choice.Off else Choice.Track(language.orEmpty().trim(), isAi)
    }
}

package com.RobinNotBad.BiliClient.ui.appearance.theme

import org.json.JSONObject

/**
 * Versioned native presentation modules. A theme can parameterize one built-in surface,
 * never supply code, content, navigation, or resource identifiers from the device.
 * Raw JSON is discarded after validation; nothing is parsed on a draw/touch path.
 */
data class NativeThemeModules(
    val player: PlayerControlsV2? = null,
    val menu: MenuWheelV2? = null,
    val quickPanel: QuickPanelV1? = null,
    val message: MessagePresentationV2? = null,
    /** Trusted install ID selected by the resolver, never parsed from a theme. */
    val quickPanelOwner: String? = null
) {
    fun toJson() = JSONObject().apply {
        player?.let { put(PLAYER, it.toJson()) }
        menu?.let { put(MENU, it.toJson()) }
        quickPanel?.let { put(QUICK_PANEL, it.toJson()) }
        message?.let { put(MESSAGE, it.toJson()) }
    }

    /** A child replaces a whole module, not individual fields; its omitted siblings inherit. */
    fun overlay(child: NativeThemeModules, owner: String): NativeThemeModules = NativeThemeModules(
        player = child.player ?: player,
        menu = child.menu ?: menu,
        quickPanel = child.quickPanel ?: quickPanel,
        message = child.message ?: message,
        quickPanelOwner = if (child.quickPanel == null) quickPanelOwner else owner
    )

    fun validate(definition: ThemeDefinition): List<String> {
        val manifest = definition.manifest
        val keys = setOfNotNull(player?.let { PLAYER }, menu?.let { MENU },
            quickPanel?.let { QUICK_PANEL }, message?.let { MESSAGE })
        val errors = ArrayList<String>()
        for (key in CAPABILITIES) {
            val count = manifest.requires.count { it == key } + manifest.optional.count { it == key }
            if (count > 1 || (key in keys && count != 1) || (key in manifest.requires && key !in keys))
                errors += "nativeModules.$key: expected one declared capability and its required payload"
        }
        // A child may use its parent's registered layouts. Standalone required modules must
        // provide a functioning base surface rather than passing import with a no-op.
        if (manifest.extendsThemeId == null) {
            if (PLAYER in manifest.requires && !ThemeModuleSlot.PLAYER.hasPayload(definition))
                errors += "nativeModules.$PLAYER: player.hud or four player.controls layouts are required"
            if (MENU in manifest.requires && !ThemeModuleSlot.MENU.hasPayload(definition))
                errors += "nativeModules.$MENU: menu.surface layout is required"
        }
        // Programmatic registrations take the same strict validation path as ZIP import.
        if (keys.isNotEmpty() && errors.isEmpty()) {
            runCatching { decode(JSONObject().put(FIELD, toJson()), manifest) }.exceptionOrNull()?.let {
                errors += it.message ?: "nativeModules: invalid module"
            }
        }
        quickPanel?.let { errors += it.validateSettings(definition.settings) }
        return errors
    }

    companion object {
        const val FIELD = "nativeModules"
        const val PLAYER = "player.controls_v2"
        const val MENU = "menu.wheel_v2"
        const val QUICK_PANEL = "navigation.quick_panel_v1"
        const val MESSAGE = "message.presentation_v2"
        val CAPABILITIES = setOf(PLAYER, MENU, QUICK_PANEL, MESSAGE)
        private val ID = Regex("[a-z][a-z0-9_]*(?:\\.[a-z][a-z0-9_]*)+_v[1-9][0-9]{0,2}")

        fun decode(theme: JSONObject, manifest: ThemeManifest): NativeThemeModules {
            if (!theme.has(FIELD)) return NativeThemeModules()
            val modules = theme.getJSONObject(FIELD)
            require(modules.length() <= 16) { "nativeModules: more than 16 module IDs" }
            var player: PlayerControlsV2? = null
            var menu: MenuWheelV2? = null
            var panel: QuickPanelV1? = null
            var message: MessagePresentationV2? = null
            modules.keys().forEach { key ->
                require(key.length <= 96 && ID.matches(key)) { "nativeModules: invalid versioned module ID" }
                val count = manifest.requires.count { it == key } + manifest.optional.count { it == key }
                require(count == 1) { "nativeModules.$key: declare exactly once in manifest.requires or optional" }
                val obj = modules.getJSONObject(key)
                when (key) {
                    PLAYER -> player = PlayerControlsV2.decode(obj)
                    MENU -> menu = MenuWheelV2.decode(obj)
                    QUICK_PANEL -> panel = QuickPanelV1.decode(obj)
                    MESSAGE -> message = MessagePresentationV2.decode(obj)
                    else -> require(key in manifest.optional) { "nativeModules: unsupported required capability $key" }
                }
            }
            return NativeThemeModules(player, menu, panel, message)
        }
    }
}

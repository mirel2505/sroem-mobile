package com.opensro.mobile.input

data class SroKey(
    val label: String,
    val shortLabel: String,
    val domKey: String,
    val domCode: String,
    val vkCode: Int,
    val holdable: Boolean = false,
    /** NIX ignores untrusted (JS-dispatched) key events, so its hotkeys must go through native dispatch. */
    val nativeOnly: Boolean = false,
) {
    /** Stable identifier used for persisted bindings. */
    val id: String get() = domCode
}

/**
 * Key definitions aligned with OpenSRO `apps/client-next/src/engine/foundation/ui/input-options.ts`.
 */
object SroKeys {
    val HOTBAR_SLOTS: List<SroKey> = listOf(
        SroKey("Slot 1", "1", "1", "Digit1", 49),
        SroKey("Slot 2", "2", "2", "Digit2", 50),
        SroKey("Slot 3", "3", "3", "Digit3", 51),
        SroKey("Slot 4", "4", "4", "Digit4", 52),
        SroKey("Slot 5", "5", "5", "Digit5", 53),
        SroKey("Slot 6", "6", "6", "Digit6", 54),
        SroKey("Slot 7", "7", "7", "Digit7", 55),
        SroKey("Slot 8", "8", "8", "Digit8", 56),
        SroKey("Slot 9", "9", "9", "Digit9", 57),
        SroKey("Slot 0", "0", "0", "Digit0", 48),
    )

    val HOTBAR_PAGES: List<SroKey> = listOf(
        SroKey("Bar 1", "F1", "F1", "F1", 112),
        SroKey("Bar 2", "F2", "F2", "F2", 113),
        SroKey("Bar 3", "F3", "F3", "F3", 114),
        SroKey("Bar 4", "F4", "F4", "F4", 115),
    )

    val PICKUP = SroKey("Pick", "G", "g", "KeyG", 71)
    val BERSERK = SroKey("Zerk", "Tab", "Tab", "Tab", 9)
    val SIT = SroKey("Sit", "N", "n", "KeyN", 78)
    val MACRO = SroKey("Macro", "T", "t", "KeyT", 84)
    val DROP_NAMES = SroKey("Drops", "Z", "z", "KeyZ", 90, holdable = true)
    val HIDE_PLAYERS = SroKey("Hide", "V", "v", "KeyV", 86, holdable = true)
    val CHAT = SroKey("Chat", "↵", "Enter", "Enter", 13)
    val ESCAPE = SroKey("Esc", "Esc", "Escape", "Escape", 27)

    val COMBAT_ACTIONS: List<SroKey> = listOf(
        PICKUP,
        BERSERK,
        SIT,
        MACRO,
        DROP_NAMES,
        HIDE_PLAYERS,
        CHAT,
        ESCAPE,
    )

    val BOT_MINIMIZE = SroKey("Bot Min", "F6", "F6", "F6", 117, nativeOnly = true)
    val BOT_FOLD = SroKey("Bot Fold", "F7", "F7", "F7", 118, nativeOnly = true)
    val BOT_TOGGLE = SroKey("Bot Start/Stop", "F8", "F8", "F8", 119, nativeOnly = true)

    val BOT_HOTKEYS: List<SroKey> = listOf(
        BOT_MINIMIZE,
        BOT_FOLD,
        BOT_TOGGLE,
    )

    val INVENTORY = SroKey("Inv", "I", "i", "KeyI", 73)
    val SKILLS = SroKey("Skill", "S", "s", "KeyS", 83)
    val CHARACTER = SroKey("Char", "C", "c", "KeyC", 67)
    val ACTIONS = SroKey("Act", "A", "a", "KeyA", 65)
    val WORLD_MAP = SroKey("Map", "M", "m", "KeyM", 77)
    val QUESTS = SroKey("Quest", "Q", "q", "KeyQ", 81)
    val PARTY = SroKey("Party", "P", "p", "KeyP", 80)

    val WINDOW_TOGGLES: List<SroKey> = listOf(
        INVENTORY,
        SKILLS,
        CHARACTER,
        ACTIONS,
        WORLD_MAP,
        QUESTS,
        PARTY,
    )

    val ARROW_UP = SroKey("Up", "↑", "ArrowUp", "ArrowUp", 38, holdable = true)
    val ARROW_DOWN = SroKey("Down", "↓", "ArrowDown", "ArrowDown", 40, holdable = true)
    val ARROW_LEFT = SroKey("Left", "←", "ArrowLeft", "ArrowLeft", 37, holdable = true)
    val ARROW_RIGHT = SroKey("Right", "→", "ArrowRight", "ArrowRight", 39, holdable = true)

    val DPAD: List<SroKey> = listOf(
        ARROW_UP,
        ARROW_DOWN,
        ARROW_LEFT,
        ARROW_RIGHT,
    )

    val ALL_KEYS: List<SroKey> =
        HOTBAR_SLOTS + HOTBAR_PAGES + COMBAT_ACTIONS + WINDOW_TOGGLES + DPAD + BOT_HOTKEYS

    private val byIdMap: Map<String, SroKey> by lazy { ALL_KEYS.associateBy { it.id } }

    fun byId(id: String): SroKey? = byIdMap[id]
}

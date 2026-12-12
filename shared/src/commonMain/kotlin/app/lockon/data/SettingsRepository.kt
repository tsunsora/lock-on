package app.lockon.data

import app.lockon.data.db.MetaDao
import app.lockon.data.db.MetaEntity
import app.lockon.model.CardSort
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Light, dark, or whatever the system uses. */
enum class ThemeChoice(val label: String) { SYSTEM("System"), LIGHT("Sky"), DARK("Twilight") }

/**
 * How Material You colours are built from the system's accent (UX rule V3a), after Material's own
 * scheme styles. [TONAL_SPOT] is the system's own, a calm accent with quiet tinted surfaces.
 */
enum class ColorStyle(val label: String) {
    TONAL_SPOT("Tonal spot"), NEUTRAL("Neutral"), VIBRANT("Vibrant"), EXPRESSIVE("Expressive")
}

/** [rgb] as six hex digits, such as "6750A4". */
fun hexRgb(rgb: Int): String = (rgb and 0xFFFFFF).toString(16).padStart(6, '0').uppercase()

/**
 * The theme colour until another is picked: Material's baseline purple, the seed Metrolist defaults to,
 * so Lock On starts in the same Material colours wherever the system has no accent of its own.
 */
const val DEFAULT_THEME_COLOR: Int = 0x6750A4

/** A colour written as six hex digits, with or without a leading #, as 0xRRGGBB; null for anything else. */
fun parseHexRgb(text: String?): Int? = text?.trim()?.removePrefix("#")
    ?.takeIf { it.length == 6 && it.all { c -> c.isDigit() || c.lowercaseChar() in 'a'..'f' } }?.toInt(16)

/** Animations as the system asks, always reduced, or always full. */
enum class MotionChoice(val label: String) { SYSTEM("System"), REDUCED("Reduced"), FULL("Full") }

/** Where Lock On opens. [LAST] is wherever the person left it. */
enum class StartChoice(val label: String) { DECKS("Decks"), CARDS("Cards"), LAST("Last screen") }

/** How big everything is drawn, as a multiple of the platform's own size. */
enum class InterfaceSize(val label: String, val scale: Float) {
    SMALL("Small", 0.9f), DEFAULT("Default", 1f), LARGE("Large", 1.12f), LARGER("Larger", 1.25f)
}

/** A button on the deck editor's bar on phones. */
enum class EditorBarItem(val label: String) { MORE("More"), ADD("Add"), DECK("Deck") }

/** The deck editor's bar on phones, left to right. Its pages slide in the same order. */
enum class EditorBarOrder(val items: List<EditorBarItem>) {
    MORE_ADD_DECK(listOf(EditorBarItem.MORE, EditorBarItem.ADD, EditorBarItem.DECK)),
    MORE_DECK_ADD(listOf(EditorBarItem.MORE, EditorBarItem.DECK, EditorBarItem.ADD)),
    ADD_MORE_DECK(listOf(EditorBarItem.ADD, EditorBarItem.MORE, EditorBarItem.DECK)),
    DECK_MORE_ADD(listOf(EditorBarItem.DECK, EditorBarItem.MORE, EditorBarItem.ADD)),
    ADD_DECK_MORE(listOf(EditorBarItem.ADD, EditorBarItem.DECK, EditorBarItem.MORE)),
    DECK_ADD_MORE(listOf(EditorBarItem.DECK, EditorBarItem.ADD, EditorBarItem.MORE));

    val label: String get() = items.joinToString(" · ") { it.label }
}

/** A section the deck editor's More button holds on phones, with its tab number in the editor. */
enum class EditorMoreItem(val label: String, val tab: Int) {
    ANALYSIS("Analysis", 2), TEST("Test", 3), MATCHES("Matches", 4), VERSIONS("Versions", 5), EXPORT("Export", 6), TEXT("Edit as text", 7)
}

/**
 * This device's preferences. Merging leaves them alone, so a phone and a computer can each look the
 * way their owner likes; making one device match another copies them over with everything else.
 */
class SettingsRepository(
    private val meta: MetaDao,
    private val defaultDeckAsCards: Boolean = app.lockon.platform.isMobile,
) {
    private val _theme = MutableStateFlow(ThemeChoice.SYSTEM)
    private val _motion = MutableStateFlow(MotionChoice.SYSTEM)
    private val _start = MutableStateFlow(StartChoice.DECKS)
    private val _lastTab = MutableStateFlow<String?>(null)
    private val _deckTabs = MutableStateFlow<List<String>>(emptyList())
    private val _size = MutableStateFlow(InterfaceSize.DEFAULT)
    private val _catalogChecks = MutableStateFlow(true)
    private val _autoDeckColors = MutableStateFlow(true)
    private val _editorSplit = MutableStateFlow<Float?>(null)
    private val _welcomed = MutableStateFlow(true)
    private val _editorBar = MutableStateFlow(EditorBarOrder.DECK_ADD_MORE)
    private val _moreHidden = MutableStateFlow<Set<EditorMoreItem>>(emptySet())
    private val _cardSort = MutableStateFlow(CardSort.NUMBER)
    private val _deckAsCards = MutableStateFlow(defaultDeckAsCards)
    private val _systemColors = MutableStateFlow(true)
    private val _colorStyle = MutableStateFlow(ColorStyle.TONAL_SPOT)
    private val _pureBlack = MutableStateFlow(false)
    private val _themeColor = MutableStateFlow<Int?>(DEFAULT_THEME_COLOR)
    private val _syncShown = MutableStateFlow(true)
    private val _navLabels = MutableStateFlow(true)
    private val _barExtras = MutableStateFlow(false)

    val theme: StateFlow<ThemeChoice> = _theme.asStateFlow()
    val motion: StateFlow<MotionChoice> = _motion.asStateFlow()
    val start: StateFlow<StartChoice> = _start.asStateFlow()
    /** The tab open when Lock On was last used, for [StartChoice.LAST]. */
    val lastTab: StateFlow<String?> = _lastTab.asStateFlow()
    /** The decks open in tabs on desktop when Lock On was last used, left to right. */
    val deckTabs: StateFlow<List<String>> = _deckTabs.asStateFlow()
    val size: StateFlow<InterfaceSize> = _size.asStateFlow()
    /** Whether Lock On looks for a newer official card list once a week. On unless turned off. */
    val catalogChecks: StateFlow<Boolean> = _catalogChecks.asStateFlow()
    /** Whether the editor's "Deck colors only" filter turns on once a deck reaches its color limit. On unless turned off. */
    val autoDeckColors: StateFlow<Boolean> = _autoDeckColors.asStateFlow()
    /** How much of a wide deck editor the card list takes, the same for every deck; null for the default. */
    val editorSplit: StateFlow<Float?> = _editorSplit.asStateFlow()
    /** Whether the welcome tour has been seen or skipped; false only on a fresh install. */
    val welcomed: StateFlow<Boolean> = _welcomed.asStateFlow()
    val editorBar: StateFlow<EditorBarOrder> = _editorBar.asStateFlow()
    /** The sections left out of the phone editor's More menu. At least one always stays in it. */
    val moreHidden: StateFlow<Set<EditorMoreItem>> = _moreHidden.asStateFlow()
    /** The order the Cards screen lists cards in until another is picked there. */
    val cardSort: StateFlow<CardSort> = _cardSort.asStateFlow()
    /** Whether the editor opens decks as whole card images instead of a list. */
    val deckAsCards: StateFlow<Boolean> = _deckAsCards.asStateFlow()
    /** Whether the palette comes from the system's accent (Material You colours) where it has one. On unless turned off. */
    val systemColors: StateFlow<Boolean> = _systemColors.asStateFlow()
    /** How Material You colours are built from the accent. */
    val colorStyle: StateFlow<ColorStyle> = _colorStyle.asStateFlow()
    /** Whether the dark theme's ground is pure black, for OLED screens. Off unless turned on. */
    val pureBlack: StateFlow<Boolean> = _pureBlack.asStateFlow()
    /**
     * The colour, as 0xRRGGBB, that Material colours are built from when the system's accent isn't in use
     * (Material You colours off, or none on this device); null for Sky and Twilight's own. Until one is
     * picked it is [DEFAULT_THEME_COLOR]; picking Sky and Twilight is kept as an empty value.
     */
    val themeColor: StateFlow<Int?> = _themeColor.asStateFlow()
    /**
     * Whether Sync has its own button in the navigation. On unless turned off; when off, Sync still
     * runs in the background and opens from Settings. Kept per device, like where Lock On was left.
     */
    val syncShown: StateFlow<Boolean> = _syncShown.asStateFlow()
    /** Whether the phone's bottom bar shows a label under each icon. On unless turned off; off, the bar is shorter. Per device. */
    val navLabels: StateFlow<Boolean> = _navLabels.asStateFlow()
    /**
     * Whether Analysis and Test get buttons of their own on the phone editor's bar, beside More. Off unless
     * turned on: they sit in the More menu with the other sections, so the bar keeps three buttons.
     */
    val barExtras: StateFlow<Boolean> = _barExtras.asStateFlow()

    suspend fun load() {
        _theme.value = enumOr(meta.get(KEY_THEME), ThemeChoice.SYSTEM)
        _motion.value = enumOr(meta.get(KEY_MOTION), MotionChoice.SYSTEM)
        _start.value = enumOr(meta.get(KEY_START), StartChoice.DECKS)
        _lastTab.value = meta.get(KEY_LAST_TAB)
        _deckTabs.value = meta.get(KEY_DECK_TABS).orEmpty().split(',').filter { it.isNotEmpty() }
        _size.value = enumOr(meta.get(KEY_SIZE), InterfaceSize.DEFAULT)
        _catalogChecks.value = meta.get(KEY_CATALOG_CHECKS) != "false"
        _autoDeckColors.value = meta.get(KEY_AUTO_DECK_COLORS) != "false"
        _editorSplit.value = meta.get(KEY_EDITOR_SPLIT)?.toFloatOrNull()
        _editorBar.value = enumOr(meta.get(KEY_EDITOR_BAR), EditorBarOrder.DECK_ADD_MORE)
        _cardSort.value = enumOr(meta.get(KEY_CARD_SORT), CardSort.NUMBER)
        _deckAsCards.value = meta.get(KEY_DECK_AS_CARDS)?.toBooleanStrictOrNull() ?: defaultDeckAsCards
        _systemColors.value = meta.get(KEY_SYSTEM_COLORS) != "false"
        _colorStyle.value = enumOr(meta.get(KEY_COLOR_STYLE), ColorStyle.TONAL_SPOT)
        _pureBlack.value = meta.get(KEY_PURE_BLACK) == "true"
        _themeColor.value = meta.get(KEY_THEME_COLOR).let { if (it == null) DEFAULT_THEME_COLOR else parseHexRgb(it) }
        _syncShown.value = meta.get(KEY_SYNC_SHOWN) != "false"
        _navLabels.value = meta.get(KEY_NAV_LABELS) != "false"
        _barExtras.value = meta.get(KEY_BAR_EXTRAS) == "true"
        _moreHidden.value = meta.get(KEY_MORE_HIDDEN).orEmpty().split(',')
            .mapNotNull { name -> EditorMoreItem.entries.firstOrNull { it.name == name } }.toSet()
            .takeIf { it.size < EditorMoreItem.entries.size }.orEmpty()
        // Lock On remembers its last tab from the first launch on, so a stored tab means someone
        // used it before the tour existed and needs no welcome.
        _welcomed.value = meta.get(KEY_WELCOMED)?.toBooleanStrictOrNull() ?: (_lastTab.value != null)
        meta.put(MetaEntity(KEY_WELCOMED, _welcomed.value.toString()))
    }

    suspend fun setTheme(choice: ThemeChoice) { _theme.value = choice; meta.put(MetaEntity(KEY_THEME, choice.name)) }
    suspend fun setMotion(choice: MotionChoice) { _motion.value = choice; meta.put(MetaEntity(KEY_MOTION, choice.name)) }
    suspend fun setStart(choice: StartChoice) { _start.value = choice; meta.put(MetaEntity(KEY_START, choice.name)) }
    suspend fun setLastTab(tab: String) {
        if (_lastTab.value == tab) return
        _lastTab.value = tab
        meta.put(MetaEntity(KEY_LAST_TAB, tab))
    }
    suspend fun setDeckTabs(deckIds: List<String>) {
        if (_deckTabs.value == deckIds) return
        _deckTabs.value = deckIds
        meta.put(MetaEntity(KEY_DECK_TABS, deckIds.joinToString(",")))
    }
    suspend fun setSize(size: InterfaceSize) { _size.value = size; meta.put(MetaEntity(KEY_SIZE, size.name)) }
    suspend fun setWelcomed() { _welcomed.value = true; meta.put(MetaEntity(KEY_WELCOMED, "true")) }
    suspend fun setEditorBar(order: EditorBarOrder) { _editorBar.value = order; meta.put(MetaEntity(KEY_EDITOR_BAR, order.name)) }
    /** Shows or hides [item] in the More menu; returns false, changing nothing, when it is the last one shown. */
    suspend fun setMoreShown(item: EditorMoreItem, shown: Boolean): Boolean {
        val next = if (shown) _moreHidden.value - item else _moreHidden.value + item
        if (next.size == EditorMoreItem.entries.size) return false
        _moreHidden.value = next
        meta.put(MetaEntity(KEY_MORE_HIDDEN, next.joinToString(",") { it.name }))
        return true
    }
    suspend fun setCatalogChecks(on: Boolean) { _catalogChecks.value = on; meta.put(MetaEntity(KEY_CATALOG_CHECKS, on.toString())) }
    /** Null goes back to the default split. */
    suspend fun setEditorSplit(split: Float?) { _editorSplit.value = split; meta.put(MetaEntity(KEY_EDITOR_SPLIT, split?.toString().orEmpty())) }
    suspend fun setDeckAsCards(on: Boolean) { _deckAsCards.value = on; meta.put(MetaEntity(KEY_DECK_AS_CARDS, on.toString())) }
    suspend fun setCardSort(sort: CardSort) { _cardSort.value = sort; meta.put(MetaEntity(KEY_CARD_SORT, sort.name)) }
    suspend fun setSystemColors(on: Boolean) { _systemColors.value = on; meta.put(MetaEntity(KEY_SYSTEM_COLORS, on.toString())) }
    suspend fun setColorStyle(style: ColorStyle) { _colorStyle.value = style; meta.put(MetaEntity(KEY_COLOR_STYLE, style.name)) }
    suspend fun setPureBlack(on: Boolean) { _pureBlack.value = on; meta.put(MetaEntity(KEY_PURE_BLACK, on.toString())) }
    /** Null goes back to Sky and Twilight's own colours. */
    suspend fun setThemeColor(rgb: Int?) {
        val color = rgb?.and(0xFFFFFF)
        _themeColor.value = color
        meta.put(MetaEntity(KEY_THEME_COLOR, color?.let(::hexRgb).orEmpty()))
    }
    suspend fun setBarExtras(on: Boolean) { _barExtras.value = on; meta.put(MetaEntity(KEY_BAR_EXTRAS, on.toString())) }
    suspend fun setNavLabels(on: Boolean) { _navLabels.value = on; meta.put(MetaEntity(KEY_NAV_LABELS, on.toString())) }
    suspend fun setSyncShown(on: Boolean) { _syncShown.value = on; meta.put(MetaEntity(KEY_SYNC_SHOWN, on.toString())) }
    suspend fun setAutoDeckColors(on: Boolean) { _autoDeckColors.value = on; meta.put(MetaEntity(KEY_AUTO_DECK_COLORS, on.toString())) }

    /** The preferences a device takes on when it's made to match this one. Where Lock On was left and the welcome tour stay per device. */
    fun synced(): Map<String, String> = mapOf(
        KEY_THEME to _theme.value.name,
        KEY_SYSTEM_COLORS to _systemColors.value.toString(),
        KEY_COLOR_STYLE to _colorStyle.value.name,
        KEY_PURE_BLACK to _pureBlack.value.toString(),
        KEY_THEME_COLOR to _themeColor.value?.let(::hexRgb).orEmpty(),
        KEY_MOTION to _motion.value.name,
        KEY_START to _start.value.name,
        KEY_SIZE to _size.value.name,
        KEY_CATALOG_CHECKS to _catalogChecks.value.toString(),
        KEY_AUTO_DECK_COLORS to _autoDeckColors.value.toString(),
        KEY_CARD_SORT to _cardSort.value.name,
    )

    /** Takes on another device's [synced] preferences; keys this version doesn't know are skipped. */
    suspend fun applySynced(values: Map<String, String>) {
        values[KEY_THEME]?.let { setTheme(enumOr(it, _theme.value)) }
        values[KEY_SYSTEM_COLORS]?.toBooleanStrictOrNull()?.let { setSystemColors(it) }
        values[KEY_COLOR_STYLE]?.let { setColorStyle(enumOr(it, _colorStyle.value)) }
        values[KEY_PURE_BLACK]?.toBooleanStrictOrNull()?.let { setPureBlack(it) }
        values[KEY_THEME_COLOR]?.let { setThemeColor(parseHexRgb(it)) }
        values[KEY_MOTION]?.let { setMotion(enumOr(it, _motion.value)) }
        values[KEY_START]?.let { setStart(enumOr(it, _start.value)) }
        values[KEY_SIZE]?.let { setSize(enumOr(it, _size.value)) }
        values[KEY_CATALOG_CHECKS]?.toBooleanStrictOrNull()?.let { setCatalogChecks(it) }
        values[KEY_AUTO_DECK_COLORS]?.toBooleanStrictOrNull()?.let { setAutoDeckColors(it) }
        values[KEY_CARD_SORT]?.let { setCardSort(enumOr(it, _cardSort.value)) }
    }

    private inline fun <reified E : Enum<E>> enumOr(stored: String?, default: E): E =
        stored?.let { s -> enumValues<E>().firstOrNull { it.name == s } } ?: default

    private companion object {
        const val KEY_THEME = "settings.theme"
        const val KEY_MOTION = "settings.motion"
        const val KEY_START = "settings.start"
        const val KEY_LAST_TAB = "settings.lastTab"
        const val KEY_DECK_TABS = "settings.deckTabs"
        const val KEY_SIZE = "settings.size"
        const val KEY_CATALOG_CHECKS = "settings.catalogChecks"
        const val KEY_AUTO_DECK_COLORS = "settings.autoDeckColors"
        // Its key from before it moved here, so a divider already placed stays put.
        const val KEY_EDITOR_SPLIT = "ui.deckEditor.split"
        const val KEY_WELCOMED = "settings.welcomed"
        const val KEY_EDITOR_BAR = "settings.editorBar"
        const val KEY_MORE_HIDDEN = "settings.editorMoreHidden"
        const val KEY_CARD_SORT = "settings.cardSort"
        const val KEY_DECK_AS_CARDS = "settings.deckAsCards"
        const val KEY_SYSTEM_COLORS = "settings.systemColors"
        const val KEY_COLOR_STYLE = "settings.colorStyle"
        const val KEY_PURE_BLACK = "settings.pureBlack"
        const val KEY_THEME_COLOR = "settings.themeColor"
        const val KEY_SYNC_SHOWN = "settings.syncShown"
        const val KEY_NAV_LABELS = "settings.navLabels"
        const val KEY_BAR_EXTRAS = "settings.editorBarExtras"
    }
}

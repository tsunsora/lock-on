package app.lockon

import androidx.room.Room
import app.lockon.data.ColorStyle
import app.lockon.data.DEFAULT_THEME_COLOR
import app.lockon.data.SettingsRepository
import app.lockon.data.ThemeChoice
import app.lockon.data.db.LockOnDatabase
import kotlinx.coroutines.test.runTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The colours Lock On starts in, after Metrolist's defaults, and that a colour someone picked stays theirs. */
class ThemeDefaultsTest {
    private fun fresh() = SettingsRepository(LockOnDatabase.build(Room.inMemoryDatabaseBuilder<LockOnDatabase>()).metaDao())

    @Test
    fun startsInMetrolistsDefaults() = runTest {
        val settings = fresh().apply { load() }
        assertEquals(ThemeChoice.SYSTEM, settings.theme.value)
        assertTrue(settings.systemColors.value)
        assertEquals(ColorStyle.TONAL_SPOT, settings.colorStyle.value)
        assertFalse(settings.pureBlack.value)
        assertEquals(0x6750A4, DEFAULT_THEME_COLOR)
        assertEquals(DEFAULT_THEME_COLOR, settings.themeColor.value)
    }

    @Test
    fun pickedColorsAreKept() = runTest {
        val db = LockOnDatabase.build(Room.inMemoryDatabaseBuilder<LockOnDatabase>())
        SettingsRepository(db.metaDao()).setThemeColor(0x386A20)
        assertEquals(0x386A20, SettingsRepository(db.metaDao()).apply { load() }.themeColor.value)

        SettingsRepository(db.metaDao()).setThemeColor(null)
        assertNull(SettingsRepository(db.metaDao()).apply { load() }.themeColor.value, "Sky and Twilight, once picked, stay picked")
    }
}

package app.readshelf.ui.theme

import android.content.Context
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

/** Colour themes, matching the R1 creations. [System] uses Android's wallpaper colours. */
enum class AppTheme(val label: String, val seed: Color, val accent: Color, val darkBg: Color, val lightBg: Color) {
    Rabbit("Rabbit", Color(0xFFFF4D06), Color(0xFFFFB38A), Color(0xFF121212), Color(0xFFFFF6F0)),
    Ocean("Ocean", Color(0xFF0B7FAB), Color(0xFF4FD1C5), Color(0xFF0A1A24), Color(0xFFF0F8FC)),
    Forest("Forest", Color(0xFF2E7D32), Color(0xFFA5D6A7), Color(0xFF0F1A10), Color(0xFFF3F8F1)),
    Sakura("Sakura", Color(0xFFD81B60), Color(0xFFF8BBD0), Color(0xFF1E1216), Color(0xFFFFF3F7)),
    Violet("Violet", Color(0xFF6A1B9A), Color(0xFFCE93D8), Color(0xFF16101E), Color(0xFFF8F2FC)),
    Mono("Mono", Color(0xFF424242), Color(0xFFBDBDBD), Color(0xFF0E0E0E), Color(0xFFFAFAFA)),
    Paper("Paper", Color(0xFF8A5A2B), Color(0xFFD7B98E), Color(0xFF1C1813), Color(0xFFF7F1E3)),
    System("System colours", Color(0xFF6750A4), Color(0xFFD0BCFF), Color(0xFF141218), Color(0xFFFEF7FF)),
}

enum class DarkMode(val label: String) { SYSTEM("Follow system"), LIGHT("Light"), DARK("Dark"), BLACK("True black") }

enum class AppFont(val label: String, val family: FontFamily) {
    Sans("Sans", FontFamily.SansSerif),
    Serif("Serif (bookish)", FontFamily.Serif),
    Mono("Monospace", FontFamily.Monospace),
    Hand("Handwritten", FontFamily.Cursive),
}

enum class TextSize(val label: String, val scale: Float) { SMALL("Small", 0.9f), NORMAL("Normal", 1f), LARGE("Large", 1.15f) }

enum class LibraryView(val label: String) { LIST("List"), GRID("Grid"), CARDS("Cards") }

data class Appearance(
    val theme: AppTheme = AppTheme.Rabbit,
    val dark: DarkMode = DarkMode.SYSTEM,
    val font: AppFont = AppFont.Sans,
    val textSize: TextSize = TextSize.NORMAL,
    val libraryView: LibraryView = LibraryView.LIST,
    val goalBooksPerYear: Int = 24,
    val goalMinutesPerDay: Int = 20,
)

private val Context.appearanceStore by preferencesDataStore("appearance")

class AppearanceStore(private val context: Context) {
    private val kTheme = stringPreferencesKey("theme")
    private val kDark = stringPreferencesKey("dark")
    private val kFont = stringPreferencesKey("font")
    private val kSize = stringPreferencesKey("size")
    private val kView = stringPreferencesKey("view")
    private val kGoalBooks = intPreferencesKey("goal_books")
    private val kGoalMins = intPreferencesKey("goal_minutes")

    private inline fun <reified E : Enum<E>> parse(v: String?, d: E): E =
        v?.let { s -> enumValues<E>().firstOrNull { it.name == s } } ?: d

    val flow: Flow<Appearance> = context.appearanceStore.data.map { p ->
        val d = Appearance()
        Appearance(parse(p[kTheme], d.theme), parse(p[kDark], d.dark), parse(p[kFont], d.font),
            parse(p[kSize], d.textSize), parse(p[kView], d.libraryView),
            p[kGoalBooks] ?: d.goalBooksPerYear, p[kGoalMins] ?: d.goalMinutesPerDay)
    }

    suspend fun save(a: Appearance) = context.appearanceStore.edit { p ->
        p[kTheme] = a.theme.name; p[kDark] = a.dark.name; p[kFont] = a.font.name
        p[kSize] = a.textSize.name; p[kView] = a.libraryView.name
        p[kGoalBooks] = a.goalBooksPerYear; p[kGoalMins] = a.goalMinutesPerDay
    }
}

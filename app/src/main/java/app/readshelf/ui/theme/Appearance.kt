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

/**
 * Colour themes. [System] uses Android's wallpaper colours. [colors] is the multi-colour palette used for the
 * dashboard's gradients, charts and tiles; single-colour themes still get a matching palette.
 */
enum class AppTheme(
    val label: String, val seed: Color, val accent: Color, val darkBg: Color, val lightBg: Color,
    val colors: List<Color> = emptyList(), val multi: Boolean = false,
) {
    Rabbit("Rabbit", Color(0xFFFF4D06), Color(0xFFFFB38A), Color(0xFF121212), Color(0xFFFFF6F0),
        hex(0xFFFF4D06, 0xFFFF8F00, 0xFFFFC400, 0xFFE64A19, 0xFF8D6E63, 0xFFFF7043)),
    Ocean("Ocean", Color(0xFF0B7FAB), Color(0xFF4FD1C5), Color(0xFF0A1A24), Color(0xFFF0F8FC),
        hex(0xFF0B7FAB, 0xFF26C6DA, 0xFF4FD1C5, 0xFF1565C0, 0xFF00897B, 0xFF5C6BC0)),
    Forest("Forest", Color(0xFF2E7D32), Color(0xFFA5D6A7), Color(0xFF0F1A10), Color(0xFFF3F8F1),
        hex(0xFF2E7D32, 0xFF7CB342, 0xFFC0CA33, 0xFF00897B, 0xFF6D4C41, 0xFF43A047)),
    Sakura("Sakura", Color(0xFFD81B60), Color(0xFFF8BBD0), Color(0xFF1E1216), Color(0xFFFFF3F7),
        hex(0xFFD81B60, 0xFFF06292, 0xFFBA68C8, 0xFFFF8A80, 0xFF9575CD, 0xFFEC407A)),
    Violet("Violet", Color(0xFF6A1B9A), Color(0xFFCE93D8), Color(0xFF16101E), Color(0xFFF8F2FC),
        hex(0xFF6A1B9A, 0xFF8E24AA, 0xFFAB47BC, 0xFF5E35B1, 0xFFEC407A, 0xFF7986CB)),
    Mono("Mono", Color(0xFF424242), Color(0xFFBDBDBD), Color(0xFF0E0E0E), Color(0xFFFAFAFA),
        hex(0xFF424242, 0xFF757575, 0xFF9E9E9E, 0xFF616161, 0xFFBDBDBD, 0xFF212121)),
    Paper("Paper", Color(0xFF8A5A2B), Color(0xFFD7B98E), Color(0xFF1C1813), Color(0xFFF7F1E3),
        hex(0xFF8A5A2B, 0xFFC08A4D, 0xFF6D8B74, 0xFFB5651D, 0xFF7B6D8D, 0xFFA1887F)),
    Sunset("Sunset", Color(0xFFF4511E), Color(0xFFFFB74D), Color(0xFF1A0F14), Color(0xFFFFF5EE),
        hex(0xFFF4511E, 0xFFEC407A, 0xFFAB47BC, 0xFFFFB300, 0xFF7E57C2, 0xFFFF7043), true),
    Aurora("Aurora", Color(0xFF00897B), Color(0xFF80CBC4), Color(0xFF0B1620), Color(0xFFF0FBF8),
        hex(0xFF00BFA5, 0xFF448AFF, 0xFF7C4DFF, 0xFF00C853, 0xFF26C6DA, 0xFFE040FB), true),
    Rainbow("Rainbow", Color(0xFF5E35B1), Color(0xFFFFD54F), Color(0xFF121212), Color(0xFFFFFDF7),
        hex(0xFFE53935, 0xFFFB8C00, 0xFFFDD835, 0xFF43A047, 0xFF1E88E5, 0xFF8E24AA), true),
    Peacock("Peacock", Color(0xFF00695C), Color(0xFF4DB6AC), Color(0xFF07181A), Color(0xFFF0FAF9),
        hex(0xFF00897B, 0xFF0277BD, 0xFF6A1B9A, 0xFF2E7D32, 0xFF00ACC1, 0xFFC0CA33), true),
    Tropical("Tropical", Color(0xFFFF6F00), Color(0xFF00BFA5), Color(0xFF0F1714), Color(0xFFFFFBF2),
        hex(0xFFFF6F00, 0xFF00BFA5, 0xFFF50057, 0xFFFFC400, 0xFF00B8D4, 0xFF64DD17), true),
    Neon("Neon", Color(0xFFD500F9), Color(0xFF00E5FF), Color(0xFF0A0A14), Color(0xFFF7F5FF),
        hex(0xFFD500F9, 0xFF00B8D4, 0xFF00C853, 0xFFFF1744, 0xFFFFC400, 0xFF2979FF), true),
    Candy("Candy", Color(0xFFEC407A), Color(0xFF80DEEA), Color(0xFF1A1018), Color(0xFFFFF7FB),
        hex(0xFFEC407A, 0xFF26C6DA, 0xFFFFB300, 0xFFAB47BC, 0xFF66BB6A, 0xFFFF7043), true),
    Galaxy("Galaxy", Color(0xFF3949AB), Color(0xFFB388FF), Color(0xFF0B0B1E), Color(0xFFF4F3FF),
        hex(0xFF3949AB, 0xFF7C4DFF, 0xFFE040FB, 0xFF00B8D4, 0xFFFF4081, 0xFF536DFE), true),
    Berry("Berry", Color(0xFF8E24AA), Color(0xFFFF4081), Color(0xFF170D17), Color(0xFFFFF4FA),
        hex(0xFF8E24AA, 0xFFFF4081, 0xFF3949AB, 0xFFD81B60, 0xFF5E35B1, 0xFFF06292), true),
    System("System colours", Color(0xFF6750A4), Color(0xFFD0BCFF), Color(0xFF141218), Color(0xFFFEF7FF));

    val palette: List<Color> get() = colors.ifEmpty { listOf(seed, accent) }
}

private fun hex(vararg v: Long): List<Color> = v.map { Color(it) }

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

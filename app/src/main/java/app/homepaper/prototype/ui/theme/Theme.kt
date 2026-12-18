package app.homepaper.prototype.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.domain.theme.AppColorTheme
import app.homepaper.prototype.domain.theme.AppThemeMode
import app.homepaper.prototype.domain.theme.AppearanceSettings
import app.homepaper.prototype.domain.theme.resolveDarkMode

val SharpShapes = Shapes(
    extraSmall = RoundedCornerShape(0.dp),
    small = RoundedCornerShape(0.dp),
    medium = RoundedCornerShape(2.dp),
    large = RoundedCornerShape(2.dp),
    extraLarge = RoundedCornerShape(2.dp),
)

@Composable
fun HomePaperTheme(
    appearance: AppearanceSettings = AppearanceSettings(),
    darkTheme: Boolean = resolveDarkMode(appearance.themeMode, isSystemInDarkTheme()),
    colorTheme: AppColorTheme = appearance.colorTheme,
    content: @Composable () -> Unit,
) {
    val colorScheme = HomePaperPalettes.colorSchemeFor(
        theme = colorTheme,
        darkTheme = darkTheme,
    )
    MaterialTheme(
        colorScheme = colorScheme,
        typography = Typography,
        shapes = SharpShapes,
        content = content,
    )
}

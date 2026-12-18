package app.homepaper.prototype.ui.screens

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.homepaper.prototype.domain.theme.AppColorTheme
import app.homepaper.prototype.domain.theme.AppThemeMode
import app.homepaper.prototype.domain.theme.AppearanceSettings
import app.homepaper.prototype.domain.theme.resolveDarkMode
import app.homepaper.prototype.ui.components.SharpBadge
import app.homepaper.prototype.ui.components.SharpBlock
import app.homepaper.prototype.ui.theme.HomePaperPalettes

/**
 * Two independent visual customization axes:
 *   Axis 1: Color Theme (4 Japanese material/paper palettes)
 *   Axis 2: Light / Dark Mode (System / Light / Dark)
 */
@Composable
fun AppearanceSettingsSection(
    settings: AppearanceSettings,
    onSelectTheme: (AppColorTheme) -> Unit,
    onSelectMode: (AppThemeMode) -> Unit,
    modifier: Modifier = Modifier,
) {
    val isDarkPreview = resolveDarkMode(settings.themeMode, isSystemInDarkTheme())

    SharpBlock(
        color = MaterialTheme.colorScheme.surface,
        modifier = modifier.testTag("settings_appearance_card"),
    ) {
        Text("見た目・テーマ（テーマ × 表示モード）", style = MaterialTheme.typography.titleMedium)
        Text(
            text = "配色テーマと明るさモードを別々に切り替えられます。設定は即座に保存・反映されます。",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        // Axis 1: Color Theme
        Text(
            text = "1. テーマカラー",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            AppColorTheme.entries.forEach { theme ->
                val selected = settings.colorTheme == theme
                val previewScheme = HomePaperPalettes.colorSchemeFor(theme, isDarkPreview)
                val cardBg = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerLow
                }
                val cardFg = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurface
                }

                Surface(
                    color = cardBg,
                    contentColor = cardFg,
                    shape = RectangleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clickable { onSelectTheme(theme) }
                        .testTag("settings_theme_${theme.id}"),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        // Crisp 3-square palette preview
                        Row(horizontalArrangement = Arrangement.spacedBy(3.dp)) {
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .background(previewScheme.background),
                            )
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .background(previewScheme.primary),
                            )
                            Box(
                                modifier = Modifier
                                    .size(18.dp)
                                    .background(previewScheme.secondary),
                            )
                        }

                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = theme.labelJa,
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = if (selected) FontWeight.Bold else FontWeight.SemiBold,
                            )
                            Text(
                                text = theme.descriptionJa,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (selected) {
                                    cardFg.copy(alpha = 0.85f)
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (selected) {
                            SharpBadge(
                                text = "選択中",
                                containerColor = MaterialTheme.colorScheme.primary,
                                contentColor = MaterialTheme.colorScheme.onPrimary,
                            )
                        }
                    }
                }
            }
        }

        // Axis 2: Light / Dark / System Mode
        Text(
            text = "2. 表示モード",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(top = 4.dp),
        )
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            AppThemeMode.entries.forEach { mode ->
                val selected = settings.themeMode == mode
                val label = when (mode) {
                    AppThemeMode.SYSTEM -> "端末に合わせる"
                    AppThemeMode.LIGHT -> "ライト"
                    AppThemeMode.DARK -> "ダーク"
                }
                val bg = if (selected) {
                    MaterialTheme.colorScheme.primaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceContainerHigh
                }
                val fg = if (selected) {
                    MaterialTheme.colorScheme.onPrimaryContainer
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                }
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = 50.dp)
                        .background(bg)
                        .clickable { onSelectMode(mode) }
                        .padding(horizontal = 6.dp, vertical = 10.dp)
                        .testTag("settings_mode_${mode.id}"),
                ) {
                    Text(
                        text = label,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                        color = fg,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

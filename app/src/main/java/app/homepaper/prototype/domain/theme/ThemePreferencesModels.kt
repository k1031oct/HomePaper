package app.homepaper.prototype.domain.theme

enum class AppColorTheme(
    val id: String,
    val labelJa: String,
    val descriptionJa: String,
) {
    WASHI_TEAL(
        id = "washi_teal",
        labelJa = "和紙・深緑",
        descriptionJa = "生成り紙と落ち着いた深緑",
    ),
    AIZOME_INDIGO(
        id = "aizome_indigo",
        labelJa = "白群・藍",
        descriptionJa = "清涼な白地と深い藍色",
    ),
    SUMI_AMBER(
        id = "sumi_amber",
        labelJa = "墨・琥珀",
        descriptionJa = "温かな石紙と控えめな琥珀",
    ),
    STONE_MONO(
        id = "stone_mono",
        labelJa = "石版・単色",
        descriptionJa = "彩度を抑えた濃淡モノトーン",
    );

    companion object {
        fun fromIdOrDefault(id: String?): AppColorTheme =
            entries.firstOrNull { it.id == id } ?: WASHI_TEAL
    }
}

enum class AppThemeMode(
    val id: String,
    val labelJa: String,
) {
    SYSTEM(id = "system", labelJa = "端末設定"),
    LIGHT(id = "light", labelJa = "ライト"),
    DARK(id = "dark", labelJa = "ダーク");

    companion object {
        fun fromIdOrDefault(id: String?): AppThemeMode =
            entries.firstOrNull { it.id == id } ?: SYSTEM
    }
}

data class AppearanceSettings(
    val colorTheme: AppColorTheme = AppColorTheme.WASHI_TEAL,
    val themeMode: AppThemeMode = AppThemeMode.SYSTEM,
)

fun resolveDarkMode(mode: AppThemeMode, isSystemDark: Boolean): Boolean = when (mode) {
    AppThemeMode.SYSTEM -> isSystemDark
    AppThemeMode.LIGHT -> false
    AppThemeMode.DARK -> true
}

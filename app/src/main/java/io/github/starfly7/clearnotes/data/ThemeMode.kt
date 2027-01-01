package io.github.starfly7.clearnotes.data

/**
 * How the app chooses its colors: follow the phone's own setting
 * (the default), or stay light or dark no matter what the phone
 * is set to. Chosen by the user in Settings.
 */
enum class ThemeMode {
    SYSTEM, LIGHT, DARK;

    companion object {
        fun fromName(name: String?): ThemeMode =
            entries.firstOrNull { it.name == name } ?: SYSTEM
    }
}

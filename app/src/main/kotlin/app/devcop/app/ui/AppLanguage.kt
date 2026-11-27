package app.devcop.app.ui

enum class AppLanguage(val tag: String) {
    SYSTEM("system"),
    EN("en"),
    FA("fa");

    companion object {
        fun fromTag(tag: String): AppLanguage = values().firstOrNull { it.tag == tag } ?: SYSTEM
    }
}

package com.numberourdays.app.ui.settings

/** Pure helpers for Settings → About (unit-testable on JVM without Android framework mocks). */
object AboutInfo {
    /** Frozen backup envelope schema version shared with iOS and WeChat mini program. */
    const val BACKUP_SCHEMA_VERSION = 1

    /** Format version as "name (versionCode)", falling back to versionCode when name is blank. */
    fun versionLabel(versionName: String?, versionCode: Long): String {
        val name = versionName?.trim().orEmpty()
        return if (name.isNotEmpty()) "$name ($versionCode)" else versionCode.toString()
    }
}

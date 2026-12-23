package com.numberourdays.app.ui.settings

import org.junit.Assert.assertEquals
import org.junit.Test

class AboutInfoTest {

    @Test
    fun versionLabel_combinesNameAndCode() {
        assertEquals("1.1.1 (1001001)", AboutInfo.versionLabel("1.1.1", 1001001L))
        assertEquals("1.1.0-rc1 (300)", AboutInfo.versionLabel(" 1.1.0-rc1 ", 300L))
    }

    @Test
    fun versionLabel_blankOrNullName_fallsBackToCode() {
        assertEquals("300", AboutInfo.versionLabel(null, 300L))
        assertEquals("3", AboutInfo.versionLabel("   ", 3L))
    }

    @Test
    fun backupSchemaVersion_isFrozenV1() {
        assertEquals(1, AboutInfo.BACKUP_SCHEMA_VERSION)
    }
}

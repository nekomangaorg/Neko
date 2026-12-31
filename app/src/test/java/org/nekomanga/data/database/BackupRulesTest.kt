package org.nekomanga.data.database

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.w3c.dom.Document
import org.w3c.dom.Element

/**
 * Verifies that Android cloud backup and device transfer include only the library database so
 * preferences, OAuth tokens, and cookies stay off backups.
 */
class BackupRulesTest {

    @Test
    fun `given manifest when checking application then backup and extraction rules are configured`() {
        // Given
        val manifest = parseXml("src/main/AndroidManifest.xml")

        // When
        val application = manifest.getElementsByTagName("application").item(0) as Element

        // Then
        assertEquals("true", application.getAttribute("android:allowBackup"))
        assertEquals("@xml/backup_rules", application.getAttribute("android:fullBackupContent"))
        assertEquals(
            "@xml/data_extraction_rules",
            application.getAttribute("android:dataExtractionRules"),
        )
    }

    @Test
    fun `given legacy backup rules when checking includes then only app database is included`() {
        // Given
        val rules = parseXml("src/main/res/xml/backup_rules.xml")

        // When
        val includes = rules.getElementsByTagName("include")
        val includedEntries =
            (0 until includes.length)
                .map { includes.item(it) as Element }
                .map { it.getAttribute("domain") to it.getAttribute("path") }

        // Then
        assertEquals(listOf("database" to AppDatabase.DATABASE_NAME), includedEntries)
        assertEquals(0, rules.getElementsByTagName("exclude").length)
    }

    @ParameterizedTest
    @ValueSource(strings = ["cloud-backup", "device-transfer"])
    fun `given data extraction rules when checking section then only app database is included`(
        sectionName: String,
    ) {
        // Given
        val rules = parseXml("src/main/res/xml/data_extraction_rules.xml")

        // When
        val sectionNodes = rules.getElementsByTagName(sectionName)
        assertEquals(1, sectionNodes.length)
        val section = sectionNodes.item(0) as Element
        val includes = section.getElementsByTagName("include")
        val includedEntries =
            (0 until includes.length)
                .map { includes.item(it) as Element }
                .map { it.getAttribute("domain") to it.getAttribute("path") }

        // Then
        assertEquals(listOf("database" to AppDatabase.DATABASE_NAME), includedEntries)
        assertEquals(0, section.getElementsByTagName("exclude").length)
    }

    private fun parseXml(path: String): Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path))
}

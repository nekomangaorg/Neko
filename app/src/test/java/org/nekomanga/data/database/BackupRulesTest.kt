package org.nekomanga.data.database

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import org.w3c.dom.Document
import org.w3c.dom.Element

/** Verifies that Android Auto-Backup and device transfer are disabled for app data. */
class BackupRulesTest {

    @Test
    fun `given manifest when checking application attributes then backup is disabled and data extraction rules are set`() {
        // Given
        val manifest = parseXml("src/main/AndroidManifest.xml")

        // When
        val application = manifest.getElementsByTagName("application").item(0) as Element

        // Then
        assertEquals("false", application.getAttribute("android:allowBackup"))
        assertEquals(
            "@xml/data_extraction_rules",
            application.getAttribute("android:dataExtractionRules"),
        )
        assertFalse(application.hasAttribute("android:fullBackupContent"))
    }

    @Test
    fun `given res xml directory when checking legacy backup rules then backup_rules xml does not exist`() {
        // Given
        val legacyBackupRules = File("src/main/res/xml/backup_rules.xml")

        // When
        val exists = legacyBackupRules.exists()

        // Then
        assertFalse(exists)
    }

    @ParameterizedTest
    @ValueSource(strings = ["cloud-backup", "device-transfer"])
    fun `given data extraction rules when checking section then all five domains are excluded`(
        sectionName: String,
    ) {
        // Given
        val rules = parseXml("src/main/res/xml/data_extraction_rules.xml")

        // When
        val sectionNodes = rules.getElementsByTagName(sectionName)
        assertEquals(1, sectionNodes.length)
        val section = sectionNodes.item(0) as Element
        val excludes = section.getElementsByTagName("exclude")
        val excludedDomains =
            (0 until excludes.length)
                .map { excludes.item(it) as Element }
                .map { it.getAttribute("domain") to it.getAttribute("path") }
                .toSet()

        // Then
        val expectedDomains = setOf("root", "file", "database", "sharedpref", "external")
        assertEquals(expectedDomains.map { it to "." }.toSet(), excludedDomains)
        assertEquals(expectedDomains.size, excludes.length)
    }

    @Test
    fun `given data extraction rules when checking include tags then none exist`() {
        // Given
        val rules = parseXml("src/main/res/xml/data_extraction_rules.xml")

        // When
        val includes = rules.getElementsByTagName("include")

        // Then
        assertEquals(0, includes.length)
    }

    private fun parseXml(path: String): Document =
        DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(File(path))
}

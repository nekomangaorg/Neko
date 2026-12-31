package org.nekomanga.data.database

import java.io.File
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Test
import org.w3c.dom.Element

/** Android's cloud backup copies only the files that backup_rules.xml includes. */
class BackupRulesTest {

    @Test
    fun `the backup rules include the app's database`() {
        val rules =
            DocumentBuilderFactory.newInstance()
                .newDocumentBuilder()
                .parse(File("src/main/res/xml/backup_rules.xml"))
        val includes = rules.getElementsByTagName("include")
        val databases =
            (0 until includes.length)
                .map { includes.item(it) as Element }
                .filter { it.getAttribute("domain") == "database" }
                .map { it.getAttribute("path") }

        assertEquals(listOf(AppDatabase.DATABASE_NAME), databases)
    }
}

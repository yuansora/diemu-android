// SPDX-License-Identifier: GPL-3.0-only
package com.hongguo.android

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class BundledLicensesTest {
    private val directory = listOf(File("src/main/assets/licenses"), File("app/src/main/assets/licenses"))
        .first { it.isDirectory }

    @Test fun everyBundledLicenseHasAnEntryAndReadableText() {
        val assets = directory.listFiles().orEmpty().filter { it.isFile }.map { it.name }.toSet()
        assertEquals(assets, licenseFiles.keys)
        assertTrue(assets.containsAll(listOf("GPL-3.0.txt", "NOTICE.txt")))
        for ((file, title) in licenseFiles) {
            val raw = directory.resolve(file).readText()
            val text = licenseDisplayText(file, raw)
            assertTrue(file, title.isNotBlank() && text.isNotBlank())
            if (file.endsWith(".txt")) assertEquals(file, raw, text)
        }
    }

    @Test fun historicalLicenseShowsTheNoticeWithoutHtmlMarkup() {
        val file = "Bouncy-Castle-LICENSE.html"
        val text = licenseDisplayText(file, directory.resolve(file).readText())
        assertTrue(text.contains("The Legion of the Bouncy Castle Inc."))
        assertTrue(text.contains("Permission is hereby granted"))
        assertTrue(text.endsWith("DEALINGS IN THE SOFTWARE."))
        assertFalse(text.contains('<'))
    }
}

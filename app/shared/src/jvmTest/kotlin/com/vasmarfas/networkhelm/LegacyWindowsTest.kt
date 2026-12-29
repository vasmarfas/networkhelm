package com.vasmarfas.networkhelm

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.UriHandler
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.v2.runDesktopComposeUiTest
import com.vasmarfas.networkhelm.app.MemoryStorage
import com.vasmarfas.networkhelm.app.Services
import com.vasmarfas.networkhelm.app.standardWindowsDownload
import com.vasmarfas.networkhelm.app.windowsSuffix
import com.vasmarfas.networkhelm.transport.MemoryTrustStore
import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

@OptIn(ExperimentalTestApi::class)
class LegacyWindowsTest {
    private val prefix = "NetworkHelm-$appVersion-"
    private val download = "https://github.com/vasmarfas/networkhelm/releases/download/v$appVersion/$prefix"
    private val portable = prefix + windowsSuffix(false, true, true, false)
    private val setup = prefix + windowsSuffix(false, true, false, true)

    @Test
    fun onlyLegacyOnModernWindowsOffersTheStandardBuild() {
        for (version in listOf("6.1", "6.2", "6.3", "unknown")) {
            assertNull(standardWindowsDownload(version, portable))
            assertNull(standardWindowsDownload(version, setup))
        }
        for (version in listOf("10.0", "11.0")) {
            assertEquals(download + "windows-portable.zip", standardWindowsDownload(version, portable))
            assertEquals(download + "windows-setup.exe", standardWindowsDownload(version, setup))
            assertNull(standardWindowsDownload(version, prefix + "windows-portable.zip"))
            assertNull(standardWindowsDownload(version, prefix + "windows-arm64-setup.exe"))
            assertNull(standardWindowsDownload(version, prefix + "macos-x64.dmg"))
        }
    }

    @Test
    fun dismissingTheNoticeKeepsTheEnteredAddress() = runDesktopComposeUiTest(1100, 760) {
        val storage = MemoryStorage()
        runBlocking { storage.write("settings.json", "{}") }
        val services = Services(storage, MemoryTrustStore(), null, standardWindowsDownload = standardWindowsDownload("10.0", setup))
        setContent { App(services) }
        onNodeWithTag("address").performTextInput("192.0.2.1")
        onNodeWithTag("dismiss-legacy").performClick()
        onNodeWithTag("standard-windows-download").assertDoesNotExist()
        onNodeWithTag("address").assertTextContains("192.0.2.1")
    }

    @Test
    fun openingThePortableDownloadWaitsForAClick() = runDesktopComposeUiTest(1100, 760) {
        val storage = MemoryStorage()
        runBlocking { storage.write("settings.json", "{}") }
        val services = Services(storage, MemoryTrustStore(), null, standardWindowsDownload = standardWindowsDownload("10.0", portable))
        val opened = mutableListOf<String>()
        val browser = object : UriHandler {
            override fun openUri(uri: String) {
                opened += uri
            }
        }
        setContent { CompositionLocalProvider(LocalUriHandler provides browser) { App(services) } }
        onNodeWithTag("standard-windows-download").assertExists()
        assertEquals(emptyList(), opened)
        onNodeWithTag("standard-windows-download").performClick()
        assertEquals(listOf(download + "windows-portable.zip"), opened)
        onNodeWithTag("dismiss-legacy").assertDoesNotExist()
    }
}

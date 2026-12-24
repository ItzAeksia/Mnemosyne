package io.github.itzaeksia.mnemosyne.core

import org.junit.Assert.assertEquals
import org.junit.Test

class NamesTest {
    @Test
    fun theAppIsFoundInScreenshotNames() {
        val names = mapOf(
            "Screenshot_20261224_165012_Chrome.jpg" to "Chrome",
            "Screenshot_20261224_165012_One UI Home.jpg" to "One UI Home",
            "Screenshot_20261224_165012_Chrome(1).jpg" to "Chrome",
            "Screenshot_20261224-165012_WhatsApp.png" to "WhatsApp",
            "Screenshot_2026-12-24-16-50-12-123_com.android.chrome.jpg" to "Chrome",
            "Screenshot_20261224_165012.jpg" to null,
            "Screenshot_20261224-165012~2.png" to null,
            "Screenshot 2026-12-24 at 16.50.12.png" to null,
            "20261224_165012.jpg" to null,
            "IMG_1234.HEIC" to null,
            "" to null,
        )
        names.forEach { (name, app) -> assertEquals(name, app, Names.appOf(name)) }
    }
}

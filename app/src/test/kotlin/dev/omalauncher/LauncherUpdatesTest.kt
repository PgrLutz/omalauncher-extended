package dev.omalauncher

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LauncherUpdatesTest {
    @Test fun picksNewestStableKsuApk() {
        val json =
            """
            [
              {"tag_name":"v1.17.0-rc1","prerelease":true,"draft":false,"html_url":"https://example.com/rc","assets":[]},
              {"tag_name":"v1.16.0","prerelease":false,"draft":false,"html_url":"https://example.com/16","assets":[]},
              {
                "tag_name":"v1.17.1",
                "prerelease":false,
                "draft":false,
                "html_url":"https://example.com/17",
                "assets":[
                  {"name":"omalauncher-foss.apk","browser_download_url":"https://example.com/foss.apk"},
                  {"name":"omalauncher-ksu.apk","browser_download_url":"https://example.com/ksu.apk"}
                ]
              }
            ]
            """.trimIndent()
        val found = LauncherUpdates.newerRelease(json, "1.16.0")
        assertEquals("1.17.1", found?.version)
        assertEquals("https://example.com/ksu.apk", found?.apkUrl)
        assertNull(LauncherUpdates.newerRelease(json, "1.17.1"))
    }
}

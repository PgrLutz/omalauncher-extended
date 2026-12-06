package dev.omalauncher.wayland

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ShmFormatTest {
    @Test
    fun supportedAndOpaqueFormatsMatchWaylandAndNativeRgba() {
        assertTrue(ShmResource.isSupportedFormat(ShmResource.FORMAT_ARGB8888))
        assertTrue(ShmResource.isSupportedFormat(ShmResource.FORMAT_XRGB8888))
        assertTrue(ShmResource.isSupportedFormat(ShmResource.FORMAT_ABGR8888))
        assertTrue(ShmResource.isSupportedFormat(ShmResource.FORMAT_XBGR8888))
        assertFalse(ShmResource.isSupportedFormat(99))

        assertFalse(ShmResource.isOpaqueFormat(ShmResource.FORMAT_ARGB8888))
        assertTrue(ShmResource.isOpaqueFormat(ShmResource.FORMAT_XRGB8888))
        assertFalse(ShmResource.isOpaqueFormat(ShmResource.FORMAT_ABGR8888))
        assertTrue(ShmResource.isOpaqueFormat(ShmResource.FORMAT_XBGR8888))
    }
}

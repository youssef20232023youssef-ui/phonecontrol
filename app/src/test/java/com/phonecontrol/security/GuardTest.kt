package com.phonecontrol.security

import org.junit.Assert.*
import org.junit.Test

class GuardTest {
    @Test fun blocksDangerousShell() {
        assertNotNull(Guard.shellBlocked("rm -rf /"))
        assertNotNull(Guard.shellBlocked("reboot"))
        assertNotNull(Guard.shellBlocked("pm uninstall com.foo"))
        assertNull(Guard.shellBlocked("dumpsys battery"))
        assertNull(Guard.shellBlocked("input tap 10 10"))
    }
    @Test fun redactsPasswordsAndOtp() {
        assertEquals("•••", Guard.redact("hunter2", isPassword = true))
        assertEquals("•••", Guard.redact("483920"))
        assertEquals("hello", Guard.redact("hello"))
    }
    @Test fun sensitiveLabels() {
        assertTrue(Guard.labelIsSensitive("Pay now"))
        assertTrue(Guard.labelIsSensitive("ادفع الآن"))
        assertTrue(Guard.labelIsSensitive("حذف الحساب"))
        assertFalse(Guard.labelIsSensitive("Search"))
    }
    @Test fun rateLimiterWindow() {
        val r = RateLimiter(3, 10_000)
        assertTrue(r.allow("a")); assertTrue(r.allow("a")); assertTrue(r.allow("a"))
        assertFalse(r.allow("a")); assertTrue(r.allow("b"))
    }
}

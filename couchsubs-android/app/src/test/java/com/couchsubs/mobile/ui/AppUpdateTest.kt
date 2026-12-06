// SPDX-License-Identifier: AGPL-3.0-only
package com.couchsubs.mobile.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Vays Siti: uygulama içinden güncellemenin sürüm karşılaştırması. */
class AppUpdateTest {
    @Test fun comparesVersionsNumerically() {
        assertTrue(AppUpdate.newer("1.0.31", "1.0.30"))
        assertTrue(AppUpdate.newer("v1.0.100", "1.0.99"))
        assertFalse(AppUpdate.newer("1.0.30", "1.0.30"))
        assertFalse(AppUpdate.newer("1.0.29", "1.0.30"))
        assertTrue(AppUpdate.newer("1.0.31", "0.1.0-beta.37"))
        assertFalse(AppUpdate.newer("garip", "1.0.30"))
    }
}

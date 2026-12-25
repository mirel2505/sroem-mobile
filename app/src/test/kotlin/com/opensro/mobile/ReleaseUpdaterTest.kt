package com.opensro.mobile

import kotlin.test.assertEquals
import kotlin.test.assertNull
import org.junit.Test

class ReleaseUpdaterTest {
    @Test fun compareNumericReleaseTags() {
        assertEquals("0.1.1", newerVersion("v0.1.1", "0.1.0"))
        assertEquals("0.10.0", newerVersion("v0.10.0", "0.9.9"))
        assertEquals("1.0.0", newerVersion("v1.0.0", "0.10.10"))
        for (tag in listOf("v0.1.1", "v0.1.0", "0.0.99", "v0.2.0-beta", "v1.2", "", "v999999999999.0.0")) {
            assertNull(newerVersion(tag, "0.1.1"))
        }
    }

    @Test fun currentReleaseUnlocksStartup() {
        assertEquals(VersionStatus.Current, verifyVersion("v1.3.0", "1.3.0"))
        assertEquals(VersionStatus.Current, verifyVersion("1.3.0", "1.3.0"))
    }

    @Test fun onlyConfirmedCurrentVersionCanStartData() {
        for (tag in listOf(null, "", "bad", "v1.3", "v1.3.0-beta", "v1.2.0")) {
            assertEquals(VersionStatus.Unverified, verifyVersion(tag, "1.3.0"))
        }
        assertEquals(VersionStatus.Unverified, verifyVersion("v1.3.0", ""))
    }

    @Test fun oldApkRemainsBlockedUntilNewVersionIsRunning() {
        assertEquals(VersionStatus.Required("1.3.0"), verifyVersion("v1.3.0", "1.2.0"))
        assertEquals(VersionStatus.Current, verifyVersion("v1.3.0", "1.3.0"))
    }

    @Test fun startupGateDoesNotTreatAnAbsentDialogAsConfirmation() {
        assertEquals(false, VersionStatus.Checking.allowsGameData())
        assertEquals(false, VersionStatus.Unverified.allowsGameData())
        assertEquals(false, VersionStatus.Required("1.3.0").allowsGameData())
        assertEquals(true, VersionStatus.Current.allowsGameData())
    }
}

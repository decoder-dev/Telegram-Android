package com.exteragram.messenger.utils;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertSame;
import java.io.File;

public class UpdaterUtilsTest {
    @Test
    public void comparesReleaseCandidatesNumerically() {
        assertTrue(UpdaterUtils.compareVersions("v13.1.1-rc.2", "13.1.1-rc.1") > 0);
        assertTrue(UpdaterUtils.compareVersions("13.1.1-rc.10", "13.1.1-rc.2") > 0);
    }

    @Test
    public void stableReleaseIsNewerThanItsReleaseCandidate() {
        assertTrue(UpdaterUtils.compareVersions("13.1.1", "13.1.1-rc.10") > 0);
        assertTrue(UpdaterUtils.compareVersions("13.1.2-rc.1", "13.1.1") > 0);
    }

    @Test
    public void rejectsUnsupportedTagFormatsAsEqual() {
        assertEquals(0, UpdaterUtils.compareVersions("latest", "13.1.1"));
        assertEquals(0, UpdaterUtils.compareVersions("13.1.1-rc.1", "latest"));
    }

    @Test
    public void readsGitHubTimestampsAsUtc() {
        assertEquals(1793220900L, UpdaterUtils.publishedSeconds("2026-10-28T20:55:00Z"));
        assertEquals(0L, UpdaterUtils.publishedSeconds("2026-10-28 20:55:00"));
    }
    @Test
    public void completedDownloadRetainsItsOwnReleaseAndRejectsUnrelatedBroadcast() {
        UpdaterUtils.Update first = new UpdaterUtils.Update("13.4.6-rc.27", "", "", "https://github.com/first.apk", "", "a".repeat(64));
        UpdaterUtils.Update later = new UpdaterUtils.Update("13.4.6-rc.28", "", "", "https://github.com/later.apk", "", "b".repeat(64));
        File firstFile = new File("ota/13.4.6-rc.27/update.apk");
        UpdaterUtils.PendingDownload pending = new UpdaterUtils.PendingDownload(41, first, firstFile, false);
        assertFalse(pending.isCompletionFor(42));
        assertFalse(pending.isCompletionFor(-1));
        assertTrue(pending.isCompletionFor(41));
        assertSame(first, pending.update);
        assertSame(firstFile, pending.file);
        assertEquals("a".repeat(64), pending.update.digest);
        assertFalse(UpdaterUtils.matchesReleaseVersion(later.version, pending.update.version));
    }

    @Test
    public void onlyTheExactWellFormedReleaseVersionCanBeInstalled() {
        assertTrue(UpdaterUtils.matchesReleaseVersion("13.4.6-rc.27", "v13.4.6-rc.27"));
        assertFalse(UpdaterUtils.matchesReleaseVersion("13.4.6-rc.28", "13.4.6-rc.27"));
        assertFalse(UpdaterUtils.matchesReleaseVersion("13.4.6", "13.4.6-rc.27"));
        assertFalse(UpdaterUtils.matchesReleaseVersion("latest", "13.4.6"));
        assertFalse(UpdaterUtils.matchesReleaseVersion("999999999999.4.6", "13.4.6"));
    }
}

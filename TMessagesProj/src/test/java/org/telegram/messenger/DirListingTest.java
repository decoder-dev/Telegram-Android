package org.telegram.messenger;

import org.junit.Test;

import java.io.File;
import java.nio.file.Files;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class DirListingTest {

    @Test
    public void smallDirectoryKeepsEveryName() throws Exception {
        File dir = Files.createTempDirectory("dir-listing-small").toFile();
        dir.deleteOnExit();
        assertTrue(new File(dir, "a.jpg").createNewFile());
        assertTrue(new File(dir, "b.mp4").createNewFile());

        DirListing listing = DirListing.scan(dir);

        assertFalse(listing.tooLarge);
        assertFalse(listing.unreadable);
        assertTrue(listing.names.contains("a.jpg"));
        assertTrue(listing.names.contains("b.mp4"));
        assertFalse(listing.names.contains("missing"));
    }

    @Test
    public void hugeDirectoryStopsWithoutKeepingNames() throws Exception {
        File dir = Files.createTempDirectory("dir-listing-huge").toFile();
        dir.deleteOnExit();
        for (int i = 0; i < DirListing.MAX_NAMES + 1; i++) {
            assertTrue(new File(dir, "f" + i).createNewFile());
        }

        DirListing listing = DirListing.scan(dir);

        assertTrue(listing.tooLarge);
        assertFalse(listing.unreadable);
        assertNull(listing.names);
    }

    @Test
    public void missingDirectoryIsUnreadable() {
        DirListing listing = DirListing.scan(new File(System.getProperty("java.io.tmpdir"), "missing-dir-listing-" + System.nanoTime()));

        assertTrue(listing.unreadable);
        assertFalse(listing.tooLarge);
        assertNull(listing.names);
    }
}

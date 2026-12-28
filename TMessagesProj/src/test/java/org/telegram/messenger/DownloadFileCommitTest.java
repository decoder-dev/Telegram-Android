package org.telegram.messenger;

import org.junit.Rule;
import org.junit.Test;
import org.junit.rules.TemporaryFolder;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Random;

import static org.junit.Assert.*;

public class DownloadFileCommitTest {
    @Rule public TemporaryFolder folder = new TemporaryFolder();

    @Test public void fallbackRunsBeforeThirdFailureExits() {
        assertFalse(DownloadFileCommit.lastAttempt(0));
        assertFalse(DownloadFileCommit.lastAttempt(1));
        assertTrue(DownloadFileCommit.lastAttempt(2));
    }

    @Test public void fallbackPublishesAllBytesAndOnlyRemovesTemp() throws IOException {
        File source = folder.newFile("partial.temp");
        byte[] content = new byte[256 * 1024 + 19];
        new Random(7).nextBytes(content);
        Files.write(source.toPath(), content);
        File dest = new File(folder.newFolder("media"), "photo.jpg");
        DownloadFileCommit.copyToDestination(source, dest, false);
        assertArrayEquals(content, Files.readAllBytes(dest.toPath()));
        assertFalse(source.exists());
        assertEquals(1, dest.getParentFile().list().length);
    }

    @Test public void themeKeepsItsSource() throws IOException {
        File source = folder.newFile("theme.temp");
        Files.write(source.toPath(), new byte[]{1, 2, 3});
        File dest = new File(folder.getRoot(), "theme.attheme");
        DownloadFileCommit.copyToDestination(source, dest, true);
        assertArrayEquals(Files.readAllBytes(source.toPath()), Files.readAllBytes(dest.toPath()));
    }

    @Test public void collisionDoesNotDestroyEitherFileOrLeakStaging() throws IOException {
        File source = folder.newFile("partial.temp");
        File dest = folder.newFile("photo.jpg");
        Files.write(source.toPath(), new byte[]{1});
        Files.write(dest.toPath(), new byte[]{2});
        try {
            DownloadFileCommit.copyToDestination(source, dest, false);
            fail("target already exists");
        } catch (IOException expected) {
            assertArrayEquals(new byte[]{1}, Files.readAllBytes(source.toPath()));
            assertArrayEquals(new byte[]{2}, Files.readAllBytes(dest.toPath()));
            assertEquals(2, folder.getRoot().list().length);
        }
    }

    @Test public void missingSourceNeverCreatesEmptyDestination() {
        File dest = new File(folder.getRoot(), "photo.jpg");
        try {
            DownloadFileCommit.copyToDestination(new File(folder.getRoot(), "missing"), dest, false);
            fail("missing file");
        } catch (IOException expected) {
            assertFalse(dest.exists());
            assertEquals(0, folder.getRoot().list().length);
        }
    }
}

package org.telegram.messenger;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/** A rename may cross Android storage volumes. Never publish an incomplete copy. */
final class DownloadFileCommit {
    static final int ATTEMPTS = 3;

    private DownloadFileCommit() {}

    static boolean lastAttempt(int previousFailures) {
        return previousFailures >= ATTEMPTS - 1;
    }

    static void copyToDestination(File source, File destination, boolean keepSource) throws IOException {
        Path input = source.toPath();
        Path output = destination.toPath().toAbsolutePath();
        if (input.toAbsolutePath().equals(output)) {
            return;
        }
        long size = Files.size(input);
        Path staging = Files.createTempFile(output.getParent(), ".telegram-", ".part");
        try {
            Files.copy(input, staging, StandardCopyOption.REPLACE_EXISTING);
            if (Files.size(staging) != size) {
                throw new IOException("Incomplete download copy");
            }
            // Staging is on the target volume. Do not overwrite another download.
            Files.move(staging, output);
        } finally {
            Files.deleteIfExists(staging);
        }
        if (!keepSource) {
            source.delete();
        }
    }
}

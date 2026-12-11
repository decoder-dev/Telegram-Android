package org.telegram.messenger;

import java.io.File;
import java.io.IOException;
import java.nio.file.DirectoryStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;

/**
 * One pass over a directory that stops once the name set would be large enough to dominate
 * memory and CPU. Telegram cache folders can hold hundreds of thousands of files; {@code File.list()}
 * materialises every name before the caller can decide to give up, which is what made
 * {@code checkMediaExistance} spend seconds of CPU and then get the process killed.
 */
public final class DirListing {

    /** Past this many names a listing is not worth keeping: callers stat the file they care about. */
    public static final int MAX_NAMES = 2048;

    public final boolean tooLarge;
    public final boolean unreadable;
    public final HashSet<String> names;

    private DirListing(boolean tooLarge, boolean unreadable, HashSet<String> names) {
        this.tooLarge = tooLarge;
        this.unreadable = unreadable;
        this.names = names;
    }

    public static DirListing scan(File directory) {
        if (directory == null) {
            return new DirListing(false, true, null);
        }
        HashSet<String> names = new HashSet<>();
        try (DirectoryStream<Path> stream = Files.newDirectoryStream(directory.toPath())) {
            int count = 0;
            for (Path path : stream) {
                if (++count > MAX_NAMES) {
                    return new DirListing(true, false, null);
                }
                Path fileName = path.getFileName();
                if (fileName != null) {
                    names.add(fileName.toString());
                }
            }
            return new DirListing(false, false, names);
        } catch (IOException e) {
            return new DirListing(false, true, null);
        }
    }
}

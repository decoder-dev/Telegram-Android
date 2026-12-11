package org.telegram.messenger;

import java.util.Iterator;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Remembers whether a gallery file is a motion photo. Opening a chat binds the attach grid and
 * parses every visible photo; without this, the same files are read again on every resume.
 * The key is path plus length and mtime, so a replaced file is parsed again.
 */
public final class LivePhotoCache {

    static final int MAX_ENTRIES = 512;

    public static final class Entry {
        public final long length;
        public final long modified;
        public final boolean live;
        public final long videoOffset;
        public final long timestampUs;

        public Entry(long length, long modified, boolean live, long videoOffset, long timestampUs) {
            this.length = length;
            this.modified = modified;
            this.live = live;
            this.videoOffset = videoOffset;
            this.timestampUs = timestampUs;
        }
    }

    private final ConcurrentHashMap<String, Entry> entries = new ConcurrentHashMap<>();

    public int size() {
        return entries.size();
    }

    public Entry get(String path, long length, long modified) {
        if (path == null) {
            return null;
        }
        Entry entry = entries.get(path);
        if (entry == null || entry.length != length || entry.modified != modified) {
            return null;
        }
        return entry;
    }

    public void put(String path, Entry entry) {
        if (path == null || entry == null) {
            return;
        }
        if (entries.size() >= MAX_ENTRIES && !entries.containsKey(path)) {
            Iterator<Map.Entry<String, Entry>> iterator = entries.entrySet().iterator();
            if (iterator.hasNext()) {
                iterator.next();
                iterator.remove();
            }
        }
        entries.put(path, entry);
    }
}

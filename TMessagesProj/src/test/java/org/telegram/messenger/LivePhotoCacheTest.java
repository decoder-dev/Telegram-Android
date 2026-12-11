package org.telegram.messenger;

import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

public class LivePhotoCacheTest {

    @Test
    public void sameFileIsReusedUntilItChanges() {
        LivePhotoCache cache = new LivePhotoCache();
        cache.put("/dcim/a.jpg", new LivePhotoCache.Entry(10, 20, false, 0, 0));

        LivePhotoCache.Entry hit = cache.get("/dcim/a.jpg", 10, 20);
        assertFalse(hit.live);

        assertNull(cache.get("/dcim/a.jpg", 11, 20));
        assertNull(cache.get("/dcim/a.jpg", 10, 21));
        assertNull(cache.get("/dcim/b.jpg", 10, 20));
    }

    @Test
    public void livePhotoOffsetsAreRemembered() {
        LivePhotoCache cache = new LivePhotoCache();
        cache.put("/dcim/live.jpg", new LivePhotoCache.Entry(5000, 7, true, 4000, 1500));

        LivePhotoCache.Entry hit = cache.get("/dcim/live.jpg", 5000, 7);
        assertTrue(hit.live);
        assertEquals(4000, hit.videoOffset);
        assertEquals(1500, hit.timestampUs);
    }

    @Test
    public void cacheStaysBounded() {
        LivePhotoCache cache = new LivePhotoCache();
        for (int i = 0; i < LivePhotoCache.MAX_ENTRIES + 10; i++) {
            cache.put("/dcim/" + i + ".jpg", new LivePhotoCache.Entry(i, 1, false, 0, 0));
        }
        LivePhotoCache.Entry newest = cache.get("/dcim/" + (LivePhotoCache.MAX_ENTRIES + 9) + ".jpg", LivePhotoCache.MAX_ENTRIES + 9, 1);
        assertFalse(newest.live);
        assertTrue(cache.size() <= LivePhotoCache.MAX_ENTRIES);
    }
}

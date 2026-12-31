package org.telegram.messenger.banana;

/** Resolved solid ink for a bundled, incoming generic document. One tiny cache per visible
 * document cell: selected/pressed colours are inputs, not global edits to shared drawables. */
public final class BananaDocumentInk {
    public static final int TITLE = 0, INFO = 1, MENU = 2, ICON = 3, PRESSED_ICON = 4;
    private final long[] pairs = new long[5];
    private final int[] results = new int[5];

    public int get(int role, int ink, int surface) {
        final long key = ((long) ink << 32) | (surface & 0xffffffffL);
        if (pairs[role] != key) {
            pairs[role] = key;
            results[role] = resolve(ink, surface, role <= INFO ? 4.7 : 3.2);
        }
        return results[role];
    }

    /** Preserve the hue and as much of the original tone as possible; use opaque ink since
     * a translucent authored colour is evaluated on this specific solid card surface. */
    public static int resolve(int ink, int surface, double minimum) {
        final int base = mix(surface, ink, ink >>> 24);
        if (BananaPalette.contrast(base, surface) >= minimum) return base;
        final int end = BananaPalette.contrast(0xff000000, surface) >=
                BananaPalette.contrast(0xffffffff, surface) ? 0xff000000 : 0xffffffff;
        int lo = 0, hi = 255;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (BananaPalette.contrast(mix(base, end, mid), surface) >= minimum) hi = mid;
            else lo = mid;
        }
        return mix(base, end, hi);
    }

    private static int mix(int a, int b, int w) {
        int result = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            result |= (((a >>> shift & 255) * (255 - w) + (b >>> shift & 255) * w + 127) / 255) << shift;
        }
        return result;
    }
}

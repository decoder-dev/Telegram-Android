package org.telegram.messenger.banana;

/** Resolved solid ink for a bundled, incoming generic document. One tiny cache per visible
 * document cell: selected/pressed colours are inputs, not global edits to shared drawables. */
public final class BananaDocumentInk {
    public static final int TITLE = 0, INFO = 1, MENU = 2, ICON = 3, PRESSED_ICON = 4, TIME = 5;
    private final long[] pairs = new long[6];
    private final int[] overlays = new int[6];
    private final int[] alternateSurfaces = new int[6];
    private final int[] results = new int[6];

    public int get(int role, int ink, int surface, int alternateSurface, int overlay) {
        final long key = ((long) ink << 32) | (surface & 0xffffffffL);
        if (pairs[role] != key || overlays[role] != overlay || alternateSurfaces[role] != alternateSurface) {
            pairs[role] = key;
            overlays[role] = overlay;
            alternateSurfaces[role] = alternateSurface;
            results[role] = resolve(ink, surface, alternateSurface, overlay, role <= INFO || role == TIME ? 4.7 : 3.2);
        }
        return results[role];
    }

    /** Preserve the hue and as much of the original tone as possible; use opaque ink since
     * a translucent authored colour is evaluated on this specific solid card surface. */
    public static int resolve(int ink, int surface, double minimum) {
        return resolve(ink, surface, 0, minimum);
    }

    public static int resolve(int ink, int surface, int overlay, double minimum) {
        return resolve(ink, surface, surface, overlay, minimum);
    }

    public static int resolve(int ink, int surface, int alternateSurface, int overlay, double minimum) {
        final int base = mix(surface, ink, ink >>> 24);
        if (worstContrast(base, surface, alternateSurface, overlay) >= minimum) return base;
        final double dark = worstContrast(0xff000000, surface, alternateSurface, overlay);
        final double light = worstContrast(0xffffffff, surface, alternateSurface, overlay);
        final int end = dark >= light ? 0xff000000 : 0xffffffff;
        if (Math.max(dark, light) < minimum) return ink;
        int lo = 0, hi = 255;
        while (hi - lo > 1) {
            int mid = (lo + hi) >>> 1;
            if (worstContrast(mix(base, end, mid), surface, alternateSurface, overlay) >= minimum) hi = mid;
            else lo = mid;
        }
        final int result = mix(base, end, hi);
        return worstContrast(result, surface, alternateSurface, overlay) >= minimum ? result : end;
    }

    /** The selection overlay is painted after normal cell content, and highlight animation
     * traverses all alpha values. Bounding each RGB channel by its two endpoints bounds
     * luminance over that whole interval, including previews that paint content after the overlay. */
    static double worstContrast(int ink, int surface, int alternateSurface, int overlay) {
        final int maxInk = bound(ink, mix(ink, overlay, overlay >>> 24), true);
        final int minInk = bound(ink, mix(ink, overlay, overlay >>> 24), false);
        // Without a final overlay, Classic fades between two actual opaque bubble colours.
        final int surfaceHigh = bound(surface, alternateSurface, true);
        final int surfaceLow = bound(surface, alternateSurface, false);
        final int maxSurface = bound(surfaceHigh, mix(surfaceHigh, overlay, overlay >>> 24), true);
        final int minSurface = bound(surfaceLow, mix(surfaceLow, overlay, overlay >>> 24), false);
        // Disjoint luminance ranges are required; otherwise they may have an identical
        // luminance during the animation even if comparing isolated endpoints looks good.
        final double inkLo = BananaPalette.luminance(minInk), inkHi = BananaPalette.luminance(maxInk);
        final double bgLo = BananaPalette.luminance(minSurface), bgHi = BananaPalette.luminance(maxSurface);
        if (inkLo > bgHi) return (inkLo + .05) / (bgHi + .05);
        if (bgLo > inkHi) return (bgLo + .05) / (inkHi + .05);
        return 1;
    }

    private static int bound(int a, int b, boolean high) {
        int result = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            result |= (high ? Math.max(a >>> shift & 255, b >>> shift & 255)
                    : Math.min(a >>> shift & 255, b >>> shift & 255)) << shift;
        }
        return result;
    }

    private static int mix(int a, int b, int w) {
        int result = 0xff000000;
        for (int shift = 0; shift <= 16; shift += 8) {
            result |= (((a >>> shift & 255) * (255 - w) + (b >>> shift & 255) * w + 127) / 255) << shift;
        }
        return result;
    }
}

package org.telegram.ui.Components;

import org.telegram.messenger.banana.BananaPalette;

/** Contrast for the message-style row's semantic colors, independent of pixels or rendering. */
public final class MessageStyleContrast {
    private MessageStyleContrast() {}

    private static int opaque(int color) {
        return color | 0xff000000;
    }

    /**
     * The actual opaque color seen when a translucent theme role is drawn on
     * an opaque surface. Integer source-over matches AndroidX ColorUtils.
     */
    public static int compositeOver(int foreground, int background) {
        final int alpha = foreground >>> 24;
        if (alpha == 255) return foreground;
        final int inverse = 255 - alpha;
        final int red = (((foreground >> 16) & 255) * alpha + ((background >> 16) & 255) * inverse) / 255;
        final int green = (((foreground >> 8) & 255) * alpha + ((background >> 8) & 255) * inverse) / 255;
        final int blue = ((foreground & 255) * alpha + (background & 255) * inverse) / 255;
        return 0xff000000 | red << 16 | green << 8 | blue;
    }

    private static double worstContrast(int color, int... surfaces) {
        double contrast = Double.POSITIVE_INFINITY;
        for (int surface : surfaces) {
            contrast = Math.min(contrast, BananaPalette.contrast(opaque(color), opaque(surface)));
        }
        return contrast;
    }

    private static int strongest(int... surfaces) {
        return worstContrast(0xff000000, surfaces) >= worstContrast(0xffffffff, surfaces)
                ? 0xff000000 : 0xffffffff;
    }

    /** Use the palette's on-accent color when legible, otherwise the stronger opaque ink. */
    public static int selectedText(int preferred, int accent) {
        // accent is the *drawn* pill fill, composited by the caller onto the row.
        preferred = compositeOver(preferred, accent);
        return worstContrast(preferred, accent) >= 4.5 ? preferred : strongest(accent);
    }

    /**
     * Preserve a theme role whenever it already passes. Otherwise move it just
     * far enough toward the stronger neutral ink to reach the requested ratio.
     * Called on actual palette changes, never from per-frame pixel sampling.
     */
    public static int readableInk(int preferred, double minimum, int... surfaces) {
        if (surfaces.length == 0) throw new IllegalArgumentException("At least one actual surface is required");
        // Use the preferred role's actual visual color on its primary surface,
        // then choose one opaque ink that also works on adjacent surfaces.
        preferred = compositeOver(preferred, surfaces[0]);
        if (worstContrast(preferred, surfaces) >= minimum) {
            return preferred;
        }
        final int target = strongest(surfaces);
        if (worstContrast(target, surfaces) < minimum) {
            return target;
        }
        float low = 0f, high = 1f;
        // Rounded channel values can sit on the threshold. Keep the known
        // passing endpoint, preserving the theme hue as closely as possible.
        int passing = target;
        for (int i = 0; i < 12; i++) {
            final float mid = (low + high) * 0.5f;
            final int candidate = blend(preferred, target, mid);
            if (worstContrast(candidate, surfaces) >= minimum) {
                high = mid;
                passing = candidate;
            } else {
                low = mid;
            }
        }
        return passing;
    }

    private static int blend(int a, int b, float t) {
        final int red = Math.round(((a >> 16) & 255) * (1f - t) + ((b >> 16) & 255) * t);
        final int green = Math.round(((a >> 8) & 255) * (1f - t) + ((b >> 8) & 255) * t);
        final int blue = Math.round((a & 255) * (1f - t) + (b & 255) * t);
        return 0xff000000 | red << 16 | green << 8 | blue;
    }
}

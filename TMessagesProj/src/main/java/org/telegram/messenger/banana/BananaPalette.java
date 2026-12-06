package org.telegram.messenger.banana;

/**
 * Colour roles of the two BananaGram themes, free of Android types so JVM tests can check their
 * contrast. BananaThemes maps each role onto the Telegram theme keys that use it.
 */
public final class BananaPalette {
    public final boolean dark;
    public final int background, surface, raised, foreground, secondary, accent, onAccent, separator, pinned;
    public final int outgoing, outgoingGradient, outgoingText, outgoingSecondary, outgoingAccent;
    public final int highlighted, search, disabled;
    public final int wallpaperTo1, wallpaperTo2, wallpaperTo3;

    private BananaPalette(boolean dark, int background, int surface, int raised, int foreground, int secondary,
                          int accent, int onAccent, int separator, int pinned, int outgoing, int outgoingGradient,
                          int outgoingText, int outgoingSecondary, int outgoingAccent, int highlighted, int search,
                          int disabled, int wallpaperTo1, int wallpaperTo2, int wallpaperTo3) {
        this.dark = dark;
        this.background = background;
        this.surface = surface;
        this.raised = raised;
        this.foreground = foreground;
        this.secondary = secondary;
        this.accent = accent;
        this.onAccent = onAccent;
        this.separator = separator;
        this.pinned = pinned;
        this.outgoing = outgoing;
        this.outgoingGradient = outgoingGradient;
        this.outgoingText = outgoingText;
        this.outgoingSecondary = outgoingSecondary;
        this.outgoingAccent = outgoingAccent;
        this.highlighted = highlighted;
        this.search = search;
        this.disabled = disabled;
        this.wallpaperTo1 = wallpaperTo1;
        this.wallpaperTo2 = wallpaperTo2;
        this.wallpaperTo3 = wallpaperTo3;
    }

    public static final BananaPalette CREAM = new BananaPalette(false,
            0xFFF7F2E7, 0xFFFFFCF6, 0xFFFFFFFF, 0xFF302B26, 0xFF71685C,
            0xFF8B590F, 0xFFFFFFFF, 0xFFE9DFC9, 0xFFFCF5E4,
            0xFFF9E8BA, 0xFFF5DFA5, 0xFF302B26, 0xFF74541C, 0xFF83530B,
            0xFFEFE5D1, 0xFFF4ECD8,
            // 3:1 against the surface and the background, the WCAG minimum for controls.
            0xFF867E70,
            0xFFF3D78A, 0xFFFCE9B2, 0xFFF1DDAB);

    public static final BananaPalette GRAPHITE = new BananaPalette(true,
            0xFF191B20, 0xFF24272D, 0xFF2D3037, 0xFFF3F0E8, 0xFFB8B6AF,
            0xFFF2D16D, 0xFF25231E, 0xFF41444B, 0xFF2A2D33,
            0xFF51421F, 0xFF47391C, 0xFFF8F1DD, 0xFFE0D0A4, 0xFFF2D16D,
            0xFF34363B, 0xFF2D3036, 0xFF858279,
            0xFF3A3629, 0xFF272A30, 0xFF191B20);

    /** WCAG 2 contrast ratio of two opaque colours. */
    public static double contrast(int a, int b) {
        double la = luminance(a), lb = luminance(b);
        return (Math.max(la, lb) + 0.05) / (Math.min(la, lb) + 0.05);
    }

    private static double luminance(int color) {
        return 0.2126 * channel((color >> 16) & 0xFF) + 0.7152 * channel((color >> 8) & 0xFF) + 0.0722 * channel(color & 0xFF);
    }

    private static double channel(int value) {
        double c = value / 255d;
        return c <= 0.03928 ? c / 12.92 : Math.pow((c + 0.055) / 1.055, 2.4);
    }
}

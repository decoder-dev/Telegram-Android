package org.telegram.messenger.banana;

/** Related blue, readable outgoing gradients for the two built-in Classic appearances.
 * The solid/linear endpoints are ordered by all three channels, not an average colour.
 * The brighter endpoint budgets for the native selection, reply tint and reply ripple. */
public final class BananaClassicPalette {
    public static final int WHITE_OUT = 0xff123963;
    public static final int WHITE_GRADIENT = 0xff17457d;
    public static final int WHITE_SELECTED = 0xff164477;
    public static final int BLACK_OUT = 0xff102b52;
    public static final int BLACK_GRADIENT = 0xff153660;
    public static final int BLACK_SELECTED = 0xff16345e;
    public static final int PRIMARY = 0xffffffff;
    public static final int SECONDARY = 0xfff5f8fc;
    // The shared panel role must also be readable over the default 76% glass scrim.
    public static final int WHITE_PANEL_SECONDARY = 0xff424b56;
    public static final int BLACK_PANEL_SECONDARY = 0xffd0d5de;

    // Scoped readable blue text on Classic White. The business panel also
    // budgets for the 76% glass scrim over a dark wallpaper.
    public static final int WHITE_BUSINESS_ACTION = 0xff0d3f71;
    public static final int WHITE_FILTER_SCOPE_ACTION = 0xff176ca8;

    private BananaClassicPalette() {}
}

package org.telegram.ui.Components;

import org.junit.Test;
import org.telegram.messenger.banana.BananaPalette;

import static org.junit.Assert.*;

public class MessageStyleContrastTest {
    @Test
    public void measuredClassicPillColorsUseLegibleInk() {
        for (int accent : new int[]{0xff4da0eb, 0xff229af0}) {
            assertTrue(BananaPalette.contrast(0xffffffff, accent) < 4.5);
            int ink = MessageStyleContrast.selectedText(0xffffffff, accent);
            assertEquals(0xff000000, ink);
            assertTrue(BananaPalette.contrast(ink, accent) >= 4.5);
        }
    }

    @Test
    public void alreadyReadableThemeRolesRemainUnchanged() {
        for (BananaPalette palette : new BananaPalette[]{BananaPalette.CREAM, BananaPalette.GRAPHITE}) {
            assertEquals(palette.onAccent, MessageStyleContrast.selectedText(palette.onAccent, palette.accent));
            assertEquals(palette.secondary, MessageStyleContrast.readableInk(palette.secondary, 4.5, palette.background));
        }
    }

    @Test
    public void headingAndHelpUseMinimalReadableAdjustment() {
        int[] preferred = {0xff298acf, 0xff808080, 0xff6a6a6a};
        int[] background = {0xffffffff, 0xfff1f1f3, 0xff000000};
        for (int i = 0; i < preferred.length; i++) {
            assertTrue(BananaPalette.contrast(preferred[i], background[i]) < 4.5);
            int ink = MessageStyleContrast.readableInk(preferred[i], 4.5, background[i]);
            assertTrue(BananaPalette.contrast(ink, background[i]) >= 4.5);
            assertNotEquals(0xff000000, ink);
            assertNotEquals(0xffffffff, ink);
        }
    }

    @Test
    public void previewInkMeetsThreeAcrossAdjacentSurfaces() {
        int[] light = {0xffffffff, 0xffedf5fc, 0xffdfeaf6};
        int[] dark = {0xff000000, 0xff28343f, 0xff344858};
        for (int[] surfaces : new int[][]{light, dark}) {
            int ink = MessageStyleContrast.readableInk(0xff849cab, 3.2, surfaces);
            for (int background : surfaces) {
                assertTrue(BananaPalette.contrast(ink, background) >= 3.0);
            }
        }
    }
}

package org.telegram.ui.Business;

import org.junit.Test;
import static org.junit.Assert.*;

public class BusinessBotLayoutTest {
    @Test
    public void longLocalizedLabelsReserveStableDisjointSlots() {
        BusinessBotLayout slots = BusinessBotLayout.calculate(360, 132, 48, 52, 56, 8, 0);
        assertEquals(132, slots.actionWidth);
        assertEquals(52, slots.textStart);
        assertEquals(188, slots.textEnd);
        assertEquals(120, 360 - slots.textStart - slots.textEnd);
    }

    @Test
    public void narrowWidthsAndLargeLabelsPreserveBothTouchTargets() {
        for (int width = 96; width <= 400; width++) {
            BusinessBotLayout slots = BusinessBotLayout.calculate(width, 500, 48, 52, 56, 8, 100);
            assertTrue(slots.actionWidth >= 48);
            assertTrue(slots.textEnd >= slots.actionWidth + 48 || slots.textEnd == width);
            assertTrue(slots.textStart + slots.textEnd <= width);
            assertTrue(slots.avatarInset >= 0);
        }
    }

    @Test
    public void requestedInsetClampsInsteadOfOverlappingTrailingActions() {
        BusinessBotLayout slots = BusinessBotLayout.calculate(300, 64, 48, 52, 56, 8, 1000);
        assertEquals(72, slots.avatarInset);
        assertEquals(124, slots.textStart);
        assertEquals(120, slots.textEnd);
        assertEquals(56, 300 - slots.textStart - slots.textEnd);
    }
}

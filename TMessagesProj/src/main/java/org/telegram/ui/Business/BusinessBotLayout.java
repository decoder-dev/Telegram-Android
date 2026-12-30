package org.telegram.ui.Business;

/** Stable horizontal slot calculation in pixels, independent of label animation and reading direction. */
public final class BusinessBotLayout {
    public final int actionWidth, textStart, textEnd, avatarInset;

    private BusinessBotLayout(int actionWidth, int textStart, int textEnd, int avatarInset) {
        this.actionWidth = actionWidth;
        this.textStart = textStart;
        this.textEnd = textEnd;
        this.avatarInset = avatarInset;
    }

    public static BusinessBotLayout calculate(int width, int preferredAction, int tapSize, int avatarSlot,
                                               int minimumText, int gap, int requestedInset) {
        // Both trailing actions own disjoint slots. If space is constrained, shorten the
        // displayed label before reducing the hit target (unless the whole row is < 2 targets).
        int actionRoom = Math.max(0, width - tapSize);
        int actionWidth = Math.min(actionRoom, Math.min(Math.max(tapSize, preferredAction),
                Math.max(tapSize, width - tapSize - avatarSlot - minimumText - gap)));
        int textEnd = Math.min(width, tapSize + actionWidth + gap);
        int avatarInset = Math.max(0, Math.min(requestedInset, width - textEnd - avatarSlot - minimumText));
        int textStart = Math.min(avatarSlot + avatarInset, Math.max(0, width - textEnd));
        return new BusinessBotLayout(actionWidth, textStart, textEnd, avatarInset);
    }
}

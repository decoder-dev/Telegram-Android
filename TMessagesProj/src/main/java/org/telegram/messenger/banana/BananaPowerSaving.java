package org.telegram.messenger.banana;

import android.content.SharedPreferences;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.MessagesController;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.AnimatedEmojiDrawable;

/**
 * Enhanced Power Saving: LiteMode is app-wide, so its snapshot is kept in the global settings. Turning
 * the switch off restores LiteMode's previous flags. Custom effects use a global runtime
 * gate instead of rewriting account-specific preferences.
 */
public final class BananaPowerSaving {
    private static final String LITE = "bananaEnhancedPowerSavingLite";
    private static final String EFFECTS = "bananaEnhancedPowerSavingEffects";
    private static final String ACCOUNT = "bananaEnhancedPowerSavingAccount";

    private BananaPowerSaving() {}

    public static void apply(int account, boolean enabled) {
        SharedPreferences global = MessagesController.getGlobalMainSettings();
        int snapshot = global.getInt(LITE, PowerSavingSnapshot.NONE);
        if (enabled) {
            if (snapshot != PowerSavingSnapshot.NONE) return; // already on: keep the first snapshot
            int current = LiteMode.getValue(true);
            global.edit().putInt(LITE, current).remove(EFFECTS).remove(ACCOUNT).apply();
            LiteMode.setAllFlags(PowerSavingSnapshot.liteWhenEnabled(current));
        } else {
            if (snapshot == PowerSavingSnapshot.NONE) return;
            // Legacy snapshots recorded only a slot, never the owner. Restoring
            // those effect bits could overwrite a different account's settings.
            LiteMode.setAllFlags(PowerSavingSnapshot.liteWhenDisabled(LiteMode.getValue(true), snapshot));
            global.edit().remove(LITE).remove(EFFECTS).remove(ACCOUNT).apply();
        }
        // setAllFlags only stores the value; what LiteMode's own screen does after a change.
        AndroidUtilities.runOnUIThread(() -> {
            AnimatedEmojiDrawable.updateAll();
            Theme.reloadWallpaper(true);
        });
    }
}

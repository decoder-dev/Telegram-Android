package org.telegram.messenger.banana;

import android.util.SparseIntArray;

import org.telegram.ui.ActionBar.Theme;

/** The four iOS palettes; glass chrome is controlled independently in Extras. */
public final class BananaThemes {
    public static final String CREAM = "Banana Cream";
    public static final String GRAPHITE = "Banana Graphite";
    public static final String CLASSIC_WHITE = "Classic White";
    public static final String CLASSIC_BLACK = "Classic Black";

    /** Context accessories: a quieter surface beneath the primary header, otherwise stock. */
    public static final int GLASS_PANEL_RADIUS_DP = 20;
    /** Composer island and dialog cards. */
    public static final int GLASS_ISLAND_RADIUS_DP = 24;
    /** Send button capsule, wider than it is tall, as on iOS. */
    public static final float GLASS_SEND_CAPSULE_DP = 46f;

    private BananaThemes() {}

    /** Glass geometry follows the account switch, independently of the palette. */
    public static boolean glassChrome() {
        return BananaHooks.glassBubbles(org.telegram.messenger.UserConfig.selectedAccount);
    }

    public static void apply(Theme.ThemeInfo theme, SparseIntArray colors) {
        if (theme == null || colors == null || theme.name == null) {
            return;
        }
        if (CREAM.equals(theme.name)) {
            applyCream(colors);
        } else if (GRAPHITE.equals(theme.name)) {
            applyGraphite(colors);
        } else if ((CLASSIC_WHITE.equals(theme.name) || CLASSIC_BLACK.equals(theme.name))
                && theme.pathToFile == null && theme.assetName != null
                && theme.currentAccentId < 100 && theme == Theme.getTheme(theme.name)) {
            applyClassic(colors, CLASSIC_BLACK.equals(theme.name));
        }
    }

    private static void applyClassic(SparseIntArray colors, boolean dark) {
        // Preserve the native blue gradient and native selection/ripple mechanics. These
        // are palette defaults, not overrides of per-chat resource-provider colours.
        put(colors, Theme.key_chat_outBubble, dark ? BananaClassicPalette.BLACK_OUT : BananaClassicPalette.WHITE_OUT);
        put(colors, Theme.key_chat_outBubbleGradient1, dark ? BananaClassicPalette.BLACK_GRADIENT : BananaClassicPalette.WHITE_GRADIENT);
        put(colors, Theme.key_chat_outBubbleSelected, dark ? BananaClassicPalette.BLACK_SELECTED : BananaClassicPalette.WHITE_SELECTED);
        putAll(colors, BananaClassicPalette.PRIMARY,
                Theme.key_chat_messageTextOut, Theme.key_chat_outReplyNameText, Theme.key_chat_outReplyMessageText,
                Theme.key_chat_outReplyLine, Theme.key_chat_outReplyLine2);
        putAll(colors, BananaClassicPalette.SECONDARY,
                Theme.key_chat_outReplyMediaMessageText, Theme.key_chat_outReplyMediaMessageSelectedText,
                Theme.key_chat_outTimeText, Theme.key_chat_outTimeSelectedText);
        put(colors, Theme.key_chat_topPanelMessage, dark
                ? BananaClassicPalette.BLACK_PANEL_SECONDARY : BananaClassicPalette.WHITE_PANEL_SECONDARY);
        if (!dark) {
            put(colors, Theme.key_bananaBusinessActionText, BananaClassicPalette.WHITE_BUSINESS_ACTION);
            put(colors, Theme.key_bananaFilterScopeActionText, BananaClassicPalette.WHITE_FILTER_SCOPE_ACTION);
        }
    }

    private static void applyCream(SparseIntArray colors) {
        paint(colors, BananaPalette.CREAM);
    }

    private static void applyGraphite(SparseIntArray colors) {
        paint(colors, BananaPalette.GRAPHITE);
    }

    private static void paint(SparseIntArray colors, BananaPalette p) {
        final boolean dark = p.dark;
        final int background = p.background, surface = p.surface, raised = p.raised, foreground = p.foreground;
        final int secondary = p.secondary, accent = p.accent, onAccent = p.onAccent, separator = p.separator;
        final int outgoing = p.outgoing, outgoingAccent = p.outgoingAccent, pinned = p.pinned;
        put(colors, Theme.key_windowBackgroundWhite, surface);
        put(colors, Theme.key_windowBackgroundGray, background);
        put(colors, Theme.key_windowBackgroundWhiteBlackText, foreground);
        put(colors, Theme.key_windowBackgroundWhiteGrayText, secondary);
        put(colors, Theme.key_windowBackgroundWhiteGrayText2, secondary);
        put(colors, Theme.key_windowBackgroundWhiteBlueText, accent);
        put(colors, Theme.key_windowBackgroundWhiteBlueText2, accent);
        put(colors, Theme.key_windowBackgroundWhiteHintText, secondary);
        put(colors, Theme.key_divider, separator);
        put(colors, Theme.key_listSelector, p.highlighted);
        put(colors, Theme.key_switchTrackChecked, accent);
        put(colors, Theme.key_actionBarDefault, surface);
        put(colors, Theme.key_actionBarDefaultIcon, accent);
        put(colors, Theme.key_actionBarDefaultTitle, foreground);
        put(colors, Theme.key_actionBarDefaultSubtitle, secondary);
        put(colors, Theme.key_actionBarDefaultSelector, p.highlighted);
        put(colors, Theme.key_chats_menuBackground, surface);
        put(colors, Theme.key_chats_name, foreground);
        put(colors, Theme.key_chats_nameMessage, foreground);
        put(colors, Theme.key_chats_nameMessage_threeLines, foreground);
        put(colors, Theme.key_chats_message, secondary);
        put(colors, Theme.key_chats_date, secondary);
        put(colors, Theme.key_chats_unreadCounter, accent);
        put(colors, Theme.key_chats_unreadCounterText, onAccent);
        put(colors, Theme.key_dialogBackground, surface);
        put(colors, Theme.key_dialogTextBlack, foreground);
        put(colors, Theme.key_chat_inBubble, raised);
        put(colors, Theme.key_chat_outBubble, outgoing);
        put(colors, Theme.key_chat_outBubbleGradient1, outgoing);
        put(colors, Theme.key_chat_outBubbleGradient2, p.outgoingGradient);
        put(colors, Theme.key_chat_outBubbleGradient3, outgoing);
        put(colors, Theme.key_chat_outBubbleGradientAnimated, 0);
        put(colors, Theme.key_chat_messageTextIn, foreground);
        put(colors, Theme.key_chat_messageTextOut, p.outgoingText);
        // These roles still carried Telegram's blue/green defaults, so they broke the warm
        // Banana palettes in reaction chips and the audio transcription controls.
        putAll(colors, accent,
                Theme.key_chat_inReactionButtonBackground,
                Theme.key_chat_inReactionButtonText,
                Theme.key_chat_compact_inTranscribeButton,
                Theme.key_chat_compact_spokenWord);
        putAll(colors, outgoingAccent,
                Theme.key_chat_outReactionButtonBackground,
                Theme.key_chat_outReactionButtonText,
                Theme.key_chat_compact_outTranscribeButton,
                Theme.key_chat_outSpokenWordBackground);
        putAll(colors, onAccent,
                Theme.key_chat_inReactionButtonTextSelected,
                Theme.key_chat_outReactionButtonTextSelected);
        put(colors, Theme.key_chat_inTimeText, secondary);
        put(colors, Theme.key_chat_outTimeText, p.outgoingSecondary);
        put(colors, Theme.key_chat_wallpaper, background);
        put(colors, Theme.key_chat_wallpaper_gradient_to1, p.wallpaperTo1);
        put(colors, Theme.key_chat_wallpaper_gradient_to2, p.wallpaperTo2);
        put(colors, Theme.key_chat_wallpaper_gradient_to3, p.wallpaperTo3);
        put(colors, Theme.key_avatar_backgroundSaved, accent);
        put(colors, Theme.key_featuredStickers_addButton, accent);
        put(colors, Theme.key_profile_actionBackground, accent);
        put(colors, Theme.key_player_actionBarTitle, foreground);
        colors.put(Theme.key_chats_pinnedOverlay, pinned);

        // Complete the stock Day/Night surfaces. Otherwise the composer, sheets and
        // selection controls keep cold blue/grey colors while Extras uses warm colors.
        final int highlighted = p.highlighted;
        final int search = p.search;
        final int disabled = p.disabled;
        final int outgoingSecondary = p.outgoingSecondary;
        final int selectionOverlay = (accent & 0x00FFFFFF) | 0x18000000;
        final int outgoingSelectionOverlay = (accent & 0x00FFFFFF) | (dark ? 0x0C000000 : 0x18000000);
        put(colors, Theme.key_chat_inBubbleSelectedOverlay, selectionOverlay);
        put(colors, Theme.key_chat_outBubbleSelectedOverlay, outgoingSelectionOverlay);
        put(colors, Theme.key_chat_outBubbleGradientSelectedOverlay, outgoingSelectionOverlay);
        put(colors, Theme.key_chat_inBubbleSelected, Theme.blendOver(raised, selectionOverlay));
        put(colors, Theme.key_chat_outBubbleSelected, Theme.blendOver(outgoing, outgoingSelectionOverlay));

        putAll(colors, surface,
                Theme.key_actionBarDefaultArchived, Theme.key_actionBarDefaultSubmenuBackground, Theme.key_actionBarActionModeDefault,
                Theme.key_chat_messagePanelBackground, Theme.key_chat_emojiPanelBackground, Theme.key_chat_topPanelBackground,
                Theme.key_chat_goDownButton, Theme.key_chats_menuTopBackground);
        putAll(colors, background,
                Theme.key_dialogBackgroundGray, Theme.key_graySection);
        putAll(colors, highlighted,
                Theme.key_settings_listSelector, Theme.key_actionBarDefaultArchivedSelector, Theme.key_actionBarActionModeDefaultSelector,
                Theme.key_chat_botKeyboardButtonBackgroundPressed);
        putAll(colors, search,
                Theme.key_dialogSearchBackground, Theme.key_chat_emojiSearchBackground,
                // Left in Telegram blue: the accent retint skips colours this far from its source hue.
                Theme.key_chat_attachGalleryBackground);
        put(colors, Theme.key_chat_inCodeBackground, (secondary & 0x00FFFFFF) | 0x1A000000);
        putAll(colors, foreground,
                Theme.key_actionBarDefaultArchivedTitle, Theme.key_actionBarDefaultSearch, Theme.key_actionBarDefaultSubmenuItem,
                Theme.key_actionBarActionModeDefaultIcon, Theme.key_dialogSearchText, Theme.key_chat_messagePanelText,
                Theme.key_chat_topPanelTitle, Theme.key_chat_emojiPanelTrendingTitle, Theme.key_chat_botKeyboardButtonText,
                Theme.key_player_actionBarTitle, Theme.key_chats_menuItemText);
        putAll(colors, secondary,
                Theme.key_windowBackgroundWhiteGrayText3, Theme.key_windowBackgroundWhiteGrayText4, Theme.key_windowBackgroundWhiteGrayText5,
                Theme.key_windowBackgroundWhiteGrayText6, Theme.key_windowBackgroundWhiteGrayText7, Theme.key_windowBackgroundWhiteGrayText8,
                Theme.key_windowBackgroundWhiteGrayIcon, Theme.key_windowBackgroundWhiteValueText, Theme.key_dialogTextGray,
                Theme.key_dialogTextGray2, Theme.key_dialogTextGray3, Theme.key_dialogTextGray4,
                Theme.key_dialogTextHint, Theme.key_dialogIcon, Theme.key_dialogSearchHint,
                Theme.key_dialogSearchIcon, Theme.key_emptyListPlaceholder, Theme.key_graySectionText,
                Theme.key_actionBarDefaultSearchPlaceholder, Theme.key_actionBarDefaultSubmenuItemIcon, Theme.key_chats_menuItemIcon,
                Theme.key_chats_message_threeLines, Theme.key_chats_date, Theme.key_chats_muteIcon,
                Theme.key_chats_pinnedIcon, Theme.key_chat_messagePanelHint, Theme.key_chat_messagePanelIcons,
                Theme.key_chat_messagePanelCancelInlineBot, Theme.key_chat_replyPanelClose, Theme.key_chat_topPanelClose, Theme.key_chat_topPanelMessage,
                Theme.key_chat_emojiSearchIcon, Theme.key_chat_emojiPanelEmptyText, Theme.key_chat_emojiPanelIcon,
                Theme.key_chat_emojiBottomPanelIcon, Theme.key_chat_emojiPanelBackspace, Theme.key_chat_emojiPanelStickerSetName,
                Theme.key_chat_emojiPanelStickerSetNameIcon, Theme.key_chat_emojiPanelTrendingDescription,
                Theme.key_player_actionBarSubtitle, Theme.key_player_time, Theme.key_player_button,
                Theme.key_chat_inTimeSelectedText);
        putAll(colors, accent,
                Theme.key_windowBackgroundWhiteBlueText3, Theme.key_windowBackgroundWhiteBlueText4, Theme.key_windowBackgroundWhiteBlueText5,
                Theme.key_windowBackgroundWhiteBlueText6, Theme.key_windowBackgroundWhiteBlueText7, Theme.key_windowBackgroundWhiteBlueIcon,
                Theme.key_windowBackgroundWhiteBlueHeader, Theme.key_windowBackgroundWhiteLinkText, Theme.key_windowBackgroundWhiteInputFieldActivated,
                Theme.key_windowBackgroundChecked, Theme.key_progressCircle, Theme.key_dialogTextBlue,
                Theme.key_dialogTextBlue2, Theme.key_dialogTextBlue4, Theme.key_dialogTextLink,
                Theme.key_dialogButton, Theme.key_dialogInputFieldActivated, Theme.key_dialogRadioBackgroundChecked,
                Theme.key_dialogCheckboxSquareBackground, Theme.key_dialogRoundCheckBox, Theme.key_dialogLineProgress,
                Theme.key_dialogFloatingButton, Theme.key_switchTrackBlueChecked, Theme.key_switch2TrackChecked,
                Theme.key_checkbox, Theme.key_checkboxSquareBackground, Theme.key_windowBackgroundWhiteBlueButton,
                Theme.key_radioBackgroundChecked, Theme.key_actionBarDefaultArchivedIcon, Theme.key_actionBarTabActiveText,
                Theme.key_actionBarTabLine, Theme.key_chats_actionBackground, Theme.key_featuredStickers_addButton2,
                Theme.key_chats_sentCheck, Theme.key_chats_sentReadCheck, Theme.key_chats_sentClock,
                Theme.key_avatar_background2Saved, Theme.key_chat_messagePanelSend, Theme.key_chat_messagePanelCursor,
                Theme.key_chat_replyPanelName, Theme.key_chat_replyPanelIcons,
                Theme.key_chat_topPanelLine, Theme.key_chat_emojiPanelIconSelected, Theme.key_chat_emojiPanelStickerSetNameHighlight,
                Theme.key_chat_emojiPanelStickerPackSelectorLine, Theme.key_chat_goDownButtonCounterBackground, Theme.key_player_progress,
                Theme.key_player_buttonActive);
        putAll(colors, onAccent,
                Theme.key_windowBackgroundCheckText, Theme.key_chat_messagePanelVoicePressed, Theme.key_dialogCheckboxSquareCheck,
                Theme.key_dialogRoundCheckBoxCheck, Theme.key_dialogFloatingIcon, Theme.key_checkboxCheck,
                Theme.key_checkboxSquareCheck, Theme.key_switchTrackBlueThumbChecked, Theme.key_chats_actionIcon,
                Theme.key_chat_goDownButtonCounter, Theme.key_profile_actionIcon, Theme.key_featuredStickers_buttonText);
        putAll(colors, separator,
                Theme.key_windowBackgroundWhiteInputField, Theme.key_dialogInputField, Theme.key_dialogGrayLine,
                Theme.key_dialogLineProgressBackground, Theme.key_checkboxSquareUnchecked, Theme.key_radioBackground,
                Theme.key_dialogRadioBackground, Theme.key_dialogCheckboxSquareUnchecked, Theme.key_chat_emojiPanelShadowLine);
        putAll(colors, disabled,
                Theme.key_switchTrack, Theme.key_switchTrackBlue, Theme.key_switch2Track,
                Theme.key_checkboxDisabled, Theme.key_checkboxSquareDisabled, Theme.key_dialogCheckboxSquareDisabled);
        putAll(colors, raised,
                Theme.key_chat_botKeyboardButtonBackground, Theme.key_chat_recordedVoiceBackground);
        // A file is a message, not a separately coloured card. Keep document titles,
        // sizes/progress and controls on the same semantic palette as adjacent messages.
        put(colors, Theme.key_chat_inFileNameText, foreground);
        put(colors, Theme.key_chat_outFileNameText, p.outgoingText);
        putAll(colors, secondary, Theme.key_chat_inFileInfoText, Theme.key_chat_inFileInfoSelectedText);
        put(colors, Theme.key_chat_outFileInfoText, outgoingSecondary);
        put(colors, Theme.key_chat_outFileInfoSelectedText, dark ? foreground : outgoingSecondary);
        putAll(colors, accent, Theme.key_chat_inFileProgress, Theme.key_chat_inFileProgressSelected);
        putAll(colors, outgoingAccent, Theme.key_chat_outFileProgress, Theme.key_chat_outFileProgressSelected);
        putAll(colors, surface, Theme.key_chat_inFileBackground);
        put(colors, Theme.key_chat_inFileBackgroundSelected, highlighted);
        put(colors, Theme.key_chat_outFileBackground, p.outgoingGradient);
        put(colors, Theme.key_chat_outFileBackgroundSelected, highlighted);
        putAll(colors, outgoingSecondary,
                Theme.key_chat_outTimeText, Theme.key_chat_outTimeSelectedText, Theme.key_chat_outViews,
                Theme.key_chat_outViewsSelected, Theme.key_chat_outAudioPerformerText, Theme.key_chat_outAudioPerformerSelectedText,
                Theme.key_chat_outAudioDurationText, Theme.key_chat_outAudioDurationSelectedText);
        // Selection lightens the outgoing gold fill. Its small captions need the
        // primary foreground in Graphite to retain 4.5:1 contrast in that state.
        if (dark) {
            putAll(colors, foreground, Theme.key_chat_outTimeSelectedText, Theme.key_chat_outViewsSelected,
                    Theme.key_chat_outAudioPerformerSelectedText, Theme.key_chat_outAudioDurationSelectedText);
        }
        put(colors, Theme.key_chat_inReplyMessageText, foreground);
        put(colors, Theme.key_chat_inReplyMediaMessageText, secondary);
        put(colors, Theme.key_chat_outReplyMessageText, p.outgoingText);
        put(colors, Theme.key_chat_outReplyMediaMessageText, outgoingSecondary);
        put(colors, Theme.key_chat_inReplyMediaMessageSelectedText, foreground);
        put(colors, Theme.key_chat_outReplyMediaMessageSelectedText, p.outgoingText);
        putAll(colors, outgoingAccent,
                Theme.key_chat_outSentCheck, Theme.key_chat_outSentCheckRead, Theme.key_chat_outSentCheckSelected,
                Theme.key_chat_outSentCheckReadSelected, Theme.key_chat_outReplyLine, Theme.key_chat_outReplyNameText,
                Theme.key_chat_outViaBotNameText, Theme.key_chat_outAudioTitleText, Theme.key_chat_outAudioProgress,
                Theme.key_chat_outAudioSelectedProgress, Theme.key_chat_outVoiceSeekbarFill, Theme.key_chat_outPreviewLine,
                Theme.key_chat_outSiteNameText, Theme.key_chat_messageLinkOut);
        putAll(colors, accent,
                Theme.key_chat_inReplyLine, Theme.key_chat_inReplyNameText, Theme.key_chat_inViaBotNameText,
                Theme.key_chat_inAudioTitleText, Theme.key_chat_inAudioProgress, Theme.key_chat_inAudioSelectedProgress,
                Theme.key_chat_inVoiceSeekbarFill, Theme.key_chat_inPreviewLine, Theme.key_chat_inSiteNameText,
                Theme.key_chat_messageLinkIn);
    }

    private static void putAll(SparseIntArray colors, int color, int... keys) {
        for (int key : keys) colors.put(key, color);
    }

    private static void put(SparseIntArray colors, int key, int color) {
        colors.put(key, color);
    }
}

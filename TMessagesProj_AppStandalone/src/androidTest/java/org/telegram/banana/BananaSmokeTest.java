package org.telegram.banana;

import android.app.Instrumentation;
import android.content.Intent;
import android.content.DialogInterface;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.net.Uri;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.messenger.banana.BananaConfig;
import org.telegram.messenger.banana.BananaConfig.Option;
import org.telegram.messenger.banana.TrackingLinks;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.BananaSettingsActivity;
import org.telegram.ui.BananaHistoryActivity;
import org.telegram.ui.BananaExtrasSectionActivity;
import org.telegram.ui.BananaExtrasValuesActivity;
import org.telegram.ui.BananaFiltersActivity;
import org.telegram.ui.BananaFilterEditActivity;
import org.telegram.ui.Components.UniversalFragment;
import org.telegram.messenger.banana.FilterStore;
import org.telegram.messenger.banana.FilterRules;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.Components.VideoPlayer;
import org.telegram.ui.Components.StoryPrivacyPrompt;
import org.telegram.ui.ActionBar.AlertDialog;
import org.telegram.ui.Cells.BananaSwitchCell;
import org.telegram.ui.Cells.BananaValueCell;

import java.io.File;
import java.io.FileOutputStream;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.BooleanSupplier;
import java.util.concurrent.atomic.AtomicReference;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;

import static org.junit.Assert.*;

/** Runs without a signed-in user; never sends messages or changes a real account. */
public class BananaSmokeTest {
    @Test
    public void stringsOutsideStringsXmlResolve() {
        // LocaleController reads generated assets only; ayu.xml and extera.xml strings once showed
        // as "LOC_ERR:" on the AyuGram preferences and updater screens.
        int[] samples = {R.string.AyuPreferences, R.string.DontSendReadPackets, R.string.ClearAyuDatabase,
                R.string.CheckForUpdates, R.string.CurrentVersion, R.string.LastCheck, R.string.BananaExtras};
        for (int res : samples) {
            String value = LocaleController.getString(res);
            assertFalse("Unresolved string " + res + ": " + value, value == null || value.startsWith("LOC_ERR"));
        }
        assertFalse(LocaleController.getString("CheckForUpdates").startsWith("LOC_ERR"));
    }

    @Test
    public void extrasCellsRespectLargeSystemFontWithoutClipping() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> {
            android.content.Context base = instrumentation.getTargetContext();
            float lastTextSize = 0;
            for (float scale : new float[]{1f, 1.3f, 2f}) {
                android.content.res.Configuration config = new android.content.res.Configuration(base.getResources().getConfiguration());
                config.fontScale = scale;
                android.content.Context context = base.createConfigurationContext(config);
                BananaSwitchCell toggle = new BananaSwitchCell(context, null);
                BananaValueCell value = new BananaValueCell(context, null);
                toggle.setTextAndCheck("Show notifications only for selected conversations / Показывать уведомления только для выбранных чатов", true, false);
                value.setTextAndValue("Длинное описание настройки для проверки масштабирования текста",
                        "Long user-defined value which must not overlap the title", false);
                int width = org.telegram.messenger.AndroidUtilities.dp(320);
                assertTrue(toggle.getTextView().getTextSize() > lastTextSize);
                lastTextSize = toggle.getTextView().getTextSize();
                for (View cell : new View[]{toggle, value}) {
                    cell.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                            View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
                    cell.layout(0, 0, cell.getMeasuredWidth(), cell.getMeasuredHeight());
                    assertTrue(cell.getMeasuredHeight() >= org.telegram.messenger.AndroidUtilities.dp(48));
                }
                assertTrue(toggle.getTextView().getBottom() <= toggle.getHeight());
                assertTrue(value.getTextView().getBottom() <= value.getValueTextView().getTop());
                assertTrue(value.getValueTextView().getBottom() <= value.getHeight());
            }
        });
    }

    @Test
    public void externalThemesCannotReplaceAnyAllowedPalette() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> {
            org.telegram.messenger.ApplicationLoader.postInitApplication();
            assertFalse("Use a fresh emulator", org.telegram.messenger.UserConfig.getInstance(0).isClientActivated());
            Theme.ResourcesProvider retainedProvider = org.telegram.ui.Components.BananaTheme.forExtras();
            for (String name : new String[]{"Classic White", "Banana Cream", "Banana Graphite", "Classic Black"}) {
                Theme.ThemeInfo allowed = Theme.getTheme(name);
                assertTrue(Theme.isBananaTheme(allowed));
                Theme.applyTheme(allowed);
                assertSame(allowed, Theme.getActiveTheme());
                for (int key : new int[]{Theme.key_actionBarDefault, Theme.key_actionBarDefaultTitle,
                        Theme.key_actionBarDefaultIcon, Theme.key_windowBackgroundWhite,
                        Theme.key_dialogBackground, Theme.key_chat_messagePanelBackground}) {
                    assertEquals("Retained Extras providers must follow " + name, Theme.getColor(key), retainedProvider.getColor(key));
                }
                if (name.startsWith("Banana")) {
                    for (int[] pair : new int[][]{
                            {Theme.key_actionBarDefaultTitle, Theme.key_actionBarDefault},
                            {Theme.key_actionBarDefaultIcon, Theme.key_actionBarDefault},
                            {Theme.key_dialogTextBlack, Theme.key_dialogBackground},
                            {Theme.key_dialogButton, Theme.key_dialogBackground},
                            {Theme.key_windowBackgroundWhiteBlueButton, Theme.key_windowBackgroundWhite},
                            {Theme.key_windowBackgroundWhiteGrayText4, Theme.key_windowBackgroundGray},
                            {Theme.key_chat_messagePanelText, Theme.key_chat_messagePanelBackground},
                            {Theme.key_chat_messagePanelHint, Theme.key_chat_messagePanelBackground},
                            {Theme.key_chat_messagePanelVoicePressed, Theme.key_chat_messagePanelSend},
                            {Theme.key_checkboxCheck, Theme.key_checkbox},
                            {Theme.key_chats_unreadCounterText, Theme.key_chats_unreadCounter},
                            {Theme.key_chat_messageTextOut, Theme.key_chat_outBubble},
                            {Theme.key_chat_outTimeText, Theme.key_chat_outBubble},
                            {Theme.key_chat_outTimeText, Theme.key_chat_outBubbleGradient2},
                            {Theme.key_chat_outTimeSelectedText, Theme.key_chat_outBubbleSelected},
                            {Theme.key_chat_outAudioDurationSelectedText, Theme.key_chat_outBubbleSelected},
                            {Theme.key_chat_messageLinkOut, Theme.key_chat_outBubbleSelected},
                            {Theme.key_chat_outAudioTitleText, Theme.key_chat_outBubbleSelected},
                            {Theme.key_chat_inTimeSelectedText, Theme.key_chat_inBubbleSelected}}) {
                        assertTrue("Unreadable palette pair " + name + ": " + pair[0] + "/" + pair[1],
                                androidx.core.graphics.ColorUtils.calculateContrast(Theme.getColor(pair[0]), Theme.getColor(pair[1])) >= 4.5);
                    }
                }
                Theme.applyTheme(Theme.getTheme("Blue"));
                assertSame(allowed, Theme.getActiveTheme());
                Theme.ThemeInfo spoofed = new Theme.ThemeInfo(allowed);
                spoofed.name = name;
                spoofed.assetName = "night.attheme";
                assertFalse(Theme.isBananaTheme(spoofed));
                Theme.applyThemeTemporary(spoofed, false);
                assertSame(allowed, Theme.getActiveTheme());
                AtomicBoolean callback = new AtomicBoolean();
                Theme.applyThemeInBackground(spoofed, false, () -> callback.set(true));
                assertTrue(callback.get());
                assertSame(allowed, Theme.getActiveTheme());
                assertNull(Theme.applyThemeFile(new File("missing.attheme"), name, null, true));
                assertSame(allowed, Theme.getActiveTheme());
            }
            assertEquals(4, Theme.themes.size());
            for (Theme.ThemeInfo theme : Theme.themes) assertTrue(Theme.isBananaTheme(theme));
        });
    }

    @Test
    public void ghostPresetAndSilentSendingStayInsideTheirAccount() {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        instrumentation.runOnMainSync(() -> org.telegram.messenger.ApplicationLoader.postInitApplication());
        for (int account : new int[]{0, 1}) {
            assertFalse("Only use unregistered emulator accounts", org.telegram.messenger.UserConfig.getInstance(account).isClientActivated());
            BananaConfig.setGhostMode(account, false);
            BananaConfig.setSilentSending(account, BananaConfig.SilentSending.NORMAL);
        }
        try {
            BananaConfig.setSilentSending(0, BananaConfig.SilentSending.IN_GHOST_MODE);
            assertFalse(BananaConfig.shouldSendSilently(0));
            BananaConfig.setGhostMode(0, true);
            assertTrue(BananaConfig.isGhostModeActive(0));
            assertTrue(BananaConfig.shouldSendSilently(0));
            assertFalse(BananaConfig.isGhostModeActive(1));
            assertFalse(BananaConfig.shouldSendSilently(1));
            BananaConfig.set(0, Option.HIDE_TYPING, false);
            assertFalse("A custom partial preset is not full Ghost Mode", BananaConfig.isGhostModeActive(0));
            assertFalse(BananaConfig.shouldSendSilently(0));
            BananaConfig.setSilentSending(0, BananaConfig.SilentSending.ALWAYS);
            assertTrue(BananaConfig.shouldSendSilently(0));
            BananaConfig.setGhostMode(0, false);
            for (Option option : new Option[]{Option.HIDE_ONLINE, Option.HIDE_TYPING, Option.HIDE_RECORDING,
                    Option.HIDE_UPLOAD, Option.DONT_READ_MESSAGES, Option.DONT_READ_STORIES}) {
                assertFalse(BananaConfig.get(0, option));
            }
        } finally {
            for (int account : new int[]{0, 1}) {
                BananaConfig.setGhostMode(account, false);
                BananaConfig.setSilentSending(account, BananaConfig.SilentSending.NORMAL);
            }
        }
    }
    @Test
    public void fourTimesSpeedReachesTheActualPlaybackBackend() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        File tone = new File(instrumentation.getTargetContext().getCacheDir(), "banana-smoke-tone.wav");
        final int samples = 16000 * 8;
        ByteBuffer wav = ByteBuffer.allocate(44 + samples * 2).order(ByteOrder.LITTLE_ENDIAN);
        wav.put("RIFF".getBytes(StandardCharsets.US_ASCII)).putInt(36 + samples * 2);
        wav.put("WAVEfmt ".getBytes(StandardCharsets.US_ASCII)).putInt(16).putShort((short) 1).putShort((short) 1);
        wav.putInt(16000).putInt(32000).putShort((short) 2).putShort((short) 16);
        wav.put("data".getBytes(StandardCharsets.US_ASCII)).putInt(samples * 2);
        for (int i = 0; i < samples; i++) wav.putShort((short) (1000 * Math.sin(i * 2 * Math.PI * 440 / 16000)));
        try (FileOutputStream output = new FileOutputStream(tone)) {
            output.write(wav.array());
        }
        VideoPlayer[] player = new VideoPlayer[1];
        AtomicReference<Exception> error = new AtomicReference<>();
        try {
            instrumentation.runOnMainSync(() -> {
                org.telegram.messenger.ApplicationLoader.postInitApplication();
                player[0] = new VideoPlayer(false, false);
                player[0].setDelegate(new VideoPlayer.VideoPlayerDelegate() {
                    @Override public void onStateChanged(boolean ready, int state) {}
                    @Override public void onError(VideoPlayer source, Exception exception) { error.set(exception); }
                    @Override public void onVideoSizeChanged(int width, int height, int rotation, float ratio) {}
                    @Override public void onRenderedFirstFrame() {}
                });
                player[0].preparePlayer(Uri.fromFile(tone), "other");
                player[0].setPlaybackSpeed(4f);
            });
            await(instrumentation, () -> error.get() != null || player[0].getPlaybackState() == androidx.media3.common.Player.STATE_READY,
                    "The real media backend must prepare the local fixture");
            assertNull(error.get());
            instrumentation.runOnMainSync(() -> {
                assertEquals(4f, player[0].getPlaybackSpeed(), 0.001f);
                player[0].play();
            });
            await(instrumentation, () -> error.get() != null || player[0].getCurrentPosition() > 500,
                    "The local media fixture must advance at the selected speed");
            assertNull(error.get());
        } finally {
            instrumentation.runOnMainSync(() -> { if (player[0] != null) player[0].releasePlayer(false); });
            assertTrue(!tone.exists() || tone.delete());
        }
    }

    @Test
    public void platformUrlDetectorPreservesAuthCodeAndRawValues() {
        String[][] cases = {
                {"Read https://example.org/?utm_source=x&id=A%2fb+1#😀", "Read https://example.org/?id=A%2fb+1#😀"},
                {"example.org/?utm_source=x&id=1", "example.org/?id=1"},
                {"https://user:password@example.org/?utm_source=x", "https://user:password@example.org/?utm_source=x"},
                {"https://example.org/?utm_source=x&sig=a", "https://example.org/?utm_source=x&sig=a"},
                {"(https://youtu.be/video?si=share&t=25).", "(https://youtu.be/video?t=25)."}
        };
        for (String[] pair : cases) assertEquals(pair[0], pair[1], TrackingLinks.clean(pair[0], null).text);
    }

    @Test
    public void settingsRenderAndToggleIndependentlyForEachAccount() throws Exception {
        Instrumentation instrumentation = InstrumentationRegistry.getInstrumentation();
        Intent intent = new Intent(instrumentation.getTargetContext(), LaunchActivity.class)
                .setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        instrumentation.getTargetContext().startActivity(intent);
        LaunchActivity[] launched = new LaunchActivity[1];
        // A cold start from cleared data loads native libraries and databases first; slow emulators
        // need longer than the per-step wait used by the rest of the scenario.
        await(instrumentation, () -> {
            launched[0] = LaunchActivity.instance;
            return launched[0] != null && launched[0].getActionBarLayout() != null && launched[0].hasWindowFocus();
        }, "LaunchActivity must become visible", 60000);
        LaunchActivity activity = launched[0];
        await(instrumentation, () -> {
            org.telegram.ui.ActionBar.BaseFragment root = activity.getActionBarLayout().getLastFragment();
            return root != null && root.getFragmentView() != null && root.getFragmentView().isLaidOut() &&
                    !activity.getActionBarLayout().isTransitionAnimationInProgress();
        }, "The initial host must finish its navigation before Extras is opened", 60000);
        assertFalse("Use a fresh emulator, never a signed-in account", org.telegram.messenger.UserConfig.getInstance(0).isClientActivated());
        assertFalse("Use a fresh emulator, never a signed-in account", org.telegram.messenger.UserConfig.getInstance(1).isClientActivated());
        final int originalLiteModeFlags = LiteMode.getValue(true);
        final boolean originalGlassBubbles = BananaConfig.get(0, Option.GLASS_BUBBLES);
        String variant = InstrumentationRegistry.getArguments().getString("banana_settings_variant");
        assertTrue("Unknown settings variant: " + variant, variant == null || variant.matches("(en|ru):[0-3]"));
        if (variant == null || "en:0".equals(variant)) {
            checkAutomaticProxyVisibility(instrumentation, activity);
            checkLocalPhotoViewer(instrumentation, activity);
        }
        runSettingsVariants(instrumentation, activity, variant, originalLiteModeFlags, originalGlassBubbles);
    }

    private static void checkLocalPhotoViewer(Instrumentation instrumentation, LaunchActivity activity) throws Exception {
        scenario(instrumentation, "photo-viewer-initialization");
        // Regression: first initialization used to add PiP through a null menuItem.
        // Recreate the singleton as well as reusing the same Activity.
        instrumentation.runOnMainSync(() -> {
            for (int i = 0; i < 2; i++) {
                org.telegram.ui.PhotoViewer viewer = org.telegram.ui.PhotoViewer.getInstance();
                try {
                    viewer.setParentActivity(activity);
                    viewer.setParentActivity(activity);
                    try {
                        java.lang.reflect.Field caption = org.telegram.ui.PhotoViewer.class.getDeclaredField("captionTextViewSwitcher");
                        java.lang.reflect.Field container = org.telegram.ui.PhotoViewer.class.getDeclaredField("containerView");
                        caption.setAccessible(true); container.setAccessible(true);
                        Object saved = caption.get(viewer);
                        View content = (View) container.get(viewer);
                        try {
                            caption.set(viewer, null);
                            content.measure(View.MeasureSpec.makeMeasureSpec(1080, View.MeasureSpec.EXACTLY),
                                    View.MeasureSpec.makeMeasureSpec(1920, View.MeasureSpec.EXACTLY));
                        } finally { caption.set(viewer, saved); }
                    } catch (ReflectiveOperationException failed) { throw new AssertionError(failed); }
                } finally {
                    viewer.destroyPhotoViewer();
                }
            }
        });
        File galleryPhoto = new File(instrumentation.getTargetContext().getCacheDir(), "banana-gallery-fixture.png");
        Bitmap fixtureBitmap = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        fixtureBitmap.eraseColor(0xff9fc7e8);
        try (FileOutputStream output = new FileOutputStream(galleryPhoto)) {
            assertTrue(fixtureBitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally { fixtureBitmap.recycle(); }
        org.telegram.ui.PhotoViewer viewer = org.telegram.ui.PhotoViewer.getInstance();
        try {
            java.lang.reflect.Field animation = org.telegram.ui.PhotoViewer.class.getDeclaredField("animationInProgress");
            animation.setAccessible(true);
            for (int repeat = 0; repeat < 2; repeat++) {
                scenario(instrumentation, "photo-viewer-open-" + repeat);
                instrumentation.runOnMainSync(() -> {
                    viewer.setParentActivity(activity);
                    java.util.ArrayList<Object> photos = new java.util.ArrayList<>();
                    photos.add(new org.telegram.messenger.MediaController.PhotoEntry(0, 1, 1, galleryPhoto.getAbsolutePath(), 0, false, 64, 64, galleryPhoto.length()));
                    assertTrue(viewer.openPhotoForSelect(photos, 0, 0, false, new org.telegram.ui.PhotoViewer.EmptyPhotoViewerProvider(), null));
                });
                await(instrumentation, () -> {
                    try { return viewer.isVisible() && viewer.centerImage.getBitmap() != null && animation.getInt(viewer) == 0; }
                    catch (IllegalAccessException error) { throw new AssertionError(error); }
                }, "Local gallery image must decode and finish opening");
                capture(instrumentation, "local-photo-" + repeat);
                instrumentation.runOnMainSync(() -> viewer.closePhoto(false, false));
                await(instrumentation, () -> !viewer.isVisible(), "Photo viewer must close before reopening");
            }
            checkAttachmentActions(instrumentation, activity, viewer, galleryPhoto, animation);
        } finally {
            instrumentation.runOnMainSync(viewer::destroyPhotoViewer);
            galleryPhoto.delete();
        }
    }

    private static void checkAttachmentActions(Instrumentation instrumentation, LaunchActivity activity,
                                               org.telegram.ui.PhotoViewer viewer, File photo,
                                               java.lang.reflect.Field animation) throws Exception {
        Class<?> viewerClass = org.telegram.ui.PhotoViewer.class;
        java.lang.reflect.Field mode = viewerClass.getDeclaredField("currentEditMode");
        java.lang.reflect.Field crop = viewerClass.getDeclaredField("cropItem");
        java.lang.reflect.Field send = viewerClass.getDeclaredField("pickerViewSendButton");
        java.lang.reflect.Field bottom = viewerClass.getDeclaredField("captionEdit");
        java.lang.reflect.Field top = viewerClass.getDeclaredField("topCaptionEdit");
        java.lang.reflect.Method moveCaption = viewerClass.getDeclaredMethod("toggleCaptionAbove");
        for (java.lang.reflect.AccessibleObject member : new java.lang.reflect.AccessibleObject[]{
                mode, crop, send, bottom, top, moveCaption}) {
            member.setAccessible(true);
        }
        org.telegram.messenger.MediaController.PhotoEntry entry = new org.telegram.messenger.MediaController.PhotoEntry(
                0, 2, 1, photo.getAbsolutePath(), 0, false, 64, 64, photo.length());
        java.util.concurrent.atomic.AtomicInteger sends = new java.util.concurrent.atomic.AtomicInteger();
        String expectedCaption = "Attachment preview";
        org.telegram.ui.PhotoViewer.EmptyPhotoViewerProvider provider = new org.telegram.ui.PhotoViewer.EmptyPhotoViewerProvider() {
            private boolean above;
            @Override public boolean canMoveCaptionAbove() { return true; }
            @Override public boolean isCaptionAbove() { return above; }
            @Override public void moveCaptionAbove(boolean value) { above = value; }
            @Override
            public void sendButtonPressed(int index, org.telegram.messenger.VideoEditedInfo info, boolean notify,
                                          int scheduleDate, int scheduleRepeatPeriod, boolean forceDocument) {
                assertEquals(0, index);
                assertEquals(expectedCaption, entry.caption.toString());
                sends.incrementAndGet();
            }
        };
        instrumentation.runOnMainSync(() -> {
            viewer.setParentActivity(activity);
            java.util.ArrayList<Object> items = new java.util.ArrayList<>();
            items.add(entry);
            assertTrue(viewer.openPhotoForSelect(items, 0, 0, false, provider, null));
        });
        await(instrumentation, () -> {
            try { return viewer.isVisible() && viewer.centerImage.getBitmap() != null && animation.getInt(viewer) == 0; }
            catch (IllegalAccessException error) { throw new AssertionError(error); }
        }, "Attachment preview must be ready");

        View cropButton = (View) crop.get(viewer);
        View sendButton = (View) send.get(viewer);
        instrumentation.runOnMainSync(() -> {
            try {
                ((org.telegram.ui.Stories.recorder.CaptionContainerView) bottom.get(viewer)).setText(expectedCaption);
                moveCaption.invoke(viewer);
                // Simulate the keyboard-show request sticking after an IME dismissal or a move.
                // The window has no visible IME, so the pending request must not block the buttons.
                ((org.telegram.ui.Stories.recorder.CaptionContainerView) top.get(viewer)).keyboardNotifier.awaitKeyboard();
            } catch (ReflectiveOperationException error) {
                throw new AssertionError(error);
            }
        });
        capture(instrumentation, "attachment-caption-above");
        tapAttachmentButton(instrumentation, cropButton);
        await(instrumentation, () -> {
            try { return mode.getInt(viewer) == org.telegram.ui.PhotoViewer.EDIT_MODE_CROP; }
            catch (IllegalAccessException error) { throw new AssertionError(error); }
        }, "Crop must open with the IME hidden even if the old notifier is still waiting");
        capture(instrumentation, "attachment-crop-editor");
        instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
        await(instrumentation, () -> {
            try { return mode.getInt(viewer) == 0 && sendButton.isShown() && sendButton.getAlpha() > .95f; }
            catch (IllegalAccessException error) { throw new AssertionError(error); }
        }, "Closing crop must restore the attachment toolbar");
        tapAttachmentButton(instrumentation, sendButton);
        await(instrumentation, () -> sends.get() == 1 && !viewer.isVisible(),
                "Send must deliver the attachment and its caption to the picker exactly once");
    }

    private static void tapAttachmentButton(Instrumentation instrumentation, View button) {
        int[] center = new int[2];
        instrumentation.runOnMainSync(() -> {
            Rect visible = new Rect();
            assertTrue("Attachment button must be visible", button.getGlobalVisibleRect(visible));
            button.getLocationOnScreen(center);
            if (button instanceof org.telegram.ui.Components.ChatActivityEnterView.SendButton) {
                org.telegram.ui.Components.ChatActivityEnterView.SendButton send =
                        (org.telegram.ui.Components.ChatActivityEnterView.SendButton) button;
                // Its canvas is larger than the pill; only the bottom-right area accepts touches.
                center[0] += send.getWidth() - send.width() / 2;
                center[1] += send.getHeight() - send.height() / 2;
            } else {
                center[0] += button.getWidth() / 2;
                center[1] += button.getHeight() / 2;
            }
        });
        tap(instrumentation, center[0], center[1]);
    }

    private static void runSettingsVariants(Instrumentation instrumentation, LaunchActivity activity, String variant,
                                            int originalLiteModeFlags, boolean originalGlassBubbles) throws Exception {
        String[] themes = {"Classic White", "Banana Cream", "Banana Graphite", "Classic Black"};
        java.util.concurrent.atomic.AtomicInteger initialDepth = new java.util.concurrent.atomic.AtomicInteger();
        instrumentation.runOnMainSync(() -> initialDepth.set(activity.getActionBarLayout().getFragmentStack().size()));
        try {
            for (String language : new String[]{"en", "ru"}) {
                for (int index = 0; index < themes.length; index++) {
                    if (variant != null && !variant.equals(language + ":" + index)) continue;
                    String theme = themes[index];
                    // One light-palette sample exercises the real GPU shader. Recreating the
                    // full blur stack in all eight locale/theme combinations needlessly retains
                    // render nodes on older and software-rendered API emulators.
                    final boolean exerciseLiquidGlass = "en".equals(language) && "Banana Cream".equals(theme);
                    BananaSettingsActivity[] screen = new BananaSettingsActivity[1];
                    instrumentation.runOnMainSync(() -> {
                        BananaConfig.setGhostMode(0, false);
                        BananaConfig.setGhostMode(1, false);
                        LocaleController.getInstance().applyLanguage(LocaleController.getInstance().languagesDict.get(language), true, true, 0);
                        Theme.applyTheme(Theme.getTheme(theme));
                        screen[0] = new BananaSettingsActivity(0);
                        // This is test-only injection over the unsigned Intro screen, not a user
                        // navigation route. Keep actual nested-screen transitions enabled below.
                        activity.getActionBarLayout().presentFragment(new org.telegram.ui.ActionBar.INavigationLayout.NavigationParams(screen[0]).setNoAnimation(true));
                    });
                    await(instrumentation, () -> screen[0].listView != null && screen[0].listView.isLaidOut() &&
                            screen[0].listView.findViewByPosition(1) != null && !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Extras rows must be laid out");
                    SystemClock.sleep(400);
                    assertEquals(language.equals("ru") ? "Возможности BananaGram" : "BananaGram Extras",
                            LocaleController.getString(R.string.BananaExtras));
                    assertHeaderContrast(instrumentation, screen[0]);
                    if (language.equals("en") && theme.equals("Classic White")) {
                        checkLivePaletteChooser(instrumentation, screen[0]);
                    }
                    assertTrue("Footer text needs readable contrast in both themes",
                            androidx.core.graphics.ColorUtils.calculateContrast(
                                    screen[0].getThemedColor(Theme.key_windowBackgroundWhiteGrayText4),
                                    screen[0].getThemedColor(Theme.key_windowBackgroundGray)) >= 4.5);
                    assertPaletteContrast(Theme.key_windowBackgroundWhiteBlueHeader,
                            Theme.key_windowBackgroundWhite);
                    assertPaletteContrast(Theme.key_windowBackgroundWhiteGrayText2,
                            Theme.key_windowBackgroundWhite);
                    Rect bounds = new Rect();
                    instrumentation.runOnMainSync(() -> {
                        View row = screen[0].listView.findViewByPosition(1);
                        assertNotNull(row);
                        assertTrue(row.getGlobalVisibleRect(bounds));
                        int[] location = new int[2];
                        row.getLocationOnScreen(location);
                        bounds.set(location[0], location[1], location[0] + row.getWidth(), location[1] + row.getHeight());
                    });
                    capture(instrumentation, language + "-" + theme + "-before");
                    long now = SystemClock.uptimeMillis();
                    MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, bounds.centerX(), bounds.centerY(), 0);
                    instrumentation.sendPointerSync(down);
                    SystemClock.sleep(80);
                    MotionEvent up = MotionEvent.obtain(now, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, bounds.centerX(), bounds.centerY(), 0);
                    instrumentation.sendPointerSync(up);
                    down.recycle();
                    up.recycle();
                    await(instrumentation, () -> BananaConfig.isGhostModeActive(0), "The visible switch must change its preference");
                    SystemClock.sleep(300);
                    assertTrue("The visible setting must toggle account 0", BananaConfig.isGhostModeActive(0));
                    assertFalse("Another account must keep its own setting", BananaConfig.isGhostModeActive(1));
                    capture(instrumentation, language + "-" + theme);
                    assertEveryRowFits(instrumentation, screen[0]);
                    instrumentation.runOnMainSync(() -> {
                        screen[0].listView.scrollToPosition(screen[0].listView.adapter.getItemCount() - 1);
                    });
                    await(instrumentation, () -> {
                        View last = screen[0].listView.findViewByPosition(screen[0].listView.adapter.getItemCount() - 1);
                        if (last == null || screen[0].listView.canScrollVertically(1)) return false;
                        int[] xy = new int[2];
                        last.getLocationOnScreen(xy);
                        Rect visibleWindow = new Rect();
                        activity.getWindow().getDecorView().getWindowVisibleDisplayFrame(visibleWindow);
                        return xy[1] >= visibleWindow.top && xy[1] + last.getHeight() <= visibleWindow.bottom;

                    },
                            "The last options and footer must be reachable by scrolling");
                    SystemClock.sleep(400);
                    capture(instrumentation, language + "-" + theme + "-bottom");
                    tapRow(instrumentation, screen[0], 2000);
                    BananaExtrasSectionActivity[] ninja = new BananaExtrasSectionActivity[1];
                    await(instrumentation, () -> {
                        if (!(activity.getActionBarLayout().getLastFragment() instanceof BananaExtrasSectionActivity) ||
                                activity.getActionBarLayout().isTransitionAnimationInProgress()) return false;
                        ninja[0] = (BananaExtrasSectionActivity) activity.getActionBarLayout().getLastFragment();
                        return ninja[0].listView != null && ninja[0].listView.isLaidOut();
                    }, "Ninja options must open from Extras");
                    if ("en".equals(language) && "Classic White".equals(theme)) {
                        checkScopedNinjaSwitches(instrumentation, ninja[0]);
                    }
                    assertEveryRowFits(instrumentation, ninja[0]);
                    capture(instrumentation, language + "-" + theme + "-section-0-bottom");
                    captureTop(instrumentation, ninja[0], language + "-" + theme + "-section-0-top");
                    tapRow(instrumentation, ninja[0], 9001);
                    BananaHistoryActivity[] history = new BananaHistoryActivity[1];
                    await(instrumentation, () -> {
                        if (!(activity.getActionBarLayout().getLastFragment() instanceof BananaHistoryActivity) ||
                                activity.getActionBarLayout().isTransitionAnimationInProgress()) return false;
                        history[0] = (BananaHistoryActivity) activity.getActionBarLayout().getLastFragment();
                        return history[0].listView != null && history[0].listView.adapter.getItemCount() > 1 &&
                                LocaleController.getString(R.string.BananaHistoryEmpty).contentEquals(history[0].listView.adapter.getItem(1).text);
                    }, "The real history screen must show its localized empty state without an account");
                    SystemClock.sleep(400);
                    capture(instrumentation, language + "-" + theme + "-history");
                    instrumentation.runOnMainSync(() -> history[0].finishFragment(false));
                    await(instrumentation, () -> activity.getActionBarLayout().getLastFragment() == ninja[0] &&
                            !activity.getActionBarLayout().isTransitionAnimationInProgress(), "History must finish returning to Ninja options");
                    instrumentation.runOnMainSync(() -> ninja[0].finishFragment(false));
                    await(instrumentation, () -> activity.getActionBarLayout().getLastFragment() == screen[0] &&
                            !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Ninja options must finish returning to Extras");
                    checkStoryPromptChoices(instrumentation, activity, language + "-" + theme);
                    checkFilters(instrumentation, activity, screen[0], language + "-" + theme);
                    for (int sectionIndex = 1; sectionIndex < org.telegram.messenger.banana.BananaExtrasCatalog.HUB_ORDER.length; sectionIndex++) {
                        if (sectionIndex == 5) instrumentation.runOnMainSync(() -> BananaConfig.set(0, Option.MESSAGE_BOOKMARKS, true));
                        tapRow(instrumentation, screen[0], 2000 + sectionIndex);
                        final int selectedSection = sectionIndex;
                        BananaExtrasSectionActivity[] sectionScreen = new BananaExtrasSectionActivity[1];
                        await(instrumentation, () -> {
                            if (!(activity.getActionBarLayout().getLastFragment() instanceof BananaExtrasSectionActivity) ||
                                    activity.getActionBarLayout().isTransitionAnimationInProgress()) return false;
                            sectionScreen[0] = (BananaExtrasSectionActivity) activity.getActionBarLayout().getLastFragment();
                            return sectionScreen[0].listView != null && sectionScreen[0].listView.isLaidOut();
                        }, "Extras category " + selectedSection + " must open");
                        assertEveryRowFits(instrumentation, sectionScreen[0]);
                        if (selectedSection == 5 && "Classic White".equals(theme)) {
                            checkBookmarks(instrumentation, sectionScreen[0], language);
                        }
                        String sectionName = language + "-" + theme + "-section-" + selectedSection;
                        capture(instrumentation, sectionName + "-bottom");
                        captureTop(instrumentation, sectionScreen[0], sectionName + "-top");
                        if (selectedSection == 1) {
                            tapRow(instrumentation, sectionScreen[0], 9300);
                            AlertDialog duress = waitDialog(instrumentation, sectionScreen[0], null);
                            capture(instrumentation, language + "-" + theme + "-duress-passcode-state");
                            tapDialogButton(instrumentation, duress, AlertDialog.BUTTON_POSITIVE);
                        } else if (selectedSection == 5) {
                            tapRow(instrumentation, sectionScreen[0], 9201);
                            AlertDialog menu = waitDialog(instrumentation, sectionScreen[0], null);
                            capture(instrumentation, language + "-" + theme + "-message-menu-editor");
                            tapDialogButton(instrumentation, menu, AlertDialog.BUTTON_POSITIVE);
                        }
                        instrumentation.runOnMainSync(() -> sectionScreen[0].finishFragment(false));
                        await(instrumentation, () -> activity.getActionBarLayout().getLastFragment() == screen[0] &&
                                !activity.getActionBarLayout().isTransitionAnimationInProgress(),
                                "Extras category must return to the hub");
                    }
                    scenario(instrumentation, language + "-" + theme + "-before-preview-settings");
                    instrumentation.runOnMainSync(() -> {
                        BananaConfig.set(0, Option.EQUALIZER_ENABLED, true);
                        BananaConfig.set(0, Option.VOICE_CHANGER_ENABLED, true);
                        if (exerciseLiquidGlass) {
                            // Construct the preview while glass is really enabled. Otherwise it
                            // captures the static fallback and gives a misleading flat screenshot.
                            BananaConfig.set(0, Option.GLASS_BUBBLES, true);
                            LiteMode.setAllFlags(originalLiteModeFlags | LiteMode.FLAG_CHAT_BLUR | LiteMode.FLAG_LIQUID_GLASS);
                            org.telegram.utils.glass.GlassEngine.getCurrentGlassSettings();
                            assertTrue("Glass preview must have a captured backdrop", LiteMode.isEnabled(LiteMode.FLAG_CHAT_BLUR));
                            assertTrue("Liquid Glass must be enabled for its preview", LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS));
                        }
                    });
                    scenario(instrumentation, language + "-" + theme + "-opening-values");
                    tapRow(instrumentation, screen[0], 1003);
                    BananaExtrasValuesActivity[] valuesScreen = new BananaExtrasValuesActivity[1];
                    await(instrumentation, () -> {
                        if (!(activity.getActionBarLayout().getLastFragment() instanceof BananaExtrasValuesActivity) ||
                                activity.getActionBarLayout().isTransitionAnimationInProgress()) return false;
                        valuesScreen[0] = (BananaExtrasValuesActivity) activity.getActionBarLayout().getLastFragment();
                        return valuesScreen[0].listView != null && valuesScreen[0].listView.isLaidOut();
                    }, "Extras Values must open from the hub");
                    scenario(instrumentation, language + "-" + theme + "-values-laid-out");
                    assertEveryRowFits(instrumentation, valuesScreen[0]);
                    String valuesName = language + "-" + theme + "-values";
                    capture(instrumentation, valuesName + "-bottom");
                    captureTop(instrumentation, valuesScreen[0], valuesName + "-top");
                    tapRow(instrumentation, valuesScreen[0], 19);
                    waitDialog(instrumentation, valuesScreen[0], null);
                    capture(instrumentation, language + "-" + theme + "-glass-highlights-dialog");
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
                    await(instrumentation, () -> valuesScreen[0].getVisibleDialog() == null,
                            "Glass highlights chooser must dismiss without changing the selected mode");
                    checkGlassComposerPreview(instrumentation, activity, valuesScreen[0], language + "-" + theme);
                    if (exerciseLiquidGlass) instrumentation.runOnMainSync(() -> {
                        BananaConfig.set(0, Option.GLASS_BUBBLES, originalGlassBubbles);
                        LiteMode.setAllFlags(originalLiteModeFlags);
                        org.telegram.utils.glass.GlassEngine.getCurrentGlassSettings();
                    });
                    tapRow(instrumentation, valuesScreen[0], 30);
                    waitDialog(instrumentation, valuesScreen[0], null);
                    capture(instrumentation, language + "-" + theme + "-equalizer-band-dialog");
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
                    await(instrumentation, () -> valuesScreen[0].getVisibleDialog() == null,
                            "Equalizer band chooser must dismiss without changing the value");
                    tapRow(instrumentation, valuesScreen[0], 40);
                    waitDialog(instrumentation, valuesScreen[0], null);
                    capture(instrumentation, language + "-" + theme + "-voice-preset-dialog");
                    instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
                    await(instrumentation, () -> valuesScreen[0].getVisibleDialog() == null,
                            "Voice preset chooser must dismiss without changing the preset");
                    instrumentation.runOnMainSync(() -> valuesScreen[0].finishFragment(false));
                    await(instrumentation, () -> activity.getActionBarLayout().getLastFragment() == screen[0] &&
                            !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Values must return to the Extras hub");
                    instrumentation.runOnMainSync(() -> screen[0].finishFragment(false));
                    await(instrumentation, () -> activity.getActionBarLayout().getFragmentStack().size() == initialDepth.get() &&
                            !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Extras must finish returning to the original host");
                }
            }
        } finally {
            instrumentation.runOnMainSync(() -> {
                BananaConfig.set(0, Option.GLASS_BUBBLES, originalGlassBubbles);
                LiteMode.setAllFlags(originalLiteModeFlags);
                org.telegram.utils.glass.GlassEngine.getCurrentGlassSettings();
                for (Option option : Option.values()) {
                    BananaConfig.set(0, option, false);
                    BananaConfig.set(1, option, false);
                }
                BananaConfig.setSilentSending(0, BananaConfig.SilentSending.NORMAL);
                BananaConfig.setSilentSending(1, BananaConfig.SilentSending.NORMAL);
                activity.finish();
            });
        }
    }

    private static void checkBookmarks(Instrumentation instrumentation, BananaExtrasSectionActivity screen, String language) throws Exception {
        tapRow(instrumentation, screen, 9200);
        AlertDialog empty = waitDialog(instrumentation, screen, null);
        assertEquals(0, empty.getItemsCount());
        tapDialogButton(instrumentation, empty, DialogInterface.BUTTON_NEGATIVE);
        instrumentation.runOnMainSync(() -> org.telegram.messenger.banana.BananaHooks.addBookmark(0, -42, 7));
        tapRow(instrumentation, screen, 9200);
        AlertDialog list = waitDialog(instrumentation, screen, empty);
        assertEquals(1, list.getItemsCount());
        capture(instrumentation, language + "-bookmarks");
        tapDialogItem(instrumentation, list, 0);
        AlertDialog actions = waitDialog(instrumentation, screen, list);
        assertEquals(2, actions.getItemsCount());
        tapDialogItem(instrumentation, actions, 1);
        AlertDialog after = waitDialog(instrumentation, screen, actions);
        assertEquals(0, after.getItemsCount());
        assertTrue(org.telegram.messenger.banana.BananaHooks.getBookmarks(0).isEmpty());
        tapDialogButton(instrumentation, after, DialogInterface.BUTTON_NEGATIVE);
    }

    private static void tapDialogItem(Instrumentation instrumentation, AlertDialog dialog, int index) {
        View[] item = new View[1];
        await(instrumentation, () -> {
            java.util.ArrayDeque<View> views = new java.util.ArrayDeque<>();
            views.add(dialog.getWindow().getDecorView());
            while (!views.isEmpty()) {
                View view = views.remove();
                if (view instanceof AlertDialog.AlertDialogCell && Integer.valueOf(index).equals(view.getTag())) {
                    item[0] = view;
                    return view.isLaidOut() && view.isShown();
                }
                if (view instanceof android.view.ViewGroup) {
                    android.view.ViewGroup group = (android.view.ViewGroup) view;
                    for (int i = 0; i < group.getChildCount(); i++) views.add(group.getChildAt(i));
                }
            }
            return false;
        }, "The bookmark action must be visible");
        int[] xy = new int[2];
        instrumentation.runOnMainSync(() -> { item[0].getLocationOnScreen(xy); xy[0] += item[0].getWidth() / 2; xy[1] += item[0].getHeight() / 2; });
        tap(instrumentation, xy[0], xy[1]);
    }

    private static void checkScopedNinjaSwitches(Instrumentation instrumentation, BananaExtrasSectionActivity screen) throws Exception {
        boolean filterEnabled = FilterStore.get(0).enabled();
        Option[] options = {Option.HIDE_ADS, Option.REGEX_MESSAGE_FILTERS_ENABLED, Option.REGEX_MESSAGE_FILTERS_CASE_INSENSITIVE};
        try {
            for (Option option : options) {
                boolean legacy = option == Option.HIDE_ADS ? com.radolyn.ayugram.AyuConfig.disableAds :
                        option == Option.REGEX_MESSAGE_FILTERS_ENABLED ? com.radolyn.ayugram.AyuConfig.regexFiltersEnabled :
                                com.radolyn.ayugram.AyuConfig.regexFiltersCaseInsensitive;
                instrumentation.runOnMainSync(() -> {
                    BananaConfig.set(0, option, legacy);
                    BananaConfig.set(1, option, legacy);
                    screen.listView.adapter.update(false);
                });
                tapRow(instrumentation, screen, option.ordinal() + 1);
                await(instrumentation, () -> BananaConfig.get(0, option) != legacy,
                        "The actual tap must toggle " + option.name());
                assertEquals(!legacy, BananaConfig.get(0, option));
                assertEquals(legacy, BananaConfig.get(1, option));
                boolean legacyAfter = option == Option.HIDE_ADS ? com.radolyn.ayugram.AyuConfig.disableAds :
                        option == Option.REGEX_MESSAGE_FILTERS_ENABLED ? com.radolyn.ayugram.AyuConfig.regexFiltersEnabled :
                                com.radolyn.ayugram.AyuConfig.regexFiltersCaseInsensitive;
                assertEquals("An account switch must not write process-wide Ayu state", legacy, legacyAfter);
                if (option == Option.HIDE_ADS) {
                    assertEquals(!legacy, org.telegram.messenger.banana.BananaHooks.hideAds(0));
                    assertEquals(legacy, org.telegram.messenger.banana.BananaHooks.hideAds(1));
                }
            }
        } finally {
            instrumentation.runOnMainSync(() -> {
                for (Option option : options) {
                    BananaConfig.set(0, option, false);
                    BananaConfig.set(1, option, false);
                }
                FilterStore.get(0).setEnabled(filterEnabled);
            });
        }
    }

    private static final class StoryPromptFrame {
        final View decor;
        final Rect[] bounds;
        final int[] actionColors;
        final int surface;
        final String[] labels;
        StoryPromptFrame(View decor,Rect[] bounds,int[] actionColors,int surface,String[] labels) {
            this.decor=decor;this.bounds=bounds;this.actionColors=actionColors;this.surface=surface;this.labels=labels;
        }
        boolean same(StoryPromptFrame other) {
            return other!=null&&decor==other.decor&&surface==other.surface&&
                    java.util.Arrays.equals(bounds,other.bounds)&&java.util.Arrays.equals(actionColors,other.actionColors)&&
                    java.util.Arrays.equals(labels,other.labels);
        }
        void assertActionInk(Bitmap bitmap) {
            for(int n=0;n<bounds.length;n++)
                DialogSignatureFixtureTest.assertSolidTextInk(bitmap,bounds[n],actionColors[n],surface,"Story privacy choice "+labels[n]);
        }
    }

    private static void assertStoryOwner(LaunchActivity activity) {
        assertTrue("Story prompt owner must remain the active activity",LaunchActivity.instance==activity&&
                !activity.isFinishing()&&!activity.isDestroyed());
    }

    /** Native AlertDialog starts with scale/alpha animation; a laid-out button
     * alone is not a stable physical hit target. Only inspect on main. */
    private static StoryPromptFrame storyPromptFrame(LaunchActivity activity,AlertDialog dialog,View[] originalDecor) {
        assertStoryOwner(activity);
        assertFalse("Story prompt must not dismiss before the chosen input",dialog.isDismissed());
        if(dialog.getWindow()==null)return null;
        View decor=dialog.getWindow().getDecorView();
        if(originalDecor[0]!=null) {
            assertSame("Story prompt must retain its original attached window",originalDecor[0],decor);
            assertTrue("Previously attached story prompt must not detach before input",decor.isAttachedToWindow());
        }
        if(!dialog.isShowing()||!decor.isAttachedToWindow())return null;
        if(originalDecor[0]==null)originalDecor[0]=decor;
        if(!decor.hasWindowFocus()||!decor.isLaidOut()||decor.isLayoutRequested())return null;
        View card=dialog.getContainerView();
        if(card==null||!card.isShown()||!card.isLaidOut()||card.isLayoutRequested())return null;
        int[] buttons={DialogInterface.BUTTON_POSITIVE,DialogInterface.BUTTON_NEUTRAL,DialogInterface.BUTTON_NEGATIVE};
        int[] strings={R.string.BananaStoryEnableGhost,R.string.BananaStoryOpenNormally,R.string.Cancel};
        Rect[] bounds=new Rect[buttons.length];
        int[] actionColors=new int[buttons.length];
        String[] labels=new String[buttons.length];
        int surface=Theme.getColor(Theme.key_dialogBackground,org.telegram.ui.Components.BananaTheme.COLORS);
        assertEquals("Actual story modal surface must be opaque",255,android.graphics.Color.alpha(surface));
        for(int n=0;n<buttons.length;n++) {
            View view=dialog.getButton(buttons[n]);
            if(!(view instanceof android.widget.TextView)||!view.isShown()||!view.isEnabled()||
                    !view.isAttachedToWindow()||!view.isLaidOut()||view.isLayoutRequested()||
                    view.getWidth()<=0||view.getHeight()<=0)return null;
            // Wait for the actual card/ancestor scale and fade to finish,
            // including either CardWindow or ScreenWindow presentation.
            for(View ancestor=view;;) {
                if(ancestor.getAlpha()!=1f||ancestor.getScaleX()!=1f||ancestor.getScaleY()!=1f)return null;
                if(ancestor==decor)break;
                if(!(ancestor.getParent() instanceof View))return null;
                ancestor=(View)ancestor.getParent();
            }
            Rect visible=new Rect();
            if(!view.getGlobalVisibleRect(visible)||visible.width()<view.getWidth()||visible.height()<view.getHeight())return null;
            int[] xy=new int[2];view.getLocationOnScreen(xy);
            bounds[n]=new Rect(xy[0],xy[1],xy[0]+view.getWidth(),xy[1]+view.getHeight());
            android.widget.TextView text=(android.widget.TextView)view;
            android.text.Layout label=text.getLayout();
            if(label==null)return null;
            labels[n]=LocaleController.getString(strings[n]);
            assertEquals("Native privacy choice must retain its exact localized label",labels[n],text.getText().toString());
            assertTrue("Privacy choice must be at least 48dp wide",view.getWidth()>=org.telegram.messenger.AndroidUtilities.dp(48));
            assertTrue("Privacy choice must be at least 48dp tall",view.getHeight()>=org.telegram.messenger.AndroidUtilities.dp(48));
            assertTrue("Privacy choice must have real visible label text",label.getLineCount()>0);
            for(int line=0;line<label.getLineCount();line++) {
                assertEquals("A privacy choice must not be truncated",0,label.getEllipsisCount(line));
                assertTrue("Actual privacy label must fit the native layout width",label.getLineWidth(line)<=label.getWidth()+1);
            }
            assertEquals("Actual privacy label layout must retain all text",labels[n].length(),label.getLineEnd(label.getLineCount()-1));
            assertTrue("Actual privacy label must fit the native target height",
                    label.getHeight()<=view.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom());
            actionColors[n]=text.getCurrentTextColor();
        }
        for(int i=0;i<bounds.length;i++)for(int j=i+1;j<bounds.length;j++)
            assertFalse("Privacy choices must not overlap",Rect.intersects(bounds[i],bounds[j]));
        return new StoryPromptFrame(decor,bounds,actionColors,surface,labels);
    }

    private static StoryPromptFrame awaitStoryPromptFrame(LaunchActivity activity,AlertDialog dialog,View[] originalDecor,String step) throws Exception {
        long deadline=SystemClock.uptimeMillis()+15000;
        StoryPromptFrame previous=null;
        while(SystemClock.uptimeMillis()<deadline) {
            StoryPromptFrame current=boundedImportCall(step+" window readiness",()->storyPromptFrame(activity,dialog,originalDecor),true);
            if(current!=null&&current.same(previous)) {
                java.util.concurrent.CountDownLatch committed=new java.util.concurrent.CountDownLatch(1);
                Runnable callback=committed::countDown;
                android.view.ViewTreeObserver observer=boundedImportCall(step+" actual frame request",()->{
                    StoryPromptFrame now=storyPromptFrame(activity,dialog,originalDecor);
                    if(!current.same(now))return null;
                    assertTrue("Native story prompt must use actual hardware rendering",current.decor.isHardwareAccelerated());
                    android.view.ViewTreeObserver tree=current.decor.getViewTreeObserver();
                    tree.registerFrameCommitCallback(callback);
                    current.decor.invalidate();
                    return tree;
                },true);
                if(observer!=null) {
                    try {
                        long remaining=deadline-SystemClock.uptimeMillis();
                        assertTrue("Actual story prompt frame did not commit",remaining>0&&committed.await(remaining,java.util.concurrent.TimeUnit.MILLISECONDS));
                    } finally {
                        boundedImportCall(step+" frame callback cleanup",()->{
                            if(observer.isAlive())observer.unregisterFrameCommitCallback(callback);
                            return null;
                        },true);
                    }
                    StoryPromptFrame after=boundedImportCall(step+" committed bounds",()->storyPromptFrame(activity,dialog,originalDecor),true);
                    if(current.same(after))return after;
                }
            }
            previous=current;
            SystemClock.sleep(50);
        }
        throw new AssertionError("Actual story prompt never became focused, attached and settled: "+step);
    }

    private static void captureStoryPrompt(Instrumentation instrumentation,LaunchActivity activity,AlertDialog dialog,View[] originalDecor,String name) throws Exception {
        scenario(instrumentation,name);
        StoryPromptFrame rendered=awaitStoryPromptFrame(activity,dialog,originalDecor,name);
        boolean publish=!"false".equalsIgnoreCase(InstrumentationRegistry.getArguments().getString("banana_capture_screenshots","true"));
        File directory=instrumentation.getTargetContext().getExternalFilesDir("banana-smoke");
        assertNotNull(directory);
        if(publish)assertTrue(directory.isDirectory()||directory.mkdirs());
        File target=new File(directory,name+".png"),partial=new File(directory,name+".png.partial");
        AtomicBoolean abandoned=new AtomicBoolean();
        try {
            boundedImportCall("actual story prompt screenshot",()->{
                Bitmap bitmap=instrumentation.getUiAutomation().takeScreenshot();
                assertNotNull(bitmap);
                Bitmap readable=bitmap;
                try {
                    if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Screenshot cancelled");
                    if(bitmap.getConfig()==Bitmap.Config.HARDWARE) {
                        readable=bitmap.copy(Bitmap.Config.ARGB_8888,false);
                        assertNotNull("Actual privacy action pixels must be readable",readable);
                    }
                    // Required even when screenshots are not published. Pair real core glyphs
                    // and their own actual opaque background for every native choice (>=4.5:1).
                    rendered.assertActionInk(readable);
                    if(publish) {
                        try(FileOutputStream output=new FileOutputStream(partial)) {
                            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,output));
                        }
                    }
                    if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Screenshot cancelled");
                } finally {
                    if(readable!=null&&readable!=bitmap)readable.recycle();
                    bitmap.recycle();
                    if(abandoned.get())partial.delete();
                }
                return null;
            },false);
            assertTrue("Story screenshot must still show the same focused prompt",boundedImportCall("story screenshot active after capture",
                    ()->rendered.same(storyPromptFrame(activity,dialog,originalDecor)),true));
            if(publish)assertTrue("Publish only completed actual story screenshot",partial.renameTo(target));
        } catch(RuntimeException|AssertionError error) {
            abandoned.set(true);partial.delete();throw error;
        }
    }

    private static void inputStoryPrompt(Instrumentation instrumentation,LaunchActivity activity,AlertDialog dialog,
                                         View[] originalDecor,int choice,String step) throws Exception {
        // Recompute the point AFTER the screenshot, not before a delayed capture.
        StoryPromptFrame frame=awaitStoryPromptFrame(activity,dialog,originalDecor,step);
        assertTrue("Story input must target current exact focused bounds",boundedImportCall(step+" final input bounds",
                ()->frame.same(storyPromptFrame(activity,dialog,originalDecor)),true));
        scenario(instrumentation,step+"-input-begin");
        AtomicBoolean abandoned=new AtomicBoolean();
        try {boundedImportCall(step+" physical input",()->{
            if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Story input cancelled");
            if(choice==3) {
                // Real Back key input, not direct Dialog.cancel()/dismiss().
                instrumentation.sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK);
            } else {
                Rect target=frame.bounds[choice];
                long now=SystemClock.uptimeMillis();
                MotionEvent down=MotionEvent.obtain(now,now,MotionEvent.ACTION_DOWN,target.centerX(),target.centerY(),0);
                down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                boolean downDelivered=false,upDelivered=false;
                try {
                    downDelivered=instrumentation.getUiAutomation().injectInputEvent(down,true);
                    assertTrue("Story physical down must be delivered",downDelivered);
                    if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Story input cancelled");
                    MotionEvent up=MotionEvent.obtain(now,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,target.centerX(),target.centerY(),0);
                    up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                    try {
                        upDelivered=instrumentation.getUiAutomation().injectInputEvent(up,true);
                        assertTrue("Story physical up must be delivered",upDelivered);
                    } finally {up.recycle();}
                } finally {
                    if(downDelivered&&!upDelivered) {
                        MotionEvent cancel=MotionEvent.obtain(now,SystemClock.uptimeMillis(),MotionEvent.ACTION_CANCEL,target.centerX(),target.centerY(),0);
                        cancel.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                        try {instrumentation.getUiAutomation().injectInputEvent(cancel,false);} finally {cancel.recycle();}
                    }
                    down.recycle();
                }
            }
            return null;
        },false);} catch(RuntimeException|AssertionError error){abandoned.set(true);throw error;}
        scenario(instrumentation,step+"-input-complete");
    }

    /** Failure-only diagnostic from the actual currently presented native window.
     * It cannot satisfy the required named story screenshot or mask the assertion. */
    private static void captureStoryPromptFailure(Instrumentation instrumentation,String step,Throwable failure) {
        if("false".equalsIgnoreCase(InstrumentationRegistry.getArguments().getString("banana_capture_screenshots","true")))return;
        String name="failure-story-prompt-"+java.util.UUID.randomUUID();
        try {
            scenario(instrumentation,step+"-"+name);
            File directory=instrumentation.getTargetContext().getExternalFilesDir("banana-smoke");
            assertNotNull(directory);assertTrue(directory.isDirectory()||directory.mkdirs());
            File target=new File(directory,name+".png"),partial=new File(directory,name+".png.partial");
            AtomicBoolean abandoned=new AtomicBoolean();
            try {
                boundedImportCall("story failure-only actual screenshot",()->{
                    Bitmap bitmap=instrumentation.getUiAutomation().takeScreenshot();
                    assertNotNull(bitmap);
                    try {
                        if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Failure capture cancelled");
                        try(FileOutputStream output=new FileOutputStream(partial)) {
                            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,output));
                        }
                        if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Failure capture cancelled");
                    } finally {
                        bitmap.recycle();
                        if(abandoned.get())partial.delete();
                    }
                    return null;
                },false);
                assertTrue("Publish only completed diagnostic frame",partial.renameTo(target));
            } catch(RuntimeException|AssertionError error) {
                abandoned.set(true);partial.delete();throw error;
            }
        } catch(RuntimeException|AssertionError diagnosticError) {
            failure.addSuppressed(diagnosticError);
        }
    }

    private static void checkStoryPromptChoices(Instrumentation instrumentation, LaunchActivity activity, String name) throws Exception {
        StoryPrivacyPrompt.Choice[] expected = {StoryPrivacyPrompt.Choice.ENABLE_GHOST, StoryPrivacyPrompt.Choice.OPEN_NORMALLY,
                StoryPrivacyPrompt.Choice.CANCEL, StoryPrivacyPrompt.Choice.CANCEL};
        for(int i=0;i<expected.length;i++) {
            String step=name+"-story-choice-"+i+"-"+expected[i].name();
            try {
                await(instrumentation,activity::hasWindowFocus,"The host must regain focus before the next dialog");
                AtomicReference<StoryPrivacyPrompt.Choice> selected=new AtomicReference<>();
                java.util.concurrent.atomic.AtomicInteger calls=new java.util.concurrent.atomic.AtomicInteger();
                java.util.concurrent.atomic.AtomicInteger dismissed=new java.util.concurrent.atomic.AtomicInteger();
                AlertDialog dialog=boundedImportCall("show actual story prompt",()->{
                    assertStoryOwner(activity);
                    AlertDialog prompt=StoryPrivacyPrompt.create(activity,org.telegram.ui.Components.BananaTheme.COLORS,choice->{
                        calls.incrementAndGet();selected.set(choice);
                    },dismissed::incrementAndGet);
                    prompt.show();
                    return prompt;
                },true);
                View[] originalDecor={null};
                if(i==0)captureStoryPrompt(instrumentation,activity,dialog,originalDecor,name+"-story-prompt");
                inputStoryPrompt(instrumentation,activity,dialog,originalDecor,i,step);
                long deadline=SystemClock.uptimeMillis()+15000;
                boolean closed=false;
                while(SystemClock.uptimeMillis()<deadline&&!closed) {
                    closed=boundedImportCall(step+" actual dismissal",()->{
                        assertStoryOwner(activity);
                        assertTrue("Privacy choice may report at most one callback",calls.get()<=1);
                        assertTrue("Privacy prompt may report at most one dismissal",dismissed.get()<=1);
                        return selected.get()!=null&&dismissed.get()==1&&dialog.isDismissed()&&!dialog.isShowing()&&
                                originalDecor[0]!=null&&!originalDecor[0].isAttachedToWindow()&&activity.hasWindowFocus();
                    },true);
                    if(!closed)SystemClock.sleep(50);
                }
                if(!closed) {
                    String state=boundedImportCall(step+" terminal state",()->"selected="+selected.get()+", calls="+calls.get()+
                            ", dismissed="+dismissed.get()+", showing="+dialog.isShowing()+", decorAttached="+
                            (originalDecor[0]!=null&&originalDecor[0].isAttachedToWindow())+", hostFocused="+activity.hasWindowFocus(),true);
                    throw new AssertionError("The selected privacy choice must dismiss the dialog: "+step+"; "+state);
                }
                assertEquals(expected[i],selected.get());
                assertEquals("Button plus dismissal must report only one choice",1,calls.get());
                assertEquals("The actual prompt must report exactly one dismissal",1,dismissed.get());
            } catch(Exception|AssertionError failure) {
                captureStoryPromptFailure(instrumentation,step,failure);
                throw failure;
            }
        }
    }
    private static void tap(Instrumentation instrumentation, float x, float y) {
        long now = SystemClock.uptimeMillis();
        MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, x, y, 0);
        instrumentation.sendPointerSync(down);
        SystemClock.sleep(80);
        MotionEvent up = MotionEvent.obtain(now, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, x, y, 0);
        instrumentation.sendPointerSync(up);
        down.recycle();
        up.recycle();
    }
    private static void assertVisibleLabelsFit(UniversalFragment screen) {
        for (int i = 0; i < screen.listView.getChildCount(); i++) {
            View child = screen.listView.getChildAt(i);
            if (child instanceof BananaValueCell) {
                BananaValueCell cell = (BananaValueCell) child;
                for (android.widget.TextView text : new android.widget.TextView[]{cell.getTextView(), cell.getValueTextView()}) {
                    assertNotNull(text.getLayout());
                    for (int line = 0; line < text.getLayout().getLineCount(); line++) {
                        assertEquals("A setting and its value must be fully readable", 0, text.getLayout().getEllipsisCount(line));
                    }
                }
                assertTrue("The setting title and value must not overlap", cell.getValueTextView().getTop() >= cell.getTextView().getBottom());
                assertTrue("The value must fit in its row", cell.getValueTextView().getBottom() <= child.getHeight());
            }
            if (!(child instanceof BananaSwitchCell)) continue;
            android.widget.TextView text = ((BananaSwitchCell) child).getTextView();
            assertNotNull(text.getLayout());
            for (int line = 0; line < text.getLayout().getLineCount(); line++) {
                assertEquals("An option label must be readable without truncation", 0, text.getLayout().getEllipsisCount(line));
            }
            assertTrue("A wrapped label must fit inside its row", child.getMeasuredHeight() >=
                    text.getLayout().getHeight() + org.telegram.messenger.AndroidUtilities.dp(16));
        }
    }

    private static void checkAutomaticProxyVisibility(Instrumentation instrumentation, LaunchActivity activity) throws Exception {
        instrumentation.runOnMainSync(() -> {
            org.telegram.messenger.SharedConfig.loadProxyList();
            org.telegram.tgnet.ConnectionsManager.getInstance(org.telegram.messenger.UserConfig.selectedAccount);
        });
        android.content.SharedPreferences prefs = org.telegram.messenger.MessagesController.getGlobalMainSettings();
        String enabledKey = "bananaAutomaticMtProxy", poolKey = "bananaAutomaticMtProxyKeys";
        boolean hadEnabled = prefs.contains(enabledKey), enabled = prefs.getBoolean(enabledKey, false);
        boolean hadPool = prefs.contains(poolKey), hadProxy = prefs.contains("proxy_enabled");
        String pool = prefs.getString(poolKey, "");
        boolean proxyEnabled = prefs.getBoolean("proxy_enabled", false);
        int account = org.telegram.messenger.UserConfig.selectedAccount;
        boolean powerSaving = BananaConfig.get(account, Option.POWER_SAVING);
        java.util.ArrayList<org.telegram.messenger.SharedConfig.ProxyInfo> saved = new java.util.ArrayList<>(org.telegram.messenger.SharedConfig.proxyList);
        org.telegram.messenger.SharedConfig.ProxyInfo current = org.telegram.messenger.SharedConfig.currentProxy;
        org.telegram.ui.ProxyListActivity screen = new org.telegram.ui.ProxyListActivity();
        org.telegram.ui.Components.RecyclerListView[] list = new org.telegram.ui.Components.RecyclerListView[1];
        java.util.ArrayList<org.telegram.messenger.SharedConfig.ProxyInfo> fixtures = new java.util.ArrayList<>();
        for (int i = 0; i < 10; i++) {
            org.telegram.messenger.SharedConfig.ProxyInfo info = new org.telegram.messenger.SharedConfig.ProxyInfo(
                    org.telegram.utils.proxy.ProxySettings.builder().setAddress("127.0.0.1").setPort(12000 + i).build());
            info.checking = true; // UI fixture: never open probe sockets.
            fixtures.add(info);
        }
        try {
            instrumentation.runOnMainSync(() -> {
                // Automatic refresh defers in power-saving mode, so the real toggle
                // can be exercised without fetching or connecting to public proxies.
                BananaConfig.set(account, Option.POWER_SAVING, true);
                prefs.edit().putBoolean(enabledKey, false).putString(poolKey, "").putBoolean("proxy_enabled", true).apply();
                org.telegram.messenger.SharedConfig.proxyList.clear();
                org.telegram.messenger.SharedConfig.proxyList.addAll(fixtures);
                org.telegram.messenger.SharedConfig.currentProxy = fixtures.get(0);
                activity.getActionBarLayout().presentFragment(new org.telegram.ui.ActionBar.INavigationLayout.NavigationParams(screen).setNoAnimation(true));
                try {
                    java.lang.reflect.Field field = org.telegram.ui.ProxyListActivity.class.getDeclaredField("listView");
                    field.setAccessible(true);
                    list[0] = (org.telegram.ui.Components.RecyclerListView) field.get(screen);
                } catch (ReflectiveOperationException error) { throw new AssertionError(error); }
            });
            await(instrumentation, () -> list[0] != null && list[0].isLaidOut() && countProxyRows(list[0]) == fixtures.size(),
                    "Manual mode must display saved proxies");
            instrumentation.runOnMainSync(() -> {
                for (int i = 0; i < list[0].getChildCount(); i++) {
                    View row = list[0].getChildAt(i);
                    if (row instanceof org.telegram.ui.ProxyListActivity.TextDetailProxyCell) {
                        assertTrue(list[0].longClickItem(row, list[0].getChildAdapterPosition(row)));
                        break;
                    }
                }
                assertTrue("The manual proxy selection must enter action mode", screen.getSimpleActionBar().isActionModeShowed());
                clickAutomaticProxy(list[0]);
            });
            await(instrumentation, () -> org.telegram.messenger.banana.BananaAutomaticProxy.isEnabled()
                    && countProxyRows(list[0]) == 0 && list[0].getAdapter().getItemCount() == 4 && !screen.getSimpleActionBar().isActionModeShowed()
                    && !hasRenderedProxyRow(list[0]) && !list[0].isLayoutRequested() && !list[0].isComputingLayout()
                    && (list[0].getItemAnimator() == null || !list[0].getItemAnimator().isRunning()),
                    "Automatic mode must hide the list and clear manual selection immediately");
            instrumentation.runOnMainSync(() -> {
                for (int i = 0; i < list[0].getChildCount(); i++) assertFalse(list[0].getChildAt(i) instanceof org.telegram.ui.ProxyListActivity.TextDetailProxyCell);
                assertEquals(fixtures, org.telegram.messenger.SharedConfig.proxyList);
                assertSame(fixtures.get(0), org.telegram.messenger.SharedConfig.currentProxy);
                org.telegram.messenger.NotificationCenter.getGlobalInstance().postNotificationName(org.telegram.messenger.NotificationCenter.proxySettingsChanged);
                assertEquals("A pool refresh notification must not reveal the list", 0, countProxyRows(list[0]));
            });
            capture(instrumentation, "automatic-proxy-hidden-list");
            instrumentation.runOnMainSync(() -> clickAutomaticProxy(list[0]));
            await(instrumentation, () -> !org.telegram.messenger.banana.BananaAutomaticProxy.isEnabled()
                    && countProxyRows(list[0]) == fixtures.size() && hasRenderedProxyRow(list[0]) && !list[0].isLayoutRequested(),
                    "Switching back to manual mode must restore the saved list");
            instrumentation.runOnMainSync(() -> {
                assertEquals(fixtures, org.telegram.messenger.SharedConfig.proxyList);
                assertSame("Leaving automatic mode must keep the user's own proxy", fixtures.get(0), org.telegram.messenger.SharedConfig.currentProxy);
                assertTrue("Toggling automatic mode must not change Use proxy", org.telegram.messenger.SharedConfig.isProxyEnabled());
            });
        } finally {
            instrumentation.runOnMainSync(() -> {
                org.telegram.messenger.banana.BananaAutomaticProxy.setEnabled(false);
                if (activity.getActionBarLayout().getLastFragment() == screen) screen.finishFragment(false);
                org.telegram.messenger.SharedConfig.proxyList.clear();
                org.telegram.messenger.SharedConfig.proxyList.addAll(saved);
                org.telegram.messenger.SharedConfig.currentProxy = current;
                android.content.SharedPreferences.Editor editor = prefs.edit();
                if (hadEnabled) editor.putBoolean(enabledKey, enabled); else editor.remove(enabledKey);
                if (hadPool) editor.putString(poolKey, pool); else editor.remove(poolKey);
                if (hadProxy) editor.putBoolean("proxy_enabled", proxyEnabled); else editor.remove("proxy_enabled");
                editor.apply();
                BananaConfig.set(account, Option.POWER_SAVING, powerSaving);
            });
        }
        await(instrumentation, () -> activity.getActionBarLayout().getLastFragment() != screen && !activity.getActionBarLayout().isTransitionAnimationInProgress(),
                "Proxy settings must finish returning to the test host");
    }

    private static int countProxyRows(org.telegram.ui.Components.RecyclerListView list) {
        androidx.recyclerview.widget.RecyclerView.Adapter adapter = list.getAdapter();
        int count = 0;
        for (int i = 0; i < adapter.getItemCount(); i++) {
            if (adapter.createViewHolder(list, adapter.getItemViewType(i)).itemView instanceof org.telegram.ui.ProxyListActivity.TextDetailProxyCell) count++;
        }
        return count;
    }

    private static boolean hasRenderedProxyRow(org.telegram.ui.Components.RecyclerListView list) {
        for (int i = 0; i < list.getChildCount(); i++) {
            if (list.getChildAt(i) instanceof org.telegram.ui.ProxyListActivity.TextDetailProxyCell) return true;
        }
        return false;
    }

    private static void clickAutomaticProxy(org.telegram.ui.Components.RecyclerListView list) {
        for (int i = 0; i < list.getChildCount(); i++) {
            View row = list.getChildAt(i);
            if (row instanceof org.telegram.ui.Cells.TextCheckCell && LocaleController.getString(R.string.BananaAutomaticProxy)
                    .contentEquals(((org.telegram.ui.Cells.TextCheckCell) row).getTextView().getText())) {
                list.clickItem(row, list.getChildAdapterPosition(row));
                return;
            }
        }
        fail("The automatic proxy switch must remain visible");
    }

    private static void assertHeaderContrast(Instrumentation instrumentation, BananaSettingsActivity screen) {
        instrumentation.runOnMainSync(() -> {
            org.telegram.ui.ActionBar.SimpleActionBar header = screen.getSimpleActionBar();
            assertNotNull("Extras must use the simple glass header", header);
            // The glass header is see-through: its title sits on the screen background.
            int background = screen.getThemedColor(Theme.key_windowBackgroundGray);
            int title = header.getTitleTextView().getTextColor();
            assertEquals(screen.getThemedColor(Theme.key_windowBackgroundWhiteBlackText), title);
            assertTrue("The actual rendered header must keep WCAG AA contrast",
                    androidx.core.graphics.ColorUtils.calculateContrast(title, background) >= 4.5);
        });
    }

    private static void checkLivePaletteChooser(Instrumentation instrumentation, BananaSettingsActivity screen) throws Exception {
        String[] names = {"Banana Graphite", "Banana Cream", "Classic Black", "Classic White"};
        int[] choices = {2, 1, 3, 0};
        int[] labels = {R.string.BananaThemeGraphite, R.string.BananaThemeCream, R.string.BananaThemeClassicBlack, R.string.BananaThemeClassicWhite};
        View originalView = screen.getFragmentView();
        for (int i = 0; i < names.length; i++) {
            final String name = names[i];
            final int choice = choices[i];
            final int label = labels[i];
            instrumentation.runOnMainSync(() -> {
                org.telegram.ui.Cells.ThemesHorizontalListCell carousel = screen.getThemesCell();
                assertNotNull("The theme preview carousel must be on the Extras hub", carousel);
                assertEquals("Only the four bundled themes may be offered", 4, carousel.getAdapter().getItemCount());
                // Real taps dispatch through the two-argument overload with the tapped card as
                // the reveal origin. Exercise that same path so the persisted palette is covered.
                carousel.selectTheme(Theme.getTheme(name), null);
            });
            await(instrumentation, () -> name.equals(Theme.getActiveTheme().name)
                    && screen.getSimpleActionBar().getTitleTextView().getTextColor() == screen.getThemedColor(Theme.key_windowBackgroundWhiteBlackText)
                    && screen.getParentLayout().getThemeAnimationValue() >= .999f,
                    "The open Extras screen must finish applying " + name);
            instrumentation.waitForIdleSync();
            instrumentation.runOnMainSync(() -> {
                assertSame("Changing a palette must repaint the existing view", originalView, screen.getFragmentView());
                assertEquals(choice, BananaConfig.getThemePalette(screen.getCurrentAccount()));
                assertEquals(LocaleController.getString(label), Theme.getActiveTheme().getName());
            });
            assertHeaderContrast(instrumentation, screen);
            instrumentation.runOnMainSync(() -> assertVisibleRowsUseActivePalette(screen));
            // Telegram 13.2 switches the palette with a reveal: the navigation strip is held until the
            // circle reaches the bottom of the screen, then follows the new palette.
            LaunchActivity host = (LaunchActivity) screen.getParentActivity();
            await(instrumentation, () -> screen.getThemedColor(Theme.key_windowBackgroundGray) == host.drawerLayoutContainer.getInternalNavbarPaint().getColor(),
                    "The rendered navigation strip must follow the current palette " + name);
            assertEveryRowFits(instrumentation, screen);
            instrumentation.runOnMainSync(() -> screen.listView.layoutManager.scrollToPositionWithOffset(0, 0));
            await(instrumentation, () -> screen.listView.findViewByPosition(0) != null && !screen.listView.canScrollVertically(-1),
                    "The palette preview must return to the top after checking cached rows");
            capture(instrumentation, "live-palette-" + name);
        }
    }

    private static void assertPaletteContrast(int foregroundKey, int backgroundKey) {
        int foreground = org.telegram.ui.Components.BananaTheme.forExtras().getColor(foregroundKey);
        int background = org.telegram.ui.Components.BananaTheme.forExtras().getColor(backgroundKey);
        assertTrue("Every allowed palette must keep labels readable at WCAG AA contrast",
                androidx.core.graphics.ColorUtils.calculateContrast(foreground, background) >= 4.5);
    }

    private static void assertVisibleRowsUseActivePalette(UniversalFragment screen) {
        int surface = screen.getThemedColor(Theme.key_windowBackgroundWhite);
        for (int i = 0; i < screen.listView.getChildCount(); i++) {
            View row = screen.listView.getChildAt(i);
            int text = 0, textKey = Theme.key_windowBackgroundWhiteBlackText;
            boolean cell = true;
            if (row instanceof org.telegram.ui.Cells.HeaderCell) {
                android.widget.TextView label = ((org.telegram.ui.Cells.HeaderCell) row).getTextView();
                if (label == null) continue; // Animated headers have a separate drawable.
                text = label.getCurrentTextColor();
                textKey = label.getTag() instanceof Integer ? (Integer) label.getTag() : Theme.key_windowBackgroundWhiteBlueHeader;
            } else if (row instanceof org.telegram.ui.Cells.TextCell) {
                org.telegram.ui.ActionBar.SimpleTextView label = ((org.telegram.ui.Cells.TextCell) row).getTextView();
                text = label.getTextColor();
                textKey = label.getTag() instanceof Integer ? (Integer) label.getTag() : textKey;
            } else if (row instanceof org.telegram.ui.Cells.TextCheckCell) {
                text = ((org.telegram.ui.Cells.TextCheckCell) row).getTextView().getCurrentTextColor();
            } else if (row instanceof org.telegram.ui.Cells.TextDetailSettingsCell) {
                org.telegram.ui.Cells.TextDetailSettingsCell value = (org.telegram.ui.Cells.TextDetailSettingsCell) row;
                text = value.getTextView().getCurrentTextColor();
                assertEquals("The actual value label must follow the current palette",
                        screen.getThemedColor(Theme.key_windowBackgroundWhiteGrayText2), value.getValueTextView().getCurrentTextColor());
            } else {
                cell = false;
            }
            if (!cell) continue;
            int background;
            if (screen.listView.hasSections()) {
                // Grouped sections paint the card; a row's own flat strip would cover its rounded corners.
                assertFalse("A grouped row must not paint its own background: " + row.getClass().getSimpleName(),
                        row.getBackground() instanceof android.graphics.drawable.ColorDrawable);
                background = surface;
            } else {
                assertTrue("A native settings row must have its palette surface: " + row.getClass().getSimpleName(),
                        row.getBackground() instanceof android.graphics.drawable.ColorDrawable);
                background = ((android.graphics.drawable.ColorDrawable) row.getBackground()).getColor();
                assertEquals("The rendered row background must change with the palette: " + row.getClass().getSimpleName(), surface, background);
            }
            assertEquals("The rendered row text must change with the palette: " + row.getClass().getSimpleName(), screen.getThemedColor(textKey), text);
            if (textKey == Theme.key_windowBackgroundWhiteBlackText || textKey == Theme.key_windowBackgroundWhiteBlueHeader) {
                assertTrue("Actual row text needs readable contrast against its actual background",
                        androidx.core.graphics.ColorUtils.calculateContrast(text, background) >= 4.5);
            }
        }
    }

    private static void assertEveryRowFits(Instrumentation instrumentation, UniversalFragment screen) {
        int itemCount = screen.listView.adapter.getItemCount();
        int firstUnchecked = 0;
        while (firstUnchecked < itemCount) {
            final int requestedPosition = firstUnchecked;
            instrumentation.runOnMainSync(() -> screen.listView.scrollToPosition(requestedPosition));
            await(instrumentation, () -> !screen.listView.isComputingLayout()
                            && screen.listView.findViewByPosition(requestedPosition) != null,
                    "Extras row " + requestedPosition + " must be laid out while checking long labels");
            int[] nextPosition = {firstUnchecked};
            instrumentation.runOnMainSync(() -> {
                assertVisibleLabelsFit(screen);
                assertVisibleRowsUseActivePalette(screen);
                androidx.recyclerview.widget.LinearLayoutManager layoutManager =
                        (androidx.recyclerview.widget.LinearLayoutManager) screen.listView.getLayoutManager();
                nextPosition[0] = layoutManager.findLastVisibleItemPosition() + 1;
            });
            assertTrue("Scrolling the Extras list must make progress", nextPosition[0] > firstUnchecked);
            firstUnchecked = nextPosition[0];
        }
    }

    private static void tapRow(Instrumentation instrumentation, UniversalFragment screen, int id) {
        int[] xy = showRow(instrumentation, screen, id);
        tap(instrumentation, xy[0], xy[1]);
    }

    /** Scrolls the row with this ID completely into view and returns its centre on screen. */
    private static int[] showRow(Instrumentation instrumentation, UniversalFragment screen, int id) {
        instrumentation.waitForIdleSync();
        SystemClock.sleep(200);
        instrumentation.runOnMainSync(() -> {
            for (int i = 0; i < screen.listView.adapter.getItemCount(); i++) if (screen.listView.adapter.getItem(i).id == id) {
                screen.listView.scrollToPosition(i); return;
            }
            fail("Missing row " + id);
        });
        instrumentation.waitForIdleSync();
        SystemClock.sleep(200);
        int[] xy = new int[2];
        await(instrumentation, () -> {
            if (screen.listView.isComputingLayout() || screen.listView.getScrollState() != androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE ||
                    screen.listView.getItemAnimator() != null && screen.listView.getItemAnimator().isRunning()) return false;
            for (int i = 0; i < screen.listView.adapter.getItemCount(); i++) if (screen.listView.adapter.getItem(i).id == id) {
                View view = screen.listView.findViewByPosition(i);
                Rect visible = new Rect();
                if (view == null || !view.getGlobalVisibleRect(visible) || visible.height() < view.getHeight()) {
                    // Imports may insert rows after the first position lookup. Resolve by ID again.
                    screen.listView.scrollToPosition(i);
                    return false;
                }
                view.getLocationOnScreen(xy);
                xy[0] += view.getWidth() / 2; xy[1] += view.getHeight() / 2; return true;
            }
            return false;
        }, "Row " + id + " must be completely reachable");
        return xy;
    }
    /**
     * The glass preview shows the real message field. Switching the split field rebuilds it with the attach and
     * send buttons in their own bubbles; switching back restores Telegram's field.
     */
    private static void checkGlassComposerPreview(Instrumentation instrumentation, LaunchActivity activity,
                                                  BananaExtrasValuesActivity values, String name) throws Exception {
        instrumentation.runOnMainSync(() -> BananaConfig.setGlassComposer(false));
        showRow(instrumentation, values, 23);
        capture(instrumentation, name + "-glass-preview");
        try {
            tapRow(instrumentation, values, 24);
            await(instrumentation, () -> BananaConfig.glassComposer() && values.listView != null && values.listView.isLaidOut()
                    && !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Split message field must switch on");
            showRow(instrumentation, values, 23);
            capture(instrumentation, name + "-glass-preview-split");
            tapRow(instrumentation, values, 24);
            await(instrumentation, () -> !BananaConfig.glassComposer() && values.listView != null && values.listView.isLaidOut()
                    && !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Split message field must switch off");
        } finally {
            instrumentation.runOnMainSync(() -> BananaConfig.setGlassComposer(false));
        }
    }

    private static void checkFilters(Instrumentation instrumentation, LaunchActivity activity, BananaSettingsActivity extras, String name) throws Exception {
        FilterStore store = FilterStore.get(0);
        instrumentation.runOnMainSync(() -> { store.save(FilterRules.empty()); store.setEnabled(false); store.setSharedInChats(false); });
        tapRow(instrumentation, extras, 2000);
        BananaExtrasSectionActivity[] ninja = new BananaExtrasSectionActivity[1];
        await(instrumentation, () -> {
            if (!(activity.getActionBarLayout().getLastFragment() instanceof BananaExtrasSectionActivity) || activity.getActionBarLayout().isTransitionAnimationInProgress()) return false;
            ninja[0] = (BananaExtrasSectionActivity) activity.getActionBarLayout().getLastFragment();
            return ninja[0].listView != null && ninja[0].listView.isLaidOut();
        }, "Ninja options must open filters");
        tapRow(instrumentation, ninja[0], 9002);
        BananaFiltersActivity[] screen = new BananaFiltersActivity[1];
        await(instrumentation, () -> {
            if (!(activity.getActionBarLayout().getLastFragment() instanceof BananaFiltersActivity) || activity.getActionBarLayout().isTransitionAnimationInProgress()) return false;
            screen[0] = (BananaFiltersActivity) activity.getActionBarLayout().getLastFragment();
            return screen[0].listView != null && screen[0].listView.isLaidOut();
        }, "Filters must open from Extras");
        instrumentation.runOnMainSync(() -> assertVisibleLabelsFit(screen[0]));
        capture(instrumentation, name + "-filters");
        tapRow(instrumentation, screen[0], 1);
        await(instrumentation, store::enabled, "The physical filter switch must update its account setting");
        assertFalse("Enabling filters must not change their scope", store.sharedInChats());
        assertFalse("Filtering is account-scoped", FilterStore.get(1).enabled());
        tapRow(instrumentation, screen[0], 3);
        BananaFilterEditActivity[] editor = new BananaFilterEditActivity[1];
        await(instrumentation, () -> {
            if (!(activity.getActionBarLayout().getLastFragment() instanceof BananaFilterEditActivity) || activity.getActionBarLayout().isTransitionAnimationInProgress()) return false;
            editor[0] = (BananaFilterEditActivity) activity.getActionBarLayout().getLastFragment();
            return editor[0].listView != null && editor[0].listView.isLaidOut();
        }, "The native rule editor must open");
        instrumentation.runOnMainSync(() -> {
            for (int i = 0; i < editor[0].listView.adapter.getItemCount(); i++) {
                org.telegram.ui.Components.UItem item = editor[0].listView.adapter.getItem(i);
                if (item.id == 10) ((android.widget.EditText) item.view).setText("(?i)hello");
                if (item.id == 11) ((android.widget.EditText) item.view).setText("HELLO");
            }
            assertVisibleLabelsFit(editor[0]);
            for (int key : new int[]{Theme.key_windowBackgroundWhiteHintText, Theme.key_windowBackgroundWhiteBlueHeader}) {
                assertTrue("Editor hints and headers must remain readable", androidx.core.graphics.ColorUtils.calculateContrast(
                        editor[0].getThemedColor(key), editor[0].getThemedColor(Theme.key_windowBackgroundWhite)) >= 4.5);
            }
        });
        capture(instrumentation, name + "-filter-editor");
        View[] previousView = new View[1];
        instrumentation.runOnMainSync(() -> {
            previousView[0] = editor[0].getFragmentView();
            activity.rebuildAllFragments(true);
        });
        await(instrumentation, () -> editor[0].getFragmentView() != null && editor[0].getFragmentView() != previousView[0] &&
                editor[0].getFragmentView().isLaidOut() && !activity.getActionBarLayout().isTransitionAnimationInProgress(),
                "A native view rebuild must recreate the editor");
        instrumentation.runOnMainSync(() -> {
            for (int i = 0; i < editor[0].listView.adapter.getItemCount(); i++) {
                org.telegram.ui.Components.UItem item = editor[0].listView.adapter.getItem(i);
                if (item.id == 10) assertEquals("Draft expressions must survive view/theme rebuilds", "(?i)hello", ((android.widget.EditText) item.view).getText().toString());
                if (item.id == 11) assertEquals("Draft samples must survive view/theme rebuilds", "HELLO", ((android.widget.EditText) item.view).getText().toString());
            }
        });
        tapRow(instrumentation, editor[0], 4);
        try { await(instrumentation, () -> {
            for (int i = 0; i < editor[0].listView.adapter.getItemCount(); i++) if (LocaleController.getString(R.string.BananaFilterHidden)
                    .contentEquals(editor[0].listView.adapter.getItem(i).text == null ? "" : editor[0].listView.adapter.getItem(i).text)) return true;
            return false;
        }, "The real isolated rule check must update its native preview"); }
        catch (AssertionError failure) {
            String[] detail = {""};
            instrumentation.runOnMainSync(() -> {
                try {
                    java.lang.reflect.Field status = BananaFilterEditActivity.class.getDeclaredField("lastResultStatus"); status.setAccessible(true);
                    detail[0] = "; checker status=" + status.getInt(editor[0]);
                } catch (Exception ignored) { }
                for (int i = 0; i < editor[0].listView.adapter.getItemCount(); i++) {
                    org.telegram.ui.Components.UItem item = editor[0].listView.adapter.getItem(i);
                    if (item.id == 10) detail[0] += "; field error=" + ((android.widget.EditText) item.view).getError();
                }
            });
            throw new AssertionError(failure.getMessage() + detail[0], failure);
        }
        captureFinalRegexResult(instrumentation, editor[0], name + "-filter-preview");
        tapRow(instrumentation, editor[0], 5);
        await(instrumentation, () -> activity.getActionBarLayout().getLastFragment() == screen[0] && !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Saving must return to the rule list");
        assertEquals(1, store.rules().rules.size());
        assertEquals("(?i)hello", store.rules().rules.get(0).text);
        assertFalse("Saving a shared rule must not silently enable it in private chats", store.sharedInChats());
        checkImportDialogs(instrumentation, screen[0], store, name);
        checkSelectionDraft(instrumentation, activity, screen[0], store, name);
        instrumentation.runOnMainSync(() -> { store.setEnabled(false); store.save(FilterRules.empty()); screen[0].finishFragment(false); });
        await(instrumentation, () -> activity.getActionBarLayout().getLastFragment() == ninja[0] && !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Filters must return to Ninja options");
        instrumentation.runOnMainSync(() -> ninja[0].finishFragment(false));
        await(instrumentation, () -> activity.getActionBarLayout().getLastFragment() == extras && !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Ninja options must return to Extras");
    }

    private static void checkSelectionDraft(Instrumentation instrumentation, LaunchActivity activity, BananaFiltersActivity screen, FilterStore store, String name) throws Exception {
        final String selected = ".*[sale]\\E Привет 👋";
        FilterRules before = store.rules();
        assertFalse("The selection flow starts with filtering disabled", store.enabled());
        Runnable show = () -> screen.showDialog(org.telegram.ui.Components.SelectionFilterPrompt.create(
                screen.getParentActivity(), screen.getResourceProvider(), 42, scope ->
                        screen.presentFragment(BananaFilterEditActivity.fromSelection(0, scope, selected))));
        instrumentation.runOnMainSync(show);
        AlertDialog cancelled = waitDialog(instrumentation, screen, null);
        await(instrumentation, () -> {
            assertSame("Selection scope must retain its intended modal",cancelled,screen.getVisibleDialog());
            assertFalse("Selection scope must not dismiss during capture readiness",cancelled.isDismissed());
            if(cancelled.getWindow()==null||!cancelled.isShowing())return false;
            View decor=cancelled.getWindow().getDecorView();
            if(!decor.isAttachedToWindow()||!decor.hasWindowFocus()||!decor.isLaidOut()||decor.isLayoutRequested())return false;
            assertTrue("Actual selection scope title must be visible",hasVisibleDialogText(decor,LocaleController.getString(R.string.BananaFilterAdd)));
            assertEquals(LocaleController.getString(R.string.BananaFilterSelectionInfo),cancelled.getMessageTextView().getText().toString());
            return cancelled.getMessageTextView().isShown() &&
                    cancelled.getButton(AlertDialog.BUTTON_POSITIVE).isShown() &&
                    cancelled.getButton(AlertDialog.BUTTON_NEUTRAL).isShown() &&
                    cancelled.getButton(AlertDialog.BUTTON_NEGATIVE).isShown();
        }, "The real selection scope modal must be attached, focused and visible");
        captureImportPreview(instrumentation, screen, cancelled, name + "-filter-selection-scope");
        tapDialogButton(instrumentation, cancelled, AlertDialog.BUTTON_NEGATIVE);
        assertSame("Cancel must not save or replace a rules snapshot", before, store.rules());
        instrumentation.runOnMainSync(show);
        tapDialogButton(instrumentation, waitDialog(instrumentation, screen, cancelled), AlertDialog.BUTTON_POSITIVE);
        BananaFilterEditActivity[] draft = new BananaFilterEditActivity[1];
        await(instrumentation, () -> {
            if (!(activity.getActionBarLayout().getLastFragment() instanceof BananaFilterEditActivity) || activity.getActionBarLayout().isTransitionAnimationInProgress()) return false;
            draft[0] = (BananaFilterEditActivity) activity.getActionBarLayout().getLastFragment();
            return draft[0].listView != null && draft[0].listView.isLaidOut();
        }, "Choosing this chat must open a reviewable native draft");
        instrumentation.runOnMainSync(() -> {
            for (int i = 0; i < draft[0].listView.adapter.getItemCount(); i++) {
                org.telegram.ui.Components.UItem item = draft[0].listView.adapter.getItem(i);
                if (item.id == 10) assertEquals(java.util.regex.Pattern.quote(selected), ((android.widget.EditText) item.view).getText().toString());
                if (item.id == 11) assertEquals(selected, ((android.widget.EditText) item.view).getText().toString());
            }
        });
        assertSame("Opening a draft must not save", before, store.rules());
        capture(instrumentation, name + "-filter-selection-draft");
        tapRow(instrumentation, draft[0], 4);
        await(instrumentation, () -> {
            for (int i = 0; i < draft[0].listView.adapter.getItemCount(); i++) if (LocaleController.getString(R.string.BananaFilterHidden)
                    .contentEquals(draft[0].listView.adapter.getItem(i).text == null ? "" : draft[0].listView.adapter.getItem(i).text)) return true;
            return false;
        }, "Android's isolated evaluator must match the literal selection, including its quote terminator");
        tapRow(instrumentation, draft[0], 5);
        await(instrumentation, () -> activity.getActionBarLayout().getLastFragment() == screen && !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Saving the selection draft must return to filters");
        assertEquals(before.rules.size() + 1, store.rules().rules.size());
        FilterRules.Rule saved = store.rules().rules.get(store.rules().rules.size() - 1);
        assertEquals(42, saved.dialogId);
        assertEquals(java.util.regex.Pattern.quote(selected), saved.text);
        assertFalse("Saving must not enable filtering", store.enabled());
        FilterRules after = store.rules();
        instrumentation.runOnMainSync(show);
        tapDialogButton(instrumentation, waitDialog(instrumentation, screen, null), AlertDialog.BUTTON_NEUTRAL);
        await(instrumentation, () -> activity.getActionBarLayout().getLastFragment() instanceof BananaFilterEditActivity && !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Shared scope must also open a draft");
        instrumentation.runOnMainSync(() -> {
            BananaFilterEditActivity shared = (BananaFilterEditActivity) activity.getActionBarLayout().getLastFragment();
            try {
                java.lang.reflect.Field scope = BananaFilterEditActivity.class.getDeclaredField("dialogId"); scope.setAccessible(true);
                assertEquals(0, scope.getLong(shared));
            } catch (Exception exception) { throw new AssertionError(exception); }
            shared.finishFragment(false);
        });
        await(instrumentation, () -> activity.getActionBarLayout().getLastFragment() == screen && !activity.getActionBarLayout().isTransitionAnimationInProgress(), "Cancelling a shared draft returns to filters");
        assertSame("Leaving a draft unsaved must not change the rules", after, store.rules());
        assertFalse(store.enabled());
    }

    private static AlertDialog waitDialog(Instrumentation instrumentation, UniversalFragment screen, AlertDialog previous) {
        AlertDialog[] result = new AlertDialog[1];
        await(instrumentation, () -> {
            if (!(screen.getVisibleDialog() instanceof AlertDialog) || screen.getVisibleDialog() == previous) return false;
            result[0] = (AlertDialog) screen.getVisibleDialog();
            return result[0].isShowing() && result[0].getWindow() != null && result[0].getWindow().getDecorView().isLaidOut();
        }, "The next native dialog must become visible");
        return result[0];
    }
    private static android.widget.EditText findInput(View view) {
        if (view instanceof android.widget.EditText) return (android.widget.EditText) view;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int i = 0; i < group.getChildCount(); i++) {
                android.widget.EditText found = findInput(group.getChildAt(i));
                if (found != null) return found;
            }
        }
        return null;
    }
    private static void enterDialog(Instrumentation instrumentation, AlertDialog dialog, String text) {
        instrumentation.runOnMainSync(() -> {
            android.widget.EditText input = findInput(dialog.getWindow().getDecorView());
            assertNotNull("The import dialog must have a real text field", input);
            input.setText(text);
        });
    }
    private static void tapDialogButton(Instrumentation instrumentation, AlertDialog dialog, int button) {
        instrumentation.waitForIdleSync();
        SystemClock.sleep(150);
        int[] xy = new int[2];
        await(instrumentation, () -> {
            View view = dialog.getButton(button);
            Rect visible = new Rect();
            if (view == null || !view.getGlobalVisibleRect(visible) || visible.height() < view.getHeight()) return false;
            view.getLocationOnScreen(xy); xy[0] += view.getWidth() / 2; xy[1] += view.getHeight() / 2;
            return true;
        }, "The native dialog action must be reachable");
        tap(instrumentation, xy[0], xy[1]);
    }
    /** The previous Dialog may clear BaseFragment.visibleDialog before its window loses input.
     * Wait for actual detachment and restored activity focus before a single next row tap. */
    private static void tapRowAfterDialogDismissal(Instrumentation instrumentation, UniversalFragment screen,
                                                    AlertDialog dismissed, View dismissedDecor, int id) {
        await(instrumentation, () -> filterScreenReady(screen, dismissed, dismissedDecor),
                "Export dialog window must detach and restore the filter screen's input focus");
        Rect previous = new Rect();
        int[] xy = new int[2];
        await(instrumentation, () -> {
            if (!filterScreenReady(screen, dismissed, dismissedDecor) ||
                    screen.listView.isComputingLayout() ||
                    screen.listView.getScrollState() != androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE ||
                    screen.listView.getItemAnimator() != null && screen.listView.getItemAnimator().isRunning()) {
                previous.setEmpty();
                return false;
            }
            for (int n = 0; n < screen.listView.adapter.getItemCount(); n++) {
                if (screen.listView.adapter.getItem(n).id != id) continue;
                View row = screen.listView.findViewByPosition(n);
                Rect visible = new Rect();
                if (row == null || !row.isAttachedToWindow() || !row.isShown() || !row.isLaidOut() ||
                        row.isLayoutRequested() || !row.getGlobalVisibleRect(visible) ||
                        visible.height() < row.getHeight() || visible.width() < row.getWidth()) {
                    previous.setEmpty();
                    screen.listView.scrollToPosition(n);
                    return false;
                }
                int[] location = new int[2];
                row.getLocationOnScreen(location);
                Rect current = new Rect(location[0], location[1], location[0] + row.getWidth(), location[1] + row.getHeight());
                if (current.isEmpty() || !current.equals(previous)) {
                    previous.set(current);
                    return false;
                }
                xy[0] = current.centerX();
                xy[1] = current.centerY();
                return true;
            }
            previous.setEmpty();
            return false;
        }, "From Link row must have stable visible bounds in the focused filter screen");
        // Never retry a tap or bypass the actual production UI click.
        tap(instrumentation, xy[0], xy[1]);
    }

    private static boolean filterScreenReady(UniversalFragment screen, AlertDialog dismissed, View dismissedDecor) {
        LaunchActivity activity = LaunchActivity.instance;
        return activity != null && activity.hasWindowFocus() && activity.getActionBarLayout() != null &&
                activity.getActionBarLayout().getLastFragment() == screen &&
                !activity.getActionBarLayout().isTransitionAnimationInProgress() &&
                !activity.getActionBarLayout().isSwipeInProgress() &&
                screen.getVisibleDialog() == null && !dismissed.isShowing() && !dismissedDecor.isAttachedToWindow() &&
                screen.listView != null && screen.listView.isAttachedToWindow() && screen.listView.isShown() &&
                screen.listView.hasWindowFocus();
    }

    private static boolean hasVisibleDialogText(View view, String expected) {
        if (!view.isShown()) return false;
        if (view instanceof android.widget.TextView &&
                expected.contentEquals(((android.widget.TextView) view).getText())) return true;
        if (view instanceof android.view.ViewGroup) {
            android.view.ViewGroup group = (android.view.ViewGroup) view;
            for (int n = 0; n < group.getChildCount(); n++)
                if (hasVisibleDialogText(group.getChildAt(n), expected)) return true;
        }
        return false;
    }

    private static <T> T boundedImportCall(String step, java.util.concurrent.Callable<T> operation, boolean main) {
        java.util.concurrent.FutureTask<T> task = new java.util.concurrent.FutureTask<>(operation);
        if (main) assertTrue(new android.os.Handler(android.os.Looper.getMainLooper()).post(task));
        else {
            Thread worker = new Thread(task, "qa-filter-import"); worker.setDaemon(true); worker.start();
        }
        try { return task.get(15, java.util.concurrent.TimeUnit.SECONDS); }
        catch (java.util.concurrent.TimeoutException e) {
            task.cancel(!main);
            throw new AssertionError("Filter import timed out: " + step, e);
        } catch (InterruptedException e) {
            task.cancel(!main); Thread.currentThread().interrupt();
            throw new AssertionError("Filter import interrupted: " + step, e);
        } catch (java.util.concurrent.ExecutionException e) {
            throw new AssertionError("Filter import failed: " + step, e.getCause());
        }
    }

    private static boolean activeImportDialog(BananaFiltersActivity screen, AlertDialog dialog, View decor) {
        LaunchActivity activity = LaunchActivity.instance;
        assertTrue("Import activity/fragment must remain active", activity != null && !activity.isFinishing() &&
                !activity.isDestroyed() && screen.getParentActivity() == activity &&
                activity.getActionBarLayout() != null && activity.getActionBarLayout().getLastFragment() == screen);
        assertTrue("Original import dialog must remain attached", screen.getVisibleDialog() == dialog &&
                dialog.isShowing() && decor.isAttachedToWindow());
        return decor.hasWindowFocus() && decor.isLaidOut() && !decor.isLayoutRequested();
    }

    private static AlertDialog awaitImportPreview(BananaFiltersActivity screen, AlertDialog input, View oldDecor) {
        long deadline = SystemClock.uptimeMillis() + 15000;
        AlertDialog[] candidate = {null};
        View[] candidateDecor = {null};
        boolean[] candidateEverAttached = {false}, candidateEverShowing = {false};
        while (SystemClock.uptimeMillis() < deadline) {
            AlertDialog preview = boundedImportCall("preview window handoff", () -> {
                LaunchActivity activity = LaunchActivity.instance;
                assertTrue("Import fragment must remain active during handoff", activity != null && !activity.isDestroyed() &&
                        !activity.isFinishing() && screen.getParentActivity() == activity && !screen.isPaused() && !screen.isFinished &&
                        activity.getActionBarLayout() != null && activity.getActionBarLayout().getLastFragment() == screen);
                android.app.Dialog visible = screen.getVisibleDialog();
                if (candidate[0] == null) {
                    if (visible == null || visible == input) return null;
                    assertTrue("Only the native preview dialog may replace the import", visible instanceof AlertDialog);
                    candidate[0] = (AlertDialog) visible;
                }
                AlertDialog next = candidate[0];
                assertSame("The exact preview candidate must not disappear or be replaced", next, visible);
                assertFalse("Previous import window must detach before opening preview", oldDecor.isAttachedToWindow());
                assertFalse("Preview must not begin dismissing before becoming visible", next.isDismissed());
                if (next.getWindow() == null) {
                    assertNull("Preview must not lose its previously observed window", candidateDecor[0]);
                    return null;
                }
                View decor = next.getWindow().getDecorView();
                if (candidateDecor[0] == null) candidateDecor[0] = decor;
                assertSame("Preview must keep its original decor", candidateDecor[0], decor);
                // BaseFragment publishes its dialog reference before Android's window attach.
                // This is a readiness poll, not acceptance of an unattached dialog.
                assertTrue("Previously shown preview must not stop showing", !candidateEverShowing[0] || next.isShowing());
                assertTrue("Previously attached preview must not detach", !candidateEverAttached[0] || decor.isAttachedToWindow());
                candidateEverShowing[0] |= next.isShowing();
                candidateEverAttached[0] |= decor.isAttachedToWindow();
                if (!next.isShowing() || !decor.isAttachedToWindow()) return null;
                if (!activeImportDialog(screen, next, decor)) return null;
                assertTrue("Native preview title must be visible", hasVisibleDialogText(decor,
                        LocaleController.getString(R.string.BananaFiltersPreview)));
                assertNotNull("Preview must have its actual summary", next.getMessageTextView());
                assertTrue("Preview must describe the actual imported fixture",
                        next.getMessageTextView().isShown() && next.getMessageTextView().getText().toString().contains("extra-fixture"));
                assertTrue("Preview must offer actual Apply and Cancel controls",
                        next.getButton(DialogInterface.BUTTON_POSITIVE) != null &&
                                next.getButton(DialogInterface.BUTTON_POSITIVE).isShown() &&
                                next.getButton(DialogInterface.BUTTON_NEGATIVE) != null &&
                                next.getButton(DialogInterface.BUTTON_NEGATIVE).isShown());
                return next;
            }, true);
            if (preview != null) return preview;
            SystemClock.sleep(50);
        }
        String state = boundedImportCall("preview handoff terminal state", () ->
                "oldAttached=" + oldDecor.isAttachedToWindow() + ", oldShowing=" + input.isShowing() + ", oldDismissed=" + input.isDismissed() +
                ", visibleSource=" + (screen.getVisibleDialog() == input) + ", visibleNone=" + (screen.getVisibleDialog() == null) +
                ", candidateKnown=" + (candidate[0] != null) + ", candidateShowing=" + (candidate[0] != null && candidate[0].isShowing()) +
                ", candidateAttached=" + (candidateDecor[0] != null && candidateDecor[0].isAttachedToWindow()) +
                ", candidateFocused=" + (candidateDecor[0] != null && candidateDecor[0].hasWindowFocus()) +
                ", paused=" + screen.isPaused() + ", finished=" + screen.isFinished, true);
        throw new AssertionError("Import preview did not become visible after previous window detached: " + state);
    }

    private static final class ScopeActionInk {
        final Rect bounds; final int color,surface; final String name;
        ScopeActionInk(android.widget.TextView view,int surface,String name) {
            assertTrue("Actual selection action must be enabled and visible",view.isShown()&&view.isEnabled()&&view.isLaidOut());
            int[] location=new int[2];view.getLocationOnScreen(location);
            bounds=new Rect(location[0],location[1],location[0]+view.getWidth(),location[1]+view.getHeight());
            assertTrue("Actual selection action must be at least 48dp wide",view.getWidth()>=org.telegram.messenger.AndroidUtilities.dp(48));
            assertTrue("Actual selection action must be at least 48dp tall",view.getHeight()>=org.telegram.messenger.AndroidUtilities.dp(48));
            Rect visible=new Rect();
            assertTrue("Actual selection action must have full visible target",view.getGlobalVisibleRect(visible)&&
                    visible.width()>=view.getWidth()&&visible.height()>=view.getHeight());
            color=view.getCurrentTextColor();this.surface=surface;this.name=name;
            assertEquals("Actual scope modal surface must be opaque",255,android.graphics.Color.alpha(surface));
        }
        void assertOn(Bitmap bitmap) {
            DialogSignatureFixtureTest.assertSolidTextInk(bitmap,bounds,color,surface,name);
        }
    }

    private static ScopeActionInk[] selectionScopeInk(BananaFiltersActivity screen,AlertDialog dialog) {
        int surface=Theme.getColor(Theme.key_dialogBackground,screen.getResourceProvider());
        int[] buttons={AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEUTRAL,AlertDialog.BUTTON_NEGATIVE};
        int[] strings={R.string.BananaFilterThisChat,R.string.BananaFilterShared,R.string.Cancel};
        ScopeActionInk[] ink=new ScopeActionInk[buttons.length];
        for(int n=0;n<buttons.length;n++) {
            View view=dialog.getButton(buttons[n]);
            assertTrue("Real selection action must use native text",view instanceof android.widget.TextView);
            android.widget.TextView text=(android.widget.TextView)view;
            String label=LocaleController.getString(strings[n]);
            assertEquals(label,text.getText().toString());
            android.text.Layout labelLayout=text.getLayout();
            assertNotNull("Actual native action label layout required",labelLayout);
            assertTrue("Actual native action label cannot be empty",labelLayout.getLineCount()>0);
            for(int line=0;line<labelLayout.getLineCount();line++) {
                assertEquals("Actual visible scope label must not ellipsize: "+label,0,labelLayout.getEllipsisCount(line));
                assertTrue("Actual visible scope label must fit layout width: "+label,labelLayout.getLineWidth(line)<=labelLayout.getWidth()+1);
            }
            assertEquals("Actual native action layout must retain all label text",label.length(),labelLayout.getLineEnd(labelLayout.getLineCount()-1));
            ink[n]=new ScopeActionInk(text,surface,"Selection scope action "+label);
        }
        for(int i=0;i<ink.length;i++)for(int j=i+1;j<ink.length;j++)
            assertFalse("Actual selection action targets must not overlap",Rect.intersects(ink[i].bounds,ink[j].bounds));
        return ink;
    }

    /** Captures the real focused preview frame; no global looper-idle dependency. */
    private static void captureImportPreview(Instrumentation instrumentation, BananaFiltersActivity screen,
                                             AlertDialog preview, String name) throws Exception {
        scenario(instrumentation, name);
        View decor = boundedImportCall("preview active before frame", () -> {
            View view = preview.getWindow().getDecorView();
            assertTrue(activeImportDialog(screen, preview, view));
            return view;
        }, true);
        java.util.concurrent.CountDownLatch frame = new java.util.concurrent.CountDownLatch(1);
        Runnable committed = frame::countDown;
        android.view.ViewTreeObserver observer = boundedImportCall("preview frame request", () -> {
            assertTrue(activeImportDialog(screen, preview, decor));
            assertTrue("Native QA preview must use actual hardware rendering", decor.isHardwareAccelerated());
            android.view.ViewTreeObserver current = decor.getViewTreeObserver();
            current.registerFrameCommitCallback(committed);
            decor.invalidate();
            return current;
        }, true);
        try {
            assertTrue("Actual import preview frame did not commit",
                    frame.await(15, java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            boundedImportCall("preview frame callback cleanup", () -> {
                if (observer.isAlive()) observer.unregisterFrameCommitCallback(committed);
                return null;
            }, true);
        }
        scenario(instrumentation, name + "-frame-committed");
        assertTrue(boundedImportCall("preview active before screenshot", () -> activeImportDialog(screen, preview, decor), true));
        ScopeActionInk[] scopeInk=name.endsWith("-filter-selection-scope")
                ? boundedImportCall("actual selection scope action bounds",()->selectionScopeInk(screen,preview),true) : null;
        boolean publish=!"false".equalsIgnoreCase(InstrumentationRegistry.getArguments().getString("banana_capture_screenshots", "true"));
        if (publish||scopeInk!=null) {
            File directory = instrumentation.getTargetContext().getExternalFilesDir("banana-smoke");
            assertNotNull(directory); assertTrue(directory.isDirectory() || directory.mkdirs());
            File target = new File(directory, name + ".png"), partial = new File(directory, name + ".png.partial");
            AtomicBoolean abandoned = new AtomicBoolean();
            try {
                boundedImportCall("actual preview screenshot", () -> {
                    Bitmap bitmap = instrumentation.getUiAutomation().takeScreenshot();
                    assertNotNull(bitmap);
                    Bitmap readable=bitmap;
                    try {
                        if (abandoned.get() || Thread.currentThread().isInterrupted()) throw new AssertionError("Screenshot cancelled");
                        if(scopeInk!=null) {
                            if(bitmap.getConfig()==Bitmap.Config.HARDWARE) {
                                readable=bitmap.copy(Bitmap.Config.ARGB_8888,false);
                                assertNotNull("Actual scope action pixels must be readable",readable);
                            }
                            for(ScopeActionInk action:scopeInk)action.assertOn(readable);
                        }
                        if(!publish)return null;
                        try (FileOutputStream output = new FileOutputStream(partial)) {
                            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG, 100, output));
                        }
                    } finally {
                        if(readable!=null&&readable!=bitmap)readable.recycle();
                        bitmap.recycle();
                        if (abandoned.get()) partial.delete();
                    }
                    return null;
                }, false);
                if(publish)assertTrue("Publish only completed native screenshot", partial.renameTo(target));
            } catch (RuntimeException | AssertionError e) {
                abandoned.set(true); partial.delete(); throw e;
            }
        }
        assertTrue(boundedImportCall("preview active after screenshot", () -> activeImportDialog(screen, preview, decor), true));
        scenario(instrumentation, name + "-screenshot-complete");
    }

    private static void tapImportDialogButton(Instrumentation instrumentation, BananaFiltersActivity screen,
                                               AlertDialog dialog, int button, String step) {
        final long deadline = SystemClock.uptimeMillis() + 15000;
        int[] xy = null;
        while (SystemClock.uptimeMillis() < deadline && xy == null) {
            xy = boundedImportCall(step + " button readiness", () -> {
                View decor = dialog.getWindow().getDecorView();
                if (!activeImportDialog(screen, dialog, decor)) return null;
                View target = dialog.getButton(button);
                Rect visible = new Rect();
                if (target == null || !target.isShown() || !target.isEnabled() || !target.getGlobalVisibleRect(visible) ||
                        visible.height() < target.getHeight() || visible.width() < target.getWidth()) return null;
                int[] point = new int[2];
                target.getLocationOnScreen(point); point[0] += target.getWidth() / 2; point[1] += target.getHeight() / 2;
                return point;
            }, true);
            if (xy == null) SystemClock.sleep(50);
        }
        assertNotNull("Actual import button must be reachable", xy);
        final int[] point = xy;
        scenario(instrumentation, step + "-tap-begin");
        AtomicBoolean cancelled = new AtomicBoolean();
        try { boundedImportCall(step + " physical tap", () -> {
            long now = SystemClock.uptimeMillis();
            MotionEvent down = MotionEvent.obtain(now, now, MotionEvent.ACTION_DOWN, point[0], point[1], 0);
            MotionEvent up = MotionEvent.obtain(now, SystemClock.uptimeMillis(), MotionEvent.ACTION_UP, point[0], point[1], 0);
            down.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            up.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
            boolean downDelivered = false, upDelivered = false;
            try {
                if (cancelled.get() || Thread.currentThread().isInterrupted()) throw new AssertionError("Tap cancelled");
                downDelivered = instrumentation.getUiAutomation().injectInputEvent(down, true);
                assertTrue(downDelivered);
                if (cancelled.get() || Thread.currentThread().isInterrupted()) throw new AssertionError("Tap cancelled");
                upDelivered = instrumentation.getUiAutomation().injectInputEvent(up, true);
                assertTrue(upDelivered);
            } finally {
                if (downDelivered && !upDelivered) {
                    MotionEvent cancel = MotionEvent.obtain(now, SystemClock.uptimeMillis(), MotionEvent.ACTION_CANCEL, point[0], point[1], 0);
                    cancel.setSource(android.view.InputDevice.SOURCE_TOUCHSCREEN);
                    try { instrumentation.getUiAutomation().injectInputEvent(cancel, false); } finally { cancel.recycle(); }
                }
                down.recycle(); up.recycle();
            }
            return null;
        }, false); } catch (RuntimeException | AssertionError failure) { cancelled.set(true); throw failure; }
        scenario(instrumentation, step + "-tap-complete");
    }

    private static void checkImportDialogs(Instrumentation instrumentation, BananaFiltersActivity screen, FilterStore store, String name) throws Exception {
        tapRow(instrumentation, screen, 1);
        await(instrumentation, () -> !store.enabled(), "Disable filters before testing import");
        FilterRules before = store.rules();
        String json = before.put(new FilterRules.Rule(java.util.UUID.randomUUID().toString(), 0, "extra-fixture", false, true, true)).export();
        for (boolean apply : new boolean[]{false, true}) {
            tapRow(instrumentation, screen, 4);
            AlertDialog input = waitDialog(instrumentation, screen, null);
            View inputDecor = boundedImportCall("input window", () -> input.getWindow().getDecorView(), true);
            boundedImportCall("enter actual import text", () -> {
                android.widget.EditText field = findInput(inputDecor);
                assertNotNull("The import dialog must have a real text field", field);
                field.setText(json); return null;
            }, true);
            tapImportDialogButton(instrumentation, screen, input, DialogInterface.BUTTON_POSITIVE, name + "-filter-preview-open");
            AlertDialog preview = awaitImportPreview(screen, input, inputDecor);
            assertSame("Previewing must never mutate existing rules", before, store.rules());
            assertFalse("Import preview cannot enable filtering", store.enabled());
            if (!apply) captureImportPreview(instrumentation, screen, preview, name + "-filter-import-preview");
            View previewDecor = boundedImportCall("preview decor", () -> preview.getWindow().getDecorView(), true);
            tapImportDialogButton(instrumentation, screen, preview, apply ? DialogInterface.BUTTON_POSITIVE : DialogInterface.BUTTON_NEGATIVE,
                    name + (apply ? "-filter-preview-apply" : "-filter-preview-cancel"));
            long dismissDeadline = SystemClock.uptimeMillis() + 15000;
            boolean closed = false;
            while (SystemClock.uptimeMillis() < dismissDeadline && !closed) {
                closed = boundedImportCall("import decision window closes", () ->
                        screen.getVisibleDialog() == null && !preview.isShowing() &&
                                !previewDecor.isAttachedToWindow() && screen.listView.hasWindowFocus(), true);
                if (!closed) SystemClock.sleep(50);
            }
            assertTrue("The import decision must close its dialog and restore focus", closed);
            assertEquals(apply ? 2 : 1, store.rules().rules.size());
        }
        assertFalse("Applying a rule list cannot silently enable filtering", store.enabled());
        tapRow(instrumentation, screen, 5);
        AlertDialog exported = waitDialog(instrumentation, screen, null);
        capture(instrumentation, name + "-filter-export");
        instrumentation.runOnMainSync(() -> assertTrue(exported.getMessageTextView().getText().toString().contains("extra-fixture")));
        View[] exportedDecor = new View[1];
        instrumentation.runOnMainSync(() -> exportedDecor[0] = exported.getWindow().getDecorView());
        assertNotNull(exportedDecor[0]);
        tapDialogButton(instrumentation, exported, DialogInterface.BUTTON_NEGATIVE);
        await(instrumentation, () -> screen.getVisibleDialog() == null, "Export must close without changing the clipboard or rules");
        scenario(instrumentation, name + "-filter-export-dismissed");
        tapRowAfterDialogDismissal(instrumentation, screen, exported, exportedDecor[0], 6);
        scenario(instrumentation, name + "-filter-source-tapped");
        AlertDialog source = waitDialog(instrumentation, screen, null);
        instrumentation.runOnMainSync(() -> {
            assertTrue("The actual From Link dialog must open", hasVisibleDialogText(source.getWindow().getDecorView(),
                    LocaleController.getString(R.string.BananaFiltersFromLink)));
            assertEquals(LocaleController.getString(R.string.BananaFiltersSourceInfo),
                    source.getMessageTextView().getText().toString());
        });
        enterDialog(instrumentation, source, "https://evil.invalid/rules.json");
        tapDialogButton(instrumentation, source, DialogInterface.BUTTON_POSITIVE);
        AlertDialog rejected = waitDialog(instrumentation, screen, source);
        instrumentation.runOnMainSync(() -> assertEquals(LocaleController.getString(R.string.BananaFiltersSourceError), rejected.getMessageTextView().getText().toString()));
        assertEquals("Unsupported sources must not change rules", 2, store.rules().rules.size());
        capture(instrumentation, name + "-filter-source-error");
        tapDialogButton(instrumentation, rejected, DialogInterface.BUTTON_POSITIVE);
        await(instrumentation, () -> screen.getVisibleDialog() == null, "Source errors must remain dismissible");
    }

    private static void scenario(Instrumentation instrumentation, String name) {
        android.os.Bundle progress = new android.os.Bundle();
        progress.putString("stream", "[Banana scenario] " + name + " at " + SystemClock.uptimeMillis() + "ms\n");
        instrumentation.sendStatus(2, progress);
    }

    /** The adapter result can be updated several frames before the real
     * animated row replaces Loading. Capture only the actual final native row. */
    private static boolean finalRegexRowVisible(BananaFilterEditActivity editor) {
        String expected=LocaleController.getString(R.string.BananaFilterHidden);
        if (editor.listView==null || !editor.listView.hasWindowFocus() || !editor.listView.isShown() ||
                editor.listView.isComputingLayout() || editor.listView.getScrollState()!=androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE ||
                editor.listView.getItemAnimator()!=null && editor.listView.getItemAnimator().isRunning()) return false;
        for (int n=0;n<editor.listView.adapter.getItemCount();n++) {
            org.telegram.ui.Components.UItem item=editor.listView.adapter.getItem(n);
            if (!expected.contentEquals(item.text==null?"":item.text)) continue;
            View row=editor.listView.findViewByPosition(n);
            if (!(row instanceof org.telegram.ui.Cells.TextInfoPrivacyCell)) {
                editor.listView.scrollToPosition(n);
                return false;
            }
            android.widget.TextView text=((org.telegram.ui.Cells.TextInfoPrivacyCell)row).getTextView();
            Rect visible=new Rect();
            if (!text.isShown() || !text.isLaidOut() || !text.getGlobalVisibleRect(visible) ||
                    visible.height()<text.getHeight() || visible.width()<text.getWidth()) {
                editor.listView.scrollToPosition(n);
                return false;
            }
            return expected.contentEquals(text.getText()) && row.getAlpha()==1f && text.getAlpha()==1f;
        }
        return false;
    }

    private static void captureFinalRegexResult(Instrumentation instrumentation, BananaFilterEditActivity editor, String name) throws Exception {
        await(instrumentation, () -> finalRegexRowVisible(editor), "The actual final Hidden result row must be fully visible");
        java.util.concurrent.CountDownLatch committed=new java.util.concurrent.CountDownLatch(1);
        Runnable callback=committed::countDown;
        android.view.ViewTreeObserver observer=boundedImportCall("final regex row frame request", () -> {
            assertTrue("Final result row must still be visible",finalRegexRowVisible(editor));
            assertTrue(editor.listView.isHardwareAccelerated());
            android.view.ViewTreeObserver current=editor.listView.getViewTreeObserver();
            current.registerFrameCommitCallback(callback);
            editor.listView.invalidate();
            return current;
        }, true);
        try {
            assertTrue("Actual final regex result frame must commit",committed.await(15,java.util.concurrent.TimeUnit.SECONDS));
        } finally {
            boundedImportCall("final regex row frame cleanup", () -> {
                if(observer.isAlive())observer.unregisterFrameCommitCallback(callback);
                return null;
            },true);
        }
        assertTrue(boundedImportCall("final regex row active before capture",()->finalRegexRowVisible(editor),true));
        scenario(instrumentation,name);
        if (!"false".equalsIgnoreCase(InstrumentationRegistry.getArguments().getString("banana_capture_screenshots", "true"))) {
            File directory=instrumentation.getTargetContext().getExternalFilesDir("banana-smoke");
            assertNotNull(directory);assertTrue(directory.isDirectory()||directory.mkdirs());
            File target=new File(directory,name+".png"),partial=new File(directory,name+".png.partial");
            AtomicBoolean abandoned=new AtomicBoolean();
            try {
                boundedImportCall("actual final regex screenshot",()->{
                    Bitmap bitmap=instrumentation.getUiAutomation().takeScreenshot();
                    assertNotNull(bitmap);
                    try {
                        if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Screenshot cancelled");
                        try(FileOutputStream output=new FileOutputStream(partial)) {
                            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,output));
                        }
                        if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Screenshot cancelled");
                    } finally {
                        bitmap.recycle();
                        if(abandoned.get())partial.delete();
                    }
                    return null;
                },false);
                assertTrue(boundedImportCall("final regex row active after capture",()->finalRegexRowVisible(editor),true));
                assertTrue("Publish only completed final regex screenshot",partial.renameTo(target));
            } catch(RuntimeException|AssertionError error) {
                abandoned.set(true);partial.delete();throw error;
            }
        } else assertTrue(boundedImportCall("final regex row remains visible",()->finalRegexRowVisible(editor),true));
    }

    private static void capture(Instrumentation instrumentation, String name) throws Exception {
        scenario(instrumentation, name);
        instrumentation.waitForIdleSync();
        // Capture a rendered frame after native list/text changes, not the previous buffer.
        SystemClock.sleep(150);
        writeScreenshot(instrumentation, name);
    }

    private static void captureTop(Instrumentation instrumentation, UniversalFragment screen, String name) throws Exception {
        instrumentation.runOnMainSync(() -> screen.listView.scrollToPosition(0));
        await(instrumentation, () -> !screen.listView.isComputingLayout()
                        && screen.listView.findViewByPosition(0) != null
                        && screen.listView.getScrollState() == androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE,
                "The top of " + name + " must be visible before taking its screenshot");
        capture(instrumentation, name);
    }

    private static void writeScreenshot(Instrumentation instrumentation, String name) throws Exception {
        if ("false".equalsIgnoreCase(InstrumentationRegistry.getArguments().getString("banana_capture_screenshots", "true"))) {
            return;
        }
        File directory = instrumentation.getTargetContext().getExternalFilesDir("banana-smoke");
        assertNotNull(directory);
        assertTrue(directory.isDirectory() || directory.mkdirs());
        Bitmap screenshot = instrumentation.getUiAutomation().takeScreenshot();
        assertNotNull(screenshot);
        try (FileOutputStream output = new FileOutputStream(new File(directory, name + ".png"))) {
            assertTrue(screenshot.compress(Bitmap.CompressFormat.PNG, 100, output));
        } finally {
            screenshot.recycle();
        }
    }

    private static void await(Instrumentation instrumentation, BooleanSupplier condition, String message) {
        await(instrumentation, condition, message, 15000);
    }

    private static void await(Instrumentation instrumentation, BooleanSupplier condition, String message, long timeoutMs) {
        long deadline = SystemClock.uptimeMillis() + timeoutMs;
        AtomicBoolean ready = new AtomicBoolean();
        while (SystemClock.uptimeMillis() < deadline) {
            instrumentation.runOnMainSync(() -> ready.set(condition.getAsBoolean()));
            if (ready.get()) return;
            SystemClock.sleep(50);
        }
        String[] state = {""};
        instrumentation.runOnMainSync(() -> {
            LaunchActivity activity = LaunchActivity.instance;
            if (activity != null && activity.getActionBarLayout() != null) {
                org.telegram.ui.ActionBar.BaseFragment last = activity.getActionBarLayout().getLastFragment();
                state[0] = "; last=" + (last == null ? "none" : last.getClass().getSimpleName()) +
                        "; depth=" + activity.getActionBarLayout().getFragmentStack().size() +
                        "; transition=" + activity.getActionBarLayout().isTransitionAnimationInProgress();
            }
        });
        // Skip waitForIdleSync here: a screen that keeps animating never lets the main thread go idle,
        // and waiting for it would hang the whole suite instead of failing this test.
        String failure = "failure-" + java.util.UUID.randomUUID();
        scenario(instrumentation, failure);
        try { writeScreenshot(instrumentation, failure); }
        catch (Exception | AssertionError ignored) { }
        fail(message + state[0]);
    }

}

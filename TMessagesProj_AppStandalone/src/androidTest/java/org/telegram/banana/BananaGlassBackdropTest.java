package org.telegram.banana;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Matrix;
import android.graphics.LinearGradient;
import android.graphics.Shader;
import android.graphics.Paint;
import android.graphics.RecordingCanvas;
import android.graphics.RectF;
import android.graphics.RenderNode;
import android.view.View;
import android.widget.FrameLayout;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LiteMode;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessageObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.TLGen_Peer_peerUser;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.messenger.banana.BananaConfig;
import org.telegram.messenger.banana.BananaGlassStyle;
import org.telegram.ui.ActionBar.MessageDrawable;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.Components.blur3.BananaBubbleBackdrop;
import org.telegram.utils.glass.source.GlassSource;
import org.telegram.utils.glass.source.GlassSourceBitmap;
import org.telegram.utils.glass.source.GlassSourceColor;
import org.telegram.utils.glass.source.GlassSourceCrossfade;
import org.telegram.utils.glass.source.GlassSourceWrapped;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

import static org.junit.Assert.*;

public class BananaGlassBackdropTest {
    @Test
    public void documentAccessibilityTypeUsesOriginalExtensionOrMimeFallback() throws Exception {
        Class<?> provider = Class.forName("org.telegram.ui.Cells.ChatMessageAccessibilityNodeProvider");
        Method method = provider.getDeclaredMethod("getDocumentAccessibilityType",
                org.telegram.tgnet.TLRPC.Document.class, String.class);
        method.setAccessible(true);
        org.telegram.tgnet.TLRPC.TL_document unnamed = new org.telegram.tgnet.TLRPC.TL_document();
        unnamed.mime_type = "application/pdf";
        assertEquals("APPLICATION/PDF", method.invoke(null, unnamed, ""));
        assertEquals("APK", method.invoke(null, unnamed, "example.apk"));
    }

    @Test
    public void documentMetadataStaysOneLineAndWithinTransferReserve() throws Exception {
        Method method = ChatMessageCell.class.getDeclaredMethod("createDocumentInfoLayout",
                String.class, String.class, android.text.TextPaint.class, int.class);
        method.setAccessible(true);
        android.text.TextPaint paint = new android.text.TextPaint(Paint.ANTI_ALIAS_FLAG);
        paint.setTextSize(AndroidUtilities.dp(12));
        int width = AndroidUtilities.dp(250);
        android.text.StaticLayout wide = (android.text.StaticLayout) method.invoke(null, "24.8 МБ", "APK", paint, width);
        assertEquals("24.8 МБ · APK", wide.getText().toString());
        assertEquals(1, wide.getLineCount());
        assertTrue(wide.getWidth() >= paint.measureText("000.0 mm / 24.8 МБ"));
        android.text.StaticLayout noExtension = (android.text.StaticLayout) method.invoke(null, "5 KB", "", paint, width);
        assertEquals("5 KB", noExtension.getText().toString());
        paint.setTextSize(AndroidUtilities.dp(20));
        // Width derived from the active font, not screen density: the extension
        // fits but the combination does not. The old END ellipsis lost PDF.
        int extensionOnlyWidth = AndroidUtilities.dp(30) + (int) Math.ceil(paint.measureText("PDF"));
        for (String size : new String[]{"4 KB", "٢٤ ميغابايت"}) {
            assertTrue(paint.measureText(size + " · PDF") > extensionOnlyWidth - AndroidUtilities.dp(30));
            android.text.StaticLayout constrained = (android.text.StaticLayout) method.invoke(null,
                    size, "PDF", paint, extensionOnlyWidth);
            assertEquals("PDF", constrained.getText().toString());
            assertEquals(1, constrained.getLineCount());
            assertTrue(constrained.getLineWidth(0) <= constrained.getWidth());
            assertTrue(constrained.getWidth() <= extensionOnlyWidth - AndroidUtilities.dp(30) + AndroidUtilities.dp(6));
        }
        int narrow = AndroidUtilities.dp(90);
        android.text.StaticLayout rtl = (android.text.StaticLayout) method.invoke(null, "٢٤ ميغابايت",
                "APPLICATION/OCTET-STREAM", paint, narrow);
        assertTrue(rtl.getLineCount() <= 1);
        assertTrue(rtl.getWidth() <= narrow - AndroidUtilities.dp(30) + AndroidUtilities.dp(6));
        android.text.StaticLayout tiny = (android.text.StaticLayout) method.invoke(null, "5 KB", "ZIP", paint, 0);
        assertTrue(tiny.getWidth() > 0);
    }

    @Test
    public void rectangularRecordingPreservesAspectRatioAndScaledDrawingCoordinates() {
        GlassSourceBitmap source = new GlassSourceBitmap();
        Canvas recording = source.beginRecording(120, 160);
        recording.drawColor(Color.BLUE);
        source.endRecording();
        Bitmap full = source.getBitmap();
        assertEquals(120, full.getWidth());
        assertEquals(160, full.getHeight());
        assertFalse(source.inRecording());

        recording = source.beginRecording(120, 160, 2);
        recording.drawColor(Color.BLUE);
        Paint paint = new Paint();
        paint.setColor(Color.RED);
        recording.drawRect(60, 80, 120, 160, paint);
        source.endRecording();
        Bitmap scaled = source.getBitmap();
        try {
            assertEquals(60, scaled.getWidth());
            assertEquals(80, scaled.getHeight());
            assertEquals(Color.BLUE, scaled.getPixel(15, 20));
            assertEquals("The lower-right logical quadrant must survive downsampling", Color.RED, scaled.getPixel(45, 60));
        } finally {
            source.setBitmap(null);
            full.recycle();
            scaled.recycle();
        }
    }

    @Test
    public void generationsFollowBitmapContentCoordinatesAndNestedCompositeSources() {
        GlassSourceBitmap bitmapSource = new GlassSourceBitmap();
        Bitmap bitmap = Bitmap.createBitmap(4, 6, Bitmap.Config.ARGB_8888);
        try {
            bitmapSource.setBitmap(bitmap);
            bitmapSource.setParentSize(40, 60);
            GlassSourceWrapped inner = new GlassSourceWrapped();
            inner.setSource(bitmapSource);
            GlassSourceWrapped outer = new GlassSourceWrapped();
            outer.setSource(inner);
            long generation = outer.getGenerationId();
            assertEquals(generation, outer.getGenerationId());
            bitmap.eraseColor(Color.RED);
            generation = changed(outer, generation);
            bitmapSource.getMatrix().postTranslate(3, 7);
            generation = changed(outer, generation);
            bitmapSource.setParentSize(80, 60);
            generation = changed(outer, generation);
            Matrix replacement = new Matrix();
            replacement.setScale(2, 3);
            bitmapSource.setMatrix(replacement);
            generation = changed(outer, generation);
            bitmapSource.setPlacement((bw, bh, w, h, matrix) -> matrix.setScale(2, 3));
            generation = changed(outer, generation); // placement identity matters for every paint size
            assertEquals(generation, outer.getGenerationId());

            GlassSourceColor from = new GlassSourceColor();
            from.setColor(Color.RED);
            GlassSourceColor to = new GlassSourceColor();
            to.setColor(Color.BLUE);
            GlassSourceCrossfade crossfade = new GlassSourceCrossfade(from, to);
            inner.setSource(crossfade);
            generation = changed(outer, generation);
            crossfade.setProgress(0.5f);
            generation = changed(outer, generation);
            to.setColor(Color.GREEN);
            generation = changed(outer, generation);
            inner.setSource(new GlassSourceCrossfade(from, to));
            changed(outer, generation);
        } finally {
            bitmapSource.setBitmap(null);
            bitmap.recycle();
        }
    }

    @Test
    public void backdropReusesUnchangedCapturesAndRefreshesContentPositionAndShape() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = prepare();
            FrameLayout root = new FrameLayout(context);
            View cell = new View(context);
            root.addView(cell);
            root.layout(0, 0, 600, 800);
            cell.layout(20, 30, 420, 330);
            MessageDrawable shape = shape();
            CountingSource source = new CountingSource();
            GlassSourceWrapped inner = new GlassSourceWrapped();
            inner.setSource(source);
            GlassSourceWrapped outer = new GlassSourceWrapped();
            outer.setSource(inner);
            BananaBubbleBackdrop renderer = new BananaBubbleBackdrop();
            RenderNode frame = new RenderNode("glass regression frame");
            int oldRadius = SharedConfig.bubbleRadius;
            try {
                SharedConfig.bubbleRadius = 18;
                draw(renderer, frame, cell, root, outer, shape);
                assertEquals(1, source.draws);
                assertEquals(67, node(renderer, "backdrop").getWidth());
                assertEquals(35, node(renderer, "backdrop").getHeight());
                assertArrayEquals("Capture coordinates must stay in wallpaper space after downsampling",
                        new float[]{0, 0, 67, 103f / 3}, source.mappedBounds, 0.01f);
                draw(renderer, frame, cell, root, outer, shape);
                assertEquals("An unrelated frame must reuse the existing capture", 1, source.draws);
                source.generation++;
                draw(renderer, frame, cell, root, outer, shape);
                assertEquals(2, source.draws);
                cell.setTranslationY(1.5f);
                draw(renderer, frame, cell, root, outer, shape);
                assertEquals(3, source.draws);
                shape.setRoundRadius(AndroidUtilities.dp(7));
                draw(renderer, frame, cell, root, outer, shape);
                assertEquals(4, source.draws);
                shape.setRoundRadius(0);
                shape.setTop(0, 600, 800, true, false);
                draw(renderer, frame, cell, root, outer, shape);
                assertEquals(5, source.draws);
                SharedConfig.bubbleRadius = 0;
                draw(renderer, frame, cell, root, outer, shape);
                assertNull("Square corners keep the blur without a zero-thickness refraction effect", field(renderer, "effect"));
                renderer.release();
                assertFalse(node(renderer, "backdrop").hasDisplayList());
                assertFalse(node(renderer, "lens").hasDisplayList());
            } finally {
                SharedConfig.bubbleRadius = oldRadius;
                renderer.release();
                frame.discardDisplayList();
            }
        });
    }

    @Test
    public void geometryUsesGroupedCornersAndPreservesTheNativeTailBody() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            prepare();
            int oldRadius = SharedConfig.bubbleRadius;
            try {
                SharedConfig.bubbleRadius = 18;
                MessageDrawable shape = shape();
                shape.setBounds(0, 0, AndroidUtilities.dp(200), AndroidUtilities.dp(120));
                RectF body = new RectF();
                float[] radii = new float[4];
                shape.setTop(0, 600, 800, true, false);
                shape.getGlassGeometry(body, radii);
                assertEquals(AndroidUtilities.dp(8), body.left, 0);
                assertEquals(AndroidUtilities.dp(200) - AndroidUtilities.dp(2), body.right, 0);
                assertEquals(AndroidUtilities.dp(6), radii[0], 0);
                assertEquals(AndroidUtilities.dp(18), radii[1], 0);
                shape.setBotButtonsBottom(true);
                shape.getGlassGeometry(body, radii);
                assertEquals(AndroidUtilities.dp(6), radii[2], 0);

                MessageDrawable media = new MessageDrawable(MessageDrawable.TYPE_MEDIA, true, false);
                media.setBounds(0, 0, AndroidUtilities.dp(200), AndroidUtilities.dp(120));
                media.setTop(0, 600, 800, false, false);
                media.getGlassGeometry(body, radii);
                assertEquals(AndroidUtilities.dp(18), radii[2], 0);
                media.setTop(0, 600, 800, false, true);
                media.getGlassGeometry(body, radii);
                assertEquals(AndroidUtilities.dp(6), radii[2], 0);
            } finally {
                SharedConfig.bubbleRadius = oldRadius;
            }
        });
    }

    @Test
    public void hidingACellReleasesItsCaptureAndCompactModeDoesNotRecreateIt() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            Context context = prepare();
            SharedPreferences accountPrefs = MessagesController.getMainSettings(0);
            SharedPreferences globalPrefs = MessagesController.getGlobalMainSettings();
            Map<String, ?> oldAccount = accountPrefs.getAll();
            Map<String, ?> oldGlobal = globalPrefs.getAll();
            int oldAccountId = UserConfig.selectedAccount;
            int oldFlags = LiteMode.getValue(true);
            int oldPowerSaver = LiteMode.getPowerSaverLevel();
            boolean[] compact = {false};
            ChatMessageCell cell = new ChatMessageCell(context, 0) {
                @Override public boolean isCompactMode() { return compact[0]; }
            };
            FrameLayout root = new FrameLayout(context);
            root.addView(cell);
            root.layout(0, 0, 600, 800);
            cell.layout(20, 30, 420, 330);
            cell.currentBackgroundDrawable = shape();
            CountingSource source = new CountingSource();
            cell.setDelegate(new ChatMessageCell.ChatMessageCellDelegate() {
                @Override public GlassSource getBananaWallpaperSource() { return source; }
                @Override public View getBananaWallpaperRoot() { return root; }
            });
            RenderNode frame = new RenderNode("glass cell regression");
            try {
                UserConfig.selectedAccount = 0;
                BananaConfig.set(0, BananaConfig.Option.GLASS_BUBBLES, true);
                BananaConfig.set(0, BananaConfig.Option.POWER_SAVING, false);
                LiteMode.setPowerSaverLevel(0);
                LiteMode.setAllFlags(oldFlags | LiteMode.FLAG_LIQUID_GLASS);
                assertTrue(LiteMode.isEnabled(LiteMode.FLAG_LIQUID_GLASS));
                drawCell(frame, cell);
                assertEquals("Positive control: an ordinary bubble captures wallpaper", 1, source.draws);
                BananaBubbleBackdrop renderer = (BananaBubbleBackdrop) cellField(cell, "bananaBubbleBackdrop");
                assertNotNull(renderer);
                cell.onVisibilityAggregated(false);
                assertNull(cellField(cell, "bananaBubbleBackdrop"));
                assertFalse(node(renderer, "backdrop").hasDisplayList());
                assertFalse(node(renderer, "lens").hasDisplayList());
                compact[0] = true;
                drawCell(frame, cell);
                assertEquals("Compact mode must not put the removed bubble back as a lens", 1, source.draws);
                assertNull(cellField(cell, "bananaBubbleBackdrop"));
            } finally {
                cell.onVisibilityAggregated(false);
                frame.discardDisplayList();
                LiteMode.setAllFlags(oldFlags);
                LiteMode.setPowerSaverLevel(oldPowerSaver);
                restoreBoolean(accountPrefs, oldAccount, BananaConfig.Option.GLASS_BUBBLES.key);
                restoreBoolean(accountPrefs, oldAccount, BananaConfig.Option.POWER_SAVING.key);
                restoreInt(globalPrefs, oldGlobal, "lite_mode6");
                restoreInt(globalPrefs, oldGlobal, "lite_mode_battery_level");
                UserConfig.selectedAccount = oldAccountId;
            }
        });
    }

    @Test
    public void joinedDocumentMediaShapeHasGlassRimOnlyWhenEnabled() {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(() -> {
            prepare();
            SharedPreferences prefs = MessagesController.getMainSettings(0);
            Map<String, ?> old = prefs.getAll();
            Bitmap bitmap = Bitmap.createBitmap(240, 160, Bitmap.Config.ARGB_8888);
            MessageDrawable card = new MessageDrawable(MessageDrawable.TYPE_MEDIA, false, false);
            card.overrideColor = Color.WHITE;
            card.setBounds(7, 11, 208, 114);
            card.setTop(0, 600, 800, true, true);
            try {
                BananaConfig.setGlassBubbleRimTop(0, 95);
                BananaConfig.setGlassBubbleRimSides(0, 20);
                BananaConfig.setGlassBubbleRimBottom(0, 55);
                BananaConfig.set(0, BananaConfig.Option.GLASS_BUBBLES, false);
                card.drawGlassContentCardRim(new Canvas(bitmap), null, 0);
                assertEquals(0, paintedPixels(bitmap));
                BananaConfig.set(0, BananaConfig.Option.GLASS_BUBBLES, true);
                MessageDrawable.PathDrawParams cache = new MessageDrawable.PathDrawParams();
                card.drawGlassContentCardRim(new Canvas(bitmap), cache, 0);
                int pixels = paintedPixels(bitmap);
                assertTrue("Document card gets actual native rim pixels", pixels > 0);
                assertTrue("The border must not fill the card or obscure its content", pixels < bitmap.getWidth() * bitmap.getHeight() / 4);
                Shader shader = ((Paint) field(card, "glassRimPaint")).getShader();
                Matrix reused = (Matrix) field(card, "glassRimMatrix");
                assertNotNull(shader);
                assertNotNull(reused);
                assertRimGeometryAndPixels(card, cache, bitmap, shader, 95, 20, 55);

                // A shared drawable is moved/resized by each message. Geometry
                // must change without recreating either the gradient or Matrix.
                card.setBounds(17, 29, 205, 149);
                card.setAlpha(137);
                bitmap.eraseColor(Color.TRANSPARENT);
                card.drawGlassContentCardRim(new Canvas(bitmap), cache, 0);
                assertSame(shader, ((Paint) field(card, "glassRimPaint")).getShader());
                assertSame(reused, field(card, "glassRimMatrix"));
                assertRimGeometryAndPixels(card, cache, bitmap, shader, 95, 20, 55);

                // A new strength must rebuild the unit gradient and apply the
                // existing vertical transform even when the bounds are unchanged.
                BananaConfig.setGlassBubbleRimTop(0, 60);
                bitmap.eraseColor(Color.TRANSPARENT);
                card.drawGlassContentCardRim(new Canvas(bitmap), cache, 0);
                Shader changedShader = ((Paint) field(card, "glassRimPaint")).getShader();
                assertNotSame(shader, changedShader);
                assertSame(reused, field(card, "glassRimMatrix"));
                assertRimGeometryAndPixels(card, cache, bitmap, changedShader, 60, 20, 55);
                assertCaptionedVisualMediaIsNotAContentCard();
            } finally {
                bitmap.recycle();
                restoreBoolean(prefs, old, BananaConfig.Option.GLASS_BUBBLES.key);
                restoreInt(prefs, old, "bananaGlassBubbleRimTop");
                restoreInt(prefs, old, "bananaGlassBubbleRimSides");
                restoreInt(prefs, old, "bananaGlassBubbleRimBottom");
            }
        });
    }

    private static void assertRimGeometryAndPixels(MessageDrawable card, MessageDrawable.PathDrawParams cache,
                                                   Bitmap actual, Shader shader, int top, int sides, int bottom) {
        Matrix actualMatrix = new Matrix();
        assertTrue("The cached unit gradient must have a native matrix", shader.getLocalMatrix(actualMatrix));
        float[] points = {0f, 0f, 0f, 0.5f, 0f, 1f};
        actualMatrix.mapPoints(points);
        assertEquals(card.getBounds().top, points[1], 0.01f);
        assertEquals((card.getBounds().top + card.getBounds().bottom) / 2f, points[3], 0.01f);
        assertEquals(card.getBounds().bottom, points[5], 0.01f);

        // Compare the exact pre-optimization gradient and native path, not a
        // hand-drawn substitute. Small interpolation rounding is admissible.
        Bitmap expected = Bitmap.createBitmap(actual.getWidth(), actual.getHeight(), Bitmap.Config.ARGB_8888);
        try {
            Paint reference = new Paint(Paint.ANTI_ALIAS_FLAG);
            reference.setStyle(Paint.Style.STROKE);
            reference.setStrokeWidth(Math.max(1f, AndroidUtilities.dpf2(0.8f)));
            reference.setAlpha(card.getAlpha());
            reference.setShader(new LinearGradient(0, card.getBounds().top, 0, card.getBounds().bottom,
                    new int[]{BananaGlassStyle.highlightColor(top), BananaGlassStyle.highlightColor(sides),
                            BananaGlassStyle.highlightColor(bottom)}, new float[]{0f, 0.5f, 1f}, Shader.TileMode.CLAMP));
            new Canvas(expected).drawPath(card.makePath(cache), reference);
            int[] a = new int[actual.getWidth() * actual.getHeight()];
            int[] e = new int[a.length];
            actual.getPixels(a, 0, actual.getWidth(), 0, 0, actual.getWidth(), actual.getHeight());
            expected.getPixels(e, 0, expected.getWidth(), 0, 0, expected.getWidth(), expected.getHeight());
            int maximumAlphaDifference = 0;
            for (int k = 0; k < a.length; k++) {
                maximumAlphaDifference = Math.max(maximumAlphaDifference,
                        Math.abs(Color.alpha(a[k]) - Color.alpha(e[k])));
            }
            assertTrue("Normalized gradient changed native rim alpha by " + maximumAlphaDifference,
                    maximumAlphaDifference <= 2);
        } finally { expected.recycle(); }
    }

    private static MessageObject captionedMessage(TLRPC.MessageMedia media) {
        TLRPC.TL_message raw = new TLRPC.TL_message();
        raw.id = 17;
        raw.date = 1000;
        raw.message = "captioned test message";
        raw.peer_id = new TLGen_Peer_peerUser();
        raw.peer_id.user_id = 42;
        raw.from_id = new TLGen_Peer_peerUser();
        raw.from_id.user_id = 42;
        raw.flags = TLRPC.MESSAGE_FLAG_HAS_FROM_ID;
        if (media != null) {
            raw.media = media;
            raw.grouped_id = 77;
            raw.flags |= TLRPC.MESSAGE_FLAG_HAS_MEDIA;
        }
        return new MessageObject(0, raw, false, false);
    }

    private static void assertCaptionedVisualMediaIsNotAContentCard() {
        try {
            Method eligible = ChatMessageCell.class.getDeclaredMethod("isBananaContentCard",
                    MessageObject.class, boolean.class, int.class);
            eligible.setAccessible(true);
            Field documentType = ChatMessageCell.class.getDeclaredField("DOCUMENT_ATTACH_TYPE_DOCUMENT");
            documentType.setAccessible(true);
            int document = documentType.getInt(null);
            Field videoType = ChatMessageCell.class.getDeclaredField("DOCUMENT_ATTACH_TYPE_VIDEO");
            videoType.setAccessible(true);
            int video = videoType.getInt(null);

            TLRPC.TL_messageMediaPhoto photo = new TLRPC.TL_messageMediaPhoto();
            TLRPC.TL_photo photoData = new TLRPC.TL_photo();
            photoData.id = 123;
            photo.photo = photoData;
            photo.flags = 1;
            MessageObject photoMessage = captionedMessage(photo);
            assertEquals(MessageObject.TYPE_PHOTO, photoMessage.type);
            assertFalse("Joined photo with a caption is not a content card",
                    (Boolean) eligible.invoke(null, photoMessage, false, 0));

            TLRPC.TL_document videoData = new TLRPC.TL_document();
            videoData.id = 124;
            videoData.mime_type = "video/mp4";
            videoData.file_reference = new byte[0];
            TLRPC.TL_documentAttributeVideo dimensions = new TLRPC.TL_documentAttributeVideo();
            dimensions.w = 320; dimensions.h = 240; dimensions.duration = 1;
            videoData.attributes.add(dimensions);
            TLRPC.TL_messageMediaDocument videoMedia = new TLRPC.TL_messageMediaDocument();
            videoMedia.document = videoData;
            videoMedia.flags = 1;
            MessageObject videoMessage = captionedMessage(videoMedia);
            assertEquals(MessageObject.TYPE_VIDEO, videoMessage.type);
            assertFalse("Joined captioned video stays visual even when background says text",
                    (Boolean) eligible.invoke(null, videoMessage, false, video));
            assertFalse("Visual type wins even over an ambiguous document attachment",
                    (Boolean) eligible.invoke(null, videoMessage, false, document));

            MessageObject text = captionedMessage(null);
            assertEquals(MessageObject.TYPE_TEXT, text.type);
            assertTrue((Boolean) eligible.invoke(null, text, false, 0));
            assertFalse("Visual attachment aliases must stay excluded",
                    (Boolean) eligible.invoke(null, text, false, video));

            TLRPC.TL_document fileData = new TLRPC.TL_document();
            fileData.id = 125;
            fileData.mime_type = "application/pdf";
            fileData.file_reference = new byte[0];
            TLRPC.TL_messageMediaDocument fileMedia = new TLRPC.TL_messageMediaDocument();
            fileMedia.document = fileData;
            fileMedia.flags = 1;
            MessageObject file = captionedMessage(fileMedia);
            assertEquals(MessageObject.TYPE_FILE, file.type);
            assertTrue("Joined real document card remains eligible",
                    (Boolean) eligible.invoke(null, file, true, document));

            for (boolean voice : new boolean[]{true, false}) {
                TLRPC.TL_document audioData = new TLRPC.TL_document();
                audioData.id = voice ? 126 : 127;
                audioData.mime_type = voice ? "audio/ogg" : "audio/mpeg";
                audioData.file_reference = new byte[0];
                TLRPC.TL_documentAttributeAudio audio = new TLRPC.TL_documentAttributeAudio();
                audio.voice = voice;
                audio.duration = 1;
                audioData.attributes.add(audio);
                TLRPC.TL_messageMediaDocument audioMedia = new TLRPC.TL_messageMediaDocument();
                audioMedia.document = audioData;
                audioMedia.flags = 1;
                MessageObject audioMessage = captionedMessage(audioMedia);
                assertEquals(voice ? MessageObject.TYPE_VOICE : MessageObject.TYPE_MUSIC, audioMessage.type);
                Field audioType = ChatMessageCell.class.getDeclaredField(voice
                        ? "DOCUMENT_ATTACH_TYPE_AUDIO" : "DOCUMENT_ATTACH_TYPE_MUSIC");
                audioType.setAccessible(true);
                assertTrue("Actual " + (voice ? "voice" : "music") + " content card remains eligible",
                        (Boolean) eligible.invoke(null, audioMessage, true, audioType.getInt(null)));
            }
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static int paintedPixels(Bitmap bitmap) {
        int count = 0;
        for (int y = 0; y < bitmap.getHeight(); y++) {
            for (int x = 0; x < bitmap.getWidth(); x++) {
                if (Color.alpha(bitmap.getPixel(x, y)) != 0) count++;
            }
        }
        return count;
    }

    private static Context prepare() {
        ApplicationLoader.postInitApplication();
        assertFalse("Use a fresh emulator without a signed-in account", UserConfig.getInstance(0).isClientActivated());
        return InstrumentationRegistry.getInstrumentation().getTargetContext();
    }

    private static MessageDrawable shape() {
        MessageDrawable shape = new MessageDrawable(MessageDrawable.TYPE_TEXT, false, false);
        shape.shadow = false;
        shape.overrideColor = Color.WHITE;
        shape.setBounds(7, 11, 208, 114);
        shape.setTop(0, 600, 800, false, false);
        return shape;
    }

    private static long changed(GlassSource source, long previous) {
        long current = source.getGenerationId();
        assertNotEquals(previous, current);
        assertEquals("No mutation must keep the same generation", current, source.getGenerationId());
        return current;
    }

    private static void draw(BananaBubbleBackdrop renderer, RenderNode frame, View cell,
                             View root, GlassSource source, MessageDrawable shape) {
        RecordingCanvas canvas = frame.beginRecording(600, 800);
        try {
            assertTrue(renderer.draw(canvas, cell, root, source, shape, new MessageDrawable.PathDrawParams()));
        } finally {
            frame.endRecording();
        }
    }

    private static void drawCell(RenderNode frame, ChatMessageCell cell) {
        RecordingCanvas canvas = frame.beginRecording(600, 800);
        try {
            Method draw = ChatMessageCell.class.getDeclaredMethod("drawBananaMessageBackground",
                    Canvas.class, MessageDrawable.PathDrawParams.class, Paint.class);
            draw.setAccessible(true);
            draw.invoke(cell, canvas, new MessageDrawable.PathDrawParams(), null);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        } finally {
            frame.endRecording();
        }
    }

    private static Object field(Object object, String name) {
        try {
            Field field = object.getClass().getDeclaredField(name);
            field.setAccessible(true);
            return field.get(object);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static Object cellField(ChatMessageCell cell, String name) {
        try {
            Field field = ChatMessageCell.class.getDeclaredField(name);
            field.setAccessible(true);
            return field.get(cell);
        } catch (ReflectiveOperationException error) {
            throw new AssertionError(error);
        }
    }

    private static RenderNode node(BananaBubbleBackdrop renderer, String name) {
        return (RenderNode) field(renderer, name);
    }

    private static void restoreBoolean(SharedPreferences prefs, Map<String, ?> old, String key) {
        SharedPreferences.Editor editor = prefs.edit().remove(key);
        if (old.get(key) instanceof Boolean) editor.putBoolean(key, (Boolean) old.get(key));
        editor.apply();
    }

    private static void restoreInt(SharedPreferences prefs, Map<String, ?> old, String key) {
        SharedPreferences.Editor editor = prefs.edit().remove(key);
        if (old.get(key) instanceof Integer) editor.putInt(key, (Integer) old.get(key));
        editor.apply();
    }

    private static final class CountingSource implements GlassSource {
        int draws;
        long generation;
        float[] mappedBounds;
        final Paint paint = new Paint();

        @Override public long getGenerationId() { return generation; }

        @Override public void draw(Canvas canvas, float left, float top, float right, float bottom) {
            draws++;
            Matrix matrix = new Matrix();
            canvas.getMatrix(matrix);
            mappedBounds = new float[]{left, top, right, bottom};
            matrix.mapPoints(mappedBounds);
            paint.setColor(Color.BLUE);
            canvas.drawRect(left, top, right, bottom, paint);
        }
    }
}

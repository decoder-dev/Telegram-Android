package org.telegram.banana;

import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.ViewTreeObserver;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.widget.LinearLayout;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.banana.BananaDocumentInk;
import org.telegram.messenger.banana.BananaPalette;
import org.telegram.messenger.banana.BananaThemePolicy;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.TLGen_Peer_peerUser;
import org.telegram.tlgen.TLGen_User;
import org.telegram.tlgen.TLGen_User_user;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.RadialProgress2;
import org.telegram.ui.Components.ReplyMessageLine;
import org.telegram.ui.Components.MediaActionDrawable;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Business.BusinessBotButton;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** Production cells and accessory in an attached, local-only fixture; not an authenticated chat. */
public class DialogSignatureFixtureTest {
    private static final long PEER=40000000042L, BOT=40000000043L;
    private static final String AUTHOR="Alex", BOT_NAME="Studio Bot", REPLY="Local reply to the document";
    private static final String FILE="Quarterly-архив-مستند-very-long-filename-with-signature-and-build-metadata.pdf";
    private static final String[] PALETTES={"Classic White","Banana Cream","Banana Graphite","Classic Black"};

    private static final long MAIN_TIMEOUT_MS=15000, IO_TIMEOUT_MS=15000, FIXTURE_TIMEOUT_MS=30000;

    private static void phase(Instrumentation i,String name) {
        Bundle status=new Bundle();
        status.putString("stream","[Dialog signature] "+name+" at "+SystemClock.uptimeMillis()+"ms\n");
        i.sendStatus(2,status);
    }

    private static <T> T result(FutureTask<T> task,long timeout,String operation,boolean interrupt) {
        try {return task.get(timeout,TimeUnit.MILLISECONDS);}
        catch(TimeoutException e) {
            task.cancel(interrupt);
            throw new AssertionError("Timed out waiting for "+operation+" after "+timeout+"ms",e);
        } catch(InterruptedException e) {
            task.cancel(interrupt);Thread.currentThread().interrupt();
            throw new AssertionError("Interrupted waiting for "+operation,e);
        } catch(ExecutionException e) {
            Throwable cause=e.getCause();
            if(cause instanceof AssertionError)throw (AssertionError)cause;
            if(cause instanceof RuntimeException)throw (RuntimeException)cause;
            throw new AssertionError(operation+" failed",cause);
        }
    }

    // Do not wait for unrelated launch/theme/HWUI or looper idleness. Every
    // actual UI operation, including cleanup, has a finite deadline.
    private static <T> T mainCall(Callable<T> operation,long timeout,String description) {
        FutureTask<T> task=new FutureTask<>(operation);
        assertTrue("Unable to post "+description,new Handler(Looper.getMainLooper()).post(task));
        return result(task,timeout,description,false);
    }

    private static void onMain(String description,Runnable operation) {
        mainCall(()->{operation.run();return null;},MAIN_TIMEOUT_MS,description);
    }

    private static <T> T ioCall(String description,Callable<T> operation) {
        FutureTask<T> task=new FutureTask<>(operation);
        Thread worker=new Thread(task,"qa-dialog-signature");worker.setDaemon(true);worker.start();
        return result(task,IO_TIMEOUT_MS,description,true);
    }

    private static long remaining(long deadline,String description) {
        long value=deadline-SystemClock.uptimeMillis();
        assertTrue("Timed out waiting for "+description,value>0);
        return value;
    }

    private static LaunchActivity awaitHost(Instrumentation i) {
        ioCall("launch unsigned activity",()->{
            i.getTargetContext().startActivity(new Intent(i.getTargetContext(),LaunchActivity.class)
                    .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            return null;
        });
        long deadline=SystemClock.uptimeMillis()+60000;
        while(SystemClock.uptimeMillis()<deadline) {
            LaunchActivity host=mainCall(()->{
                LaunchActivity a=LaunchActivity.instance;
                if(a==null||a.isFinishing()||!a.hasWindowFocus()||a.getWindow()==null||
                        !a.getWindow().getDecorView().isLaidOut())return null;
                return a;
            },Math.min(MAIN_TIMEOUT_MS,remaining(deadline,"unsigned activity")),"unsigned activity");
            if(host!=null)return host;
            SystemClock.sleep(Math.min(50,Math.max(0,deadline-SystemClock.uptimeMillis())));
        }
        throw new AssertionError("Unsigned fixture activity did not become visible");
    }

    private static int awaitPaneWidth(Dialog dialog,LinearLayout pane,String description) {
        long deadline=SystemClock.uptimeMillis()+FIXTURE_TIMEOUT_MS;
        while(SystemClock.uptimeMillis()<deadline) {
            int width=mainCall(()->{
                if(dialog==null||!dialog.isShowing()||dialog.getWindow()==null||
                        !dialog.getWindow().getDecorView().hasWindowFocus()||!laidOut(pane))return 0;
                return pane.getWidth();
            },Math.min(MAIN_TIMEOUT_MS,remaining(deadline,description)),description+" measured pane");
            if(width>0)return width;
            SystemClock.sleep(Math.min(50,Math.max(0,deadline-SystemClock.uptimeMillis())));
        }
        throw new AssertionError("Actual dialog pane did not lay out: "+description);
    }

    private static boolean laidOut(View view) {
        return view!=null&&view.isAttachedToWindow()&&view.isShown()&&view.isLaidOut()&&
                !view.isLayoutRequested()&&view.getWidth()>0&&view.getHeight()>0;
    }

    private static void geometry(StringBuilder result,View view) {
        result.append(view.getLeft()).append(':').append(view.getTop()).append(':')
                .append(view.getRight()).append(':').append(view.getBottom()).append(':')
                .append(view.getTranslationX()).append(':').append(view.getTranslationY()).append(':')
                .append(view.getAlpha()).append(';');
    }

    /** Actual bound production cell/layout geometry, not a timer or a proxy mock. Must run on main. */
    private static String fixtureSnapshot(Dialog dialog,ChatMessageCell doc,ChatMessageCell reply,BusinessBotButton bar) {
        if(dialog==null||!dialog.isShowing()||dialog.getWindow()==null)return null;
        View decor=dialog.getWindow().getDecorView();
        if(!decor.isAttachedToWindow()||!decor.hasWindowFocus()||!decor.isLaidOut()||
                !laidOut(doc)||!laidOut(reply)||!laidOut(bar))return null;
        if(doc.getMessageObject()==null||reply.getMessageObject()==null||
                doc.getMessageObject().getId()!=101||reply.getMessageObject().getId()!=102||
                doc.getParentWidth()!=doc.getWidth()||reply.getParentWidth()!=reply.getWidth())return null;
        Layout title=(Layout)field(doc,"docTitleLayout"),info=(Layout)field(doc,"infoLayout");
        Layout quote=reply.replyTextLayout,quoteAuthor=(Layout)field(reply,"replyNameLayout");
        if(title==null||info==null||quote==null||quoteAuthor==null||!AUTHOR.contentEquals(quoteAuthor.getText())||title.getLineCount()==0||info.getLineCount()==0||
                quote.getLineCount()==0||doc.getBackgroundDrawableRight()<=doc.getBackgroundDrawableLeft())return null;
        View action=(View)field(bar,"pauseButton"),menu=(View)field(bar,"menuView"),text=(View)field(bar,"textLayout");
        if(!laidOut(action)||!laidOut(menu)||!laidOut(text))return null;
        AnimatedTextView botTitle=(AnimatedTextView)field(bar,"titleView"),botStatus=(AnimatedTextView)field(bar,"subtitleView");
        if(!laidOut(botTitle)||!laidOut(botStatus)||botTitle.isAnimating()||botStatus.isAnimating()||((AnimatedTextView)action).isAnimating()||
                !BOT_NAME.contentEquals(botTitle.getText()))return null;
        StringBuilder stamp=new StringBuilder();
        for(View view:new View[]{decor,doc,reply,bar,action,menu,text})geometry(stamp,view);
        stamp.append(doc.getBackgroundDrawableLeft()).append(':').append(doc.getBackgroundDrawableRight()).append(';');
        for(Layout layout:new Layout[]{title,info,quote,quoteAuthor}) {
            stamp.append(layout.getWidth()).append(':').append(layout.getHeight()).append(':')
                    .append(layout.getLineCount()).append(':').append(layout.getText()).append(';');
        }
        return stamp.toString();
    }

    /** Require real draws/commits in this dialog window, no global idle sync. */
    private static void awaitRenderedFrame(Dialog dialog,long deadline,String description) {
        CountDownLatch drawn=new CountDownLatch(1);
        Runnable callback=drawn::countDown;
        AtomicReference<ViewTreeObserver> observerRef=new AtomicReference<>();
        AtomicReference<ViewTreeObserver.OnDrawListener> listenerRef=new AtomicReference<>();
        Throwable failure=null;
        try {
            mainCall(()->{
                assertTrue("Screenshot dialog must still be showing",dialog.isShowing());
                View view=dialog.getWindow().getDecorView();
                assertTrue("Screenshot window must be attached",view.isAttachedToWindow());
                ViewTreeObserver observer=view.getViewTreeObserver();observerRef.set(observer);
                assertTrue(observer.isAlive());
                if(view.isHardwareAccelerated())observer.registerFrameCommitCallback(callback);
                else {
                    ViewTreeObserver.OnDrawListener listener=()->view.post(callback);
                    listenerRef.set(listener);observer.addOnDrawListener(listener);
                }
                view.invalidate();return null;
            },Math.min(MAIN_TIMEOUT_MS,remaining(deadline,description)),"schedule frame "+description);
            assertTrue("No actual rendered fixture frame: "+description,
                    drawn.await(Math.min(IO_TIMEOUT_MS,remaining(deadline,description)),TimeUnit.MILLISECONDS));
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();AssertionError error=new AssertionError("Interrupted render frame "+description,e);
            failure=error;throw error;
        } catch(RuntimeException|AssertionError e) {
            failure=e;throw e;
        } finally {
            try {
                onMain("remove frame callback "+description,()->{
                    ViewTreeObserver observer=observerRef.get();
                    if(observer!=null&&observer.isAlive()) {
                        ViewTreeObserver.OnDrawListener listener=listenerRef.get();
                        if(listener!=null)observer.removeOnDrawListener(listener);
                        else observer.unregisterFrameCommitCallback(callback);
                    }
                });
            } catch(RuntimeException|AssertionError cleanup) {
                if(failure!=null)failure.addSuppressed(cleanup);else throw cleanup;
            }
        }
    }

    private static String awaitStableFixture(Dialog dialog,ChatMessageCell doc,ChatMessageCell reply,BusinessBotButton bar,String description) {
        long deadline=SystemClock.uptimeMillis()+FIXTURE_TIMEOUT_MS;
        Callable<String> snapshot=()->fixtureSnapshot(dialog,doc,reply,bar);
        while(SystemClock.uptimeMillis()<deadline) {
            String before=mainCall(snapshot,Math.min(MAIN_TIMEOUT_MS,remaining(deadline,description)),description+" layout readiness");
            if(before!=null) {
                awaitRenderedFrame(dialog,deadline,description+" first");
                String after=mainCall(snapshot,Math.min(MAIN_TIMEOUT_MS,remaining(deadline,description)),description+" first frame layout");
                if(before.equals(after)) {
                    awaitRenderedFrame(dialog,deadline,description+" second");
                    String settled=mainCall(snapshot,Math.min(MAIN_TIMEOUT_MS,remaining(deadline,description)),description+" second frame layout");
                    if(after.equals(settled))return settled;
                }
            }
            // Poll only for actual local readiness; time passing never succeeds.
            SystemClock.sleep(Math.min(50,Math.max(0,deadline-SystemClock.uptimeMillis())));
        }
        throw new AssertionError("Fixture document/reply/business geometry did not settle across actual frames: "+description);
    }

    private static void shot(Instrumentation i,String palette,Ink[] ink,boolean publish,boolean highlighted) {
        File dir=i.getTargetContext().getExternalFilesDir("banana-smoke");
        assertNotNull(dir);assertTrue(dir.isDirectory()||dir.mkdirs());
        File finalFile=new File(dir,"signature-"+palette+".png");
        File temporary=new File(dir,"signature-"+palette+".png.partial");
        AtomicBoolean abandoned=new AtomicBoolean();
        try {
            ioCall(palette+" actual screenshot",()->{
                Bitmap bitmap=i.getUiAutomation().takeScreenshot();assertNotNull(bitmap);
                Bitmap readable=bitmap;
                try {
                    if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Screenshot cancelled");
                    if(bitmap.getConfig()==Bitmap.Config.HARDWARE) {
                        readable=bitmap.copy(Bitmap.Config.ARGB_8888,false);
                        assertNotNull("Actual screenshot hardware pixels must be readable",readable);
                    }
                    try {
                        for(Ink region:ink)region.assertOn(readable);
                    } catch(AssertionError failure) {
                        // Diagnostic only on a real failed synthetic frame. Never
                        // substitute it for any of the four required normal PNGs.
                        File failed=new File(dir,"failure-signature-"+palette+(highlighted?"-highlighted":"-normal")+".png");
                        File failedPartial=new File(dir,failed.getName()+".partial");
                        try {
                            if(!abandoned.get()&&!Thread.currentThread().isInterrupted()) {
                                try(FileOutputStream out=new FileOutputStream(failedPartial)) {
                                    assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));
                                }
                                if(!abandoned.get()&&!Thread.currentThread().isInterrupted())
                                    assertTrue(failedPartial.renameTo(failed));
                            }
                        } catch(Exception|AssertionError diagnosticFailure) {
                            failure.addSuppressed(diagnosticFailure);
                        } finally {
                            failedPartial.delete();
                            if(abandoned.get())failed.delete();
                        }
                        throw failure;
                    }
                    if(!publish)return null;
                    try(FileOutputStream out=new FileOutputStream(temporary)) {
                        assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));
                    }
                    if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Screenshot cancelled");
                    return null;
                } finally {
                    if(readable!=null&&readable!=bitmap)readable.recycle();
                    bitmap.recycle();if(abandoned.get())temporary.delete();
                }
            });
            if(publish)assertTrue("Publish only the completed actual screenshot",temporary.renameTo(finalFile));
        } catch(RuntimeException|AssertionError e) {
            abandoned.set(true);temporary.delete();throw e;
        }
    }

    private static Object field(Object object,String name) {
        try {
            Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);
        } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
    }

    private static MessageObject message(int id,String text,boolean outgoing,File file,MessageObject referenced) {
        TLRPC.TL_message raw=new TLRPC.TL_message();
        raw.id=id;raw.date=1700000000;raw.message=text;raw.out=outgoing;
        raw.peer_id=new TLGen_Peer_peerUser();raw.peer_id.user_id=PEER;
        raw.from_id=new TLGen_Peer_peerUser();raw.from_id.user_id=PEER;
        raw.flags=TLRPC.MESSAGE_FLAG_HAS_FROM_ID;
        if(file!=null) {
            TLRPC.TL_document doc=new TLRPC.TL_document();
            doc.id=123456789L;doc.access_hash=0;doc.file_reference=new byte[0];doc.mime_type="application/pdf";
            doc.size=file.length();
            TLRPC.TL_documentAttributeFilename filename=new TLRPC.TL_documentAttributeFilename();
            filename.file_name=FILE;doc.attributes.add(filename);
            raw.media=new TLRPC.TL_messageMediaDocument();raw.media.flags=1;raw.media.document=doc;
            raw.flags|=TLRPC.MESSAGE_FLAG_HAS_MEDIA;
            raw.attachPath=file.getAbsolutePath();
        }
        if(referenced!=null) {
            TLRPC.TL_messageReplyHeader header=new TLRPC.TL_messageReplyHeader();
            header.reply_to_msg_id=referenced.getId();header.flags|=16;raw.reply_to=header;
            raw.flags|=TLRPC.MESSAGE_FLAG_REPLY;raw.replyMessage=referenced.messageOwner;
        }
        MessageObject result=new MessageObject(0,raw,true,false);
        if(referenced!=null)result.replyMessageObject=referenced;
        if(file!=null) {result.attachPathExists=true;result.mediaExists=true;}
        return result;
    }

    /** The real MessagePreviewView.drawChild contract for ungrouped cells.
     * ChatMessageCell.drawInternal explicitly skips content when preview=true.
     * The parent must draw it with the true preview mode, not a fake overlay. */
    private static final class PreviewPane extends LinearLayout {
        PreviewPane(LaunchActivity host) {super(host);}
        @Override protected boolean drawChild(Canvas canvas,View child,long drawingTime) {
            boolean result=super.drawChild(canvas,child,drawingTime);
            if(child instanceof ChatMessageCell) {
                ChatMessageCell cell=(ChatMessageCell)child;
                cell.drawCheckBox(canvas);
                canvas.save();
                canvas.translate(cell.getX(),cell.getY());
                canvas.scale(cell.getScaleX(),cell.getScaleY(),cell.getPivotX(),cell.getPivotY());
                cell.drawContent(canvas,true);
                cell.layoutTextXY(true);
                cell.drawMessageText(canvas);
                cell.drawCaptionLayout(canvas,false,cell.getAlpha());
                cell.drawReactionsLayout(canvas,cell.getAlpha(),null);
                cell.drawCommentLayout(canvas,cell.getAlpha());
                cell.drawOverlays(canvas);
                cell.getTransitionParams().recordDrawingStatePreview();
                canvas.restore();
            }
            return result;
        }
    }

    private static TLGen_User syntheticUser(long id,String name,boolean bot) {
        TLGen_User user=new TLGen_User_user();
        user.id=id;user.first_name=name;user.bot=bot;
        return user;
    }

    /** Pixel proof on actual composed screen, not merely a populated layout.
     * Match the native foreground ink in bounded regions inside each bubble. */
    private static final class Ink {
        final String label; final Rect rect; final int color;
        int surface; double minimum;
        int gradientLow,gradientHigh; boolean gradient;
        Ink(String label,View view,int x,int y,int width,int height,int color) {
            this.label=label;this.color=color;
            int[] screen=new int[2];view.getLocationOnScreen(screen);
            rect=new Rect(screen[0]+Math.max(0,x),screen[1]+Math.max(0,y),
                    screen[0]+Math.min(view.getWidth(),x+width),screen[1]+Math.min(view.getHeight(),y+height));
            assertTrue(label+" must be visible in the actual cell",rect.width()>0&&rect.height()>0);
        }
        Ink onSurface(int background, double ratio) {
            surface=background;minimum=ratio;return this;
        }
        Ink onGradient(int low,int high,double ratio) {
            gradientLow=low;gradientHigh=high;minimum=ratio;gradient=true;return this;
        }
        private static boolean near(int a,int b) {
            return Math.abs(Color.red(a)-Color.red(b))<=2 && Math.abs(Color.green(a)-Color.green(b))<=2 &&
                    Math.abs(Color.blue(a)-Color.blue(b))<=2;
        }
        void assertOn(Bitmap bitmap) {
            assertInk(bitmap,rect,color,label);
            if(gradient)assertGradientContrast(bitmap);
            else if(minimum>0)assertContrast(bitmap,rect,color,surface,minimum,label);
        }
        private boolean gradientPixel(int value) {
            for(int shift=0;shift<=16;shift+=8) {
                int component=(value>>>shift)&255;
                int a=(gradientLow>>>shift)&255,b=(gradientHigh>>>shift)&255;
                if(component<Math.min(a,b)-3||component>Math.max(a,b)+3)return false;
            }
            return true;
        }
        private void assertGradientContrast(Bitmap bitmap) {
            // The native bubble uses a vertical gradient; pair actual glyph pixels with
            // same-row repeated background pixels from its own content/quote region.
            // Prefer the brightest matching surface in that row (worst for light ink).
            int paired=0,rows=0,glyphPixels=0,backgroundRows=0;
            for(int y=rect.top;y<rect.bottom;y++) {
                int background=0;
                double weakest=Double.MAX_VALUE;
                for(int x=rect.left+1;x<rect.right-1;x++) {
                    int value=bitmap.getPixel(x,y);
                    if(near(value,color))glyphPixels++;
                    if(!gradientPixel(value)||value!=bitmap.getPixel(x-1,y)||value!=bitmap.getPixel(x+1,y))continue;
                    double ratio=BananaPalette.contrast(color,value);
                    if(ratio<weakest) {weakest=ratio;background=value;}
                }
                if(weakest==Double.MAX_VALUE)continue;
                backgroundRows++;
                boolean found=false;
                for(int x=rect.left;x<rect.right;x++) {
                    int value=bitmap.getPixel(x,y);
                    if(!near(value,color))continue;
                    assertTrue(label+" actual same-row gradient contrast < "+minimum,
                            BananaPalette.contrast(value,background)>=minimum);
                    paired++;found=true;
                }
                if(found)rows++;
            }
            assertTrue(label+" lacks actual paired glyph and native gradient pixels: rect="+rect+
                    ", expectedInk="+Integer.toHexString(color)+", gradientLow="+Integer.toHexString(gradientLow)+
                    ", gradientHigh="+Integer.toHexString(gradientHigh)+", glyphPixels="+glyphPixels+
                    ", backgroundRows="+backgroundRows+", paired="+paired+", pairedRows="+rows,paired>=10&&rows>=2);
        }
        static void assertContrast(Bitmap bitmap,Rect rect,int color,int surface,double minimum,String label) {
            // Measure both actual flat-core colours; AA fringe or glyph bounding boxes alone
            // are not evidence. The actual surface must also occur inside this same region.
            int actualSurface=0,surfaces=0;
            for(int y=rect.top;y<rect.bottom;y++)for(int x=rect.left;x<rect.right;x++) {
                int value=bitmap.getPixel(x,y);
                if(near(value,surface)) {actualSurface=value;surfaces++;}
            }
            assertTrue(label+" actual solid background missing",surfaces>=10);
            int cores=0;
            for(int y=rect.top;y<rect.bottom;y++)for(int x=rect.left;x<rect.right;x++) {
                int value=bitmap.getPixel(x,y);
                if(near(value,color)&&BananaPalette.contrast(value,actualSurface)>=minimum)cores++;
            }
            assertTrue(label+" actual foreground/background contrast < "+minimum,cores>=10);
        }
        static void assertInk(Bitmap bitmap,Rect rect,int color,String label) {
            Rect bounds=new Rect(0,0,bitmap.getWidth(),bitmap.getHeight());
            assertTrue(label+" region must lie on screen",bounds.contains(rect));
            int pixels=0;
            for(int y=rect.top;y<rect.bottom;y++) for(int x=rect.left;x<rect.right;x++) {
                int value=bitmap.getPixel(x,y);
                if(Math.abs(Color.red(value)-Color.red(color))<=24&&Math.abs(Color.green(value)-Color.green(color))<=24&&
                        Math.abs(Color.blue(value)-Color.blue(color))<=24) pixels++;
            }
            assertTrue(label+" actual native foreground ink missing or uniform color, pixels="+pixels,
                    pixels>=10&&rect.width()*rect.height()-pixels>=10);
        }
    }

    /** Binding regression only: exercise mutable provider on the actual production
     * lookup objects. These sentinel colors never draw or enter screenshot evidence. */
    private static void verifyDynamicActionProvider(LaunchActivity host) {
        final class MutableProvider implements Theme.ResourcesProvider {
            boolean unmodified=true;
            @Override public boolean usesUnmodifiedChatPalette(){return unmodified;}
            @Override public int getColor(int key) {
                if(key==Theme.key_bananaBusinessActionText||key==Theme.key_bananaFilterScopeActionText)return 0xff123456;
                if(key==Theme.key_chat_topPanelTitle||key==Theme.key_dialogButton)return 0xff654321;
                return Theme.getColor(key);
            }
        }
        MutableProvider delegate=new MutableProvider();
        try {
            Class<?> cls=Class.forName("org.telegram.ui.Business.BusinessBotButton$ActionColors");
            Constructor<?> ctor=cls.getDeclaredConstructor(Theme.ResourcesProvider.class);ctor.setAccessible(true);
            Theme.ResourcesProvider action=(Theme.ResourcesProvider)ctor.newInstance(delegate);
            org.telegram.ui.ActionBar.AlertDialog modal=new org.telegram.ui.ActionBar.AlertDialog.Builder(host,delegate).create();
            java.lang.reflect.Method color=org.telegram.ui.ActionBar.AlertDialog.class.getDeclaredMethod("getThemedColor",int.class);
            color.setAccessible(true);
            for(boolean unmodified:new boolean[]{true,false,true}) {
                delegate.unmodified=unmodified;
                int expected=unmodified?0xff123456:0xff654321;
                assertEquals("Live business provider must switch original/semantic role",expected,action.getColor(Theme.key_bananaBusinessActionText));
                assertEquals("Live scope provider must switch original/semantic role",expected,((Integer)color.invoke(modal,Theme.key_bananaFilterScopeActionText)).intValue());
            }
        } catch(ReflectiveOperationException error){throw new AssertionError(error);}
    }

    static void assertSolidTextInk(Bitmap bitmap,Rect rect,int color,int surface,String label) {
        Ink.assertInk(bitmap,rect,color,label);
        Ink.assertContrast(bitmap,rect,color,surface,4.5,label);
    }

    /** A flat bubble like the old screenshots must fail even when it matches
     * the target ink color. This tiny negative bitmap is never exported. */
    private static void rejectFlatInkRegion() {
        Bitmap flat=Bitmap.createBitmap(16,16,Bitmap.Config.ARGB_8888);
        try {
            Rect rect=new Rect(0,0,16,16);
            for(int color:new int[]{Color.BLACK,Color.WHITE}) {
                flat.eraseColor(color);
                boolean rejected=false;
                try {Ink.assertInk(flat,rect,Color.BLACK,"negative flat-region fixture");}
                catch(AssertionError expected){rejected=true;}
                assertTrue("Uniform region must not prove rendered text",rejected);
            }
            // The old Graphite file control contained plenty of real ink but only 1.67:1.
            int oldSurface=0xffdec692;
            flat.eraseColor(oldSurface);
            for(int y=4;y<12;y++)for(int x=4;x<12;x++)flat.setPixel(x,y,Color.WHITE);
            Ink.assertInk(flat,rect,Color.WHITE,"two-colour control");
            boolean rejected=false;
            try {Ink.assertContrast(flat,rect,Color.WHITE,oldSurface,3.0,"old Graphite glyph");}
            catch(AssertionError expected){rejected=true;}
            assertTrue("Low-contrast foreground cannot pass on real two-colour ink alone",rejected);
        } finally {flat.recycle();}
    }

    private static Ink[] visibleInk(ChatMessageCell doc,ChatMessageCell reply,BusinessBotButton bar,boolean pressed) {
        Layout title=(Layout)field(doc,"docTitleLayout"),info=(Layout)field(doc,"infoLayout");
        int bx=(int)field(doc,"buttonX"),by=(int)field(doc,"buttonY");
        int tx=bx+AndroidUtilities.dp(53);
        int ty=by+AndroidUtilities.dp(4),iy=by+AndroidUtilities.dp(27);
        if(title.getLineCount()>1)iy+=(title.getLineCount()-1)*AndroidUtilities.dp(16)+AndroidUtilities.dp(2);
        int offset=(int)field(doc,"docTitleOffsetX");
        assertFalse("Fixture PDF must use the actual generic document control", (boolean)field(doc,"drawPhotoImage"));
        assertEquals("Local completed document must have file control",MediaActionDrawable.ICON_FILE,((RadialProgress2)field(doc,"radialProgress")).getIcon());
        Layout quoteAuthor=(Layout)field(reply,"replyNameLayout");
        AnimatedTextView botTitle=(AnimatedTextView)field(bar,"titleView");
        AnimatedTextView botAction=(AnimatedTextView)field(bar,"pauseButton");
        assertEquals(LocaleController.getString(pressed?org.telegram.messenger.R.string.BizBotStart:org.telegram.messenger.R.string.BizBotStop),botAction.getText().toString());
        assertFalse("Generic PDF reply must not reserve a reply thumbnail",(boolean)field(reply,"needReplyImage"));
        assertFalse("Outgoing reply must draw its normal bubble",reply.getMessageObject().shouldDrawWithoutBackground());
        int quoteX=reply.replyStartX-AndroidUtilities.dp(1)-(int)field(reply,"replyNameOffset")+AndroidUtilities.dp(10);
        int quoteY=reply.replyStartY+AndroidUtilities.dp(3);
        int bubble=doc.getThemedColor(Theme.key_chat_inBubble);
        int loader=doc.getThemedColor(pressed?Theme.key_chat_inLoaderSelected:Theme.key_chat_inLoader);
        int selectedOverlay=doc.getThemedColor(Theme.key_chat_inBubbleSelectedOverlay);
        if(selectedOverlay==0xffff0000)selectedOverlay=0;
        assertEquals("Actual solid PDF preview surface required",255,Color.alpha(bubble));
        assertEquals("Actual solid PDF radial control required",255,Color.alpha(loader));
        int alternate=selectedOverlay==0?doc.getThemedColor(Theme.key_chat_inBubbleSelected):bubble;
        int name=BananaDocumentInk.resolve(doc.getThemedColor(Theme.key_chat_inFileNameText),bubble,alternate,selectedOverlay,4.7);
        int metadata=BananaDocumentInk.resolve(doc.getThemedColor(Theme.key_chat_inFileInfoText),bubble,alternate,selectedOverlay,4.7);
        int menu=BananaDocumentInk.resolve(doc.getThemedColor(Theme.key_chat_inMenu),bubble,alternate,selectedOverlay,3.2);
        int glyph=BananaDocumentInk.resolve(doc.getThemedColor(pressed?Theme.key_chat_inMediaIconSelected:Theme.key_chat_inMediaIcon),loader,selectedOverlay,3.2);
        int timeInk=BananaDocumentInk.resolve(doc.getThemedColor(Theme.key_chat_inTimeText),bubble,alternate,selectedOverlay,4.7);
        Layout pdfTime=doc.timeLayout;
        assertNotNull(pdfTime);
        int pdfTimeX=(int)(float)field(doc,"drawTimeX"),pdfTimeY=(int)(float)field(doc,"drawTimeY")+(doc.drawPinnedBottom?AndroidUtilities.dp(2):0);
        // The official preview parent draws content after the underlying cell selection pass.
        // Its normal/pressed glyph is still measured against its actual own loader.
        if(pressed&&selectedOverlay!=0) {
            bubble=androidx.core.graphics.ColorUtils.compositeColors(selectedOverlay,bubble);
            // Timestamp is drawn by child before overlay; title/info by preview parent after.
            timeInk=androidx.core.graphics.ColorUtils.compositeColors(selectedOverlay,timeInk);
        }
        Ink[] common=new Ink[]{
                new Ink("PDF filename",doc,tx+offset,ty,title.getWidth(),title.getHeight(),name).onSurface(bubble,4.5),
                new Ink("PDF metadata",doc,tx,iy,info.getWidth(),info.getHeight(),metadata).onSurface(bubble,4.5),
                new Ink("PDF incoming timestamp",doc,pdfTimeX,pdfTimeY,pdfTime.getWidth(),pdfTime.getHeight(),timeInk).onSurface(bubble,4.5),
                new Ink("PDF menu dots",doc,(int)field(doc,"otherX"),(int)field(doc,"otherY"),
                        AndroidUtilities.dp(24),AndroidUtilities.dp(24),menu).onSurface(bubble,3.0),
                new Ink("PDF glyph on circular control",doc,bx+AndroidUtilities.dp(12),by+AndroidUtilities.dp(12),
                        AndroidUtilities.dp(20),AndroidUtilities.dp(20),glyph).onSurface(loader,3.0),
                new Ink("PDF transfer control",doc,bx,by,AndroidUtilities.dp(44),AndroidUtilities.dp(44),loader),
                new Ink("Outgoing reply body",reply,reply.textX,reply.textY,reply.getWidth()-reply.textX,reply.getMessageObject().textHeight(),Theme.getColor(Theme.key_chat_messageTextOut)),
                new Ink("Reply author",reply,quoteX,quoteY,quoteAuthor.getWidth(),quoteAuthor.getHeight(),quoteAuthor.getPaint().getColor()),
                new Ink("Business bot title",botTitle,0,0,botTitle.getWidth(),botTitle.getHeight(),botTitle.getPaint().getColor()),
                new Ink("Business bot Start/Stop action",botAction,0,0,botAction.getWidth(),botAction.getHeight(),botAction.getPaint().getColor())
                        .onSurface(Theme.getColor(Theme.key_windowBackgroundWhite),4.5)
        };
        String palette=Theme.getActiveTheme().name;
        if(!BananaThemePolicy.WHITE.equals(palette)&&!BananaThemePolicy.BLACK.equals(palette))return common;
        int low=reply.getThemedColor(Theme.key_chat_outBubble);
        int high=reply.getThemedColor(Theme.key_chat_outBubbleGradient1);
        assertEquals("Native Classic solid gradient base required",255,Color.alpha(low));
        assertEquals("Native Classic gradient stop required",255,Color.alpha(high));
        ReplyMessageLine line=(ReplyMessageLine)field(reply,"replyLine");
        int quoteTint=line.getBackgroundColor();
        // Cover the actual native tint, including a still-settling tint animation.
        int quoteHigh=androidx.core.graphics.ColorUtils.compositeColors(quoteTint,high);
        Layout excerpt=reply.replyTextLayout;
        assertNotNull(excerpt);
        assertFalse("Synthetic file reply is not a task or poll option",(boolean)field(reply,"isReplyTaskOrPollOption"));
        int excerptX=reply.replyTextRTL&&reply.replyTextOffset>0
                ? (int)(reply.replySelectorRect.right-AndroidUtilities.dp(8)-excerpt.getWidth())
                : reply.replyStartX-AndroidUtilities.dp(1)+AndroidUtilities.dp(10);
        int excerptY=(int)(reply.replyStartY+AndroidUtilities.dp(3)-AndroidUtilities.dp(1)
                +Theme.chat_replyNamePaint.getTextSize()+AndroidUtilities.dp(5));
        int quoteRight=(int)reply.replySelectorRect.right-AndroidUtilities.dp(8);
        int bodyRight=reply.getBackgroundDrawableRight()-AndroidUtilities.dp(8);
        Layout time=reply.timeLayout;
        assertNotNull(time);
        int timeX=(int)(float)field(reply,"drawTimeX"),timeY=(int)(float)field(reply,"drawTimeY");
        AnimatedTextView botSubtitle=(AnimatedTextView)field(bar,"subtitleView");
        Ink[] all=java.util.Arrays.copyOf(common,common.length+5);
        all[common.length]=new Ink("Classic outgoing body gradient",reply,reply.textX,reply.textY,
                bodyRight-reply.textX,reply.getMessageObject().textHeight(),Theme.getColor(Theme.key_chat_messageTextOut))
                .onGradient(low,high,4.5);
        all[common.length+1]=new Ink("Classic quote author gradient",reply,quoteX,quoteY,
                Math.min(quoteAuthor.getWidth(),quoteRight-quoteX),quoteAuthor.getHeight(),quoteAuthor.getPaint().getColor())
                .onGradient(low,quoteHigh,4.5);
        all[common.length+2]=new Ink("Classic quoted filename gradient",reply,excerptX,excerptY,
                Math.min(excerpt.getWidth(),quoteRight-excerptX),excerpt.getHeight(),excerpt.getPaint().getColor())
                .onGradient(low,quoteHigh,4.5);
        all[common.length+3]=new Ink("Classic outgoing timestamp gradient",reply,timeX,timeY,
                time.getWidth(),time.getHeight(),reply.getThemedColor(Theme.key_chat_outTimeText))
                .onGradient(low,high,4.5);
        all[common.length+4]=new Ink("Classic business bot status",botSubtitle,0,0,
                botSubtitle.getWidth(),botSubtitle.getHeight(),botSubtitle.getPaint().getColor())
                .onSurface(Theme.getColor(Theme.key_windowBackgroundWhite),4.5);
        return all;
    }

    private static ChatMessageCell cell(LaunchActivity host,LinearLayout parent,MessageObject message,boolean near,int paneWidth,Theme.ResourcesProvider provider) {
        // Match the supported production MessagePreviewParams/MessagePreviewView
        // layout contract. A narrow Dialog alone does not override global display width.
        assertEquals("Bind against the actually measured preview pane",paneWidth,parent.getWidth());
        message.preview=true;
        message.parentWidth=paneWidth;
        message.resetLayout();
        message.forceUpdate=true;
        ChatMessageCell cell=new ChatMessageCell(host,0,false,null,provider);
        cell.parentWidth=paneWidth;
        cell.setDelegate(new ChatMessageCell.ChatMessageCellDelegate(){});
        parent.addView(cell,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT));
        cell.setMessageObject(message,null,near,near,false);
        return cell;
    }

    private static void accessibleDocument(ChatMessageCell cell) {
        try {
            Class<?> cls=Class.forName("org.telegram.ui.Cells.ChatMessageAccessibilityNodeProvider");
            Constructor<?> ctor=cls.getDeclaredConstructor(ChatMessageCell.class);ctor.setAccessible(true);
            AccessibilityNodeProvider provider=(AccessibilityNodeProvider)ctor.newInstance(cell);
            AccessibilityNodeInfo node=provider.createAccessibilityNodeInfo(View.NO_ID);
            assertNotNull(node);
            try {
                String spoken=String.valueOf(node.getText())+" "+node.getContentDescription();
                assertTrue("Original filename must survive visual elision",spoken.contains(FILE));
                assertTrue("Document extension must be accessible",spoken.contains("PDF"));
                assertTrue("Full file size must remain accessible when visually omitted",
                        spoken.contains(AndroidUtilities.formatFileSize(cell.getMessageObject().getDocument().size)));
            } finally {node.recycle();}
        } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
    }

    private static void disjoint(View a,View b) {
        assertTrue("Sibling targets must not overlap", a.getRight()<=b.getLeft() || b.getRight()<=a.getLeft());
    }

    @Test public void productionDocumentReplyAndBusinessTargetsRenderInEveryPalette() throws Exception {
        Instrumentation i=InstrumentationRegistry.getInstrumentation();
        rejectFlatInkRegion();
        onMain("initialize application",ApplicationLoader::postInitApplication);
        assertFalse(UserConfig.getInstance(0).isClientActivated());
        final LaunchActivity activity=awaitHost(i);
        onMain("verify dynamic action provider routing",()->verifyDynamicActionProvider(activity));
        final Theme.ThemeInfo original=Theme.getActiveTheme();
        final int previousStyle=SharedConfig.getMessageStyle(),previousSize=SharedConfig.fontSize;
        final boolean previousRtl=LocaleController.isRTL;
        File file=File.createTempFile("qa-local-document-",".pdf",i.getTargetContext().getCacheDir());
        try(FileOutputStream stream=new FileOutputStream(file)) {stream.write(new byte[4096]);}
        TLGen_User author=syntheticUser(PEER,AUTHOR,false), bot=syntheticUser(BOT,BOT_NAME,true);
        try {
            onMain("seed synthetic local in-memory peers only",()->{
                assertNull(MessagesController.getInstance(0).getUsers().putIfAbsent(PEER,author));
                assertNull(MessagesController.getInstance(0).getUsers().putIfAbsent(BOT,bot));
            });
            for(int variant=0;variant<PALETTES.length;variant++) {
                final int n=variant;
                AtomicReference<Dialog> dialog=new AtomicReference<>();
                AtomicReference<ChatMessageCell> docCell=new AtomicReference<>(),replyCell=new AtomicReference<>();
                AtomicReference<BusinessBotButton> business=new AtomicReference<>();
                AtomicReference<LinearLayout> pane=new AtomicReference<>();
                AtomicReference<Theme.ResourcesProvider> provider=new AtomicReference<>();
                phase(i,PALETTES[n]+" setup");
                try {
                    onMain(PALETTES[n]+" setup",()->{
                        Theme.applyTheme(Theme.getTheme(PALETTES[n]));
                        SharedConfig.setMessageStyle(SharedConfig.MESSAGE_STYLE_BUBBLES);
                        SharedConfig.fontSize=n>=2?24:16;
                        LocaleController.isRTL=n==3;
                        Theme.createChatResources(activity,false);
                        LinearLayout container=new PreviewPane(activity);pane.set(container);
                        container.setOrientation(LinearLayout.VERTICAL);
                        container.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                        container.setLayoutDirection(n==3?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
                        Bundle args=new Bundle();args.putLong("user_id",PEER);
                        ChatActivity chat=new ChatActivity(args);chat.setCurrentAccount(0);
                        provider.set(chat.createThemeDelegate());
                        assertTrue("Fixture must use unmodified native chat theme delegate",provider.get().usesUnmodifiedChatPalette());
                        BusinessBotButton bar=new BusinessBotButton(activity,chat,null);
                        bar.set(PEER,BOT,null,0);
                        container.addView(bar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,AndroidUtilities.dp(56)));
                        business.set(bar);
                        Dialog d=new Dialog(activity);dialog.set(d);
                        d.requestWindowFeature(Window.FEATURE_NO_TITLE);d.setContentView(container);d.show();
                        d.getWindow().setLayout(n>=2?AndroidUtilities.dp(300):ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
                    });
                    final int paneWidth=awaitPaneWidth(dialog.get(),pane.get(),PALETTES[n]);
                    if(n>=2)assertTrue("Narrow preview pane must be at most 300dp",paneWidth<=AndroidUtilities.dp(300));
                    phase(i,PALETTES[n]+" measured pane "+paneWidth+"px");
                    onMain(PALETTES[n]+" bind production preview cells",()->{
                        LinearLayout container=pane.get();
                        MessageObject doc=message(101,"",false,file,null);
                        docCell.set(cell(activity,container,doc,true,paneWidth,provider.get()));
                        MessageObject reply=message(102,REPLY,true,null,doc);
                        replyCell.set(cell(activity,container,reply,false,paneWidth,provider.get()));
                    });
                    String stable=awaitStableFixture(dialog.get(),docCell.get(),replyCell.get(),business.get(),PALETTES[n]);
                    phase(i,PALETTES[n]+" real frames settled");
                    boolean publish=!"false".equalsIgnoreCase(InstrumentationRegistry.getArguments().getString("banana_capture_screenshots","true"));
                    Ink[] ink=mainCall(()->visibleInk(docCell.get(),replyCell.get(),business.get(),false),MAIN_TIMEOUT_MS,"actual viewport ink regions");
                    shot(i,PALETTES[n],ink,publish,false);
                    phase(i,PALETTES[n]+(publish?" screenshot complete":" actual pixels verified"));
                    // Keep the published normal screenshot. Verify the native pressed state
                    // on an additional actual frame without creating new required PNGs.
                    onMain(PALETTES[n]+" highlight actual document and bind paused bot state",()->{
                        docCell.get().setHighlighted(true);
                        // Bind real paused state without clicking the networked business action.
                        business.get().set(PEER,BOT,null,1);
                    });
                    awaitStableFixture(dialog.get(),docCell.get(),replyCell.get(),business.get(),PALETTES[n]+" selected preview");
                    Ink[] pressedInk=mainCall(()->visibleInk(docCell.get(),replyCell.get(),business.get(),true),MAIN_TIMEOUT_MS,"actual pressed ink regions");
                    shot(i,PALETTES[n],pressedInk,false,true);
                    onMain(PALETTES[n]+" restore normal document and bot state",()->{
                        docCell.get().setHighlighted(false);
                        business.get().set(PEER,BOT,null,0);
                    });
                    awaitStableFixture(dialog.get(),docCell.get(),replyCell.get(),business.get(),PALETTES[n]+" restored preview");
                    onMain(PALETTES[n]+" verify actual cells",()->{
                        ChatMessageCell doc=docCell.get(),reply=replyCell.get();
                        assertEquals("Actual fixture must retain visible rendered geometry",stable,fixtureSnapshot(dialog.get(),doc,reply,business.get()));
                        assertNotNull(doc.getMessageObject());assertNotNull(reply.getMessageObject());
                        assertEquals("Document cell must use the measured preview width",paneWidth,doc.getParentWidth());
                        assertEquals("Reply cell must use the measured preview width",paneWidth,reply.getParentWidth());
                        assertEquals(paneWidth,doc.getWidth());assertEquals(paneWidth,reply.getWidth());
                        Layout title=(Layout)field(doc,"docTitleLayout"),info=(Layout)field(doc,"infoLayout");
                        assertNotNull(title);assertNotNull(info);
                        assertTrue(title.getLineCount()<=2);assertEquals(1,info.getLineCount());
                        assertTrue("Document metadata must retain PDF: " + info.getText()
                                + " (layout width " + info.getWidth() + "px, paint "
                                + info.getPaint().getTextSize() + "px)", info.getText().toString().contains("PDF"));
                        assertTrue(info.getLineWidth(0)<=info.getWidth()+1);
                        assertTrue(doc.getBackgroundDrawableRight()>doc.getBackgroundDrawableLeft());
                        assertTrue("Document bubble must fit measured viewport",doc.getBackgroundDrawableLeft()>=0 && doc.getBackgroundDrawableRight()<=doc.getWidth());
                        assertNotNull("Real reply preview must be bound",reply.replyTextLayout);
                        Layout replyAuthor=(Layout)field(reply,"replyNameLayout");
                        assertNotNull(replyAuthor);
                        assertEquals(AUTHOR,replyAuthor.getText().toString());
                        assertEquals(REPLY,reply.getMessageObject().messageText.toString());
                        assertTrue(reply.getMessageObject().hasValidReplyMessageObjectData());
                        assertFalse(reply.getMessageObject().textLayoutBlocks.isEmpty());
                        accessibleDocument(doc);
                        BusinessBotButton bar=business.get();
                        assertEquals(BOT_NAME,((AnimatedTextView)field(bar,"titleView")).getText().toString());
                        assertEquals(LocaleController.getString(org.telegram.messenger.R.string.BizBotStatusManages),((AnimatedTextView)field(bar,"subtitleView")).getText().toString());
                        View action=(View)field(bar,"pauseButton"),menu=(View)field(bar,"menuView"),text=(View)field(bar,"textLayout");
                        for(View target:new View[]{action,menu}) {
                            assertTrue(target.getWidth()>=AndroidUtilities.dp(48));
                            assertTrue(target.getHeight()>=AndroidUtilities.dp(48));
                        }
                        disjoint(action,menu);disjoint(text,action);disjoint(text,menu);
                        assertNotNull(menu.getContentDescription());
                    });
                    phase(i,PALETTES[n]+" native assertions passed");
                } finally {
                    onMain(PALETTES[n]+" dismiss fixture",()->{Dialog d=dialog.get();if(d!=null&&d.isShowing())d.dismiss();});
                }
            }
        } finally {
            try {
                onMain("restore fixture state and finish activity",()->{
                    MessagesController.getInstance(0).getUsers().remove(PEER,author);
                    MessagesController.getInstance(0).getUsers().remove(BOT,bot);
                    LocaleController.isRTL=previousRtl;SharedConfig.fontSize=previousSize;
                    SharedConfig.setMessageStyle(previousStyle);
                    if(original!=null)Theme.applyTheme(original);
                    Theme.createChatResources(activity,false);activity.finish();
                });
            } finally {file.delete();}
        }
    }
}

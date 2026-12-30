package org.telegram.banana;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Rect;
import android.os.SystemClock;
import android.os.Handler;
import android.os.Looper;
import android.os.Bundle;
import android.view.InputDevice;
import android.graphics.RectF;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.core.graphics.ColorUtils;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.telegram.messenger.AgentController;
import org.telegram.messenger.banana.AccountScope;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.FlagSecureReason;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.R;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.SerializedData;
import org.telegram.tlgen.TLGen_agent_Model;
import org.telegram.tlgen.TLGen_agent_Settings;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Components.MessageStylePickerView;
import org.telegram.ui.Cells.HeaderCell;
import org.telegram.ui.Cells.TextInfoPrivacyCell;
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.SecurityCodeChatHiddenActivity;
import org.telegram.ui.ThemeActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import android.view.ViewTreeObserver;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;

/** Actual UI and local protocol/persistence tests. No user account, provider key, or payment required. */
public class Official135FeatureTest {
    private static final String[] THEMES={"Classic White","Banana Cream","Banana Graphite","Classic Black"};
    private static final String[] LANGUAGES={"en","ru"};

    private static final long MAIN_TIMEOUT_MS=15000, IO_TIMEOUT_MS=15000;

    private static void phase(Instrumentation i,String name) {
        Bundle status=new Bundle();
        status.putString("stream","[Official135 picker] "+name+" at "+SystemClock.uptimeMillis()+"ms\n");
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

    // A posted, bounded UI operation is not an assertion that the entire animated
    // process has become idle. A wedged main thread is an explicit test failure.
    private static <T> T mainCall(Callable<T> operation,long timeout,String description) {
        FutureTask<T> task=new FutureTask<>(operation);
        assertTrue("Unable to post "+description,new Handler(Looper.getMainLooper()).post(task));
        return result(task,timeout,description,false);
    }

    private static void onMain(String name,Runnable operation) {
        mainCall(()->{operation.run();return null;},MAIN_TIMEOUT_MS,name);
    }

    private static <T> T ioCall(String name,Callable<T> operation) {
        FutureTask<T> task=new FutureTask<>(operation);
        Thread worker=new Thread(task,"qa-picker-"+name);worker.setDaemon(true);worker.start();
        return result(task,IO_TIMEOUT_MS,name,true);
    }

    private static void await(Instrumentation i,BooleanSupplier condition,String description,long timeout) {
        long deadline=SystemClock.uptimeMillis()+timeout;
        do {
            long remaining=deadline-SystemClock.uptimeMillis();
            if(remaining<=0)break;
            if(mainCall(condition::getAsBoolean,Math.min(MAIN_TIMEOUT_MS,remaining),description))return;
            SystemClock.sleep(Math.min(50,Math.max(0,deadline-SystemClock.uptimeMillis())));
        } while(SystemClock.uptimeMillis()<deadline);
        fail(description+" (bounded readiness timed out)");
    }

    private static void await(Instrumentation i,BooleanSupplier condition,String description) {
        await(i,condition,description,20000);
    }

    private static LaunchActivity openHost(Instrumentation i) {
        Context target=i.getTargetContext();
        target.startActivity(new Intent(target,LaunchActivity.class).setAction(Intent.ACTION_MAIN)
                .addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        AtomicReference<LaunchActivity> ref=new AtomicReference<>();
        await(i,()-> {
            LaunchActivity a=LaunchActivity.instance;
            if(a==null||a.isFinishing()||a.getActionBarLayout()==null||!a.hasWindowFocus()) return false;
            BaseFragment f=a.getActionBarLayout().getLastFragment();
            if(f==null||f.getFragmentView()==null||!f.getFragmentView().isLaidOut()||
                    a.getActionBarLayout().isTransitionAnimationInProgress()) return false;
            ref.set(a);return true;
        },"Fresh unsigned app host must become visible",60000);
        assertFalse("Never run on a signed-in account",UserConfig.getInstance(0).isClientActivated());
        assertFalse(UserConfig.getInstance(1).isClientActivated());
        return ref.get();
    }

    /** Prove the settled picker has actually drawn, without waiting for unrelated animations. */
    private static void awaitRenderedFrame(View view,String description) {
        CountDownLatch drawn=new CountDownLatch(1);
        Runnable callback=drawn::countDown;
        AtomicReference<ViewTreeObserver> observerRef=new AtomicReference<>();
        AtomicReference<ViewTreeObserver.OnDrawListener> listenerRef=new AtomicReference<>();
        Throwable failure=null;
        try {
            onMain("schedule frame "+description,()->{
                assertTrue("Screenshot host must be attached",view.isAttachedToWindow());
                ViewTreeObserver observer=view.getViewTreeObserver();observerRef.set(observer);
                assertTrue(observer.isAlive());
                if(view.isHardwareAccelerated()) {
                    observer.registerFrameCommitCallback(callback);
                } else {
                    ViewTreeObserver.OnDrawListener listener=()->view.post(callback);
                    listenerRef.set(listener);observer.addOnDrawListener(listener);
                }
                view.invalidate();
            });
            assertTrue("No rendered frame after settled "+description,drawn.await(IO_TIMEOUT_MS,TimeUnit.MILLISECONDS));
        } catch(InterruptedException e) {
            Thread.currentThread().interrupt();AssertionError error=new AssertionError("Interrupted render frame "+description,e);failure=error;throw error;
        } catch(RuntimeException | AssertionError e) {failure=e;throw e;} finally {
            // A failed production render must never block cleanup. A queued operation
            // is cancelled by onMain if the main thread does not respond.
            try {onMain("remove frame callback "+description,()->{
                ViewTreeObserver observer=observerRef.get();
                if(observer!=null&&observer.isAlive()) {
                    ViewTreeObserver.OnDrawListener listener=listenerRef.get();
                    if(listener!=null)observer.removeOnDrawListener(listener);
                    else observer.unregisterFrameCommitCallback(callback);
                }
            });} catch(RuntimeException | AssertionError cleanup){if(failure!=null)failure.addSuppressed(cleanup);else throw cleanup;}
        }
    }

    private static void shot(Instrumentation i,String name) {
        if("false".equalsIgnoreCase(InstrumentationRegistry.getArguments().getString("banana_capture_screenshots","true"))) return;
        File dir=i.getTargetContext().getExternalFilesDir("banana-smoke");
        assertNotNull(dir); assertTrue(dir.isDirectory()||dir.mkdirs());
        File finalFile=new File(dir,name+".png");
        File temporary=new File(dir,name+".png.partial");
        AtomicBoolean abandoned=new AtomicBoolean();
        try {
            ioCall("actual screenshot "+name,()->{
                Bitmap image=i.getUiAutomation().takeScreenshot();
                assertNotNull(image);
                try {
                    if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Screenshot cancelled");
                    try(FileOutputStream out=new FileOutputStream(temporary)) {
                        assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,out));
                    }
                    if(abandoned.get()||Thread.currentThread().isInterrupted())throw new AssertionError("Screenshot cancelled");
                    return null;
                } finally {image.recycle();if(abandoned.get())temporary.delete();}
            });
            assertTrue("Publish completed actual screenshot",temporary.renameTo(finalFile));
        } catch(RuntimeException | AssertionError e) {
            abandoned.set(true);temporary.delete();throw e;
        }
    }

    private static boolean shown(LaunchActivity host,BaseFragment fragment) {
        return host.getActionBarLayout().getLastFragment()==fragment && fragment.getFragmentView()!=null
                &&fragment.getFragmentView().isLaidOut()&&!host.getActionBarLayout().isTransitionAnimationInProgress();
    }

    private static MessageStylePickerView findPicker(RecyclerListView list,int row) {
        View v=list.findViewByPosition(row);
        return v instanceof MessageStylePickerView ? (MessageStylePickerView)v : null;
    }

    private static Field reflected(Class<?> type,String name) {
        try {Field f=type.getDeclaredField(name);f.setAccessible(true);return f;}
        catch(ReflectiveOperationException e){throw new AssertionError("Missing production field "+name,e);}
    }

    private static boolean settled(LaunchActivity host,ThemeActivity screen,RecyclerListView list,int row,
                                   int style,Field progress,Field selected,Field textSizeRow) {
        if(!shown(host,screen)||!host.hasWindowFocus()||list.isComputingLayout()||list.isAnimating()||
                list.getScrollState()!=androidx.recyclerview.widget.RecyclerView.SCROLL_STATE_IDLE||
                list.isLayoutRequested())return false;
        MessageStylePickerView picker=findPicker(list,row);
        if(picker==null||!picker.isAttachedToWindow()||!picker.isShown()||!picker.isLaidOut()||picker.isLayoutRequested())return false;
        try {
            if(progress.getFloat(picker)<0.999f||selected.getInt(picker)!=style)return false;
            int previewRow=textSizeRow.getInt(screen);
            androidx.recyclerview.widget.RecyclerView.ViewHolder preview=previewRow<0?null:list.findViewHolderForAdapterPosition(previewRow);
            if(preview!=null) {
                View view=preview.itemView;
                // The visible production TextSizeCell can own the independent
                // morph/reveal animator. If recycled, it cannot affect this frame.
                Class<?> type=view.getClass();
                while(type!=null&&!type.getSimpleName().equals("TextSizeCell"))type=type.getSuperclass();
                if(type!=null&&(reflected(type,"morphAnimator").get(view)!=null||
                        reflected(type,"revealAnimator").get(view)!=null||
                        reflected(type,"previewHeightFrom").getInt(view)>=0||view.isLayoutRequested()))return false;
            }
        } catch(IllegalAccessException e){throw new AssertionError(e);}
        return picker.getGlobalVisibleRect(new Rect())&&SharedConfig.getMessageStyle()==style&&
                MessagesController.getGlobalMainSettings().getBoolean("compactMode",false)==(style==SharedConfig.MESSAGE_STYLE_PLAIN);
    }

    private static void requireContrast(String role,int foreground,int background,double minimum) {
        assertEquals(role+" ink must be the actual opaque draw color",255,Color.alpha(foreground));
        assertEquals(role+" surface must be the actual opaque draw color",255,Color.alpha(background));
        double ratio=ColorUtils.calculateContrast(foreground,background);
        assertTrue(role+" contrast was "+ratio+" < "+minimum,ratio>=minimum);
    }

    /** Inspect the actual colors used by the rendered picker and its visible native rows. */
    private static void assertStyleRowContrast(MessageStylePickerView picker, RecyclerListView list,
                                               ThemeActivity screen, int style) {
        try {
            Class<?> type=MessageStylePickerView.class;
            assertTrue("Real picker drew its palette",reflected(type,"colorsReady").getBoolean(picker));
            int accent=reflected(type,"paletteAccent").getInt(picker);
            int background=reflected(type,"paletteBackground").getInt(picker);
            int fill=reflected(type,"pillFill").getInt(picker);
            assertEquals("Contrast must use the actual composited pill fill",ColorUtils.compositeColors(accent,background),fill);
            requireContrast("Selected pill text",reflected(type,"selectedLabelInk").getInt(picker),fill,4.5);
            requireContrast("Unselected label",reflected(type,"labelInk").getInt(picker),background,4.5);
            requireContrast("Selected card outline",reflected(type,"selectedRingInk").getInt(picker),background,3.0);
            int[] ink=(int[])reflected(type,"cardInks").get(picker);
            int[] plain=(int[])reflected(type,"plainAreas").get(picker);
            int[] card=(int[])reflected(type,"bubbleAreas").get(picker);
            int[] bubble=(int[])reflected(type,"bubbleFills").get(picker);
            for(int state=0;state<2;state++) {
                requireContrast("Plain preview icon",ink[state],plain[state],3.0);
                requireContrast("Bubble preview avatar",ink[state],card[state],3.0);
                requireContrast("Bubble preview line",ink[state],bubble[state],3.0);
            }
            int headerRow=reflected(ThemeActivity.class,"messageStyleHeaderRow").getInt(screen);
            int infoRow=reflected(ThemeActivity.class,"messageStyleInfoRow").getInt(screen);
            View headerView=list.findViewByPosition(headerRow), infoView=list.findViewByPosition(infoRow);
            assertTrue("Actual style heading must be visible",headerView instanceof HeaderCell && headerView.isShown());
            assertTrue("Actual help text must be visible",infoView instanceof TextInfoPrivacyCell && infoView.isShown());
            HeaderCell header=(HeaderCell)headerView;
            TextInfoPrivacyCell info=(TextInfoPrivacyCell)infoView;
            assertEquals(LocaleController.getString(R.string.MessageStyle),header.getTextView().getText().toString());
            assertEquals(LocaleController.getString(style==SharedConfig.MESSAGE_STYLE_PLAIN
                    ? R.string.MessageStylePlainInfo:R.string.MessageStyleBubblesInfo),info.getTextView().getText().toString());
            requireContrast("Localized style heading",header.getTextView().getCurrentTextColor(),
                    Theme.getColor(Theme.key_windowBackgroundWhite),4.5);
            requireContrast("Localized style help",info.getTextView().getCurrentTextColor(),
                    Theme.getColor(Theme.key_windowBackgroundGray),4.5);
        } catch(IllegalAccessException error) {
            throw new AssertionError(error);
        }
    }

    /** Local actual View draw for the custom-alpha edge case, not screenshot evidence. */
    private static void assertTranslucentStylePalette(Context context) {
        final int alphaAccent=0x19000000;
        MessageStylePickerView picker=new MessageStylePickerView(context,key->{
            if(key==Theme.key_windowBackgroundWhite)return Color.WHITE;
            if(key==Theme.key_featuredStickers_addButton)return alphaAccent;
            if(key==Theme.key_featuredStickers_buttonText)return Color.WHITE;
            if(key==Theme.key_windowBackgroundWhiteGrayText2)return 0x80606060;
            if(key==Theme.key_switchTrack)return 0x40606060;
            return Theme.getColor(key);
        });
        picker.measure(View.MeasureSpec.makeMeasureSpec(600,View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0,View.MeasureSpec.UNSPECIFIED));
        picker.layout(0,0,picker.getMeasuredWidth(),picker.getMeasuredHeight());
        Bitmap image=Bitmap.createBitmap(picker.getWidth(),picker.getHeight(),Bitmap.Config.ARGB_8888);
        try {
            image.eraseColor(Color.WHITE);
            picker.draw(new Canvas(image));
            Class<?> type=MessageStylePickerView.class;
            int fill=reflected(type,"pillFill").getInt(picker);
            int ink=reflected(type,"selectedLabelInk").getInt(picker);
            assertEquals(ColorUtils.compositeColors(alphaAccent,Color.WHITE),fill);
            assertEquals("Dark translucent accent is visually light over white",Color.BLACK,ink);
            requireContrast("Custom translucent selected pill",ink,fill,4.5);
            int[] glyph=(int[])reflected(type,"cardInks").get(picker);
            int[] plain=(int[])reflected(type,"plainAreas").get(picker);
            int[] card=(int[])reflected(type,"bubbleAreas").get(picker);
            int[] bubble=(int[])reflected(type,"bubbleFills").get(picker);
            for(int state=0;state<2;state++) {
                requireContrast("Custom translucent plain preview",glyph[state],plain[state],3.0);
                requireContrast("Custom translucent card avatar",glyph[state],card[state],3.0);
                requireContrast("Custom translucent bubble line",glyph[state],bubble[state],3.0);
            }
        } catch(IllegalAccessException error) {
            throw new AssertionError(error);
        } finally {image.recycle();}
    }

    private static void tapStyle(Instrumentation i,MessageStylePickerView picker,int style) {
        final float[] pt=new float[2];
        onMain("physical card geometry",()->{
            Rect visible=new Rect();
            assertTrue("Actual picker must be visible",picker.getGlobalVisibleRect(visible));
            int[] xy=new int[2];picker.getLocationOnScreen(xy);
            try {
                RectF card=((RectF[])reflected(MessageStylePickerView.class,"cards").get(picker))[style];
                assertTrue("Production card bounds must be laid out",card.width()>0&&card.height()>0);
                pt[0]=xy[0]+card.centerX();pt[1]=xy[1]+card.centerY();
            } catch(IllegalAccessException e){throw new AssertionError(e);}
            assertTrue("Card touch must be within the viewport",visible.contains((int)pt[0],(int)pt[1]));
        });
        AtomicBoolean abandoned=new AtomicBoolean();
        try {
            ioCall("physical touch injection",()->{
                long t=SystemClock.uptimeMillis();
                boolean downSent=false,upSent=false;
                MotionEvent down=MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,pt[0],pt[1],0);
                down.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                try {
                    assertFalse("Touch cancelled before dispatch",abandoned.get());
                    downSent=i.getUiAutomation().injectInputEvent(down,false);
                    assertTrue("Actual DOWN input accepted",downSent);
                    Thread.sleep(80);
                    assertFalse("Touch cancelled before UP",abandoned.get()||Thread.currentThread().isInterrupted());
                    MotionEvent up=MotionEvent.obtain(t,SystemClock.uptimeMillis(),MotionEvent.ACTION_UP,pt[0],pt[1],0);
                    up.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                    try {upSent=i.getUiAutomation().injectInputEvent(up,false);assertTrue("Actual UP input accepted",upSent);}
                    finally {up.recycle();}
                    return null;
                } finally {
                    down.recycle();
                    if(downSent&&!upSent) {
                        MotionEvent cancel=MotionEvent.obtain(t,SystemClock.uptimeMillis(),MotionEvent.ACTION_CANCEL,pt[0],pt[1],0);
                        cancel.setSource(InputDevice.SOURCE_TOUCHSCREEN);
                        try{i.getUiAutomation().injectInputEvent(cancel,false);}finally{cancel.recycle();}
                    }
                }
            });
        } catch(RuntimeException | AssertionError e){abandoned.set(true);throw e;}
    }

    @Test public void officialMessageStylePickerPersistsAndIsAccessibleInEveryPalette() throws Exception {
        Instrumentation i=InstrumentationRegistry.getInstrumentation();
        phase(i,"open-host begin");
        LaunchActivity host=openHost(i);
        phase(i,"open-host ready");
        onMain("actual translucent style fixture",()->assertTranslucentStylePalette(i.getTargetContext()));
        int original=SharedConfig.getMessageStyle();
        Theme.ThemeInfo originalTheme=Theme.getActiveTheme();
        LocaleController.LocaleInfo originalLocale=LocaleController.getInstance().getCurrentLocaleInfo();
        Field rowField=ThemeActivity.class.getDeclaredField("messageStyleRow");rowField.setAccessible(true);
        Field listField=ThemeActivity.class.getDeclaredField("listView");listField.setAccessible(true);
        Field progress=reflected(MessageStylePickerView.class,"progress"),selected=reflected(MessageStylePickerView.class,"selected");
        Field textSizeRow=reflected(ThemeActivity.class,"textSizeRow");
        Throwable failure=null;
        try {
            String variant=InstrumentationRegistry.getArguments().getString("banana_settings_variant");
            assertTrue("Unknown locale/palette variant",variant==null||variant.matches("(en|ru):[0-3]"));
            for(String lang:LANGUAGES) for(int themeIndex=0;themeIndex<THEMES.length;themeIndex++) {
                if(variant!=null&&!variant.equals(lang+":"+themeIndex))continue;
                final String theme=THEMES[themeIndex];
                String scenario=lang+":"+themeIndex;
                phase(i,scenario+" present settings");
                AtomicReference<ThemeActivity> ref=new AtomicReference<>();
                onMain("main UI operation",()->{
                    LocaleController.getInstance().applyLanguage(LocaleController.getInstance().languagesDict.get(lang),true,true,0);
                    Theme.applyTheme(Theme.getTheme(theme));
                    // The real settings row must perform the mutation, not the fixture.
                    SharedConfig.setMessageStyle(SharedConfig.MESSAGE_STYLE_BUBBLES);
                    ThemeActivity screen=new ThemeActivity(ThemeActivity.THEME_TYPE_BASIC);
                    ref.set(screen);
                    host.getActionBarLayout().presentFragment(new INavigationLayout.NavigationParams(screen).setNoAnimation(true));
                });
                ThemeActivity screen=ref.get();
                await(i,()->shown(host,screen),"Actual Chat Settings must open");
                phase(i,scenario+" settings shown");
                AtomicReference<RecyclerListView> listRef=new AtomicReference<>();
                AtomicReference<Integer> rowRef=new AtomicReference<>();
                onMain("main UI operation",()->{
                    try {
                        // Cold settings navigation must initialize real shared drawables, not
                        // hide a missing background in a draw-time null check. Both styles,
                        // selected/media variants and paused media paints need these.
                        for (String key : new String[]{
                                Theme.key_drawable_msgIn, Theme.key_drawable_msgInSelected,
                                Theme.key_drawable_msgInMedia, Theme.key_drawable_msgInMediaSelected,
                                Theme.key_drawable_msgOut, Theme.key_drawable_msgOutSelected,
                                Theme.key_drawable_msgOutMedia, Theme.key_drawable_msgOutMediaSelected}) {
                            assertTrue("Missing preview drawable: " + key,
                                    Theme.getThemeDrawable(key) instanceof org.telegram.ui.ActionBar.MessageDrawable);
                        }
                        assertNotNull(Theme.chat_radialProgressPausedPaint);
                        assertNotNull(Theme.chat_radialProgressPausedSeekbarPaint);
                        RecyclerListView list=(RecyclerListView)listField.get(screen);
                        int row=rowField.getInt(screen);
                        assertNotNull(list);assertTrue("New style row exists",row>=0);
                        assertTrue(list.getLayoutManager() instanceof LinearLayoutManager);
                        ((LinearLayoutManager)list.getLayoutManager()).scrollToPositionWithOffset(row,AndroidUtilities.dp(84));
                        listRef.set(list);rowRef.set(row);
                    } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
                });
                await(i,()-> {
                    MessageStylePickerView p=findPicker(listRef.get(),rowRef.get());
                    return p!=null && p.isLaidOut() && p.isShown() && !listRef.get().isComputingLayout();
                },"Actual message-style picker must be laid out and visible");
                phase(i,scenario+" picker laid out");
                for(int style:new int[]{SharedConfig.MESSAGE_STYLE_PLAIN,SharedConfig.MESSAGE_STYLE_BUBBLES}) {
                    String step=scenario+":"+style;
                    phase(i,step+" physical tap begin");
                    AtomicReference<MessageStylePickerView> pickerRef=new AtomicReference<>();
                    onMain("resolve actual picker",()->pickerRef.set(findPicker(listRef.get(),rowRef.get())));
                    assertNotNull(pickerRef.get());
                    tapStyle(i,pickerRef.get(),style);
                    phase(i,step+" physical tap accepted");
                    await(i,()->SharedConfig.getMessageStyle()==style &&
                            MessagesController.getGlobalMainSettings().getBoolean("compactMode",false)==(style==SharedConfig.MESSAGE_STYLE_PLAIN),
                            "Physical card tap must persist selected style");
                    phase(i,step+" persisted state");
                    // Observe local production animation/layout, not global looper idleness.
                    await(i,()->settled(host,screen,listRef.get(),rowRef.get(),style,progress,selected,textSizeRow),
                            step+" picker/preview must settle");
                    SystemClock.sleep(100);
                    await(i,()->settled(host,screen,listRef.get(),rowRef.get(),style,progress,selected,textSizeRow),
                            step+" selection must remain settled");
                    phase(i,step+" animations settled");
                    awaitRenderedFrame(host.getWindow().getDecorView(),step);
                    phase(i,step+" rendered frame committed");
                    SystemClock.sleep(60); // commit is submitted, not necessarily displayed yet
                    await(i,()->settled(host,screen,listRef.get(),rowRef.get(),style,progress,selected,textSizeRow),
                            step+" settled state after rendered frame");
                    onMain("main UI operation",()->{
                        MessageStylePickerView picker=findPicker(listRef.get(),rowRef.get());assertNotNull(picker);
                        assertStyleRowContrast(picker,listRef.get(),screen,style);
                        AccessibilityNodeInfo node=picker.createAccessibilityNodeInfo();
                        try {
                            assertTrue("Style picker must be actionable with accessibility",node.isClickable());
                            assertEquals("android.widget.Button",String.valueOf(node.getClassName()));
                            String text=String.valueOf(node.getText());
                            String selectedLabel=LocaleController.getString(style==SharedConfig.MESSAGE_STYLE_PLAIN
                                    ? R.string.MessageStylePlain:R.string.MessageStyleBubbles);
                            assertFalse(selectedLabel.startsWith("LOC_ERR"));
                            assertTrue("Accessibility label must say the selected style",text.contains(selectedLabel));
                        } finally {node.recycle();}
                    });
                    phase(i,step+" accessibility verified; screenshot begin");
                    shot(i,"official135-"+lang+"-"+theme+"-style-"+(style==SharedConfig.MESSAGE_STYLE_PLAIN?"plain":"bubbles"));
                    phase(i,step+" screenshot complete");
                }
                phase(i,scenario+" finish settings");
                onMain("finish style settings",screen::finishFragment);
                await(i,()->host.getActionBarLayout().getLastFragment()!=screen &&
                        !host.getActionBarLayout().isTransitionAnimationInProgress(),"Chat Settings must return to host");
                phase(i,scenario+" complete");
            }
        } catch(Exception | AssertionError e) {failure=e;throw e;} finally {
            try {onMain("restore style and palette",()->{
                SharedConfig.setMessageStyle(original);
                Theme.applyChatTheme(false,false);
                if(originalLocale!=null) LocaleController.getInstance().applyLanguage(originalLocale,true,true,0);
                if(originalTheme!=null) Theme.applyTheme(originalTheme);
                host.finish();
            });} catch(RuntimeException | AssertionError restore) {if(failure!=null)failure.addSuppressed(restore);else throw restore;}
        }
    }

    @Test public void officialProtectedSecurityCodeScreenRetainsFlagSecureUntilExit() throws Exception {
        Instrumentation i=InstrumentationRegistry.getInstrumentation();
        LaunchActivity host=openHost(i);
        assertTrue(SecurityCodeChatHiddenActivity.isSecurityCodeChat(777000L));
        assertFalse(SecurityCodeChatHiddenActivity.isSecurityCodeChat(-987654L));
        assertFalse("The offline fixture must not start a call",SecurityCodeChatHiddenActivity.isCallActive());
        // Present the production protective fragment directly; an actual call needs a live test
        // account. Do not create a call, load a real code, or disable secure rendering for proof.
        SecurityCodeChatHiddenActivity screen=new SecurityCodeChatHiddenActivity();
        try {
            onMain("main UI operation",()->{
                assertFalse("Fresh unsigned host should not already be secure",
                        (host.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
                host.getActionBarLayout().presentFragment(new INavigationLayout.NavigationParams(screen).setNoAnimation(true));
            });
            await(i,()->shown(host,screen)&&FlagSecureReason.isSecuredNow(host.getWindow())&&
                    (host.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0,
                    "Production security-code warning must acquire real FLAG_SECURE");
            onMain("verified secure screen exit",()->{
                assertTrue(FlagSecureReason.isSecuredNow(host.getWindow()));
                assertTrue((host.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
                screen.finishFragment();
            });
            await(i,()->host.getActionBarLayout().getLastFragment()!=screen&&
                    !FlagSecureReason.isSecuredNow(host.getWindow())&&
                    (host.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)==0,
                    "Secure reason must be released on real fragment exit");
            // Deliberately no screenshot of a FLAG_SECURE window; functional flag assertions are evidence.
        } finally {onMain("finish protected screen host",host::finish);}
    }

    private static TLGen_agent_Model model(String id) {
        SerializedData stream=new SerializedData();
        stream.writeInt32(0xd5d43c2a);stream.writeInt32(0);stream.writeString(id);stream.writeString("Fixture "+id);
        SerializedData bytes=new SerializedData(stream.toByteArray());stream.cleanup();
        try {
            TLGen_agent_Model result=TLGen_agent_Model.TLdeserialize(bytes,bytes.readInt32(true),true);
            assertNotNull(result);assertEquals(0,bytes.remaining());return result;
        } finally {bytes.cleanup();}
    }

    private static TLGen_agent_Settings settings(String provider,String model) {
        SerializedData stream=new SerializedData();
        stream.writeInt32(0x41ff3dd7);stream.writeInt32(15); // active provider, model, model_name, effort
        stream.writeInt32(0x1cb5c415);stream.writeInt32(1); // Vector<agent.ProviderKey>
        stream.writeInt32(0x784d7e10);stream.writeString(provider);stream.writeString("00AA");stream.writeInt32(1);
        stream.writeString(provider);stream.writeString(model);stream.writeString("Fixture model");stream.writeString("fast");
        SerializedData bytes=new SerializedData(stream.toByteArray());stream.cleanup();
        try {
            TLGen_agent_Settings result=TLGen_agent_Settings.TLdeserialize(bytes,bytes.readInt32(true),true);
            assertNotNull(result);assertEquals(0,bytes.remaining());return result;
        } finally {bytes.cleanup();}
    }

    private static void restore(SharedPreferences prefs,String key,String value) {
        SharedPreferences.Editor e=prefs.edit();
        if(value==null)e.remove(key);else e.putString(key,value);
        assertTrue(e.commit());
    }

    @Test public void officialAgentSettingsAndRecentModelsStayScopedWithoutProviderRequests() {
        Instrumentation i=InstrumentationRegistry.getInstrumentation();
        onMain("main UI operation",()->{
            ApplicationLoader.postInitApplication();
            assertFalse(UserConfig.getInstance(0).isClientActivated());assertFalse(UserConfig.getInstance(1).isClientActivated());
            final String provider="offline-qa-provider", other="offline-qa-other";
            final String recent="agentRecentModels_"+provider;
            SharedPreferences first=MessagesController.getMainSettings(0),second=MessagesController.getMainSettings(1);
            String firstSettings=first.getString("agentSettings",null),secondSettings=second.getString("agentSettings",null);
            String firstRecent=first.getString(recent,null),secondRecent=second.getString(recent,null);
            final String unrelated="qaOfficialAgentUnrelated";
            String originalUnrelated=first.getString(unrelated,null);
            try {
                assertTrue(first.edit().remove("agentSettings").remove(recent).commit());
                assertTrue(second.edit().remove("agentSettings").remove(recent).commit());
                AgentController a=new AgentController(0),b=new AgentController(1);
                assertFalse(a.isConnected(provider));assertFalse(b.isConnected(provider));
                a.applySettings(settings(provider,"model-a"));
                b.applySettings(settings(other,"model-b"));
                AgentController restoredA=new AgentController(0),restoredB=new AgentController(1);
                assertTrue(restoredA.isConnected(provider));assertFalse(restoredA.isConnected(other));
                assertTrue(restoredB.isConnected(other));assertFalse(restoredB.isConnected(provider));
                assertEquals("model-a",restoredA.settings.model);assertEquals("model-b",restoredB.settings.model);
                assertEquals("00AA",restoredA.settings.keys.get(0).key_last4);
                for(int j=0;j<6;j++)restoredA.addRecentModel(provider,model("model-"+j));
                restoredA.addRecentModel(provider,model("model-3"));
                assertEquals(AgentController.RECENT_MODELS_COUNT,restoredA.getRecentModels(provider).size());
                assertEquals("model-3",restoredA.getRecentModels(provider).get(0).id);
                assertEquals("model-5",restoredA.getRecentModels(provider).get(1).id);
                assertTrue(restoredB.getRecentModels(provider).isEmpty());
                assertEquals("model-3",new AgentController(0).getRecentModels(provider).get(0).id);
                String persisted=first.getString("agentSettings",null);
                AccountScope.invalidate(0);
                assertFalse(restoredA.belongsToCurrentAccount());
                restoredA.applySettings(settings(other,"stale-model"));
                restoredA.addRecentModel(provider,model("stale-recent"));
                assertEquals("Stale callbacks must not overwrite a reused slot",persisted,first.getString("agentSettings",null));
                assertEquals("model-3",new AgentController(0).getRecentModels(provider).get(0).id);
                assertTrue(first.edit().putString(unrelated,"keep").commit());
                AgentController.clearStoredAccountState(0);
                assertNull(first.getString("agentSettings",null));
                assertNull(first.getString(recent,null));
                assertEquals("keep",first.getString(unrelated,null));
                assertTrue(new AgentController(1).isConnected(other));
                // Never call loadProviders/connect/disconnect/setModel/setEffort, nor use an API key.
            } finally {
                restore(first,"agentSettings",firstSettings);restore(second,"agentSettings",secondSettings);
                restore(first,recent,firstRecent);restore(second,recent,secondRecent);restore(first,unrelated,originalUnrelated);
            }
        });
    }
}

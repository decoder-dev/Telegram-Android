package org.telegram.banana;

import android.app.Instrumentation;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.graphics.Bitmap;
import android.graphics.Rect;
import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.View;
import android.view.WindowManager;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.recyclerview.widget.LinearLayoutManager;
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
import org.telegram.ui.Components.RecyclerListView;
import org.telegram.ui.LaunchActivity;
import org.telegram.ui.SecurityCodeChatHiddenActivity;
import org.telegram.ui.ThemeActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;

import static org.junit.Assert.*;

/** Actual UI and local protocol/persistence tests. No user account, provider key, or payment required. */
public class Official135FeatureTest {
    private static final String[] THEMES={"Classic White","Banana Cream","Banana Graphite","Classic Black"};
    private static final String[] LANGUAGES={"en","ru"};

    private static void await(Instrumentation i,BooleanSupplier condition,String description,long timeout) {
        long deadline=SystemClock.uptimeMillis()+timeout;
        AtomicBoolean ready=new AtomicBoolean();
        do {
            i.runOnMainSync(()->ready.set(condition.getAsBoolean()));
            if(ready.get()) return;
            SystemClock.sleep(50);
        } while(SystemClock.uptimeMillis()<deadline);
        fail(description);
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

    private static void shot(Instrumentation i,String name) throws Exception {
        if("false".equalsIgnoreCase(InstrumentationRegistry.getArguments().getString("banana_capture_screenshots","true"))) return;
        File dir=i.getTargetContext().getExternalFilesDir("banana-smoke");
        assertNotNull(dir); assertTrue(dir.isDirectory()||dir.mkdirs());
        Bitmap image=i.getUiAutomation().takeScreenshot();
        assertNotNull(image);
        try(FileOutputStream out=new FileOutputStream(new File(dir,name+".png"))) {
            assertTrue(image.compress(Bitmap.CompressFormat.PNG,100,out));
        } finally { image.recycle(); }
    }

    private static boolean shown(LaunchActivity host,BaseFragment fragment) {
        return host.getActionBarLayout().getLastFragment()==fragment && fragment.getFragmentView()!=null
                &&fragment.getFragmentView().isLaidOut()&&!host.getActionBarLayout().isTransitionAnimationInProgress();
    }

    private static MessageStylePickerView findPicker(RecyclerListView list,int row) {
        View v=list.findViewByPosition(row);
        return v instanceof MessageStylePickerView ? (MessageStylePickerView)v : null;
    }

    private static void tapStyle(Instrumentation i,MessageStylePickerView picker,int style) {
        final float[] pt=new float[2];
        i.runOnMainSync(()->{
            Rect visible=new Rect();
            assertTrue("Actual picker must be visible",picker.getGlobalVisibleRect(visible));
            int[] xy=new int[2];picker.getLocationOnScreen(xy);
            pt[0]=xy[0]+picker.getWidth()*(style==SharedConfig.MESSAGE_STYLE_PLAIN?0.75f:0.25f);
            pt[1]=xy[1]+AndroidUtilities.dp(35);
            assertTrue("Card touch must be within the viewport",visible.contains((int)pt[0],(int)pt[1]));
        });
        long t=SystemClock.uptimeMillis();
        MotionEvent down=MotionEvent.obtain(t,t,MotionEvent.ACTION_DOWN,pt[0],pt[1],0);
        MotionEvent up=MotionEvent.obtain(t,t+80,MotionEvent.ACTION_UP,pt[0],pt[1],0);
        try {
            i.sendPointerSync(down);SystemClock.sleep(80);i.sendPointerSync(up);
        } finally {down.recycle();up.recycle();}
    }

    @Test public void officialMessageStylePickerPersistsAndIsAccessibleInEveryPalette() throws Exception {
        Instrumentation i=InstrumentationRegistry.getInstrumentation();
        LaunchActivity host=openHost(i);
        int original=SharedConfig.getMessageStyle();
        Theme.ThemeInfo originalTheme=Theme.getActiveTheme();
        LocaleController.LocaleInfo originalLocale=LocaleController.getInstance().getCurrentLocaleInfo();
        Field rowField=ThemeActivity.class.getDeclaredField("messageStyleRow");rowField.setAccessible(true);
        Field listField=ThemeActivity.class.getDeclaredField("listView");listField.setAccessible(true);
        try {
            String variant=InstrumentationRegistry.getArguments().getString("banana_settings_variant");
            assertTrue("Unknown locale/palette variant",variant==null||variant.matches("(en|ru):[0-3]"));
            for(String lang:LANGUAGES) for(int themeIndex=0;themeIndex<THEMES.length;themeIndex++) {
                if(variant!=null&&!variant.equals(lang+":"+themeIndex))continue;
                final String theme=THEMES[themeIndex];
                AtomicReference<ThemeActivity> ref=new AtomicReference<>();
                i.runOnMainSync(()->{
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
                AtomicReference<RecyclerListView> listRef=new AtomicReference<>();
                AtomicReference<Integer> rowRef=new AtomicReference<>();
                i.runOnMainSync(()->{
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
                for(int style:new int[]{SharedConfig.MESSAGE_STYLE_PLAIN,SharedConfig.MESSAGE_STYLE_BUBBLES}) {
                    AtomicReference<MessageStylePickerView> pickerRef=new AtomicReference<>();
                    i.runOnMainSync(()->pickerRef.set(findPicker(listRef.get(),rowRef.get())));
                    assertNotNull(pickerRef.get());
                    tapStyle(i,pickerRef.get(),style);
                    await(i,()->SharedConfig.getMessageStyle()==style &&
                            MessagesController.getGlobalMainSettings().getBoolean("compactMode",false)==(style==SharedConfig.MESSAGE_STYLE_PLAIN),
                            "Physical card tap must persist selected style");
                    SystemClock.sleep(650);
                    i.waitForIdleSync();
                    i.runOnMainSync(()->{
                        MessageStylePickerView picker=findPicker(listRef.get(),rowRef.get());assertNotNull(picker);
                        AccessibilityNodeInfo node=picker.createAccessibilityNodeInfo();
                        try {
                            assertTrue("Style picker must be actionable with accessibility",node.isClickable());
                            assertEquals("android.widget.Button",String.valueOf(node.getClassName()));
                            String text=String.valueOf(node.getText());
                            String selected=LocaleController.getString(style==SharedConfig.MESSAGE_STYLE_PLAIN
                                    ? R.string.MessageStylePlain:R.string.MessageStyleBubbles);
                            assertFalse(selected.startsWith("LOC_ERR"));
                            assertTrue("Accessibility label must say the selected style",text.contains(selected));
                        } finally {node.recycle();}
                    });
                    shot(i,"official135-"+lang+"-"+theme+"-style-"+(style==SharedConfig.MESSAGE_STYLE_PLAIN?"plain":"bubbles"));
                }
                i.runOnMainSync(screen::finishFragment);
                await(i,()->host.getActionBarLayout().getLastFragment()!=screen &&
                        !host.getActionBarLayout().isTransitionAnimationInProgress(),"Chat Settings must return to host");
            }
        } finally {
            i.runOnMainSync(()->{
                SharedConfig.setMessageStyle(original);
                Theme.applyChatTheme(false,false);
                if(originalLocale!=null) LocaleController.getInstance().applyLanguage(originalLocale,true,true,0);
                if(originalTheme!=null) Theme.applyTheme(originalTheme);
                host.finish();
            });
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
            i.runOnMainSync(()->{
                assertFalse("Fresh unsigned host should not already be secure",
                        (host.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
                host.getActionBarLayout().presentFragment(new INavigationLayout.NavigationParams(screen).setNoAnimation(true));
            });
            await(i,()->shown(host,screen)&&FlagSecureReason.isSecuredNow(host.getWindow())&&
                    (host.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0,
                    "Production security-code warning must acquire real FLAG_SECURE");
            i.waitForIdleSync();
            i.runOnMainSync(()->{
                assertTrue(FlagSecureReason.isSecuredNow(host.getWindow()));
                assertTrue((host.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)!=0);
                screen.finishFragment();
            });
            await(i,()->host.getActionBarLayout().getLastFragment()!=screen&&
                    !FlagSecureReason.isSecuredNow(host.getWindow())&&
                    (host.getWindow().getAttributes().flags&WindowManager.LayoutParams.FLAG_SECURE)==0,
                    "Secure reason must be released on real fragment exit");
            // Deliberately no screenshot of a FLAG_SECURE window; functional flag assertions are evidence.
        } finally {i.runOnMainSync(host::finish);}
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
        i.runOnMainSync(()->{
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

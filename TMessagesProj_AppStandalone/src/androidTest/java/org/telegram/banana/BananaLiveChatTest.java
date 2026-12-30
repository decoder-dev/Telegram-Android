package org.telegram.banana;

import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Build;
import android.os.Bundle;
import android.os.ParcelFileDescriptor;
import android.os.SystemClock;
import android.view.WindowInsets;
import android.view.accessibility.AccessibilityNodeInfo;
import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.telegram.messenger.*;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.INavigationLayout;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.ChatActivityEnterView;
import org.telegram.ui.LaunchActivity;

import java.io.*;
import java.security.SecureRandom;
import java.util.Locale;
import java.util.Arrays;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import android.view.View;
import android.view.accessibility.AccessibilityNodeProvider;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;
import java.util.function.BooleanSupplier;
import static org.junit.Assert.*;

/** Not part of offline smoke. Only an explicitly locked fresh debug emulator may execute this. */
public final class BananaLiveChatTest {
    private static final int ACCOUNT=0;
    private static final String PREFIX="Banana synthetic QA";
    private Instrumentation i;
    private ConnectionsManager manager;
    private boolean sessionAuthorized, owned;
    private long self;
    private final String[] dc={"149.154.175.40","149.154.167.40","149.154.175.117"};

    private String shell(String command) throws Exception {
        // Independent read from rooted guest. Do not trust a passed boolean or app preference.
        ParcelFileDescriptor fd=i.getUiAutomation().executeShellCommand("su 0 "+command);
        try(InputStream in=new ParcelFileDescriptor.AutoCloseInputStream(fd); ByteArrayOutputStream out=new ByteArrayOutputStream()) {
            byte[] b=new byte[1024]; int n;
            while((n=in.read(b))!=-1) {assertTrue(out.size()+n<32768);out.write(b,0,n);}
            return out.toString("UTF-8").trim();
        }
    }

    private void firewall() throws Exception {
        for(String tool:new String[]{"iptables","ip6tables"}) {
            String chain="-N BANANA_TEST_ONLY\n-A BANANA_TEST_ONLY -o lo -j ACCEPT\n";
            if(tool.equals("iptables")) for(String ip:dc)
                chain+="-A BANANA_TEST_ONLY -d "+ip+"/32 -p tcp -m tcp --dport 443 -j ACCEPT\n";
            chain+="-A BANANA_TEST_ONLY -j DROP";
            assertEquals("Exact guest firewall required",chain,shell(tool+" -w -S BANANA_TEST_ONLY"));
            assertTrue("Output must default-deny before any established flow",shell(tool+" -w -S OUTPUT")
                    .startsWith("-P OUTPUT DROP\n-A OUTPUT -j BANANA_TEST_ONLY\n"));
            assertTrue("No forwarding",shell(tool+" -w -S FORWARD").startsWith("-P FORWARD DROP\n-A FORWARD -j DROP"));
        }
    }

    private void guard() throws Exception {
        firewall();
        assertTrue("No production RPC",manager.isTestBackend());
        for(int slot=0;slot<UserConfig.MAX_ACCOUNT_COUNT;slot++)
            if(slot!=ACCOUNT || !owned)assertFalse("Unexpected populated slot",UserConfig.getInstance(slot).isClientActivated());
        if(owned)assertEquals("Only newly created test identity",self,UserConfig.getInstance(ACCOUNT).getClientUserId());
    }

    private void stage(String name) {
        Bundle status=new Bundle();
        status.putString("stream","\nBANANA_LIVE_STAGE="+name+"\n");
        i.sendStatus(0,status);
    }

    private TLObject rpc(TLObject request,boolean beforeLogin) throws Exception {
        guard();
        CountDownLatch latch=new CountDownLatch(1);
        AtomicReference<TLObject> answer=new AtomicReference<>();
        AtomicReference<TLRPC.TL_error> error=new AtomicReference<>();
        int flags=ConnectionsManager.RequestFlagFailOnServerErrors | (beforeLogin?ConnectionsManager.RequestFlagWithoutLogin:0);
        int id=manager.sendRequest(request,(r,e)->{answer.set(r);error.set(e);latch.countDown();},flags);
        if(!latch.await(45,TimeUnit.SECONDS)) {manager.cancelRequest(id,true);fail("Test DC unavailable: RPC timeout");}
        // Never echo raw server errors, phone/code/hash or account material.
        assertTrue("Test DC RPC rejected "+request.getClass().getSimpleName(),error.get()==null);
        guard();return answer.get();
    }

    private void ui(Runnable r) throws Exception {
        guard();i.runOnMainSync(r);guard();
    }

    private void await(BooleanSupplier check,String message) throws Exception {
        for(int n=0;n<300;n++) {
            guard();
            AtomicReference<Boolean> ok=new AtomicReference<>(false);
            i.runOnMainSync(()->ok.set(check.getAsBoolean()));
            if(ok.get())return;
            SystemClock.sleep(100);
        }
        fail(message);
    }

    private TLRPC.Message ownHistory(String marker) throws Exception {
        for(int k=0;k<12;k++) {
            assertTrue(owned);
            TLMethod_messages_getHistory req=new TLMethod_messages_getHistory();
            req.peer=MessagesController.getInstance(ACCOUNT).getInputPeer(self);req.limit=10;
            assertTrue(req.peer instanceof TLGen_InputPeer_inputPeerSelf);
            TLObject result=rpc(req,false);
            assertTrue(result instanceof TLGen_messages_Messages);
            for(TLRPC.Message m:((TLGen_messages_Messages)result).messages)
                if(marker.equals(m.message)) {assertTrue(m.id>0 && m.out && m.peer_id!=null && m.peer_id.user_id==self);return m;}
            SystemClock.sleep(500);
        }
        fail("Synthetic marker not acknowledged by test DC");return null;
    }

    private ChatMessageCell visibleCell(ChatActivity chat,int id) {
        if(chat.getChatListView()==null)return null;
        for(int x=0;x<chat.getChatListView().getChildCount();x++) {
            android.view.View view=chat.getChatListView().getChildAt(x);
            if(view instanceof ChatMessageCell) {
                ChatMessageCell cell=(ChatMessageCell)view;
                if(cell.getMessageObject()!=null && cell.getMessageObject().getId()==id)return cell;
            }
        }
        return null;
    }

    private static boolean pinnedViewVisible(ChatActivity chat) {
        try {
            Field field=ChatActivity.class.getDeclaredField("pinnedMessageView");field.setAccessible(true);
            View view=(View)field.get(chat);
            return view!=null && view.isShown() && view.getHeight()>0;
        } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
    }

    private static void accessibleDocument(ChatMessageCell cell,String fileName) {
        try {
            Class<?> type=Class.forName("org.telegram.ui.Cells.ChatMessageAccessibilityNodeProvider");
            Constructor<?> ctor=type.getDeclaredConstructor(ChatMessageCell.class);ctor.setAccessible(true);
            AccessibilityNodeInfo node=((AccessibilityNodeProvider)ctor.newInstance(cell)).createAccessibilityNodeInfo(View.NO_ID);
            assertNotNull(node);
            try {assertTrue("Full synthetic document filename missing from accessibility", 
                    (String.valueOf(node.getText())+" "+node.getContentDescription()).contains(fileName));}
            finally {node.recycle();}
        } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
    }

    private void shot(String stage) throws Exception {
        guard();
        File dir=i.getTargetContext().getExternalFilesDir("banana-test-chat");
        assertNotNull(dir);assertTrue(dir.isDirectory()||dir.mkdirs());
        Bitmap bitmap=i.getUiAutomation().takeScreenshot();assertNotNull(bitmap);
        try(FileOutputStream stream=new FileOutputStream(new File(dir,stage+".png"))) {
            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,stream));
        } finally {bitmap.recycle();}
    }

    @Test public void newlyCreatedTestAccountOwnChatComposerReplyPinAndFile() throws Exception {
        i=InstrumentationRegistry.getInstrumentation();
        assertEquals("Explicit external QA opt-in","YES",InstrumentationRegistry.getArguments().getString("banana_live_test_chat"));
        assertTrue("Debug emulator only",BuildVars.DEBUG_VERSION && ("ranchu".equals(Build.HARDWARE)||"goldfish".equals(Build.HARDWARE)));
        firewall(); // before initializing any app account
        boolean originalLogging=BuildVars.LOGS_ENABLED;
        BuildVars.LOGS_ENABLED=false;
        AtomicReference<LaunchActivity> hostRef=new AtomicReference<>();
        File fixture=null;
        try {
            i.runOnMainSync(ApplicationLoader::postInitApplication);
            for(int slot=0;slot<UserConfig.MAX_ACCOUNT_COUNT;slot++)
                assertFalse("All account slots must be empty",UserConfig.getInstance(slot).isClientActivated());
            manager=ConnectionsManager.getInstance(ACCOUNT);
            if(!manager.isTestBackend())manager.switchBackend(false);
            for(int n=0;n<200&&!manager.isTestBackend();n++)SystemClock.sleep(50);
            guard();
            assertTrue("Configured API pair required",BuildVars.APP_ID>0&&BuildVars.APP_HASH.length()==32);
            String phone="999662"+String.format(Locale.ROOT,"%04d",new SecureRandom().nextInt(10000));
            TLMethod_auth_sendCode send=new TLMethod_auth_sendCode();
            send.phone_number=phone;send.api_id=BuildVars.APP_ID;send.api_hash=BuildVars.APP_HASH;
            send.settings=new TLGen_CodeSettings();
            TLObject response=rpc(send,true);
            if(response instanceof TLGen_auth_SentCode_sentCodeSuccess) {
                sessionAuthorized=true;fail("UNAVAILABLE: unexpected existing authorization, no content accessed");
            }
            assertTrue("UNAVAILABLE: reserved-number send-code unsupported",response instanceof TLGen_auth_SentCode_sentCode);
            TLGen_auth_SentCode_sentCode code=(TLGen_auth_SentCode_sentCode)response;
            assertTrue("Only documented deterministic 5-digit test code",code.type.length==5);
            assertTrue(code.type instanceof TLGen_auth_SentCodeType_sentCodeTypeApp || code.type instanceof TLGen_auth_SentCodeType_sentCodeTypeSms);
            TLMethod_auth_signIn sign=new TLMethod_auth_signIn();
            sign.phone_number=phone;sign.phone_code_hash=code.phone_code_hash;sign.phone_code="22222";
            response=rpc(sign,true);
            if(response instanceof TLGen_auth_Authorization_authorization) {
                sessionAuthorized=true;fail("UNAVAILABLE: randomized test-number collision; no content accessed");
            }
            assertTrue("UNAVAILABLE: new account ownership not established",response instanceof TLGen_auth_Authorization_authorizationSignUpRequired);
            assertNull("Terms require an explicit interactive decision",((TLGen_auth_Authorization_authorizationSignUpRequired)response).terms_of_service);
            TLMethod_auth_signUp signup=new TLMethod_auth_signUp();
            signup.phone_number=phone;signup.phone_code_hash=code.phone_code_hash;
            signup.first_name="Banana";signup.last_name="Synthetic QA";
            response=rpc(signup,true);
            assertTrue("UNAVAILABLE: test signup rejected",response instanceof TLGen_auth_Authorization_authorization);
            sessionAuthorized=true;
            TLGen_User user=((TLGen_auth_Authorization_authorization)response).user;
            assertNotNull(user);assertTrue(user.id>0);assertTrue("Returned identity must match randomized test number",phone.equals(user.phone));
            self=user.id;guard();
            i.runOnMainSync(()->{
                UserConfig config=UserConfig.getInstance(ACCOUNT);
                config.syncContacts=false;
                manager.setUserId(self);
                config.setCurrentUser(user);config.saveConfig(true);
                UserConfig.selectedAccount=ACCOUNT;
                MessagesController.getInstance(ACCOUNT).putUser(user,false);
            });
            owned=true;guard();
            stage("NEW_TEST_ACCOUNT");
            i.getTargetContext().startActivity(new Intent(i.getTargetContext(),LaunchActivity.class)
                    .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
            await(()->{
                LaunchActivity h=LaunchActivity.instance;
                if(h==null||h.isFinishing()||!h.hasWindowFocus()||h.getActionBarLayout()==null)return false;
                hostRef.set(h);return true;
            },"Own account launcher not visible");
            LaunchActivity host=hostRef.get();
            Bundle args=new Bundle();args.putLong("user_id",self);
            ChatActivity chat=new ChatActivity(args);chat.setCurrentAccount(ACCOUNT);
            ui(()->host.getActionBarLayout().presentFragment(new INavigationLayout.NavigationParams(chat).setNoAnimation(true)));
            await(()->host.getActionBarLayout().getLastFragment()==chat && chat.getDialogId()==self &&
                    chat.getChatActivityEnterView()!=null && chat.getChatActivityEnterView().getEditField()!=null,
                    "Real own Saved Messages ChatActivity not visible");
            ChatActivityEnterView composer=chat.getChatActivityEnterView();
            ui(()->{assertEquals(self,chat.getDialogId());composer.getEditField().requestFocus();composer.openKeyboard();});
            await(()->composer.getRootWindowInsets()!=null&&composer.getRootWindowInsets().isVisible(WindowInsets.Type.ime()),"Real IME never visible");
            String text=PREFIX+" message";
            ui(()->composer.setFieldText(text));
            shot("own-chat-keyboard");
            ui(()->{assertEquals(self,chat.getDialogId());composer.sendMessage();});
            TLRPC.Message original=ownHistory(text);
            stage("COMPOSER_SEND_ACK");
            await(()->visibleCell(chat,original.id)!=null,"Acknowledged message absent from native chat");
            String reply=PREFIX+" reply";
            ui(()->{ChatMessageCell c=visibleCell(chat,original.id);assertNotNull(c);chat.showFieldPanelForReply(c.getMessageObject());composer.setFieldText(reply);composer.sendMessage();});
            TLRPC.Message replied=ownHistory(reply);
            assertNotNull(replied.reply_to);assertEquals(original.id,replied.reply_to.reply_to_msg_id);
            stage("REPLY_ACK");
            String caption=PREFIX+" file";
            fixture=new File(i.getTargetContext().getCacheDir(),"Banana-synthetic-long-document-build-release-check.txt");
            try(FileOutputStream f=new FileOutputStream(fixture)){f.write("Synthetic QA fixture only".getBytes(java.nio.charset.StandardCharsets.UTF_8));}
            final File f=fixture;
            ui(()->{assertEquals(self,chat.getDialogId());SendMessagesHelper.prepareSendingDocument(AccountInstance.getInstance(ACCOUNT),
                    f.getAbsolutePath(),f.getAbsolutePath(),null,caption,"text/plain",self,null,null,null,null,null,true,0,null,SendMessageChatArguments.EMPTY,false);});
            TLRPC.Message document=ownHistory(caption);
            TLRPC.Document doc=MessageObject.getDocument(document);assertNotNull(doc);
            assertEquals(f.length(),doc.size);assertEquals(f.getName(),FileLoader.getDocumentFileName(doc));
            stage("FILE_UPLOAD_ACK");
            await(()->visibleCell(chat,document.id)!=null,"Actual file card absent");
            String fileReply=PREFIX+" file reply";
            ui(()->{
                ChatMessageCell c=visibleCell(chat,document.id);assertNotNull(c);
                accessibleDocument(c,f.getName());
                assertEquals(self,chat.getDialogId());
                chat.showFieldPanelForReply(c.getMessageObject());
                composer.setFieldText(fileReply);composer.sendMessage();
            });
            TLRPC.Message replyToFile=ownHistory(fileReply);
            assertNotNull(replyToFile.reply_to);assertEquals(document.id,replyToFile.reply_to.reply_to_msg_id);
            stage("FILE_REPLY_ACK");
            ui(()->MessagesController.getInstance(ACCOUNT).pinMessage(null,user,document.id,false,false,false));
            boolean acknowledged=false;
            for(int retry=0;retry<8&&!acknowledged;retry++){acknowledged=ownHistory(caption).pinned;if(!acknowledged)SystemClock.sleep(500);}
            assertTrue("Pin must be acknowledged by test DC",acknowledged);
            await(()->pinnedViewVisible(chat),"Actual top pinned-message panel missing");
            ui(()->{
                composer.getEditField().clearFocus();AndroidUtilities.hideKeyboard(composer.getEditField());
            });
            SystemClock.sleep(700);shot("own-chat-file-pin");
            stage("PIN_ACK");
            // A separate brand-new cache destination is required. Never claim a download
            // from a pre-existing uploaded copy. Only our acknowledged self document is used.
            FileLoader loader=FileLoader.getInstance(ACCOUNT);
            File destination=loader.getPathToAttach(doc,true);
            byte[] expected="Synthetic QA fixture only".getBytes(java.nio.charset.StandardCharsets.UTF_8);
            assertFalse("UNAVAILABLE: destination already cached; no network download evidence",destination.exists());
            assertTrue("Remove only our synthetic upload source",f.delete());
            File existing=loader.getPathToMessage(document);
            assertFalse("UNAVAILABLE: uploaded local copy still exists",existing.exists());
            ui(()->loader.loadFile(doc,new MessageObject(ACCOUNT,document,false,false),FileLoader.PRIORITY_NORMAL,1));
            for(int step=0;step<120&&!destination.isFile();step++){guard();SystemClock.sleep(500);}
            assertTrue("UNAVAILABLE: no downloaded cache result",destination.isFile());
            try(InputStream input=new FileInputStream(destination);ByteArrayOutputStream bytes=new ByteArrayOutputStream()){
                byte[] buffer=new byte[256];int got;
                while((got=input.read(buffer))!=-1){assertTrue(bytes.size()+got<=expected.length);bytes.write(buffer,0,got);}
                assertTrue("Downloaded self-document bytes differ",Arrays.equals(expected,bytes.toByteArray()));
            }
            stage("FILE_DOWNLOAD_BYTES");
        } finally {
            try {
                if(manager!=null && sessionAuthorized) {
                    firewall();assertTrue(manager.isTestBackend());
                    // No account delete, history deletion, other users or production logout.
                    rpc(new TLMethod_auth_logOut(),!owned);
                    stage("LOGOUT_ACK");
                }
            } finally {
                if(manager!=null) {
                    i.runOnMainSync(()->{
                        LaunchActivity host=hostRef.get();if(host!=null)host.finish();
                        if(owned)UserConfig.getInstance(ACCOUNT).clearConfig();
                        manager.cleanup(true);
                    });
                }
                if(fixture!=null)fixture.delete();
                BuildVars.LOGS_ENABLED=originalLogging;
            }
        }
    }
}

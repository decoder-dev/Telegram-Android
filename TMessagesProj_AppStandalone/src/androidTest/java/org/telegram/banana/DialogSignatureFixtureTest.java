package org.telegram.banana;

import android.app.Dialog;
import android.app.Instrumentation;
import android.content.Intent;
import android.graphics.Bitmap;
import android.os.Bundle;
import android.os.SystemClock;
import android.text.Layout;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.view.accessibility.AccessibilityNodeInfo;
import android.view.accessibility.AccessibilityNodeProvider;
import android.widget.LinearLayout;

import androidx.test.platform.app.InstrumentationRegistry;

import org.junit.Test;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessageObject;
import org.telegram.messenger.SharedConfig;
import org.telegram.messenger.UserConfig;
import org.telegram.tgnet.TLRPC;
import org.telegram.tlgen.TLGen_Peer_peerUser;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.Business.BusinessBotButton;
import org.telegram.ui.Cells.ChatMessageCell;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.LaunchActivity;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.util.concurrent.atomic.AtomicReference;

import static org.junit.Assert.*;

/** Production cells and accessory in an attached, local-only fixture; not an authenticated chat. */
public class DialogSignatureFixtureTest {
    private static final long PEER=40000000042L;
    private static final String FILE="Quarterly-архив-مستند-very-long-filename-with-signature-and-build-metadata.pdf";
    private static final String[] PALETTES={"Classic White","Banana Cream","Banana Graphite","Classic Black"};

    private static Object field(Object object,String name) {
        try {
            Field f=object.getClass().getDeclaredField(name);f.setAccessible(true);return f.get(object);
        } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
    }

    private static MessageObject message(int id,String text,boolean outgoing,File file) {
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
        MessageObject result=new MessageObject(0,raw,true,false);
        if(file!=null) {result.attachPathExists=true;result.mediaExists=true;}
        return result;
    }

    private static ChatMessageCell cell(LaunchActivity host,LinearLayout parent,MessageObject message,boolean near) {
        ChatMessageCell cell=new ChatMessageCell(host,0);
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
            } finally {node.recycle();}
        } catch(ReflectiveOperationException e) {throw new AssertionError(e);}
    }

    private static void disjoint(View a,View b) {
        assertTrue("Sibling targets must not overlap", a.getRight()<=b.getLeft() || b.getRight()<=a.getLeft());
    }

    @Test public void productionDocumentReplyAndBusinessTargetsRenderInEveryPalette() throws Exception {
        Instrumentation i=InstrumentationRegistry.getInstrumentation();
        i.runOnMainSync(ApplicationLoader::postInitApplication);
        assertFalse(UserConfig.getInstance(0).isClientActivated());
        i.getTargetContext().startActivity(new Intent(i.getTargetContext(),LaunchActivity.class)
                .setAction(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        LaunchActivity host=null;
        for(int attempt=0;attempt<300 && host==null;attempt++) {
            LaunchActivity a=LaunchActivity.instance;
            if(a!=null && !a.isFinishing() && a.hasWindowFocus())host=a;
            else SystemClock.sleep(100);
        }
        assertNotNull(host);
        final LaunchActivity activity=host;
        final Theme.ThemeInfo original=Theme.getActiveTheme();
        final int previousStyle=SharedConfig.getMessageStyle(),previousSize=SharedConfig.fontSize;
        final boolean previousRtl=LocaleController.isRTL;
        File file=File.createTempFile("qa-local-document-",".pdf",i.getTargetContext().getCacheDir());
        try(FileOutputStream stream=new FileOutputStream(file)) {stream.write(new byte[4096]);}
        try {
            for(int variant=0;variant<PALETTES.length;variant++) {
                final int n=variant;
                AtomicReference<Dialog> dialog=new AtomicReference<>();
                AtomicReference<ChatMessageCell> docCell=new AtomicReference<>(),replyCell=new AtomicReference<>();
                AtomicReference<BusinessBotButton> business=new AtomicReference<>();
                i.runOnMainSync(()->{
                    Theme.applyTheme(Theme.getTheme(PALETTES[n]));
                    SharedConfig.setMessageStyle(SharedConfig.MESSAGE_STYLE_BUBBLES);
                    SharedConfig.fontSize=n>=2?24:16;
                    LocaleController.isRTL=n==3;
                    Theme.createChatResources(activity,false);
                    LinearLayout container=new LinearLayout(activity);
                    container.setOrientation(LinearLayout.VERTICAL);
                    container.setBackgroundColor(Theme.getColor(Theme.key_windowBackgroundWhite));
                    container.setLayoutDirection(n==3?View.LAYOUT_DIRECTION_RTL:View.LAYOUT_DIRECTION_LTR);
                    Bundle args=new Bundle();args.putLong("user_id",PEER);
                    ChatActivity chat=new ChatActivity(args);chat.setCurrentAccount(0);
                    BusinessBotButton bar=new BusinessBotButton(activity,chat,null);
                    container.addView(bar,new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,AndroidUtilities.dp(56)));
                    business.set(bar);
                    MessageObject doc=message(-101,"",false,file);
                    docCell.set(cell(activity,container,doc,true));
                    MessageObject reply=message(-102,"Local reply to the document",true,null);
                    reply.replyMessageObject=doc;
                    TLRPC.TL_messageReplyHeader header=new TLRPC.TL_messageReplyHeader();
                    header.reply_to_msg_id=-101;reply.messageOwner.reply_to=header;
                    reply.messageOwner.flags|=TLRPC.MESSAGE_FLAG_REPLY;
                    replyCell.set(cell(activity,container,reply,false));
                    Dialog d=new Dialog(activity);
                    d.requestWindowFeature(Window.FEATURE_NO_TITLE);d.setContentView(container);d.show();
                    d.getWindow().setLayout(n>=2?AndroidUtilities.dp(300):ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT);
                    dialog.set(d);
                });
                try {
                    i.waitForIdleSync();SystemClock.sleep(650);
                    i.runOnMainSync(()->{
                        ChatMessageCell doc=docCell.get(),reply=replyCell.get();
                        assertNotNull(doc.getMessageObject());assertNotNull(reply.getMessageObject());
                        Layout title=(Layout)field(doc,"docTitleLayout"),info=(Layout)field(doc,"infoLayout");
                        assertNotNull(title);assertNotNull(info);
                        assertTrue(title.getLineCount()<=2);assertEquals(1,info.getLineCount());
                        assertTrue(info.getText().toString().contains("PDF"));
                        assertTrue(info.getLineWidth(0)<=info.getWidth()+1);
                        assertTrue(doc.getBackgroundDrawableRight()>doc.getBackgroundDrawableLeft());
                        assertTrue("Document bubble must fit measured viewport",doc.getBackgroundDrawableLeft()>=0 && doc.getBackgroundDrawableRight()<=doc.getWidth());
                        assertNotNull("Real reply preview must be bound",reply.replyTextLayout);
                        accessibleDocument(doc);
                        BusinessBotButton bar=business.get();
                        View action=(View)field(bar,"pauseButton"),menu=(View)field(bar,"menuView"),text=(View)field(bar,"textLayout");
                        for(View target:new View[]{action,menu}) {
                            assertTrue(target.getWidth()>=AndroidUtilities.dp(48));
                            assertTrue(target.getHeight()>=AndroidUtilities.dp(48));
                        }
                        disjoint(action,menu);disjoint(text,action);disjoint(text,menu);
                        assertNotNull(menu.getContentDescription());
                    });
                    if(!"false".equalsIgnoreCase(InstrumentationRegistry.getArguments().getString("banana_capture_screenshots","true"))) {
                        File dir=i.getTargetContext().getExternalFilesDir("banana-smoke");
                        assertNotNull(dir);assertTrue(dir.isDirectory()||dir.mkdirs());
                        Bitmap bitmap=i.getUiAutomation().takeScreenshot();assertNotNull(bitmap);
                        try(FileOutputStream out=new FileOutputStream(new File(dir,"signature-"+PALETTES[n]+".png"))) {
                            assertTrue(bitmap.compress(Bitmap.CompressFormat.PNG,100,out));
                        } finally {bitmap.recycle();}
                    }
                } finally {i.runOnMainSync(()->dialog.get().dismiss());}
            }
        } finally {
            i.runOnMainSync(()->{
                LocaleController.isRTL=previousRtl;SharedConfig.fontSize=previousSize;
                SharedConfig.setMessageStyle(previousStyle);
                if(original!=null)Theme.applyTheme(original);
                Theme.createChatResources(activity,false);activity.finish();
            });
            file.delete();
        }
    }
}

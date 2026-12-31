"""Source contract for the real attached preview; never fake readiness with global idleness."""
from pathlib import Path
import unittest

ROOT=Path(__file__).resolve().parents[1]
SOURCE=ROOT/"TMessagesProj_AppStandalone/src/androidTest/java/org/telegram/banana/DialogSignatureFixtureTest.java"

class DialogSignatureWaitContract(unittest.TestCase):
    def test_bounded_main_and_io_actual_two_frames(self):
        source=SOURCE.read_text()
        self.assertNotIn("runOnMainSync(",source)
        self.assertNotIn("waitForIdleSync(",source)
        self.assertNotIn("SystemClock.sleep(650)",source)
        self.assertIn("task.get(timeout,TimeUnit.MILLISECONDS)",source)
        self.assertIn("new Handler(Looper.getMainLooper()).post(task)",source)
        self.assertIn("task.cancel(interrupt)",source)
        self.assertIn("Timed out waiting for ",source)
        self.assertIn("registerFrameCommitCallback(callback)",source)
        self.assertIn("drawn.await(Math.min(IO_TIMEOUT_MS,remaining(deadline,description)),TimeUnit.MILLISECONDS)",source)
        self.assertIn('awaitRenderedFrame(dialog,deadline,description+" first")',source)
        self.assertIn('awaitRenderedFrame(dialog,deadline,description+" second")',source)
        self.assertIn("if(before.equals(after))",source)
        self.assertIn("if(after.equals(settled))return settled",source)
        self.assertIn("Fixture document/reply/business geometry did not settle",source)
        self.assertIn("temporary.renameTo(finalFile)",source)
        self.assertIn("abandoned.set(true);temporary.delete()",source)

    def test_actual_measured_narrow_preview_and_existing_assertions(self):
        source=SOURCE.read_text()
        cell=(ROOT/"TMessagesProj/src/main/java/org/telegram/ui/Cells/ChatMessageCell.java").read_text()
        message=(ROOT/"TMessagesProj/src/main/java/org/telegram/messenger/MessageObject.java").read_text()
        self.assertIn("object.preview && parentWidth > 0",cell)
        self.assertIn("preview && parentWidth > 0",message)
        self.assertIn("return pane.getWidth()",source)
        self.assertIn("final int paneWidth=awaitPaneWidth(",source)
        self.assertIn("paneWidth<=AndroidUtilities.dp(300)",source)
        for item in ("message.preview=true","message.parentWidth=paneWidth","message.resetLayout()",
                     "message.forceUpdate=true","cell.parentWidth=paneWidth","cell.setMessageObject"):
            self.assertIn(item,source)
        self.assertLess(source.index("cell.parentWidth=paneWidth"),source.index("cell.setMessageObject"))
        self.assertIn("assertEquals(paneWidth,doc.getWidth())",source)
        self.assertIn("assertEquals(paneWidth,reply.getWidth())",source)
        self.assertIn("doc.getBackgroundDrawableRight()<=doc.getWidth()",source)
        self.assertIn("reply.replyTextLayout",source)
        self.assertIn("docTitleLayout",source)
        self.assertIn("infoLayout",source)
        self.assertIn("accessibleDocument(doc)",source)
        self.assertIn("disjoint(action,menu);disjoint(text,action);disjoint(text,menu)",source)
        self.assertIn("target.getHeight()>=AndroidUtilities.dp(48)",source)
        self.assertIn("target.getWidth()>=AndroidUtilities.dp(48)",source)
        self.assertIn("assertEquals(1,info.getLineCount())",source)
        self.assertIn('shot(i,PALETTES[n],ink,publish)',source)
        self.assertIn('PALETTES={"Classic White","Banana Cream","Banana Graphite","Classic Black"}',source)

    def test_preview_parent_executes_real_draw_contract_and_asserts_actual_pixels(self):
        source=SOURCE.read_text()
        preview=(ROOT/"TMessagesProj/src/main/java/org/telegram/ui/Components/MessagePreviewView.java").read_text()
        pane=source.split("class PreviewPane extends LinearLayout",1)[1].split("private static TLGen_User syntheticUser",1)[0]
        for token in ("super.drawChild", "cell.drawCheckBox(canvas)", "cell.drawContent(canvas,true)",
                      "cell.layoutTextXY(true)", "cell.drawMessageText(canvas)", "cell.drawCaptionLayout",
                      "cell.drawReactionsLayout", "cell.drawCommentLayout", "cell.drawOverlays(canvas)",
                      "recordDrawingStatePreview()"):
            self.assertIn(token,pane)
            self.assertIn(token.replace("canvas,true","canvas, true"),preview)
        self.assertIn("new PreviewPane(activity)",source)
        for token in ("getUsers().putIfAbsent(PEER,author)", "getUsers().putIfAbsent(BOT,bot)",
                      "getUsers().remove(PEER,author)", "getUsers().remove(BOT,bot)",
                      "bar.set(PEER,BOT,null,0)", "raw.replyMessage=referenced.messageOwner",
                      "assertEquals(AUTHOR,replyAuthor.getText().toString())",
                      "assertEquals(REPLY,reply.getMessageObject().messageText.toString())",
                      "MediaActionDrawable.ICON_FILE", "for(Ink region:ink)region.assertOn(readable)",
                      'new Ink("PDF filename"', 'new Ink("PDF metadata"', 'new Ink("PDF transfer control"',
                      'new Ink("Outgoing reply body"', "getLocationOnScreen(screen)", "bitmap.getPixel(x,y)",
                      "pixels>=10&&rect.width()*rect.height()-pixels>=10", "rejectFlatInkRegion();",
                      "flat.eraseColor(color)", "Uniform region must not prove rendered text",
                      "bitmap.getConfig()==Bitmap.Config.HARDWARE", "bitmap.copy(Bitmap.Config.ARGB_8888,false)",
                      "readable!=null&&readable!=bitmap", 'field(reply,"needReplyImage")',
                      'reply.replyStartX-AndroidUtilities.dp(1)-(int)field(reply,"replyNameOffset")+AndroidUtilities.dp(10)'):
            self.assertIn(token,source)
        self.assertNotIn("setCurrentUser(",source)
        self.assertLess(source.index("for(Ink region:ink)region.assertOn(readable)"),source.index("bitmap.compress"))

if __name__=="__main__":unittest.main()

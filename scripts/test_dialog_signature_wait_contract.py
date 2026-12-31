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
        self.assertIn('shot(i,PALETTES[n])',source)
        self.assertIn('PALETTES={"Classic White","Banana Cream","Banana Graphite","Classic Black"}',source)

if __name__=="__main__":unittest.main()

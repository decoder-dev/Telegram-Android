"""Host source contract: actual Android phases must remain fail-closed, not globally idle."""
from pathlib import Path
import unittest

ROOT=Path(__file__).resolve().parents[1]
SOURCE=ROOT/"TMessagesProj_AppStandalone/src/androidTest/java/org/telegram/banana/Official135FeatureTest.java"


class OfficialPickerWaitContract(unittest.TestCase):
    def test_bounded_actual_style_and_frame_coverage(self):
        source=SOURCE.read_text()
        self.assertNotIn("waitForIdleSync(",source)
        self.assertNotIn("runOnMainSync(",source)
        self.assertIn("task.get(timeout,TimeUnit.MILLISECONDS)",source)
        self.assertIn("Timed out waiting for ",source)
        self.assertIn("injectInputEvent(down,false)",source)
        self.assertIn("injectInputEvent(up,false)",source)
        self.assertIn("MotionEvent.ACTION_CANCEL",source)
        self.assertIn("InputDevice.SOURCE_TOUCHSCREEN",source)
        self.assertIn("progress.getFloat(picker)<0.999f",source)
        self.assertIn('reflected(type,"morphAnimator")',source)
        self.assertIn('reflected(type,"revealAnimator")',source)
        self.assertIn("registerFrameCommitCallback",source)
        self.assertIn("drawn.await(IO_TIMEOUT_MS,TimeUnit.MILLISECONDS)",source)
        self.assertIn("node.isClickable()",source)
        self.assertIn("MessageStylePlain:R.string.MessageStyleBubbles",source)
        self.assertIn("official135-\"+lang+\"-\"+theme+\"-style-",source)
        self.assertIn('THEMES={"Classic White","Banana Cream","Banana Graphite","Classic Black"}',source)
        self.assertIn('LANGUAGES={"en","ru"}',source)
        self.assertIn("SharedConfig.MESSAGE_STYLE_PLAIN,SharedConfig.MESSAGE_STYLE_BUBBLES",source)
        self.assertIn("screenshot complete",source)


if __name__=="__main__":unittest.main()

"""Story privacy native prompt test must target the actual current window."""
from pathlib import Path
import unittest
ROOT=Path(__file__).resolve().parents[1]
SOURCE=ROOT/"TMessagesProj_AppStandalone/src/androidTest/java/org/telegram/banana/BananaSmokeTest.java"

class StoryPromptFrameContract(unittest.TestCase):
    def test_native_frame_and_real_story_input(self):
        source=SOURCE.read_text()
        method=source.split("private static final class StoryPromptFrame",1)[1].split("private static void tap(Instrumentation",1)[0]
        for token in ("LaunchActivity.instance==activity", "dialog.isDismissed()", "decor.isAttachedToWindow()",
                      "decor.hasWindowFocus()", "ancestor.getAlpha()!=1f", "ancestor.getScaleX()!=1f",
                      "getGlobalVisibleRect(visible)", "label.getEllipsisCount(line)", "Rect.intersects",
                      "current.same(previous)", "registerFrameCommitCallback(callback)",
                      "current.same(after)", "partial.renameTo(target)", "inputStoryPrompt(instrumentation",
                      "injectInputEvent(down,true)", "injectInputEvent(up,true)", "SOURCE_TOUCHSCREEN",
                      "sendKeyDownUpSync(android.view.KeyEvent.KEYCODE_BACK)",
                      "selected.get()!=null&&dismissed.get()==1", "!originalDecor[0].isAttachedToWindow()",
                      "activity.hasWindowFocus()", "assertEquals(expected[i],selected.get())",
                      'name+"-story-prompt"', "calls.get()<=1", "dismissed.get()<=1"):
            self.assertIn(token,method)
        self.assertNotIn("SystemClock.sleep(250)",method)
        self.assertNotIn("waitForIdleSync",method)
        self.assertNotIn("performClick(",method)
        self.assertIn("SystemClock.uptimeMillis()+15000",method)
        self.assertLess(method.index("if(i==0)captureStoryPrompt"),method.index("inputStoryPrompt(instrumentation"))
        self.assertIn("failure-story-prompt-",method)
        self.assertIn("story failure-only actual screenshot",method)
        self.assertIn("captureStoryPromptFailure(instrumentation,step,failure);",method)
        self.assertIn("throw failure;",method)
        self.assertIn("failure.addSuppressed(diagnosticError)",method)

    def test_only_story_prompt_opts_in_to_existing_choice_roles_and_validates_real_ink(self):
        prompt=(ROOT/"TMessagesProj/src/main/java/org/telegram/ui/Components/StoryPrivacyPrompt.java").read_text()
        self.assertIn(".setDialogButtonColorKey(Theme.key_bananaFilterScopeActionText)",prompt)
        self.assertIn(".setAccessibleActionTargets(true)",prompt)
        # Leave all choice and cancellation routes as before.
        for token in ("completed.compareAndSet(false, true)", "finish.accept(Choice.ENABLE_GHOST)",
                      "finish.accept(Choice.OPEN_NORMALLY)", "finish.accept(Choice.CANCEL)",
                      "finally { dismissed.run(); }"):
            self.assertIn(token,prompt)
        dialog=(ROOT/"TMessagesProj/src/main/java/org/telegram/ui/ActionBar/AlertDialog.java").read_text()
        for token in ("private int dialogButtonColorKey = Theme.key_dialogButton",
                      "final int actionHeightDp = accessibleActionTargets ? 48 : 40",
                      "accessibleStack = totalWidth", "key == Theme.key_bananaFilterScopeActionText && resourcesProvider != null",
                      "!resourcesProvider.usesUnmodifiedChatPalette()", "key = Theme.key_dialogButton;"):
            self.assertIn(token,dialog)
        method=SOURCE.read_text().split("private static final class StoryPromptFrame",1)[1].split("private static void tap(Instrumentation",1)[0]
        for token in ("R.string.BananaStoryEnableGhost,R.string.BananaStoryOpenNormally,R.string.Cancel",
                      "labels[n],text.getText().toString()", "view.getWidth()>=org.telegram.messenger.AndroidUtilities.dp(48)",
                      "view.getHeight()>=org.telegram.messenger.AndroidUtilities.dp(48)", "label.getLineWidth(line)<=label.getWidth()+1",
                      "label.getLineEnd(label.getLineCount()-1)", "label.getHeight()<=view.getHeight()-text.getCompoundPaddingTop()-text.getCompoundPaddingBottom()",
                      "actionColors[n]=text.getCurrentTextColor()",
                      "DialogSignatureFixtureTest.assertSolidTextInk(bitmap,bounds[n],actionColors[n],surface",
                      "java.util.Arrays.equals(actionColors,other.actionColors)", "bitmap.getConfig()==Bitmap.Config.HARDWARE",
                      "bitmap.copy(Bitmap.Config.ARGB_8888,false)", "readable!=null&&readable!=bitmap",
                      "rendered.assertActionInk(readable)", "if(publish)assertTrue("):
            self.assertIn(token,method)
        self.assertLess(method.index("rendered.assertActionInk(readable)"),method.index("if(publish) {"))
        self.assertLess(method.index("rendered.assertActionInk(readable)"),method.index("bitmap.compress"))
        self.assertLess(method.index("rendered.assertActionInk(readable)"),method.index("partial.renameTo(target)"))

    def test_first_attempt_frames_preserved_separately_before_app_reset(self):
        runner=(ROOT/"scripts/run-android-smoke.py").read_text()
        self.assertIn("def pull_screens(destination=None):",runner)
        self.assertIn("destination = args.output_dir / 'screens'",runner)
        retry=runner.split("output, instrumentation_failed = run_suite()",1)[1]
        collect=retry.index("pull_screens(args.output_dir / 'screens-attempt1')")
        clear=retry.index("run('shell', 'pm', 'clear', PACKAGE)")
        self.assertLess(collect,clear)
        self.assertIn("screenshots-attempt1.log",retry)
        self.assertIn("[retry: first attempt failed",retry)
        self.assertIn("pulled, pull_log = pull_screens()",retry)

if __name__=="__main__": unittest.main()

"""Source contracts for the filter-specific production handoff and mandatory native evidence."""
import unittest
from pathlib import Path
ROOT = Path(__file__).resolve().parents[1]
APP = ROOT / "TMessagesProj/src/main/java/org/telegram/ui/BananaFiltersActivity.java"
QA = ROOT / "TMessagesProj_AppStandalone/src/androidTest/java/org/telegram/banana/BananaSmokeTest.java"

class FilterImportHandoffContract(unittest.TestCase):
    def test_preview_requires_old_window_detached_and_live_owner(self):
        source = APP.read_text()
        self.assertIn("openPreviewAfterImportCloses((AlertDialog) dialog, input.getText().toString())", source)
        handoff = source.split("private void openPreviewAfterImportCloses(", 1)[1].split("private void previewImport(", 1)[0]
        for guard in ("getVisibleDialog() != source", "decor.isAttachedToWindow()", "getParentActivity() != owner",
                     "owner.isDestroyed()", "getLastFragment() != BananaFiltersActivity.this", "visible != null && visible != source",
                     "!store.isCurrent()", "onViewDetachedFromWindow", "AndroidUtilities.runOnUIThread(finish)",
                     "removeOnAttachStateChangeListener", "AndroidUtilities.runOnUIThread(handoff.timeout, 5000)",
                     "AndroidUtilities.cancelRunOnUIThread(finish)"):
            self.assertIn(guard, handoff)
        self.assertEqual(handoff.count("previewImport(json);"), 1)
        destroy = source.split("public void onFragmentDestroy()", 1)[1]
        self.assertIn("cancelImportHandoff.run()", destroy)

    def test_pause_cancels_pending_handoff_before_framework_dismiss(self):
        source = APP.read_text()
        pause = source.split("public void onPause()", 1)[1].split("public void onResume()", 1)[0]
        self.assertLess(pause.index("cancelImportHandoff.run()"), pause.index("super.onPause()"))
        handoff = source.split("private void openPreviewAfterImportCloses(", 1)[1].split("private void previewImport(", 1)[0]
        self.assertEqual(handoff.count("destroyed || isPaused() || isFinished"), 2)
        self.assertIn("cancelled || cancelImportHandoff != Handoff.this", handoff)
        resume = source.split("public void onResume()", 1)[1].split("public void onBecomeFullyVisible()", 1)[0]
        self.assertNotIn("previewImport", resume)
        self.assertNotIn("cancelImportHandoff", resume)

    def test_framework_dismiss_after_detach_is_transient_not_cancel(self):
        source = APP.read_text()
        handoff = source.split("private void openPreviewAfterImportCloses(", 1)[1].split("private void previewImport(", 1)[0]
        completion = handoff.split("private final Runnable finish = new Runnable()", 1)[1].split(
            "private final Runnable timeout", 1)[0]
        replaced = completion.index("visible != null && visible != source")
        waiting = completion.index("decor.isAttachedToWindow() || visible == source")
        opened = completion.index("previewImport(json)")
        self.assertLess(replaced, waiting)
        self.assertLess(waiting, opened)
        wait_branch = completion[waiting:completion.index("Handoff.this.run();", waiting)]
        self.assertIn("AndroidUtilities.runOnUIThread(this, 50)", wait_branch)
        self.assertIn("return;", wait_branch)
        self.assertNotIn("cancelImportHandoff = null", wait_branch)
        self.assertNotIn("previewImport", wait_branch)
        self.assertIn("old_window_and_reference_removed", completion)
        cleanup = handoff.split("cancelled = true;", 1)[1]
        self.assertIn("AndroidUtilities.cancelRunOnUIThread(timeout)", cleanup)
        self.assertIn("AndroidUtilities.cancelRunOnUIThread(finish)", cleanup)
        self.assertIn("detach_or_dismiss_timeout", handoff)

    def test_native_candidate_window_attachment_is_readiness_not_early_failure(self):
        source = QA.read_text()
        handoff = source.split("private static AlertDialog awaitImportPreview(", 1)[1].split(
            "/** Captures the real focused preview frame", 1)[0]
        for guard in ('assertSame("The exact preview candidate must not disappear or be replaced", next, visible)',
                      'assertFalse("Previous import window must detach before opening preview", oldDecor.isAttachedToWindow())',
                      'assertFalse("Preview must not begin dismissing before becoming visible", next.isDismissed())',
                      'assertSame("Preview must keep its original decor", candidateDecor[0], decor)',
                      '!screen.isPaused() && !screen.isFinished',
                      '!candidateEverShowing[0] || next.isShowing()',
                      '!candidateEverAttached[0] || decor.isAttachedToWindow()',
                      'candidateEverShowing[0] |= next.isShowing()',
                      'candidateEverAttached[0] |= decor.isAttachedToWindow()',
                      'R.string.BananaFiltersPreview', 'getText().toString().contains("extra-fixture")',
                      'next.getButton(DialogInterface.BUTTON_POSITIVE).isShown()',
                      'next.getButton(DialogInterface.BUTTON_NEGATIVE).isShown()'):
            self.assertIn(guard, handoff)
        readiness = handoff.index("if (!next.isShowing() || !decor.isAttachedToWindow()) return null;")
        strict = handoff.index("if (!activeImportDialog(screen, next, decor)) return null;")
        self.assertLess(readiness, strict)
        self.assertLess(strict, handoff.index("return next;"))
        self.assertIn("SystemClock.uptimeMillis() + 15000", handoff)
        self.assertIn("throw new AssertionError", handoff)
        strictHelper = source.split("private static boolean activeImportDialog(", 1)[1].split(
            "private static AlertDialog awaitImportPreview(", 1)[0]
        self.assertIn("dialog.isShowing() && decor.isAttachedToWindow()", strictHelper)
        self.assertIn("decor.hasWindowFocus() && decor.isLaidOut()", strictHelper)

    def test_native_preview_keeps_semantics_and_actual_frame(self):
        source = QA.read_text()
        helper = source.split("private static <T> T boundedImportCall(", 1)[1].split("private static void checkImportDialogs(", 1)[0]
        for check in ("task.get(15", "oldDecor.isAttachedToWindow()", "registerFrameCommitCallback",
                      "frame.await(15", "takeScreenshot()", "partial.renameTo(target)",
                      "activeImportDialog(screen, preview, decor)", "ACTION_DOWN", "ACTION_UP",
                      "ACTION_CANCEL", "injectInputEvent"):
            self.assertIn(check, helper)
        self.assertNotIn("waitForIdleSync", helper)
        self.assertNotIn("performClick", helper)
        body = source.split("private static void checkImportDialogs(", 1)[1].split("private static void scenario(", 1)[0]
        for check in ("assertSame(\"Previewing must never mutate existing rules\"", "assertFalse(\"Import preview cannot enable filtering\"",
                      "assertEquals(apply ? 2 : 1", "captureImportPreview(instrumentation, screen, preview, name + \"-filter-import-preview\")",
                      "R.string.BananaFiltersSourceError", "assertFalse(\"Applying a rule list cannot silently enable filtering\""):
            self.assertIn(check, body)

    def test_regex_capture_waits_for_actual_final_native_row(self):
        source=QA.read_text()
        self.assertIn('captureFinalRegexResult(instrumentation, editor[0], name + "-filter-preview")',source)
        helper=source.split("private static boolean finalRegexRowVisible(",1)[1].split("private static void capture(",1)[0]
        for check in ("R.string.BananaFilterHidden", "getItemAnimator().isRunning()", "TextInfoPrivacyCell",
                      "text.getGlobalVisibleRect(visible)", "expected.contentEquals(text.getText())",
                      "registerFrameCommitCallback(callback)", "committed.await(15",
                      "takeScreenshot()", "partial.renameTo(target)", "boundedImportCall(\"actual final regex screenshot\""):
            self.assertIn(check,helper)
        self.assertNotIn("waitForIdleSync",helper)
        self.assertNotIn("SystemClock.sleep",helper)

    def test_selection_scope_capture_requires_actual_modal(self):
        source=QA.read_text()
        scope=source.split("private static void checkSelectionDraft(",1)[1].split("private static AlertDialog waitDialog(",1)[0]
        for check in ("assertSame(\"Selection scope must retain its intended modal\"", "cancelled.isDismissed()",
                      "decor.isAttachedToWindow()", "decor.hasWindowFocus()", "R.string.BananaFilterSelectionInfo",
                      "cancelled.getButton(AlertDialog.BUTTON_NEUTRAL).isShown()",
                      'captureImportPreview(instrumentation, screen, cancelled, name + "-filter-selection-scope")'):
            self.assertIn(check,scope)

if __name__ == "__main__":
    unittest.main()

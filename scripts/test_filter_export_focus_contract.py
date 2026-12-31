"""Source contract for the targeted real window-focus regression; native CI still required."""
import unittest
from pathlib import Path

SOURCE = (Path(__file__).resolve().parents[1] /
          "TMessagesProj_AppStandalone/src/androidTest/java/org/telegram/banana/BananaSmokeTest.java")


class FilterExportFocusContract(unittest.TestCase):
    def test_previous_window_detaches_and_one_physical_tap_follows_stable_geometry(self):
        source = SOURCE.read_text()
        helper = source.split("private static void tapRowAfterDialogDismissal(", 1)[1].split(
            "private static boolean hasVisibleDialogText(", 1)[0]
        for required in ("!dismissed.isShowing()", "!dismissedDecor.isAttachedToWindow()",
                         "activity.hasWindowFocus()", "screen.listView.hasWindowFocus()",
                         "getLastFragment() == screen", "!activity.getActionBarLayout().isSwipeInProgress()",
                         "row.getGlobalVisibleRect(visible)", "current.equals(previous)",
                         "screen.listView.adapter.getItem(n).id != id", "screen.getVisibleDialog() == null"):
            self.assertIn(required, helper)
        self.assertEqual(helper.count("tap(instrumentation, xy[0], xy[1]);"), 1)
        for forbidden in ("performClick(", "waitForIdleSync(", "Thread.sleep(", "SystemClock.sleep("):
            self.assertNotIn(forbidden, helper)
        body = source.split("private static void checkImportDialogs(", 1)[1].split(
            "private static void scenario(", 1)[0]
        self.assertLess(body.index("tapDialogButton(instrumentation, exported, DialogInterface.BUTTON_NEGATIVE)"),
                        body.index("tapRowAfterDialogDismissal(instrumentation, screen, exported, exportedDecor[0], 6)"))
        self.assertIn("R.string.BananaFiltersFromLink", body)
        self.assertIn("R.string.BananaFiltersSourceInfo", body)
        self.assertIn("R.string.BananaFiltersSourceError", body)
        self.assertIn('capture(instrumentation, name + "-filter-source-error")', body)
        self.assertIn('assertEquals("Unsupported sources must not change rules", 2, store.rules().rules.size())', body)


if __name__ == "__main__":
    unittest.main()

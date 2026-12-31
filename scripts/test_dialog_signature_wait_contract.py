"""Source contract for the real attached preview; never fake readiness with global idleness."""
from pathlib import Path
import unittest
import re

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
        self.assertIn('shot(i,PALETTES[n],ink,publish,false)',source)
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

    def test_classic_palette_full_opaque_gradient_and_panel_contrast(self):
        source=(ROOT/"TMessagesProj/src/main/java/org/telegram/messenger/banana/BananaClassicPalette.java").read_text()
        colors={n:int(v,16) for n,v in re.findall(r"public static final int (\w+) = 0x([0-9a-fA-F]+)",source)}
        def rgb(c):return ((c>>16)&255,(c>>8)&255,c&255)
        def lum(c):
            return sum(k*(x/255/12.92 if x/255<=.04045 else ((x/255+.055)/1.055)**2.4)
                       for k,x in zip((.2126,.7152,.0722),c))
        def ratio(a,b):return (max(lum(a),lum(b))+.05)/(min(lum(a),lum(b))+.05)
        def mix(a,b,alpha):return tuple(round(x*(1-alpha)+y*alpha) for x,y in zip(a,b))
        # All channels of every linear intermediate / solid-selected colour are bounded
        # by the maximum of the two source gradient stops and the selected solid.
        # Use conservative white tint (including recoloured peer reply lines) and the
        # entire 0x1e ripple, not the mid-bubble color from the example screenshot.
        white=(255,255,255)
        secondary=(min(rgb(colors["SECONDARY"])),)*3 # hue adaptation of near-white text
        for prefix,dark in (("WHITE",False),("BLACK",True)):
            stops=[rgb(colors[prefix+"_"+role]) for role in ("OUT","GRADIENT","SELECTED")]
            brightest=tuple(max(c[i] for c in stops) for i in range(3))
            self.assertGreaterEqual(ratio(secondary,brightest),4.7)
            selected=mix(brightest,white,20/255) if dark else brightest # night selected overlay is 0x14ffffff; day default is black
            tinted=mix(selected,white,(31 if dark else 30)/255)
            ripple=mix(tinted,white,30/255)
            self.assertGreaterEqual(ratio(secondary,ripple),4.7)
            # Worst possible blur backdrop with the actual default top-panel alpha .76.
            panel=mix(white,(26,26,27),.76) if dark else mix((0,0,0),white,.76)
            self.assertGreaterEqual(ratio(rgb(colors[prefix+"_PANEL_SECONDARY"]),panel),4.7)
        themes=(ROOT/"TMessagesProj/src/main/java/org/telegram/messenger/banana/BananaThemes.java").read_text()
        self.assertIn("theme.pathToFile == null && theme.assetName != null",themes)
        self.assertIn("theme.currentAccentId < 100 && theme == Theme.getTheme(theme.name)",themes)
        self.assertIn("applyClassic(colors, CLASSIC_BLACK.equals(theme.name))",themes)
        fixture=SOURCE.read_text()
        for role in ("Classic outgoing body gradient","Classic quote author gradient","Classic quoted filename gradient","Classic outgoing timestamp gradient","Classic business bot status"):
            self.assertIn(role,fixture)
        self.assertIn("actual same-row gradient contrast",fixture)
        self.assertIn("lacks actual paired glyph and native gradient pixels",fixture)

    def test_preview_restores_cell_specific_shared_paint_before_parent_draw(self):
        cell=(ROOT/"TMessagesProj/src/main/java/org/telegram/ui/Cells/ChatMessageCell.java").read_text()
        method=cell.split("public void drawContent(Canvas canvas, boolean preview)",1)[1]
        guard=method.index("if (preview != (currentMessageObject != null && currentMessageObject.preview))")
        restore=method.index("if (preview) {\n            setupTextColors();")
        content=method.index("boolean newPart")
        self.assertLess(guard,restore)
        self.assertLess(restore,content)
        fixture=SOURCE.read_text()
        self.assertIn('shot(i,PALETTES[n],pressedInk,false,true)',fixture)
        self.assertIn('failure-signature-',fixture)
        self.assertIn('failedPartial.renameTo(failed)',fixture)
        self.assertIn('throw failure;',fixture)
        self.assertIn('paired>=10&&rows>=2',fixture)
        self.assertIn('BananaPalette.contrast(value,background)>=minimum',fixture)
        self.assertIn('backgroundRows=',fixture)

    def test_incoming_document_timestamp_uses_same_bundled_opaque_contrast_policy(self):
        cell=(ROOT/"TMessagesProj/src/main/java/org/telegram/ui/Cells/ChatMessageCell.java").read_text()
        ink=(ROOT/"TMessagesProj/src/main/java/org/telegram/messenger/banana/BananaDocumentInk.java").read_text()
        self.assertIn("TIME = 5",ink)
        self.assertIn("role <= INFO || role == TIME ? 4.7 : 3.2",ink)
        self.assertIn("role <= BananaDocumentInk.MENU || role == BananaDocumentInk.TIME",cell)
        time=cell.split("private void drawTimeInternal(",1)[1]
        self.assertIn("if (usesBundledDocumentInk() && !shouldDrawTimeOnMedia())",time)
        self.assertIn("documentInk(BananaDocumentInk.TIME, Theme.chat_timePaint.getColor(), surface)",time)
        self.assertIn('new Ink("PDF incoming timestamp"',SOURCE.read_text())
        self.assertIn("pdfTime.getHeight(),timeInk).onSurface(bubble,4.5)",SOURCE.read_text())

if __name__=="__main__":unittest.main()

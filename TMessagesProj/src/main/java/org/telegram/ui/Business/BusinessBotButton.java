package org.telegram.ui.Business;

import static org.telegram.messenger.AndroidUtilities.dp;

import android.content.Context;
import android.graphics.PorterDuff;
import android.graphics.Paint;
import android.graphics.Rect;
import android.view.Gravity;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.NotificationCenter;
import org.telegram.messenger.R;
import org.telegram.messenger.UserObject;
import org.telegram.messenger.browser.Browser;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tlgen.*;
import org.telegram.ui.ActionBar.Theme;
import org.telegram.ui.ActionBar.ThemeBind;
import org.telegram.ui.ChatActivity;
import org.telegram.ui.Components.AnimatedTextView;
import org.telegram.ui.Components.AvatarDrawable;
import org.telegram.ui.Components.BackupImageView;
import org.telegram.ui.Components.ClickableAnimatedTextView;
import org.telegram.ui.Components.CubicBezierInterpolator;
import org.telegram.ui.Components.ItemOptions;
import org.telegram.ui.Components.LayoutHelper;

public class BusinessBotButton extends FrameLayout {

    private final int currentAccount;
    // ThemeBind weakly retains named providers; keep this narrow binding alive
    // with the button, while the original provider retains all its usual roles.
    private final Theme.ResourcesProvider actionColors;

    private static final class ActionColors implements Theme.ResourcesProvider {
        private final Theme.ResourcesProvider delegate;
        ActionColors(Theme.ResourcesProvider delegate) {
            this.delegate = delegate;
        }
        @Override
        public int getColor(int key) {
            if (key == Theme.key_bananaBusinessActionText && delegate != null && !delegate.usesUnmodifiedChatPalette()) {
                key = Theme.key_chat_topPanelTitle;
            }
            return Theme.getColor(key, delegate);
        }
    }

    private final AvatarDrawable avatarDrawable;
    private final BackupImageView avatarView;
    private final LinearLayout textLayout;
    private final AnimatedTextView titleView;
    private final AnimatedTextView subtitleView;
    private final ClickableAnimatedTextView pauseButton;
    private final ImageView menuView;
    private boolean paused;
    private final int preferredActionWidth;

    private long dialogId;
    private long botId;
    private int flags;
    private String manageUrl;

    public BusinessBotButton(Context context, ChatActivity chatActivity, Theme.ResourcesProvider resourcesProvider) {
        super(context);

        this.currentAccount = chatActivity.getCurrentAccount();
        this.actionColors = new ActionColors(resourcesProvider);
        paused = false;

        avatarView = new BackupImageView(context);
        TLGen_User user = chatActivity.getMessagesController().getUser(botId);
        avatarDrawable = new AvatarDrawable();
        avatarDrawable.setInfo(user);
        avatarView.setRoundRadius(dp(16));
        avatarView.setForUserOrChat(user, avatarDrawable);
        addView(avatarView, LayoutHelper.createFrame(32, 32, Gravity.CENTER_VERTICAL | Gravity.LEFT, 10, 0, 10, 0));

        textLayout = new LinearLayout(context);
        textLayout.setOrientation(LinearLayout.VERTICAL);

        titleView = new AnimatedTextView(context);
        titleView.adaptWidth = false;
        titleView.getDrawable().setHacks(true, true, false);
        titleView.setTypeface(AndroidUtilities.bold());
        titleView.setTextSize(dp(14));
        titleView.setText(UserObject.getUserName(user));
        ThemeBind.textColor(titleView, Theme.key_windowBackgroundWhiteBlackText, resourcesProvider);
        titleView.setEllipsizeByGradient(true);
        textLayout.addView(titleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 17, 0, 0, 0, 1));

        subtitleView = new AnimatedTextView(context);
        subtitleView.adaptWidth = false;
        subtitleView.getDrawable().setHacks(true, true, false);
        subtitleView.setTextSize(dp(13));
        subtitleView.setText(LocaleController.getString(R.string.BizBotStatusManages));
        ThemeBind.textColor(subtitleView, Theme.key_chat_topPanelMessage, resourcesProvider);
        subtitleView.setEllipsizeByGradient(true);
        textLayout.addView(subtitleView, LayoutHelper.createLinear(LayoutHelper.MATCH_PARENT, 17));

        addView(textLayout, LayoutHelper.createFrame(LayoutHelper.MATCH_PARENT, LayoutHelper.WRAP_CONTENT, Gravity.CENTER_VERTICAL, 52, 0, 49, 0));

        pauseButton = new ClickableAnimatedTextView(context) {
            private final Rect fullTarget = new Rect();
            @Override
            public Rect getClickBounds() {
                fullTarget.set(0, 0, getWidth(), getHeight());
                return fullTarget;
            }
        };
        pauseButton.getDrawable().setHacks(true, true, true);
        pauseButton.setAnimationProperties(.75f, 0, 350, CubicBezierInterpolator.EASE_OUT_QUINT);
        pauseButton.setScaleProperty(.9f);
        pauseButton.setTypeface(AndroidUtilities.bold());
        ThemeBind.selectorBackground(pauseButton, Theme.createSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider)), null, ThemeBind.of(Theme.key_listSelector), resourcesProvider);
        pauseButton.setTextSize(dp(14));
        pauseButton.setGravity(Gravity.CENTER);
        ThemeBind.textColor(pauseButton, Theme.key_bananaBusinessActionText, actionColors);
        pauseButton.setPadding(dp(13), 0, dp(13), 0);
        pauseButton.setOnClickListener(v -> {
            paused = !paused;
            pauseButton.setText(LocaleController.getString(paused ? R.string.BizBotStart : R.string.BizBotStop), true);
            subtitleView.cancelAnimation();
            subtitleView.setText(LocaleController.getString(paused ? R.string.BizBotStatusStopped : R.string.BizBotStatusManages), true);

            if (paused) {
                flags |= 1;
            } else {
                flags &=~ 1;
            }
            MessagesController.getNotificationsSettings(currentAccount).edit()
                .putInt("dialog_botflags" + dialogId, flags)
                .apply();

            TLMethod_account_toggleConnectedBotPaused req = new TLMethod_account_toggleConnectedBotPaused();
            req.peer = MessagesController.getInstance(currentAccount).getInputPeer(dialogId);
            req.paused = paused;
            ConnectionsManager.getInstance(currentAccount).sendRequest(req, null);
        });
        pauseButton.setText(LocaleController.getString(paused ? R.string.BizBotStart : R.string.BizBotStop));
        // Reserve the localized width of both states to keep rows steady while switching.
        Paint actionPaint = new Paint(Paint.ANTI_ALIAS_FLAG);
        actionPaint.setTypeface(AndroidUtilities.bold());
        actionPaint.setTextSize(dp(14));
        float actionWidthPixels = Math.max(actionPaint.measureText(LocaleController.getString(R.string.BizBotStart)),
                actionPaint.measureText(LocaleController.getString(R.string.BizBotStop))) + dp(26);
        preferredActionWidth = Math.max(dp(64), (int) Math.ceil(actionWidthPixels));
        addView(pauseButton, LayoutHelper.createFrame(64, 48, Gravity.CENTER_VERTICAL | Gravity.RIGHT, 0, 0, 48, 0));

        menuView = new ImageView(context);
        menuView.setScaleType(ImageView.ScaleType.CENTER);
        menuView.setImageResource(R.drawable.msg_mini_customize);
        menuView.setContentDescription(LocaleController.getString(R.string.AccDescrMoreOptions));
        ThemeBind.selectorBackground(menuView, Theme.createCircleSelectorDrawable(Theme.getColor(Theme.key_listSelector, resourcesProvider), 0, 0), null, ThemeBind.of(Theme.key_listSelector), resourcesProvider);
        ThemeBind.colorFilter(menuView, Theme.key_chat_topPanelClose, resourcesProvider, PorterDuff.Mode.MULTIPLY);
        menuView.setOnClickListener(e -> {
            ItemOptions itemOptions = ItemOptions.makeOptions(chatActivity.getLayoutContainer(), resourcesProvider, menuView);
            itemOptions.add(R.drawable.msg_cancel, LocaleController.getString(R.string.BizBotRemove), true, () -> {
                TLMethod_account_disablePeerConnectedBot req = new TLMethod_account_disablePeerConnectedBot();
                req.peer = MessagesController.getInstance(currentAccount).getInputPeer(dialogId);
                ConnectionsManager.getInstance(currentAccount).sendRequest(req, null);

                MessagesController.getNotificationsSettings(currentAccount).edit()
                    .remove("dialog_botid" + dialogId).remove("dialog_boturl" + dialogId).remove("dialog_botflags" + dialogId)
                    .apply();
                NotificationCenter.getInstance(currentAccount).postNotificationName(NotificationCenter.peerSettingsDidLoad, dialogId);

                BusinessChatbotController.getInstance(currentAccount).invalidate(false);

            }).makeMultiline(false);
            if (manageUrl != null) {
                itemOptions.add(R.drawable.msg_settings, LocaleController.getString(R.string.BizBotManage), () -> {
                    Browser.openUrl(getContext(), manageUrl);
                });
            }
            itemOptions.translate(dp(10), dp(7));
            itemOptions.setDimAlpha(0);
            itemOptions.show();
        });
        addView(menuView, LayoutHelper.createFrame(48, 48, Gravity.RIGHT | Gravity.CENTER_VERTICAL, 0, 0, 0, 0));
    }

    private float leftMargin;
    public void setLeftMargin(float leftMargin) {
        if (this.leftMargin != leftMargin) {
            this.leftMargin = leftMargin;
            requestLayout();
        }
    }

    @Override
    protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        final int width = MeasureSpec.getSize(widthMeasureSpec);
        final boolean rtl = LocaleController.isRTL;
        final int start = rtl ? Gravity.RIGHT : Gravity.LEFT;
        final int end = rtl ? Gravity.LEFT : Gravity.RIGHT;
        final BusinessBotLayout slots = BusinessBotLayout.calculate(width, preferredActionWidth,
                dp(48), dp(52), dp(56), dp(8), (int) leftMargin);

        // Measure disjoint sibling views, instead of fading text under an invisible hit area.
        FrameLayout.LayoutParams action = (FrameLayout.LayoutParams) pauseButton.getLayoutParams();
        action.width = slots.actionWidth;
        action.gravity = Gravity.CENTER_VERTICAL | end;
        action.leftMargin = rtl ? dp(48) : 0;
        action.rightMargin = rtl ? 0 : dp(48);
        FrameLayout.LayoutParams menu = (FrameLayout.LayoutParams) menuView.getLayoutParams();
        menu.gravity = Gravity.CENTER_VERTICAL | end;
        FrameLayout.LayoutParams text = (FrameLayout.LayoutParams) textLayout.getLayoutParams();
        text.gravity = Gravity.CENTER_VERTICAL | start;
        text.leftMargin = rtl ? slots.textEnd : slots.textStart;
        text.rightMargin = rtl ? slots.textStart : slots.textEnd;
        FrameLayout.LayoutParams avatar = (FrameLayout.LayoutParams) avatarView.getLayoutParams();
        avatar.gravity = Gravity.CENTER_VERTICAL | start;
        avatar.leftMargin = rtl ? 0 : dp(10) + slots.avatarInset;
        avatar.rightMargin = rtl ? dp(10) + slots.avatarInset : 0;
        // In exceptionally tiny split-screen widths, omit the decorative avatar before
        // overlapping an action target. The full bot labels remain accessible.
        avatarView.setVisibility(slots.textStart >= dp(52) ? View.VISIBLE : View.INVISIBLE);
        titleView.setGravity(start);
        subtitleView.setGravity(start);
        super.onMeasure(widthMeasureSpec, heightMeasureSpec);
    }

    public void set(
        long dialogId,
        long botId,
        String url,
        int flags
    ) {
        this.dialogId = dialogId;
        this.botId = botId;
        this.manageUrl = url;
        this.flags = flags;
        this.paused = (flags & 1) != 0;

        TLGen_User user = MessagesController.getInstance(currentAccount).getUser(botId);
        avatarDrawable.setInfo(user);
        avatarView.setForUserOrChat(user, avatarDrawable);
        titleView.setText(UserObject.getUserName(user));
        subtitleView.setText(LocaleController.getString(paused ? R.string.BizBotStatusStopped : R.string.BizBotStatusManages));
        pauseButton.setText(LocaleController.getString(paused ? R.string.BizBotStart : R.string.BizBotStop));
    }

}

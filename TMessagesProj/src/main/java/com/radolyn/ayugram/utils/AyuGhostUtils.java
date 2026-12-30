/*
 * This is the source code of AyuGram for Android.
 *
 * We do not and cannot prevent the use of our code,
 * but be respectful and credit the original author.
 *
 * Copyright @Radolyn, 2023
 */

package com.radolyn.ayugram.utils;

import android.util.Pair;
import org.telegram.messenger.MessagesController;
import org.telegram.messenger.MessagesStorage;
import org.telegram.messenger.support.LongSparseIntArray;
import org.telegram.tgnet.ConnectionsManager;
import org.telegram.tgnet.TLObject;
import org.telegram.tgnet.TLMethod;
import org.telegram.tlgen.*;

public class AyuGhostUtils {
    public static void markReadOnServer(int accountId, int messageId, TLGen_InputPeer peer) {
        var connectionsManager = ConnectionsManager.getInstance(accountId);

        TLMethod<?> req;
        if (peer instanceof TLGen_InputPeer_inputPeerChannel) {
            TLMethod_channels_readHistory request = new TLMethod_channels_readHistory();
            request.channel = MessagesController.getInputChannel(peer);
            request.max_id = messageId;
            req = request;
        } else {
            TLMethod_messages_readHistory request = new TLMethod_messages_readHistory();
            request.peer = peer;
            request.max_id = messageId;
            req = request;
        }

        AyuState.allowReadRequest(req);
        connectionsManager.sendRequest(req, (response, error) -> {
            if (error == null) {
                if (response instanceof TLGen_messages_AffectedMessages) {
                    TLGen_messages_AffectedMessages res = (TLGen_messages_AffectedMessages) response;
                    MessagesController.getInstance(accountId).processNewDifferenceParams(-1, res.pts, -1, res.pts_count);
                }
            }
        });
    }

    public static void markReadLocally(Integer accountId, long dialogId, int untilId, int unread) {
        var controller = MessagesController.getInstance(accountId);
        var storage = MessagesStorage.getInstance(accountId);

        var markAsReadMessagesInbox = new LongSparseIntArray();
        var stillUnreadMessagesCount = new LongSparseIntArray();

        markAsReadMessagesInbox.put(dialogId, untilId);
        stillUnreadMessagesCount.put(dialogId, unread);

        controller.dialogs_read_inbox_max.put(dialogId, untilId);
        storage.updateDialogsWithReadMessages(markAsReadMessagesInbox, null, null, stillUnreadMessagesCount, true);
        storage.markMessagesAsRead(markAsReadMessagesInbox, null, null, true);
    }

    public static Long getDialogId(TLGen_InputPeer peer) {
        long dialogId;
        if (peer.chat_id != 0) {
            dialogId = -peer.chat_id;
        } else if (peer.channel_id != 0) {
            dialogId = -peer.channel_id;
        } else {
            dialogId = peer.user_id;
        }

        return dialogId;
    }

    public static Long getDialogId(TLGen_InputChannel peer) {
        return -peer.channel_id;
    }

    public static Pair<Long, Integer> getDialogIdAndMessageIdFromRequest(TLObject req) {
        if (req instanceof TLMethod_messages_readHistory) {
            var readHistory = (TLMethod_messages_readHistory) req;
            var peer = readHistory.peer;
            var maxId = readHistory.max_id;

            var dialogId = getDialogId(peer);

            return new Pair<>(dialogId, maxId);
        } else if (req instanceof TLMethod_messages_readDiscussion) {
            var readDiscussion = (TLMethod_messages_readDiscussion) req;
            var peer = readDiscussion.peer;
            var maxId = readDiscussion.read_max_id;

            var dialogId = getDialogId(peer);

            return new Pair<>(dialogId, maxId);
        } else if (req instanceof TLMethod_channels_readHistory) {
            var readHistory = (TLMethod_channels_readHistory) req;
            var peer = readHistory.channel;
            var maxId = readHistory.max_id;

            var dialogId = getDialogId(peer);

            return new Pair<>(dialogId, maxId);
        }

        // not implemented:
        // - TL_messages_readEncryptedHistory
        // - TL_messages_readMessageContents
        // - TL_channels_readMessageContents

        return null;
    }
}

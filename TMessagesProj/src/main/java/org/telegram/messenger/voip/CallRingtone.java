package org.telegram.messenger.voip;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.MediaPlayer;
import android.media.RingtoneManager;
import android.net.Uri;
import android.provider.Settings;

import org.telegram.messenger.FileLog;

/** Owns one incoming call's player, including the asynchronous preparation window. */
final class CallRingtone {
    private MediaPlayer current;

    synchronized boolean isActive() {
        return current != null;
    }

    synchronized void start(Context context, SharedPreferences prefs, long peerId, int stream) {
        String path = prefs.getBoolean("custom_" + peerId, false)
                ? prefs.getString("ringtone_path_" + peerId, null)
                : prefs.getString("CallsRingtonePath", null);
        if (current != null || "NoSound".equals(path)) {
            return;
        }
        Uri defaultUri = RingtoneManager.getDefaultUri(RingtoneManager.TYPE_RINGTONE);
        boolean useDefault = path == null || path.isEmpty()
                || path.equalsIgnoreCase(Settings.System.DEFAULT_RINGTONE_URI.getPath())
                || path.equalsIgnoreCase(defaultUri.toString());
        prepare(context, stream, useDefault ? defaultUri : Uri.parse(path), useDefault ? null : defaultUri);
    }

    private void prepare(Context context, int stream, Uri uri, Uri fallback) {
        try {
            current = new MediaPlayer();
            current.setAudioStreamType(stream);
            current.setLooping(true);
            current.setOnPreparedListener(player -> {
                synchronized (CallRingtone.this) {
                    if (current != player) {
                        return;
                    }
                    try {
                        player.start();
                    } catch (IllegalStateException e) {
                        failed(context, stream, fallback);
                    }
                }
            });
            current.setOnErrorListener((player, what, extra) -> {
                synchronized (CallRingtone.this) {
                    if (current == player) {
                        failed(context, stream, fallback);
                    }
                }
                return true;
            });
            current.setDataSource(context, uri);
            current.prepareAsync();
        } catch (Exception e) {
            failed(context, stream, fallback);
        }
    }

    private void failed(Context context, int stream, Uri fallback) {
        stop();
        if (fallback != null) {
            FileLog.d("Custom call ringtone unavailable, trying system ringtone");
            prepare(context, stream, fallback, null);
        } else {
            FileLog.d("System call ringtone unavailable");
        }
    }

    synchronized void stop() {
        MediaPlayer player = current;
        current = null;
        if (player != null) {
            // release() is valid while preparing and after an error; stop() is not.
            player.release();
        }
    }
}

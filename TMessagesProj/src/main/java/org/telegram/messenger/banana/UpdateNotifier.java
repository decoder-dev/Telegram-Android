package org.telegram.messenger.banana;

import android.app.AlarmManager;
import android.app.Notification;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.app.job.JobInfo;
import android.app.job.JobParameters;
import android.app.job.JobScheduler;
import android.app.job.JobService;
import android.content.ComponentName;

import androidx.core.app.NotificationChannelCompat;
import androidx.core.app.NotificationCompat;
import androidx.core.app.NotificationManagerCompat;

import com.exteragram.messenger.ExteraConfig;
import com.exteragram.messenger.utils.UpdaterUtils;

import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.R;
import org.telegram.ui.LaunchActivity;

/**
 * Daily background release check and a "new version" notification, posted once per version.
 * The check follows the updater's own switch; tapping the notification opens the updater sheet.
 */
public final class UpdateNotifier {
    public static final String ACTION_OPEN_UPDATER = "org.telegram.messenger.banana.OPEN_UPDATER";
    private static final String ACTION_CHECK = "org.telegram.messenger.banana.CHECK_UPDATES";
    private static final String CHANNEL = "bananagram_updates";
    private static final int NOTIFICATION_ID = 0x0B0A0B0A;
    private static final int UPDATE_JOB_ID = 0x0B0A0B0B;
    private static final String NOTIFIED_KEY = "bananaUpdateNotifiedVersion";

    private static volatile boolean openRequested;

    private UpdateNotifier() {}

    /** Uses Android's network/battery-constrained periodic work instead of a broadcast
     * receiver whose execution deadline is shorter than the HTTP request timeout. */
    public static void schedule(Context context) {
        // Cancel the old alarm on upgrade (preserve its exact PendingIntent identity).
        AlarmManager alarm = (AlarmManager) context.getSystemService(Context.ALARM_SERVICE);
        Intent intent = new Intent(context, Receiver.class).setAction(ACTION_CHECK);
        PendingIntent armed = PendingIntent.getBroadcast(context, 0, intent,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_NO_CREATE);
        if (armed != null) {
            if (alarm != null) alarm.cancel(armed);
            armed.cancel();
        }
        JobScheduler scheduler = context.getSystemService(JobScheduler.class);
        if (scheduler == null) return;
        if (BuildVars.PM_BUILD || !ExteraConfig.checkUpdatesOnLaunch) {
            scheduler.cancel(UPDATE_JOB_ID);
            return;
        }
        if (scheduler.getPendingJob(UPDATE_JOB_ID) != null) return;
        JobInfo job = new JobInfo.Builder(UPDATE_JOB_ID, new ComponentName(context, UpdateJob.class))
                .setRequiredNetworkType(JobInfo.NETWORK_TYPE_ANY)
                .setRequiresBatteryNotLow(true)
                .setPeriodic(AlarmManager.INTERVAL_DAY, 4 * AlarmManager.INTERVAL_HOUR)
                .build();
        if (scheduler.schedule(job) != JobScheduler.RESULT_SUCCESS) {
            FileLog.w("BananaGram: update check job unavailable");
        }
    }

    public static void notifyAvailable(String version) {
        Context context = ApplicationLoader.applicationContext;
        if (context == null || version == null || version.equals(ExteraConfig.preferences.getString(NOTIFIED_KEY, null))) return;
        NotificationManagerCompat manager = NotificationManagerCompat.from(context);
        if (!manager.areNotificationsEnabled()) return;
        manager.createNotificationChannel(new NotificationChannelCompat.Builder(CHANNEL, NotificationManagerCompat.IMPORTANCE_DEFAULT)
                .setName(LocaleController.getString(R.string.BananaUpdatesChannel)).build());
        Intent open = new Intent(context, LaunchActivity.class).setAction(ACTION_OPEN_UPDATER)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        PendingIntent tap = PendingIntent.getActivity(context, 0, open,
                PendingIntent.FLAG_IMMUTABLE | PendingIntent.FLAG_UPDATE_CURRENT);
        Notification notification = new NotificationCompat.Builder(context, CHANNEL)
                .setSmallIcon(R.drawable.notification)
                .setContentTitle(LocaleController.formatString(R.string.BananaUpdateAvailableTitle, version))
                .setContentText(LocaleController.getString(R.string.BananaUpdateAvailableText))
                .setContentIntent(tap)
                .setAutoCancel(true)
                .build();
        try {
            manager.notify(NOTIFICATION_ID, notification);
        } catch (SecurityException noPermission) {
            // POST_NOTIFICATIONS was revoked between the check and the post; try again for the next check.
            return;
        }
        ExteraConfig.editor.putString(NOTIFIED_KEY, version).apply();
    }

    /** Remembers a tap on the notification; LaunchActivity opens the updater once it resumes. */
    public static void handleIntent(Intent intent) {
        if (intent != null && ACTION_OPEN_UPDATER.equals(intent.getAction())) {
            openRequested = true;
            NotificationManagerCompat.from(ApplicationLoader.applicationContext).cancel(NOTIFICATION_ID);
        }
    }

    public static boolean consumeOpenRequest() {
        boolean requested = openRequested;
        openRequested = false;
        return requested;
    }

    /** Legacy alarm may still be delivered before first-launch migration; no HTTP work in a receiver. */
    public static final class Receiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent != null && ACTION_CHECK.equals(intent.getAction())) schedule(context);
        }
    }

    public static final class UpdateJob extends JobService {
        private JobParameters active;
        private java.util.concurrent.atomic.AtomicBoolean lifetime;
        @Override public boolean onStartJob(JobParameters params) {
            if (BuildVars.PM_BUILD || !ExteraConfig.checkUpdatesOnLaunch) return false;
            if (lifetime != null) lifetime.set(false);
            final java.util.concurrent.atomic.AtomicBoolean current = new java.util.concurrent.atomic.AtomicBoolean(true);
            lifetime = current;
            active = params;
            try {
                UpdaterUtils.checkUpdatesInBackground(current::get, () -> AndroidUtilities.runOnUIThread(() -> {
                    if (current.get() && active == params && lifetime == current) {
                        lifetime = null;
                        active = null;
                        jobFinished(params, false);
                    }
                }));
                return true;
            } catch (RuntimeException failure) {
                FileLog.e(failure);
                current.set(false);
                lifetime = null;
                active = null;
                return false;
            }
        }

        @Override public boolean onStopJob(JobParameters params) {
            // The framework can parcel a new JobParameters instance for the
            // stop callback; identity equality is not a valid job-id check.
            if (active != null && active.getJobId() == params.getJobId()) {
                if (lifetime != null) lifetime.set(false);
                lifetime = null;
                active = null;
            }
            // The periodic job will run again. The worker observes the cancelled
            // lifetime before network, at each response chunk and before side effects.
            return false;
        }
    }
}

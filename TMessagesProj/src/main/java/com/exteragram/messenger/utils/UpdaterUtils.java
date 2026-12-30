/*

 This is the source code of exteraGram for Android.

 We do not and cannot prevent the use of our code,
 but be respectful and credit the original author.

 Copyright @immat0x1, 2023

*/

package com.exteragram.messenger.utils;

import android.annotation.SuppressLint;
import android.app.DownloadManager;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.database.Cursor;
import android.net.Uri;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;

import androidx.core.content.FileProvider;

import com.exteragram.messenger.ExteraConfig;
import com.exteragram.messenger.preferences.updater.UpdaterBottomSheet;
import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.AndroidUtilities;
import org.telegram.messenger.ApplicationLoader;
import org.telegram.messenger.BuildVars;
import org.telegram.messenger.DispatchQueue;
import org.telegram.messenger.FileLog;
import org.telegram.messenger.LocaleController;
import org.telegram.messenger.Utilities;
import org.telegram.ui.ActionBar.BaseFragment;
import org.telegram.ui.Components.AlertsCreator;
import org.telegram.ui.Components.TypefaceSpan;

import java.io.BufferedReader;
import java.io.File;
import java.io.InputStreamReader;
import java.io.Reader;
import java.net.HttpURLConnection;
import java.net.URI;
import java.net.URL;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

public class UpdaterUtils {

    public static final DispatchQueue otaQueue = new DispatchQueue("otaQueue");

    private static final String RELEASES_URI = "https://api.github.com/repos/decoder-dev/Telegram-Android/releases?per_page=20";
    // Download and verification state is owned by otaQueue. A later release check
    // must not mutate the file/version/digest of an earlier download.
    private static PendingDownload pendingDownload;
    static final int DOWNLOAD_QUERY_UNAVAILABLE = -1;
    static final int DOWNLOAD_ROW_MISSING = -2;
    private static final java.util.concurrent.atomic.AtomicBoolean installPending = new java.util.concurrent.atomic.AtomicBoolean();
    static final class PendingDownload {
        final long id;
        final Update update;
        final File file;
        final boolean automatic;
        private boolean finalized;

        PendingDownload(long id, Update update, File file, boolean automatic) {
            this.id = id;
            this.update = update;
            this.file = file;
            this.automatic = automatic;
        }

        boolean isCompletionFor(long finishedId) {
            return finishedId >= 0 && finishedId == id;
        }

        /** A terminal observation can arrive from either a query or the delayed broadcast. */
        boolean finishIfTerminal(int status, java.util.function.Consumer<PendingDownload> success) {
            if (finalized) return true;
            if (status != DownloadManager.STATUS_SUCCESSFUL && status != DownloadManager.STATUS_FAILED
                    && status != DOWNLOAD_ROW_MISSING) return false;
            finalized = true;
            if (status == DownloadManager.STATUS_SUCCESSFUL) success.accept(this);
            return true;
        }
    }
    private static final long updateCheckInterval = 24 * 3600000L;
    private static final Pattern RELEASE_VERSION = Pattern.compile("^v?(\\d+)\\.(\\d+)\\.(\\d+)(?:-rc\\.(\\d+))?$", Pattern.CASE_INSENSITIVE);

    private static boolean receiverRegistered;
    private static final java.util.concurrent.atomic.AtomicBoolean checkingForUpdates = new java.util.concurrent.atomic.AtomicBoolean();

    private static File otaDirectory(Context context) {
        File external = context.getExternalFilesDir(null);
        // DownloadManager's app-specific external destination may be unavailable.
        return external == null ? null : new File(external, "ota");
    }

    public static void checkUpdates(BaseFragment fragment, boolean manual) {
        checkUpdates(fragment, manual, null, null);
    }

    public interface OnUpdateNotFound {
        void run();
    }

    public interface OnUpdateFound {
        void run();
    }

    public interface OnUpdateError {
        void run();
    }

    public static void checkUpdates(BaseFragment fragment, boolean manual, OnUpdateNotFound onUpdateNotFound, OnUpdateFound onUpdateFound) {
        checkUpdates(fragment, manual, onUpdateNotFound, onUpdateFound, null);
    }

    public static void checkUpdates(BaseFragment fragment, boolean manual, OnUpdateNotFound onUpdateNotFound,
            OnUpdateFound onUpdateFound, OnUpdateError onUpdateError) {
        checkUpdates(fragment, manual, onUpdateNotFound, onUpdateFound, onUpdateError, updateCheckInterval, () -> true, null);
    }

    /**
     * Periodic JobService check. A false lifetime predicate prevents deferred work,
     * results and automatic downloads after the system stops this job.
     */
    public static void checkUpdatesInBackground(java.util.function.BooleanSupplier jobCurrent, Runnable onFinished) {
        checkUpdates(null, false, null, null, null, updateCheckInterval - 4 * 3600000L, jobCurrent, onFinished);
    }

    private static void checkUpdates(BaseFragment fragment, boolean manual, OnUpdateNotFound onUpdateNotFound,
            OnUpdateFound onUpdateFound, OnUpdateError onUpdateError, long minInterval,
            java.util.function.BooleanSupplier jobCurrent, Runnable onFinished) {
        java.util.function.BooleanSupplier current = () -> jobCurrent.getAsBoolean()
                && (manual || ExteraConfig.checkUpdatesOnLaunch);
        long now = System.currentTimeMillis();
        if (BuildVars.PM_BUILD || !current.getAsBoolean()
                || (!manual && now - ExteraConfig.lastUpdateCheckTime < minInterval)
                || (!manual && now - ExteraConfig.updateScheduleTimestamp < 60 * 60 * 1000L)
                || !checkingForUpdates.compareAndSet(false, true)) {
            if (onFinished != null && jobCurrent.getAsBoolean()) onFinished.run();
            return;
        }

        boolean queued = otaQueue.postRunnable(() -> {
            HttpURLConnection connection = null;
            try {
                if (!current.getAsBoolean()) return;
                connection = (HttpURLConnection) new URI(RELEASES_URI).toURL().openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(20000);
                connection.setRequestProperty("User-Agent", TranslatorUtils.formatUserAgent());
                connection.setRequestProperty("Accept", "application/vnd.github+json");
                if (!current.getAsBoolean()) return;
                int code = connection.getResponseCode();
                if (!current.getAsBoolean()) return;
                if (code != HttpURLConnection.HTTP_OK) {
                    throw new IllegalStateException("GitHub release check returned HTTP " + code);
                }

                String response;
                try (Reader reader = new BufferedReader(new InputStreamReader(connection.getInputStream(), StandardCharsets.UTF_8))) {
                    response = org.telegram.messenger.banana.BoundedTextResponse.read(reader, 2_000_000, current);
                }
                if (response == null || !current.getAsBoolean()) return;

                Update update = findUpdate(new JSONArray(response));
                if (!current.getAsBoolean()) return;
                ExteraConfig.editor.putLong("lastUpdateCheckTime", ExteraConfig.lastUpdateCheckTime = System.currentTimeMillis()).apply();
                if (update != null) {
                    if (fragment == null && !manual && current.getAsBoolean()) {
                        // Background check: nothing on screen would show the sheet.
                        org.telegram.messenger.banana.UpdateNotifier.notifyAvailable(update.version);
                    }
                    if (!manual && current.getAsBoolean() && ExteraConfig.autoDownloadUpdates) {
                        downloadApkOnQueue(ApplicationLoader.applicationContext, update,
                                "BananaGram " + update.version, true,
                                () -> current.getAsBoolean() && ExteraConfig.autoDownloadUpdates);
                    } else if (fragment != null) {
                        AndroidUtilities.runOnUIThread(() -> {
                            if (!current.getAsBoolean()) return;
                            (new UpdaterBottomSheet(fragment.getContext(), fragment, true, update)).show();
                            if (onUpdateFound != null) onUpdateFound.run();
                        });
                    }
                } else {
                    if (manual && onUpdateNotFound != null)
                        AndroidUtilities.runOnUIThread(() -> { if (current.getAsBoolean()) onUpdateNotFound.run(); });
                }
            } catch (Exception e) {
                if (!current.getAsBoolean()) return;
                FileLog.e(e);
                if (manual) {
                    Runnable callback = onUpdateError != null ? onUpdateError::run
                            : onUpdateNotFound != null ? onUpdateNotFound::run : null;
                    if (callback != null) AndroidUtilities.runOnUIThread(() -> { if (current.getAsBoolean()) callback.run(); });
                }
            } finally {
                if (connection != null) connection.disconnect();
                checkingForUpdates.set(false);
                if (onFinished != null && jobCurrent.getAsBoolean()) onFinished.run();
            }
        }, 200);
        if (!queued) {
            checkingForUpdates.set(false);
            if (onFinished != null && jobCurrent.getAsBoolean()) onFinished.run();
        }
    }

    private static Update findUpdate(JSONArray releases) throws Exception {
        Update newest = null;
        for (int i = 0; i < releases.length(); i++) {
            JSONObject release = releases.getJSONObject(i);
            if (release.optBoolean("draft", true)
                    || (release.optBoolean("prerelease", false) && !ExteraConfig.updatePrereleaseChannel)) {
                continue;
            }
            String tag = release.optString("tag_name", "");
            Update candidate = findApkAsset(release, tag);
            if (candidate != null && candidate.isNew()
                    && (newest == null || compareVersions(candidate.version, newest.version) > 0)) {
                newest = candidate;
            }
        }
        return newest;
    }

    private static Update findApkAsset(JSONObject release, String tag) throws Exception {
        JSONArray assets = release.optJSONArray("assets");
        if (assets == null || assets.length() == 0) return null;
        String abi = getInstalledApkType();
        if (abi == null) return null;
        JSONObject selected = null;
        JSONObject universal = null;
        JSONObject onlyApk = null;
        int apkCount = 0;
        for (int i = 0; i < assets.length(); i++) {
            JSONObject asset = assets.getJSONObject(i);
            String name = asset.optString("name", "");
            if (!name.toLowerCase(Locale.US).endsWith(".apk")) continue;
            apkCount++;
            onlyApk = asset;
            String lowered = name.toLowerCase(Locale.US);
            if (lowered.contains(abi.toLowerCase(Locale.US))) selected = asset;
            if (lowered.contains("universal") || lowered.equals("app.apk")) universal = asset;
        }
        if (selected == null) selected = universal != null ? universal : (apkCount == 1 ? onlyApk : null);
        if (selected == null) return null;
        long bytes = selected.optLong("size", -1L);
        String digest = selected.optString("digest", "");
        String link = selected.optString("browser_download_url", "");
        if (!isSafeReleaseUrl(link)
                || bytes <= 0 || bytes > 512L * 1024 * 1024
                || !digest.matches("sha256:[a-fA-F0-9]{64}")) {
            return null;
        }
        String formattedDate = LocaleController.formatDateTime(publishedSeconds(release.optString("published_at", "")), true);
        return new Update(tag, release.optString("body", ""), AndroidUtilities.formatFileSize(bytes),
                link, formattedDate, digest.substring("sha256:".length()).toLowerCase(Locale.US));
    }

    /** GitHub timestamps are UTC ISO-8601; parsing them as local 12-hour time shifted the shown date. */
    static long publishedSeconds(String iso) {
        SimpleDateFormat format = new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US);
        format.setTimeZone(TimeZone.getTimeZone("UTC"));
        format.setLenient(false);
        try {
            Date date = format.parse(iso);
            return date == null ? 0 : date.getTime() / 1000;
        } catch (Exception e) {
            return 0;
        }
    }

    static int compareVersions(String left, String right) {
        Matcher a = RELEASE_VERSION.matcher(left);
        Matcher b = RELEASE_VERSION.matcher(right);
        if (!a.matches() || !b.matches()) return 0;
        try {
            for (int i = 1; i <= 3; i++) {
                int result = Integer.compare(Integer.parseInt(a.group(i)), Integer.parseInt(b.group(i)));
                if (result != 0) return result;
            }
            boolean aRc = a.group(4) != null;
            boolean bRc = b.group(4) != null;
            if (aRc != bRc) return aRc ? -1 : 1;
            if (!aRc) return 0;
            return Integer.compare(Integer.parseInt(a.group(4)), Integer.parseInt(b.group(4)));
        } catch (NumberFormatException overflow) {
            // One release tag with an out-of-range number must not fail the whole check.
            return 0;
        }
    }

    public static void downloadApk(Context context, Update update, String title) {
        if (context == null) return;
        Context app = context.getApplicationContext();
        otaQueue.postRunnable(() -> downloadApkOnQueue(app, update, title, false, () -> true));
    }

    private static void downloadApkOnQueue(Context context, Update update, String title, boolean automatic,
                                           java.util.function.BooleanSupplier current) {
        if (!current.getAsBoolean() || context == null || update == null || !update.isNew() || update.digest == null
                || !isSafeReleaseUrl(update.downloadURL) || downloadInProgress(context)) return;
        File directory = otaDirectory(context);
        if (directory == null) return;
        File file = new File(new File(directory, update.version), "update.apk");
        if (file.isFile()) {
            // A completed file may be reused only after checking this exact release.
            if (verifyApk(file, update.digest, update.version, context)) {
                if (current.getAsBoolean() && !automatic) requestVerifiedInstall(context, file);
                return;
            }
            if (!current.getAsBoolean() || !file.delete()) return;
        }
        if (!current.getAsBoolean()) return;
        try {
            DownloadManager.Request request = new DownloadManager.Request(Uri.parse(update.downloadURL));
            if (automatic) {
                request.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_WIFI);
                request.setAllowedOverMetered(false);
                request.setAllowedOverRoaming(false);
            } else {
                request.setAllowedNetworkTypes(DownloadManager.Request.NETWORK_MOBILE | DownloadManager.Request.NETWORK_WIFI);
            }
            request.setTitle(title);
            request.setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED);
            request.setDestinationInExternalFilesDir(context, "ota/" + update.version, "update.apk");
            DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
            if (manager == null) return;
            registerReceiverOnce(context);
            if (!current.getAsBoolean()) return;
            long id = manager.enqueue(request);
            // The system can stop a job concurrently with enqueue. Cancel only this request
            // if the lifetime ended while crossing the DownloadManager binder.
            if (!current.getAsBoolean()) {
                manager.remove(id);
                return;
            }
            pendingDownload = new PendingDownload(id, update, file, automatic);
        } catch (Exception e) {
            pendingDownload = null;
            FileLog.e(e);
        }
    }

    /**
     * DownloadManager broadcasts come from the DownloadProvider app, so a not-exported receiver
     * never hears them. Exporting is safe: the id is checked against DownloadManager and the APK's
     * digest, package, version and signers are verified before any install prompt.
     */
    private static void registerReceiverOnce(Context applicationContext) {
        if (receiverRegistered) return;
        IntentFilter filter = new IntentFilter(DownloadManager.ACTION_DOWNLOAD_COMPLETE);
        filter.addAction(DownloadManager.ACTION_NOTIFICATION_CLICKED);
        if (Build.VERSION.SDK_INT >= 33) {
            applicationContext.registerReceiver(new DownloadReceiver(), filter, Context.RECEIVER_EXPORTED);
        } else {
            applicationContext.registerReceiver(new DownloadReceiver(), filter);
        }
        receiverRegistered = true;
    }

    /** Resolve a missed completion on otaQueue before another request or cache cleanup can run. */
    private static boolean downloadInProgress(Context context) {
        if (installPending.get()) return true;
        if (pendingDownload == null) return false;
        if (!finishDownload(context, pendingDownload.id)) return true;
        return installPending.get();
    }

    private static boolean finishDownload(Context context, long id) {
        PendingDownload download = pendingDownload;
        if (download == null || !download.isCompletionFor(id)) return false;
        final int status = downloadStatus(context, id);
        boolean terminal = download.finishIfTerminal(status, completed -> {
            boolean valid = verifyApk(completed.file, completed.update.digest, completed.update.version, context);
            if (!valid) completed.file.delete();
            else if (!completed.automatic) requestVerifiedInstall(context, completed.file);
        });
        if (terminal) pendingDownload = null;
        return terminal;
    }

    private static int downloadStatus(Context context, long id) {
        DownloadManager manager = (DownloadManager) context.getSystemService(Context.DOWNLOAD_SERVICE);
        if (manager != null) {
            try (Cursor cursor = manager.query(new DownloadManager.Query().setFilterById(id))) {
                if (cursor == null) return DOWNLOAD_QUERY_UNAVAILABLE;
                if (!cursor.moveToFirst()) return DOWNLOAD_ROW_MISSING;
                return cursor.getInt(cursor.getColumnIndexOrThrow(DownloadManager.COLUMN_STATUS));
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
        // Never discard an accepted request on a transient binder/query failure.
        return DOWNLOAD_QUERY_UNAVAILABLE;
    }

    private static void requestVerifiedInstall(Context context, File file) {
        if (!installPending.compareAndSet(false, true)) return;
        AndroidUtilities.runOnUIThread(() -> {
            try {
                showVerifiedInstall(context, file);
            } catch (Exception e) {
                FileLog.e(e);
            } finally {
                installPending.set(false);
            }
        });
    }

    private static void showVerifiedInstall(Context context, File file) {
        if (!file.isFile()) return;
        var install = new Intent(Intent.ACTION_VIEW);
        Uri fileUri;
        if (Build.VERSION.SDK_INT >= 24) {
            fileUri = FileProvider.getUriForFile(context, ApplicationLoader.getApplicationId() + ".provider", file);
        } else {
            fileUri = Uri.fromFile(file);
        }
        // The download receiver lives on the application context, which has no window: a dialog needs a
        // running activity's token, or show() throws BadTokenException after the download finishes.
        android.app.Activity candidateActivity = AndroidUtilities.getActivity(context);
        if (candidateActivity == null) candidateActivity = AndroidUtilities.getActivity();
        final android.app.Activity activity = candidateActivity;
        final boolean activityRunning = activity != null && AndroidUtilities.isActivityRunning(activity);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O && !ApplicationLoader.applicationContext.getPackageManager().canRequestPackageInstalls()) {
            // The verified file stays; Install in the updater asks again once the app is on screen.
            if (activityRunning) {
                try {
                    AlertsCreator.createApkRestrictedDialog(activity, null).show();
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
            return;
        }
        if (fileUri != null) {
            install.setDataAndType(fileUri, "application/vnd.android.package-archive");
            install.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION | Intent.FLAG_ACTIVITY_NEW_TASK);
            final Context launcher = activityRunning ? activity : context;
            try {
                if (install.resolveActivity(launcher.getPackageManager()) != null) {
                    launcher.startActivity(install);
                }
            } catch (Exception e) {
                FileLog.e(e);
            }
        }
    }

    private static boolean isSafeReleaseUrl(String value) {
        try {
            URL url = new URL(value);
            return "https".equalsIgnoreCase(url.getProtocol())
                    && ("github.com".equalsIgnoreCase(url.getHost())
                    || "release-assets.githubusercontent.com".equalsIgnoreCase(url.getHost()));
        } catch (Exception e) {
            return false;
        }
    }

    static boolean matchesReleaseVersion(String actual, String expected) {
        if (actual == null || expected == null) return false;
        Matcher a = RELEASE_VERSION.matcher(actual), b = RELEASE_VERSION.matcher(expected);
        if (!a.matches() || !b.matches()) return false;
        try {
            for (int i = 1; i <= 3; i++) {
                if (Integer.parseInt(a.group(i)) != Integer.parseInt(b.group(i))) return false;
            }
            if (a.group(4) == null || b.group(4) == null) return a.group(4) == null && b.group(4) == null;
            return Integer.parseInt(a.group(4)) == Integer.parseInt(b.group(4));
        } catch (NumberFormatException overflow) { return false; }
    }

    private static boolean verifyApk(File file, String expectedDigest, String expectedVersion, Context context) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            try (var input = new java.io.FileInputStream(file)) {
                byte[] buffer = new byte[64 * 1024];
                int read;
                while ((read = input.read(buffer)) != -1) digest.update(buffer, 0, read);
            }
            char[] hex = "0123456789abcdef".toCharArray();
            StringBuilder actual = new StringBuilder(64);
            for (byte value : digest.digest()) {
                int unsigned = value & 0xff;
                actual.append(hex[unsigned >>> 4]).append(hex[unsigned & 0x0f]);
            }
            if (!actual.toString().equalsIgnoreCase(expectedDigest)) return false;
            int signingFlags = Build.VERSION.SDK_INT >= 28 ? android.content.pm.PackageManager.GET_SIGNING_CERTIFICATES : android.content.pm.PackageManager.GET_SIGNATURES;
            var info = context.getPackageManager().getPackageArchiveInfo(file.getAbsolutePath(), signingFlags);
            if (info == null || !context.getPackageName().equals(info.packageName)
                    || !matchesReleaseVersion(info.versionName, expectedVersion)) return false;
            var installed = context.getPackageManager().getPackageInfo(context.getPackageName(), signingFlags);
            android.content.pm.Signature[] candidateSigners = Build.VERSION.SDK_INT >= 28 && info.signingInfo != null ? info.signingInfo.getApkContentsSigners() : info.signatures;
            android.content.pm.Signature[] installedSigners = Build.VERSION.SDK_INT >= 28 && installed.signingInfo != null ? installed.signingInfo.getApkContentsSigners() : installed.signatures;
            if (candidateSigners == null || installedSigners == null) return false;
            byte[][] candidateBytes = new byte[candidateSigners.length][], installedBytes = new byte[installedSigners.length][];
            for (int n = 0; n < candidateSigners.length; n++) candidateBytes[n] = candidateSigners[n].toByteArray();
            for (int n = 0; n < installedSigners.length; n++) installedBytes[n] = installedSigners[n].toByteArray();
            if (!org.telegram.messenger.banana.ApkSigningPolicy.sameSigners(candidateBytes, installedBytes)) return false;
            long installedVersionCode = Build.VERSION.SDK_INT >= 28
                    ? installed.getLongVersionCode() : installed.versionCode;
            long downloadedVersionCode = Build.VERSION.SDK_INT >= 28
                    ? info.getLongVersionCode() : info.versionCode;
            return downloadedVersionCode > installedVersionCode;
        } catch (Exception e) {
            FileLog.e(e);
            return false;
        }
    }

    public static String getOtaDirSize() {
        File directory = otaDirectory(ApplicationLoader.applicationContext);
        return AndroidUtilities.formatFileSize(directory == null ? 0 : Utilities.getDirSize(directory.getAbsolutePath(), 5, true), true, false);
    }

    public static String getInstalledApkType() {
        try {
            var info = ApplicationLoader.applicationContext.getPackageManager().getPackageInfo(ApplicationLoader.applicationContext.getPackageName(), 0);
            switch (info.versionCode % 10) {
                case 1:
                case 3:
                    return "armeabi-v7a";
                case 2:
                case 4:
                    return "x86";
                case 5:
                case 7:
                    return "arm64-v8a";
                case 6:
                case 8:
                    return "x86_64";
                case 0:
                case 9:
                    return "universal";
            }
        } catch (Exception e) {
            return Build.SUPPORTED_ABIS[0];
        }
        return null;
    }

    public static void cleanOtaDir() {
        otaQueue.postRunnable(() -> {
            Context context = ApplicationLoader.applicationContext;
            // Never remove (or race verification of) an in-flight APK.
            if (downloadInProgress(context)) return;
            File directory = otaDirectory(context);
            if (directory != null) cleanFolder(directory);
        });
    }

    public static void cleanFolder(File folder) {
        if (folder.isDirectory()) {
            File[] files = folder.listFiles();
            if (files != null) {
                for (File file : files) {
                    cleanFolder(file);
                }
            }
        }
        folder.delete();
    }

    public static long getMillisFromDate(String d, String format) {
        @SuppressLint("SimpleDateFormat")
        var sdf = new SimpleDateFormat(format);
        try {
            Date date = sdf.parse(d);
            assert date != null;
            return date.getTime();
        } catch (Exception ignore) {
            return 1L;
        }
    }

    public static SpannableStringBuilder replaceTags(CharSequence str) {
        try {
            int start;
            int end;
            StringBuilder stringBuilder = new StringBuilder(str);
            SpannableStringBuilder spannableStringBuilder = new SpannableStringBuilder(str);
            String symbol = "", font = AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM;
            for (int i = 0; i < 3; i++) {
                switch (i) {
                    case 0:
                        symbol = "**";
                        font = AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM;
                        break;
                    case 1:
                        symbol = "_";
                        font = AndroidUtilities.TYPEFACE_ROBOTO_MEDIUM_ITALIC;
                        break;
                    case 2:
                        symbol = "`";
                        font = AndroidUtilities.TYPEFACE_ROBOTO_MONO;
                        break;
                }
                while ((start = stringBuilder.indexOf(symbol)) != -1) {
                    stringBuilder.replace(start, start + symbol.length(), "");
                    spannableStringBuilder.replace(start, start + symbol.length(), "");
                    end = stringBuilder.indexOf(symbol);
                    if (end >= 0) {
                        stringBuilder.replace(end, end + symbol.length(), "");
                        spannableStringBuilder.replace(end, end + symbol.length(), "");
                        spannableStringBuilder.setSpan(new TypefaceSpan(AndroidUtilities.getTypeface(font)), start, end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
                    }
                }
            }
            return spannableStringBuilder;
        } catch (Exception e) {
            FileLog.e(e);
        }
        return new SpannableStringBuilder(str);
    }

    public static class DownloadReceiver extends BroadcastReceiver {
        @Override
        public void onReceive(Context context, Intent intent){
            String action = intent.getAction();
            if (DownloadManager.ACTION_DOWNLOAD_COMPLETE.equals(action)) {
                long finishedId = intent.getLongExtra(DownloadManager.EXTRA_DOWNLOAD_ID, -1L);
                if (finishedId < 0) return;
                Context app = context.getApplicationContext();
                // A broadcast must not hash hundreds of megabytes on the main looper.
                otaQueue.postRunnable(() -> finishDownload(app, finishedId));
            } else if (DownloadManager.ACTION_NOTIFICATION_CLICKED.equals(action)) {
                try {
                    Intent viewDownloadIntent = new Intent(DownloadManager.ACTION_VIEW_DOWNLOADS);
                    viewDownloadIntent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
                    context.startActivity(viewDownloadIntent);
                } catch (Exception e) {
                    FileLog.e(e);
                }
            }
        }
    }

    public static class Update {
        public final String version, size, downloadURL, uploadDate, changelog, digest;

        public Update(String version, String changelog, String size, String downloadURL, String uploadDate) {
            this(version, changelog, size, downloadURL, uploadDate, null);
        }

        public Update(String version, String changelog, String size, String downloadURL, String uploadDate, String digest) {
            this.version = version;
            this.changelog = changelog;
            this.size = size;
            this.downloadURL = downloadURL;
            this.uploadDate = uploadDate;
            this.digest = digest;
        }

        public boolean isNew() {
            return compareVersions(version, BuildVars.BUILD_VERSION_STRING) > 0;
        }

        // todo: force update
        public boolean isForce() {
            return version.toLowerCase().contains("force");
        }
    }
}

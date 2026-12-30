package org.telegram.messenger.banana;

import android.content.Context;
import android.net.ConnectivityManager;
import android.net.Network;
import android.os.SystemClock;

import com.google.common.net.InetAddresses;

import org.json.JSONArray;
import org.json.JSONObject;
import org.telegram.messenger.ApplicationLoader;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.IDN;
import java.net.URL;
import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.FutureTask;
import java.util.concurrent.SynchronousQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;

/** Compatibility for the prior proxy-host DNS-over-HTTPS resolver. Never used for datacenter names. */
public final class ProxyDnsResolver {
    private static final String[] EMPTY = new String[0];
    // Only active Rust resolver threads invoke this; no timer or periodic lookup. A bounded,
    // zero-core executor lets every JNI callback return within its deadline even if Android's
    // underlying DNS or TLS stack is slow. Idle workers retire.
    private static final ThreadPoolExecutor LOOKUPS = new ThreadPoolExecutor(
            0, 4, 15, TimeUnit.SECONDS, new SynchronousQueue<>(), runnable -> {
                Thread thread = new Thread(runnable, "banana-proxy-dns");
                thread.setDaemon(true);
                return thread;
            });
    private static final ConcurrentHashMap<String, FutureTask<String[]>> IN_FLIGHT = new ConcurrentHashMap<>();
    private static final int MAX_BODY_BYTES = 32 * 1024;
    private static final int MAX_PER_FAMILY = 8;

    private ProxyDnsResolver() {}

    /** Called from the Rust resolver thread through JNI. No proxy credentials or account data are passed. */
    public static String[] resolve(String host) {
        if (host == null || host.length() == 0 || host.length() > 253 || ApplicationLoader.applicationContext == null) return EMPTY;
        try {
            // The native resolver handles literal IPv4/IPv6 without this callback.
            if (InetAddresses.isInetAddress(host)) return EMPTY;
            String ascii = IDN.toASCII(host, IDN.USE_STD3_ASCII_RULES);
            if (ascii.isEmpty() || ascii.length() > 253) return EMPTY;
            ConnectivityManager manager = (ConnectivityManager) ApplicationLoader.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE);
            if (manager == null) return EMPTY;
            Network network = manager.getActiveNetwork();
            if (network == null) return EMPTY;
            String key = network.getNetworkHandle() + ":" + ascii;
            FutureTask<String[]> own = new FutureTask<String[]>(() -> query(network, ascii)) {
                @Override protected void done() { IN_FLIGHT.remove(key, this); }
            };
            FutureTask<String[]> task = IN_FLIGHT.putIfAbsent(key, own);
            if (task == null) {
                task = own;
                try {
                    LOOKUPS.execute(own);
                } catch (RejectedExecutionException saturated) {
                    IN_FLIGHT.remove(key, own);
                    return EMPTY;
                }
            }
            String[] result = task.get(8, TimeUnit.SECONDS);
            // A stale Android network lookup cannot provide an endpoint on the new network.
            // Rust also validates the configured proxy generation/session before using a result.
            return network.equals(manager.getActiveNetwork()) ? Arrays.copyOf(result, result.length) : EMPTY;
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return EMPTY;
        } catch (Exception unavailable) {
            return EMPTY; // no hostname, keys, or response data in logs
        }
    }

    private static String[] query(Network network, String host) {
        LinkedHashSet<String> answers = new LinkedHashSet<>();
        queryFamily(network, host, 1, "A", answers);
        queryFamily(network, host, 28, "AAAA", answers);
        return answers.toArray(new String[0]);
    }

    private static void queryFamily(Network network, String host, int type, String name, LinkedHashSet<String> answers) {
        HttpURLConnection connection = null;
        try {
            // Same fixed, HTTPS Google DoH endpoint as the previous app; never pass proxy auth.
            URL url = new URL("https://dns.google/resolve?name=" + URLEncoder.encode(host, "UTF-8") + "&type=" + name);
            connection = (HttpURLConnection) network.openConnection(url);
            connection.setConnectTimeout(1000);
            connection.setReadTimeout(1500);
            connection.setInstanceFollowRedirects(false);
            connection.setRequestProperty("Accept", "application/dns-json");
            long deadline = SystemClock.elapsedRealtime() + 3000;
            if (connection.getResponseCode() != HttpURLConnection.HTTP_OK) return;
            int size = connection.getContentLength();
            if (size > MAX_BODY_BYTES) return;
            try (InputStream input = connection.getInputStream(); ByteArrayOutputStream body = new ByteArrayOutputStream()) {
                byte[] chunk = new byte[4096];
                for (;;) {
                    if (SystemClock.elapsedRealtime() >= deadline || Thread.currentThread().isInterrupted()) return;
                    int count = input.read(chunk);
                    if (count == -1) break;
                    if (count == 0 || count > MAX_BODY_BYTES - body.size()) return;
                    body.write(chunk, 0, count);
                }
                JSONObject result = new JSONObject(new String(body.toByteArray(), StandardCharsets.UTF_8));
                if (result.optInt("Status", -1) != 0) return;
                JSONArray records = result.optJSONArray("Answer");
                if (records == null) return;
                int added = 0;
                for (int i = 0; i < records.length() && added < MAX_PER_FAMILY; i++) {
                    JSONObject record = records.optJSONObject(i);
                    if (record == null || record.optInt("type", -1) != type) continue;
                    String raw = record.optString("data", "");
                    if (!InetAddresses.isInetAddress(raw)) continue;
                    java.net.InetAddress address = InetAddresses.forString(raw);
                    if ((address.getAddress().length == 4) != (type == 1)
                            || address.isAnyLocalAddress() || address.isMulticastAddress()) continue;
                    if (answers.add(InetAddresses.toAddrString(address))) added++;
                }
            }
        } catch (Exception unavailable) {
            // Failure means system DNS in Rust, without logging proxy hostname/records.
        } finally {
            if (connection != null) connection.disconnect();
        }
    }
}

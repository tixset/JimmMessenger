package org.jimm.android;

import android.content.SharedPreferences;

import org.jimm.legacy.transport.FlapSocketTransport;
import org.jimm.legacy.transport.ProxyTunnel;
import org.jimm.legacy.transport.RegistrationSession;

import java.util.concurrent.TimeUnit;

final class OscarTls {
    static final String KEY = "net_oscar_tls_preferred";

    record Route(ConnectionSettings.Endpoint endpoint, ProxyTunnel proxy) {}
    enum Status { SUPPORTED, PLAIN_ONLY, UNKNOWN }
    record Result(Status status, Exception error, long checkedAt) {}

    private static final long CACHE_MS = TimeUnit.MINUTES.toMillis(5);
    private static final android.util.LruCache<Route, Result> RESULTS = new android.util.LruCache<>(12);

    private OscarTls() {}

    static boolean preferred(SharedPreferences preferences) {
        return preferences.getBoolean(KEY, true);
    }

    static Result cached(Route route) {
        Result result = RESULTS.get(route);
        return result != null && android.os.SystemClock.elapsedRealtime() - result.checkedAt() < CACHE_MS
                ? result : null;
    }

    static boolean useTls(boolean preferred, Route route) {
        if (!preferred) return false;
        Result result = cached(route);
        if (result == null) result = check(route);
        if (result.status() != Status.PLAIN_ONLY) return true;
        org.jimm.android.logging.AppLogger.logWarn("NET", "Using a confirmed plaintext-only OSCAR endpoint");
        return false;
    }

    static Result check(Route route) {
        Status status = Status.UNKNOWN;
        Exception error = null;
        var endpoint = route.endpoint();
        try {
            RegistrationSession.test(endpoint.host(), endpoint.port(), route.proxy(), true, 3_000);
            status = Status.SUPPORTED;
        } catch (Exception failure) {
            error = failure;
            if (failure instanceof FlapSocketTransport.NonTlsResponseException) {
                try {
                    // Verify OSCAR with a greeting before allowing a legacy connection.
                    RegistrationSession.test(endpoint.host(), endpoint.port(), route.proxy(), false, 3_000);
                    status = Status.PLAIN_ONLY;
                } catch (Exception ignored) {
                    // An unrecognized response alone does not identify a plaintext OSCAR server.
                }
            }
        }
        Result result = new Result(status, error, android.os.SystemClock.elapsedRealtime());
        if (status != Status.UNKNOWN) RESULTS.put(route, result);
        else RESULTS.remove(route);
        return result;
    }
}

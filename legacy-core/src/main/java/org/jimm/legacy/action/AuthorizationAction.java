package org.jimm.legacy.action;

import org.jimm.legacy.LegacyTrace;
import org.jimm.legacy.protocol.ProtocolException;
import org.jimm.legacy.transport.LegacyIcqSession;

import java.io.IOException;

public class AuthorizationAction extends Action {
    private final LegacyIcqSession session;
    private final String host;
    private final int port;
    private final String uin;
    private final String password;
    private final int timeoutMs;
    private final boolean secureLogin;
    private static final java.util.concurrent.ScheduledThreadPoolExecutor DEADLINES =
            new java.util.concurrent.ScheduledThreadPoolExecutor(1, work -> {
                Thread thread = new Thread(work, "authorization-deadline");
                thread.setDaemon(true);
                return thread;
            });
    static { DEADLINES.setRemoveOnCancelPolicy(true); }

    private final java.util.concurrent.atomic.AtomicBoolean ended = new java.util.concurrent.atomic.AtomicBoolean();

    public AuthorizationAction(LegacyIcqSession session, String host, int port, String uin, String password, int timeoutMs, boolean secureLogin) {
        this.session = session;
        this.host = host;
        this.port = port;
        this.uin = uin;
        this.password = password;
        this.timeoutMs = timeoutMs;
        this.secureLogin = secureLogin;
    }

    public void execute() {
        if (ended.get()) return;
        var deadline = DEADLINES.schedule(this::timeOut, timeoutMs, java.util.concurrent.TimeUnit.MILLISECONDS);
        try {
            LegacyTrace.log("AUTH", "execute() host=" + host + ", port=" + port + ", timeoutMs=" + timeoutMs + ", uin=" + uin + ", secureLogin=" + secureLogin);
            progress("Opening socket...");
            session.connect(host, port, timeoutMs);
            if (ended.get()) {
                LegacyTrace.log("AUTH", "cancelled after connect");
                return;
            }
            LegacyIcqSession.AuthCookie cookie = session.requestAuthCookie(uin, password, secureLogin, this::progress);
            if (ended.get()) {
                LegacyTrace.log("AUTH", "cancelled after auth cookie");
                return;
            }
            LegacyTrace.log("AUTH", "complete() reconnectServer=" + cookie.getServer());
            if (ended.compareAndSet(false, true)) complete(cookie);
        } catch (IOException ex) {
            LegacyTrace.logError("AUTH", "Authorization I/O failure", ex);
            if (ended.compareAndSet(false, true)) error(ex);
        } catch (ProtocolException ex) {
            LegacyTrace.logError("AUTH", "Authorization protocol failure", ex);
            if (ended.compareAndSet(false, true)) error(ex);
        } catch (Throwable ex) {
            LegacyTrace.logError("AUTH", "Authorization unexpected failure", ex);
            if (ended.compareAndSet(false, true)) error(ex);
        } finally {
            deadline.cancel(false);
            try {
                session.close();
            } catch (IOException ignored) {
                LegacyTrace.logError("AUTH", "Failed to close session after authorization", ignored);
            }
        }
    }

    private void timeOut() {
        if (!ended.compareAndSet(false, true)) return;
        closeAfterAbort();
        error(new java.net.SocketTimeoutException("Authorization timed out"));
    }

    private void closeAfterAbort() {
        try {
            session.close();
        } catch (IOException ex) {
            LegacyTrace.logError("AUTH", "Failed to close authorization transport", ex);
        }
    }

    @Override
    public void cancel() {
        if (!ended.compareAndSet(false, true)) return;
        closeAfterAbort();
        super.cancel();
    }
}

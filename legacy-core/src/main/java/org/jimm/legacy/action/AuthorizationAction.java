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
    private volatile boolean cancelled;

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
        try {
            LegacyTrace.log("AUTH", "execute() host=" + host + ", port=" + port + ", timeoutMs=" + timeoutMs + ", uin=" + uin + ", secureLogin=" + secureLogin);
            progress("Opening socket...");
            session.connect(host, port, timeoutMs);
            if (cancelled) {
                LegacyTrace.log("AUTH", "cancelled after connect");
                return;
            }
            LegacyIcqSession.AuthCookie cookie = session.requestAuthCookie(uin, password, secureLogin, this::progress);
            if (cancelled) {
                LegacyTrace.log("AUTH", "cancelled after auth cookie");
                return;
            }
            LegacyTrace.log("AUTH", "complete() reconnectServer=" + cookie.getServer());
            complete(cookie);
        } catch (IOException ex) {
            LegacyTrace.logError("AUTH", "Authorization I/O failure", ex);
            if (!cancelled) {
                error(ex);
            }
        } catch (ProtocolException ex) {
            LegacyTrace.logError("AUTH", "Authorization protocol failure", ex);
            if (!cancelled) {
                error(ex);
            }
        } catch (Throwable ex) {
            LegacyTrace.logError("AUTH", "Authorization unexpected failure", ex);
            if (!cancelled) {
                error(ex);
            }
        } finally {
            try {
                session.close();
            } catch (IOException ignored) {
                LegacyTrace.logError("AUTH", "Failed to close session after authorization", ignored);
            }
        }
    }

    @Override
    public void cancel() {
        cancelled = true;
        try {
            session.close();
        } catch (IOException ignored) {
            LegacyTrace.logError("AUTH", "Failed to close session on cancel", ignored);
        }
        super.cancel();
    }
}

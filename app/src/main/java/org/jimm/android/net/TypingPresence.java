package org.jimm.android.net;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;

import org.jimm.android.state.ConnectionState;

import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

final class TypingPresence {
    static final long TIMEOUT_MS = 15_000;
    private record Entry(long session, long expires) {}
    private final ConcurrentHashMap<String, Entry> active = new ConcurrentHashMap<>();
    private final Handler main = new Handler(Looper.getMainLooper());
    private final Consumer<String> changed;

    TypingPresence(Consumer<String> changed) { this.changed = changed; }

    boolean isTyping(String peer) {
        Entry entry = active.get(peer);
        return entry != null && ConnectionState.isCurrent(entry.session()) && entry.expires() > SystemClock.elapsedRealtime();
    }

    void update(long session, String peer, boolean typing) {
        main.post(() -> {
            if (!ConnectionState.isCurrent(session)) return;
            if (!typing) {
                if (active.remove(peer) != null) changed.accept(peer);
                return;
            }
            boolean previouslyTyping = isTyping(peer);
            Entry entry = new Entry(session, SystemClock.elapsedRealtime() + TIMEOUT_MS);
            active.put(peer, entry);
            if (!previouslyTyping) changed.accept(peer);
            main.postDelayed(() -> {
                if (active.remove(peer, entry)) {
                    org.jimm.android.logging.AppLogger.log("TYPING", "Indicator expired for peer=" + peer);
                    changed.accept(peer);
                }
            }, TIMEOUT_MS);
        });
    }

    void reset() {
        main.post(() -> {
            for (String peer : active.keySet()) {
                if (active.remove(peer) != null) changed.accept(peer);
            }
        });
    }
}

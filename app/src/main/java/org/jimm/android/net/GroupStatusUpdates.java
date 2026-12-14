package org.jimm.android.net;

import java.util.ArrayDeque;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Consumer;

/** Matches group bot notices with the separate OSCAR presence updates that carry the status value. */
final class GroupStatusUpdates {
    static final long WINDOW_MS = 2500;

    enum Kind { PRESENCE, EXTENDED }

    record Key(long attempt, String peer, Kind kind) {}
    private record Observation(long time, String value) {}
    record Notice(long time, Consumer<String> publish) {}

    private final Map<Key, ArrayDeque<Observation>> observations = new HashMap<>();
    private final Map<Key, ArrayDeque<Notice>> notices = new HashMap<>();

    void observed(Key key, long time, String value) {
        pruneObservations(time);
        var waiting = notices.get(key);
        if (waiting != null && !waiting.isEmpty() && matches(time, waiting.peek().time())) {
            Notice notice = waiting.remove();
            if (waiting.isEmpty()) notices.remove(key);
            notice.publish().accept(value);
        } else {
            observations.computeIfAbsent(key, ignored -> new ArrayDeque<>()).add(new Observation(time, value));
        }
    }

    boolean waitForStatus(Key key, Notice notice) {
        pruneObservations(notice.time());
        var available = observations.get(key);
        if (available == null || available.isEmpty() || !matches(notice.time(), available.peek().time())) {
            notices.computeIfAbsent(key, ignored -> new ArrayDeque<>()).add(notice);
            return true;
        }
        notice.publish().accept(available.remove().value());
        if (available.isEmpty()) observations.remove(key);
        return false;
    }

    void expire(Key key, Notice notice) {
        var waiting = notices.get(key);
        if (waiting == null || !waiting.remove(notice)) return;
        if (waiting.isEmpty()) notices.remove(key);
        notice.publish().accept("");
    }

    private static boolean matches(long first, long second) {
        return Math.abs(first - second) <= WINDOW_MS;
    }

    private void pruneObservations(long time) {
        observations.values().forEach(queue -> queue.removeIf(observation -> time - observation.time() > WINDOW_MS));
        observations.values().removeIf(ArrayDeque::isEmpty);
    }
}

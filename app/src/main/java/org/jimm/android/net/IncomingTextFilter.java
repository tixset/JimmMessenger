package org.jimm.android.net;

import java.util.ArrayDeque;
import java.util.LinkedHashMap;

public final class IncomingTextFilter {
    public static final String CONTACTS_ONLY = "filter_contacts_only";
    public static final String CHALLENGE = "filter_challenge";
    public static final String QUESTION = "filter_question";
    public static final String ANSWER = "filter_answer";
    public record Counts(int spam, int flood) {}

    public static final String LIMIT_FLOOD = "filter_limit_flood";

    private static final long WINDOW_MS = 10_000;
    private static final int MESSAGE_LIMIT = 12;
    private static final int TRACKED_SENDERS = 512;

    private final LinkedHashMap<String, ArrayDeque<Long>> recent =
            new LinkedHashMap<>(16, 0.75f, true);
    private long generation = -1;
    private int spam;
    private int flood;
    private long lastQuestion = -30_000;
    private final LinkedHashMap<String, Long> challenged = new LinkedHashMap<>();
    private final java.util.LinkedHashSet<String> verified = new java.util.LinkedHashSet<>();

    private boolean updateGeneration(long attempt) {
        if (attempt < generation) return false;
        if (attempt != generation) {
            recent.clear();
            challenged.clear();
            verified.clear();
            spam = flood = 0;
            lastQuestion = -30_000;
            generation = attempt;
        }
        return true;
    }

    synchronized Counts counts(long attempt) {
        return updateGeneration(attempt) ? new Counts(spam, flood) : new Counts(0, 0);
    }

    synchronized void countSpam(long attempt) {
        if (updateGeneration(attempt)) spam++;
    }

    synchronized boolean canAsk(long attempt, String peer, long now) {
        if (!updateGeneration(attempt) || now - lastQuestion < 2_000
                || now - challenged.getOrDefault(peer, -300_000L) < 300_000) return false;
        if (challenged.size() == TRACKED_SENDERS) challenged.remove(challenged.keySet().iterator().next());
        challenged.put(peer, now);
        lastQuestion = now;
        return true;
    }

    synchronized boolean wasAsked(long attempt, String peer, long now) {
        return updateGeneration(attempt) && now - challenged.getOrDefault(peer, -300_000L) < 300_000;
    }

    synchronized void verify(long attempt, String peer) {
        if (!updateGeneration(attempt)) return;
        if (verified.size() == TRACKED_SENDERS) verified.remove(verified.iterator().next());
        verified.add(peer);
    }

    synchronized boolean isVerified(long attempt, String peer) {
        return updateGeneration(attempt) && verified.contains(peer);
    }

    synchronized boolean allowLiveMessage(long attempt, String sender, long now) {
        if (!updateGeneration(attempt)) return false;

        ArrayDeque<Long> times = recent.get(sender);
        if (times == null) {
            if (recent.size() == TRACKED_SENDERS) recent.remove(recent.keySet().iterator().next());
            times = new ArrayDeque<>(MESSAGE_LIMIT);
            recent.put(sender, times);
        }

        while (!times.isEmpty() && now - times.peekFirst() >= WINDOW_MS) times.removeFirst();
        if (times.size() >= MESSAGE_LIMIT) {
            flood++;
            return false;
        }
        times.addLast(now);
        return true;
    }
}

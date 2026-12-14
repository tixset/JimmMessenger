package org.jimm.android.net;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.ScheduledThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.function.BiConsumer;

final class SessionReplies {
    private static final ScheduledThreadPoolExecutor TIMER = new ScheduledThreadPoolExecutor(1, work -> {
        Thread thread = new Thread(work, "server-reply-timeouts");
        thread.setDaemon(true);
        return thread;
    });

    static { TIMER.setRemoveOnCancelPolicy(true); }

    final ServerCommandTracker commands = new ServerCommandTracker();
    final Channel<MetaService.PendingUserInfo, IcqGateway.UserInfo> profileReads = new Channel<>();
    final Channel<MetaService.Search, java.util.List<IcqGateway.SearchResult>> searches = new Channel<>();
    final Channel<IcqGateway.PendingXStatus, org.jimm.legacy.protocol.XtrazStatus.Response> extendedStatuses = new Channel<>();
    final Channel<String, Long> registrationReads = new Channel<>();
    final Channel<Integer, Integer> profileWrites = new Channel<>();
    final Channel<String, Integer> rosterWrites = new Channel<>();

    static final class Closed extends IOException {
        Closed() { super("Session closed before the server replied"); }
    }

    void close() {
        commands.close();
        rosterWrites.close();
        profileWrites.close();
        profileReads.close();
        registrationReads.close();
        searches.close();
        extendedStatuses.close();
    }

    static final class Channel<C, R> {
        private final Map<Long, Pending<C, R>> pending = new HashMap<>();
        private final Set<Long> used = new HashSet<>();
        private boolean closed;

        synchronized Pending<C, R> open(long reference, C context, long timeoutMs, String timeoutMessage)
                throws IOException {
            if (closed) throw new Closed();
            if (!used.add(reference)) throw new IOException("Request identifiers exhausted; reconnect to continue");
            var request = new Pending<>(this, reference, context);
            pending.put(reference, request);
            request.timer = TIMER.schedule(() -> request.fail(new SocketTimeoutException(timeoutMessage)),
                    timeoutMs, TimeUnit.MILLISECONDS);
            return request;
        }

        synchronized Pending<C, R> find(long id) { return pending.get(id); }

        synchronized boolean wasUsed(long id) { return used.contains(id); }

        synchronized Pending<C, R> matching(java.util.function.Predicate<C> condition) {
            for (var request : pending.values()) {
                if (condition.test(request.context())) return request;
            }
            return null;
        }

        synchronized boolean detach(Pending<C, R> request) {
            return pending.remove(request.reference, request);
        }

        void close() {
            ArrayList<Pending<C, R>> requests;
            synchronized (this) {
                closed = true;
                requests = new ArrayList<>(pending.values());
            }
            for (var request : requests) request.cancel();
        }
    }

    static final class Pending<C, R> {
        private final Channel<C, R> channel;
        private final long reference;
        private final C context;
        private final CompletableFuture<R> result = new CompletableFuture<>();
        private ScheduledFuture<?> timer;

        private Pending(Channel<C, R> channel, long reference, C context) {
            this.channel = channel;
            this.reference = reference;
            this.context = context;
        }

        C context() { return context; }

        boolean complete(R value) {
            if (!channel.detach(this)) return false;
            timer.cancel(false);
            return result.complete(value);
        }

        void fail(IOException error) {
            if (!channel.detach(this)) return;
            timer.cancel(false);
            result.completeExceptionally(error);
        }

        void cancel() { fail(new Closed()); }

        void onComplete(BiConsumer<R, Throwable> callback) { result.whenComplete(callback); }

        R await() throws IOException {
            try {
                return result.get();
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                fail(new IOException("Interrupted while waiting for the server", ex));
                throw new IOException("Interrupted while waiting for the server", ex);
            } catch (ExecutionException ex) {
                if (ex.getCause() instanceof IOException error) throw error;
                throw new IOException("Could not receive server reply", ex.getCause());
            }
        }
    }
}

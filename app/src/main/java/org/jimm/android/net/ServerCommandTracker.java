package org.jimm.android.net;

import java.io.IOException;
import java.util.function.Consumer;

final class ServerCommandTracker {
    record Ticket(int family, long reference, long responseReference, Integer expectedStatus,
                  Consumer<IcqGateway.CommandResult> callback) { }

    private final SessionReplies.Channel<Ticket, IcqGateway.CommandResult> pending = new SessionReplies.Channel<>();

    SessionReplies.Pending<Ticket, IcqGateway.CommandResult> register(Ticket ticket) throws IOException {
        var request = pending.open(ticket.reference(), ticket, 4_000, "Server command timed out");
        request.onComplete((result, error) -> {
            synchronized (ticket) {
                ticket.callback().accept(error == null ? result : IcqGateway.CommandResult.UNCONFIRMED);
            }
        });
        return request;
    }

    void sent(Ticket ticket) {
        synchronized (ticket) {
            if (pending.find(ticket.reference()) != null) {
                ticket.callback().accept(IcqGateway.CommandResult.SENT);
            }
        }
    }

    boolean reject(int family, long reference) {
        var request = pending.find(reference);
        if (request == null && family == 1 && reference != 0) {
            request = pending.matching(ticket -> ticket.family() == family && ticket.responseReference() == reference);
        }
        return request != null && request.context().family() == family
                && request.complete(IcqGateway.CommandResult.REJECTED);
    }

    boolean rosterAck(long reference, boolean success) {
        var request = pending.find(reference);
        return request != null && request.context().family() == 0x13 && request.complete(
                success ? IcqGateway.CommandResult.CONFIRMED : IcqGateway.CommandResult.REJECTED);
    }

    void observeStatus(long reference, int status) {
        var request = pending.matching(ticket -> ticket.family() == 1
                && ticket.responseReference() == reference && ticket.expectedStatus() != null
                && ticket.expectedStatus() == status);
        if (request != null) request.complete(IcqGateway.CommandResult.CONFIRMED);
    }

    void close() { pending.close(); }
}

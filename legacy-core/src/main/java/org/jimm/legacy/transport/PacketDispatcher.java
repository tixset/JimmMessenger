package org.jimm.legacy.transport;

import org.jimm.legacy.protocol.DisconnectPacket;
import org.jimm.legacy.protocol.FromIcqSrvPacket;
import org.jimm.legacy.protocol.Packet;
import org.jimm.legacy.protocol.ProtocolException;
import org.jimm.legacy.protocol.SnacPacket;
import org.jimm.legacy.protocol.ToIcqSrvPacket;

import java.util.ArrayList;
import java.util.List;

public class PacketDispatcher {
    public interface PacketHandler {
        void handlePacket(Packet packet) throws ProtocolException;
    }

    public interface FromIcqSrvHandler {
        void handleFromIcqSrv(FromIcqSrvPacket packet) throws ProtocolException;
    }

    public interface DisconnectHandler {
        void handleDisconnect(DisconnectPacket packet) throws ProtocolException;
    }

    public interface SnacHandler {
        void handleSnac(SnacPacket packet) throws ProtocolException;
    }

    private final List<PacketHandler> handlers = new ArrayList<>();
    private FromIcqSrvHandler fromIcqSrvHandler;
    private DisconnectHandler disconnectHandler;
    private SnacHandler snacHandler;

    public void registerHandler(PacketHandler handler) {
        handlers.add(handler);
    }

    public void setFromIcqSrvHandler(FromIcqSrvHandler handler) {
        this.fromIcqSrvHandler = handler;
    }

    public void setDisconnectHandler(DisconnectHandler handler) {
        this.disconnectHandler = handler;
    }

    public void setSnacHandler(SnacHandler handler) {
        this.snacHandler = handler;
    }

    public void dispatch(Packet packet) throws ProtocolException {
        if (packet instanceof FromIcqSrvPacket) {
            if (fromIcqSrvHandler != null) {
                fromIcqSrvHandler.handleFromIcqSrv((FromIcqSrvPacket) packet);
            }
        } else if (packet instanceof DisconnectPacket) {
            if (disconnectHandler != null) {
                disconnectHandler.handleDisconnect((DisconnectPacket) packet);
            }
        } else if (packet instanceof SnacPacket) {
            if (snacHandler != null) {
                snacHandler.handleSnac((SnacPacket) packet);
            }
        }

        for (PacketHandler handler : handlers) {
            handler.handlePacket(packet);
        }
    }
}

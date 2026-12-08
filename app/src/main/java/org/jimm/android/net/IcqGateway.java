package org.jimm.android.net;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;

import androidx.preference.PreferenceManager;

import org.jimm.android.R;
import org.jimm.android.ChatNotifications;
import org.jimm.android.FileOfferReceiver;
import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.ChatMessage;
import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;
import org.jimm.android.state.ConnectionState;
import org.jimm.android.ui.EventSounds;
import org.jimm.legacy.protocol.FromIcqSrvPacket;
import org.jimm.legacy.protocol.IcbmText;
import org.jimm.legacy.protocol.TypingNotification;
import org.jimm.legacy.protocol.RelayText;
import org.jimm.legacy.protocol.IcqPresence;
import org.jimm.legacy.protocol.XtrazStatus;
import org.jimm.legacy.protocol.IcqProfileFields.Field;
import org.jimm.legacy.protocol.ProtocolException;
import org.jimm.legacy.protocol.OscarClient;
import org.jimm.legacy.protocol.SsiPrivacy;
import org.jimm.legacy.protocol.QipXStatus;
import org.jimm.legacy.protocol.SnacPacket;
import org.jimm.legacy.protocol.SsiAuthorization;
import org.jimm.legacy.protocol.ToIcqSrvPacket;
import org.jimm.legacy.transport.FlapSocketTransport;
import org.jimm.legacy.transport.ProxyTunnel;
import org.jimm.legacy.transport.LegacyIcqSession;
import org.jimm.legacy.transport.MainSession;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;

import static org.jimm.android.net.OscarBytes.hexWord;
import static org.jimm.android.net.OscarBytes.hex;
import static org.jimm.android.net.OscarBytes.getByte;
import static org.jimm.android.net.OscarBytes.copyBytes;
import static org.jimm.android.net.OscarBytes.getWord;
import static org.jimm.android.net.OscarBytes.getWordLE;
import static org.jimm.android.net.OscarBytes.getDword;
import static org.jimm.android.net.OscarBytes.getDwordLE;
import static org.jimm.android.net.OscarBytes.writeWord;
import static org.jimm.android.net.OscarBytes.writeDword;
import static org.jimm.android.net.OscarBytes.writeTlv;

public final class IcqGateway {
    private static final byte[] CLI_SETICBM_DATA = new byte[] {
            0x00, 0x01, 0x00, 0x00, 0x00, 0x0B, 0x1F, 0x40,
            0x03, (byte) 0xE7, 0x03, (byte) 0xE7, 0x00, 0x00, 0x00, 0x00
    };
    private static final byte[] CLI_READY_DATA = hex(
            "00,22,00,01,01,10,16,4f," +
            "00,01,00,04,01,10,16,4f," +
            "00,13,00,04,01,10,16,4f," +
            "00,02,00,01,01,10,16,4f," +
            "00,03,00,01,01,10,16,4f," +
            "00,15,00,01,01,10,16,4f," +
            "00,04,00,01,01,10,16,4f," +
            "00,06,00,01,01,10,16,4f," +
            "00,09,00,01,01,10,16,4f," +
            "00,0a,00,01,01,10,16,4f," +
            "00,0b,00,01,01,10,16,4f"
    );
    private static final byte[] CAP_AIM_SERVERRELAY = hex("09,46,13,49,4C,7F,11,D1,82,22,44,45,53,54,00,00");
    private static final byte[] CAP_AIM_ISICQ = hex("09,46,13,44,4C,7F,11,D1,82,22,44,45,53,54,00,00");
    private static final byte[] CAP_ICHAT = hex("09,46,00,00,4C,7F,11,D1,82,22,44,45,53,54,00,00");
    private static final byte[] CAP_XTRAZ = hex("3B,60,B3,EF,D8,2A,6C,45,A4,E0,9C,5A,5E,67,E8,65");
    private static final byte[] CAP_UTF8 = hex("09,46,13,4E,4C,7F,11,D1,82,22,44,45,53,54,00,00");
    private static final byte[] CAP_VERSION = OscarClient.androidCapability();
    private static final String FILE_OFFER_CHANNEL_ID = "file_offers";


    /** Pending file offers waiting for user accept/reject (keyed by offer ID). */
    private static final Map<String, PendingFileOffer> pendingOffers = new ConcurrentHashMap<>();

    /**
     * UI delegate that receives file offer events when the app is in the foreground.
     * Register in Activity.onResume(), unregister in Activity.onPause().
     */
    public interface FileOfferDelegate {
        void onFileOffer(PendingFileOffer offer);
    }

    private static volatile FileOfferDelegate fileOfferDelegate;

    public static void registerFileOfferDelegate(FileOfferDelegate delegate) {
        fileOfferDelegate = delegate;
    }

    public static void unregisterFileOfferDelegate(FileOfferDelegate delegate) {
        if (fileOfferDelegate == delegate) {
            fileOfferDelegate = null;
        }
    }

    public PendingFileOffer fileOffer(String id) { return id == null ? null : pendingOffers.get(id); }

    public void startReceiving(PendingFileOffer offer) {
        if (pendingOffers.get(offer.getId()) != offer) return;
        if (!org.jimm.android.FilePreferences.receivesFiles(appContext)) {
            offer.reject();
            return;
        }
        if (!offer.accept()) return;
        FileTransfers.receiving(offer);
        showFileOfferNotification(offer, true);
        if (pendingOffers.get(offer.getId()) != offer) {
            NotificationManager manager = appContext.getSystemService(NotificationManager.class);
            if (manager != null) manager.cancel(offer.getId(), 1);
        }
    }

    public static void rejectFileOffer(String offerId) {
        PendingFileOffer offer = pendingOffers.get(offerId);
        if (offer != null) offer.reject();
    }

    public static void cancelFileOffer(String offerId) {
        PendingFileOffer offer = pendingOffers.get(offerId);
        if (offer != null) offer.cancel();
    }

    public static void clearMessageNotification(Context context, String uin) {
        MessageNotifications.clear(context, uin);
    }

    public static void clearMessageNotifications(Context context, String account) {
        MessageNotifications.clearAccount(context, account);
    }

    private static IcqGateway instance;

    public interface SearchCallback {
        void onComplete(List<SearchResult> results, String error);
    }

    /** Notified (on network thread) when a new incoming message arrives. */
    public interface IncomingMessageDelegate {
        void onNewMessage(String fromUin);
    }

    /** Notified (on network thread) when a contact's status changes. */
    public interface ContactStatusDelegate {
        void onStatusChanged(String uin);
    }

    /** Called when the main session is lost due to a network error (not intentional stop). */
    private static volatile String lastDisconnectReason = "";

    public static String lastDisconnectReason() { return lastDisconnectReason; }

    public interface NetworkDisconnectDelegate {
        void onNetworkDisconnect(String reason);
    }

    private static volatile IncomingMessageDelegate incomingMessageDelegate;
    private static volatile ContactStatusDelegate contactStatusDelegate;
        private static final CopyOnWriteArrayList<NetworkDisconnectDelegate> networkDisconnectDelegates =
            new CopyOnWriteArrayList<>();

    public static void setIncomingMessageDelegate(IncomingMessageDelegate d) {
        incomingMessageDelegate = d;
    }

    public static void setContactStatusDelegate(ContactStatusDelegate d) {
        contactStatusDelegate = d;
    }

    /** Returns current delegate without changing it. Used by IcqConnectionService to refresh UI after reconnect. */
    public static ContactStatusDelegate peekContactStatusDelegate() {
        return contactStatusDelegate;
    }

    /**
     * Legacy single-delegate setter kept for compatibility.
     * New code should prefer register/unregister methods.
     */
    public static void setNetworkDisconnectDelegate(NetworkDisconnectDelegate d) {
        networkDisconnectDelegates.clear();
        if (d != null) {
            networkDisconnectDelegates.add(d);
        }
    }

    public static void registerNetworkDisconnectDelegate(NetworkDisconnectDelegate d) {
        if (d != null) {
            networkDisconnectDelegates.addIfAbsent(d);
        }
    }

    public static void unregisterNetworkDisconnectDelegate(NetworkDisconnectDelegate d) {
        if (d != null) {
            networkDisconnectDelegates.remove(d);
        }
    }

    public interface UserInfoCallback {
        void onComplete(UserInfo result, String error);
    }

    public interface SaveProfileCallback {
        void onComplete(Set<Field> saved, String error);
    }

    public static final class UserInfo {
        private final String uin;
        final Map<Field, String> fields = new EnumMap<>(Field.class);

        public UserInfo(String uin) {
            this.uin = uin == null ? "" : uin;
        }

        public String getUin() { return uin; }

        UserInfo copy() {
            var copy = new UserInfo(uin);
            copy.fields.putAll(fields);
            return copy;
        }

        public String get(Field field) {
            return fields.getOrDefault(field, "");
        }

        public void set(Field field, String value) {
            fields.put(field, value == null ? "" : value);
        }

        public String getNick() { return get(Field.NICK); }
        public String getFirstName() { return get(Field.FIRST_NAME); }
        public String getLastName() { return get(Field.LAST_NAME); }
        public String getEmail() { return get(Field.EMAIL); }
        public String getCity() { return get(Field.HOME_CITY); }
        public String getState() { return get(Field.HOME_STATE); }
        public String getHomePhone() { return get(Field.HOME_PHONE); }
        public String getWorkPhone() { return get(Field.WORK_PHONE); }
        public String getCellPhone() { return get(Field.MOBILE); }
        public String getHomePage() { return get(Field.HOME_PAGE); }
        public String getAge() { return get(Field.AGE); }
        public String getGender() { return get(Field.GENDER); }
        public String getBirthday() { return get(Field.BIRTHDAY); }

        public void setNick(String value) { set(Field.NICK, value); }
        public void setFirstName(String value) { set(Field.FIRST_NAME, value); }
        public void setLastName(String value) { set(Field.LAST_NAME, value); }
        public void setEmail(String value) { set(Field.EMAIL, value); }
        public void setCity(String value) { set(Field.HOME_CITY, value); }
        public void setState(String value) { set(Field.HOME_STATE, value); }
        public void setHomePhone(String value) { set(Field.HOME_PHONE, value); }
        public void setWorkPhone(String value) { set(Field.WORK_PHONE, value); }
        public void setCellPhone(String value) { set(Field.MOBILE, value); }
        public void setHomePage(String value) { set(Field.HOME_PAGE, value); }
        public void setAge(String value) { set(Field.AGE, value); }
        public void setGender(String value) { set(Field.GENDER, value); }
        public void setBirthday(String value) { set(Field.BIRTHDAY, value); }
    }


    public static final class SearchResult {
        private final String uin;
        private final String nick;
        private final String name;
        private final String email;
        private final boolean requiresAuthorization;
        private final String status;

        public SearchResult(String uin, String nick, String name, String email, boolean requiresAuthorization, String status) {
            this.uin = uin;
            this.nick = nick;
            this.name = name;
            this.email = email;
            this.requiresAuthorization = requiresAuthorization;
            this.status = status;
        }

        public String getUin() {
            return uin;
        }

        public String getNick() {
            return nick;
        }

        public String getName() {
            return name;
        }

        public String getEmail() {
            return email;
        }

        public boolean isRequiresAuthorization() {
            return requiresAuthorization;
        }

        public String getStatus() {
            return status;
        }
    }

    private final Context appContext;
    private volatile MainSession mainSession;
    private volatile long mainSessionAttempt;
    private String selfUin = "";
    private final TypingPresence typingPresence;

    public boolean typingPresenceActive(String peer) { return typingPresence.isTyping(peer); }
    private String privacySessionHost = "";
    private final Random random = new Random();
    private volatile SessionReplies sessionReplies = new SessionReplies();
    private final Handler userInfoTimeout = new Handler(Looper.getMainLooper());
    record PendingXStatus(String uin, String status, int sequence, Runnable onUpdated) {}
    private final BosStartup startup = new BosStartup();
    private final Set<String> privacyDefaultsAttempted = new HashSet<>();
    private boolean presenceRegistered;
    private static final long ROSTER_SYNC_TIMEOUT_MS = 20_000L;
    private static final long PRESENCE_SYNC_TIMEOUT_MS = 10_000L;
    private boolean statusTextPublished;
    private final FileTransferCoordinator fileTransfers;

    public enum CommandResult {
        SENT(R.string.command_sent), CONFIRMED(R.string.command_confirmed),
        REJECTED(R.string.command_rejected), UNCONFIRMED(R.string.command_unconfirmed),
        FAILED(R.string.command_failed);

        private final int label;
        CommandResult(int label) { this.label = label; }

        public String text(Context context) { return context.getString(label); }
    }


    private final ContactPresence presence;
    private final OutgoingMessages messages;
    private final MetaService meta;
    private final SsiRoster roster;
    private final SsiAuthorizationManager authorization;

    private IcqGateway(Context context) {
        this.appContext = context.getApplicationContext();
        typingPresence = new TypingPresence(peer -> {
            ContactStatusDelegate listener = contactStatusDelegate;
            if (listener != null) listener.onStatusChanged(peer);
            if (!typingPresenceActive(peer)) MessageNotifications.clearTyping(appContext, peer);
            else if (!ChatNotifications.isMuted(appContext, peer)) {
                EventSounds.typing(appContext);
                MessageNotifications.showTyping(appContext, selfUin, peer);
            }
        });
        presence = new ContactPresence(appContext, (uin, supported) -> {
            if (supported) relayPeers.add(uin);
            else relayPeers.remove(uin);
        }, uin -> {
            ContactStatusDelegate delegate = contactStatusDelegate;
            if (delegate != null) delegate.onStatusChanged(uin);
        });
        meta = new MetaService(appContext, startup::markStartupReady, uin -> {
            ContactStatusDelegate delegate = contactStatusDelegate;
            if (delegate != null) delegate.onStatusChanged(uin);
        });
        messages = new OutgoingMessages(appContext, userInfoTimeout, relayPeers, new OutgoingMessages.Transport() {
            @Override public boolean connected() { return isConnected(); }
            @Override public long nextReference() { return nextMessageReference++ & 0xFFFFFFFFL; }
            @Override public void send(long reference, byte[] payload) throws IOException {
                sendSnac(0x0004, 0x0006, reference, payload);
            }
        }, peer -> {
            IncomingMessageDelegate delegate = incomingMessageDelegate;
            if (delegate != null) delegate.onNewMessage(peer);
        });
        roster = new SsiRoster(appContext, startup, new SsiRoster.Transport() {
            @Override public void ensureConnected() throws IOException { IcqGateway.this.ensureConnected(); }
            @Override public void send(int family, int command, long reference, byte[] payload) throws IOException {
                sendSnac(family, command, reference, payload);
            }
            @Override public SessionReplies replies() { return sessionReplies; }
            @Override public boolean presenceRegistered() { return presenceRegistered; }
            @Override public void requestAuthorization(String uin, String reason) throws IOException {
                IcqGateway.this.requestAuthorization(uin, reason);
            }
        });
        authorization = new SsiAuthorizationManager(appContext, (command, payload) -> {
            ensureConnected();
            sendSnac(SsiAuthorization.FAMILY, command, payload);
        }, new SsiAuthorizationManager.Events() {
            @Override public void granted(String uin) {
                roster.authorizationGranted(uin);
                Contact contact = AppState.get(appContext).findContact(uin);
                if (contact != null && contact.getServerItemId() > 0) roster.subscribeContact(uin);
            }

            @Override public void received(String account, String uin, String message, long timestamp) {
                MessageNotifications.show(appContext, account, uin, message, timestamp);
                IncomingMessageDelegate delegate = incomingMessageDelegate;
                if (delegate != null) delegate.onNewMessage(uin);
            }
        });
        fileTransfers = new FileTransferCoordinator(appContext, new FileTransferCoordinator.SessionAccess() {
            @Override public FileTransferCoordinator.SessionEndpoint endpoint(long attempt) throws IOException {
                return fileSessionEndpoint(attempt);
            }

            @Override public long nextReference(long attempt) throws IOException {
                return nextFileReference(attempt);
            }

            @Override public void send(long attempt, long reference, byte[] payload) throws IOException {
                sendFilePacket(attempt, reference, payload);
            }
        }, new FileTransferCoordinator.OfferEvents() {
            @Override public void publish(String account, PendingFileOffer offer) { publishFileOffer(account, offer); }
            @Override public void received(long attempt, String peer, String name, int size) {
                recordIncomingFile(attempt, peer, name, size);
            }
            @Override public void finished(PendingFileOffer offer) { finishFileOffer(offer); }
        });
    }

    public static synchronized IcqGateway get(Context context) {
        if (instance == null) {
            instance = new IcqGateway(context);
        }
        return instance;
    }

    public synchronized boolean isConnected() {
        return mainSession != null && mainSession.isConnected();
    }

    public void startMainSession(LegacyIcqSession.AuthCookie authCookie, String uin, int timeoutMs)
            throws IOException, ProtocolException {
        startMainSession(authCookie, uin, timeoutMs, ProxyTunnel.DIRECT);
    }

    public synchronized void startMainSession(LegacyIcqSession.AuthCookie authCookie, String uin, int timeoutMs,
                                              ProxyTunnel proxy) throws IOException, ProtocolException {
        startMainSession(authCookie, uin, timeoutMs, proxy, ConnectionState.begin());
    }

    public synchronized void startMainSession(LegacyIcqSession.AuthCookie authCookie, String uin, int timeoutMs,
                                              ProxyTunnel proxy, long attempt) throws IOException, ProtocolException {
        if (!ConnectionState.transition(attempt, ConnectionState.Phase.OPENING_SESSION)) {
            throw new IOException("Connection attempt was superseded");
        }
        String activeUin = androidx.preference.PreferenceManager.getDefaultSharedPreferences(appContext)
                .getString("acc_uin", "").trim();
        if (!activeUin.equals(uin)) {
            throw new IOException("Active account changed during login");
        }
        openMainSession(authCookie, uin, timeoutMs, proxy, attempt);
    }

    private synchronized void openMainSession(LegacyIcqSession.AuthCookie authCookie, String uin, int timeoutMs,
                                              ProxyTunnel proxy, long attempt) throws IOException, ProtocolException {
        closeMainSession();

        HostPort hp = parseHostPort(authCookie.getServer());
        privacySessionHost = authCookie.getServer();
        ConnectionState.openingBos(attempt, privacySessionHost);
        selfUin = uin == null ? "" : uin;

        MainSession connecting = new MainSession(new LegacyIcqSession(new FlapSocketTransport(proxy)));
        mainSessionAttempt = attempt;
        sessionReplies = new SessionReplies();
        mainSession = connecting;
        resetStartupState();
        ConnectionState.contactSync(attempt, ConnectionState.ContactSync.LOADING);
        installStartupHandlers();
        long deadline = android.os.SystemClock.elapsedRealtime() + timeoutMs;
        var completion = new java.util.concurrent.atomic.AtomicInteger();
        Runnable stopOnTimeout = () -> {
            if (!completion.compareAndSet(0, 2)) return;
            synchronized (startup) { startup.notifyAll(); }
            new Thread(() -> {
                try {
                    connecting.getSession().close();
                } catch (IOException ex) {
                    AppLogger.logWarn("NET", "Could not close timed-out BOS transport", ex);
                }
            }, "bos-timeout").start();
        };
        userInfoTimeout.postDelayed(stopOnTimeout, timeoutMs);
        try {
            if (!ConnectionState.isCurrent(attempt)) throw new IOException("Connection attempt was superseded");
            connecting.connectWithCookie(hp.host, hp.port, timeoutMs, authCookie.getCookie());
            fileTransfers.startLegacyReceiver(selfUin, attempt);
            sendInitialSnacs();
            startup.awaitStartupReady(deadline, attempt);
            installMainHandlers();
            if (android.os.SystemClock.elapsedRealtime() >= deadline || !completion.compareAndSet(0, 1)) {
                throw new java.net.SocketTimeoutException("Opening the BOS session timed out");
            }
            if (!ConnectionState.isCurrent(attempt)) throw new IOException("Connection attempt was superseded");
            if (!connecting.isConnected()) throw new IOException("Main session disconnected during startup");
            activateRosterIfReady();
        } catch (IOException | ProtocolException | RuntimeException ex) {
            Throwable failure = ex;
            if (completion.get() == 2 || ex instanceof java.net.SocketTimeoutException) {
                var timeout = new java.net.SocketTimeoutException("Opening the BOS session timed out");
                timeout.initCause(ex);
                failure = timeout;
                ConnectionState.reportTimeout(attempt, ConnectionState.TimeoutStage.BOS, timeout);
            }
            sessionReplies.close();
            mainSession = null;
            fileTransfers.sessionClosed(selfUin);
            try {
                connecting.disconnect();
            } catch (IOException closeError) {
                failure.addSuppressed(closeError);
            }
            if (failure instanceof IOException error) throw error;
            throw ex;
        } finally {
            completion.compareAndSet(0, 1);
            userInfoTimeout.removeCallbacks(stopOnTimeout);
        }

        AppState st = AppState.get(appContext);
        lastDisconnectReason = "";
        st.setConnected(true);
        st.setServer(authCookie.getServer());
        st.setCurrentUin(selfUin);
        st.save(appContext);
        if (!ConnectionState.transition(attempt, ConnectionState.Phase.CONNECTED)) {
            closeMainSession();
            throw new IOException("Connection attempt was superseded");
        }
        userInfoTimeout.postDelayed(() -> {
            if (ConnectionState.expireContactSync(attempt, ConnectionState.ContactSync.LOADING,
                    ConnectionState.ContactSync.ROSTER_TIMEOUT)) {
                new Thread(() -> subscribeCachedContacts(connecting, attempt), "cached-contact-presence").start();
            }
        }, ROSTER_SYNC_TIMEOUT_MS);
        AppLogger.log("NET", "Main session connected: " + authCookie.getServer());
    }

    public void cancelOpeningSession(long attempt) {
        MainSession opening = mainSession;
        if (opening == null || mainSessionAttempt != attempt || ConnectionState.isCurrent(attempt)) return;
        synchronized (startup) { startup.notifyAll(); }
        new Thread(() -> {
            try {
                opening.getSession().close();
            } catch (IOException ex) {
                AppLogger.logWarn("NET", "Could not close cancelled session", ex);
            }
        }, "cancel-main-session").start();
    }

    public void stopMainSession() {
        long stopped = ConnectionState.invalidateCurrent();
        stopMainSession(stopped);
    }

    public void stopMainSession(long attempt) {
        SessionReplies replies = sessionReplies;
        if (ConnectionState.isCurrent(attempt)) replies.close();
        synchronized (this) {
            if (ConnectionState.isCurrent(attempt)) closeMainSession();
        }
    }

    private void closeMainSession() {
        lastDisconnectReason = "";
        if (mainSession == null) {
            return;
        }
        try {
            mainSession.disconnect();
        } catch (IOException ignored) {
            AppLogger.logWarn("NET", "Failed to disconnect main session cleanly", ignored);
        }
        mainSession = null;
        typingPresence.reset();
        fileTransfers.sessionClosed(selfUin);
        messages.abandonOutgoing();
        relayPeers.clear();

        AppState st = AppState.get(appContext);
        for (Contact c : st.getContacts()) {
            c.setStatus("Offline");
        }
        st.setConnected(false);
        st.save(appContext);
        sessionReplies.close();
        AppLogger.log("NET", "Main session stopped");
        ContactStatusDelegate cd = contactStatusDelegate;
        if (cd != null) {
            cd.onStatusChanged("");
        }
    }

    private void installStartupHandlers() {
        MainSession owner = mainSession;
        SessionReplies replies = sessionReplies;
        long attempt = mainSessionAttempt;
        owner.getDispatcher().setSnacHandler(packet -> {
            if (mainSession != owner) return;
            AppLogger.log("STARTUP", "<- family=" + hexWord(packet.getFamily()) + " cmd=" + hexWord(packet.getCommand()) + " len=" + (packet.getData() == null ? 0 : packet.getData().length));
            readAdvertisedServices(attempt, packet);
            handleStartupSnac(packet);
        });
        owner.getDispatcher().setFromIcqSrvHandler(packet -> {
            if (mainSession != owner) return;
            AppLogger.log("STARTUP", "<- icqsrv subcmd=" + hexWord(packet.getSubcommand()) + " len=" + (packet.getData() == null ? 0 : packet.getData().length));
            if (packet.getSubcommand() == FromIcqSrvPacket.SRV_META_SUBCMD) meta.receive(replies, packet);
        });
        owner.getDispatcher().setDisconnectHandler(packet -> {
            if (mainSession != owner) return;
            AppLogger.log("NET", "Disconnect packet received during startup");
            startup.failStartup("Main session disconnected during startup");
        });
    }

    private static void readAdvertisedServices(long attempt, SnacPacket packet) {
        int command = packet.getCommand();
        if (packet.getFamily() == 1 && (command == 3 || command == 0x18)) {
            ConnectionState.serverServices(attempt, packet.getData(), command == 0x18);
        }
    }

    private void handleStartupSnac(SnacPacket packet) {
        if (packet == null) {
            return;
        }
        int family = packet.getFamily();
        int command = packet.getCommand();
        if (family == SsiAuthorization.FAMILY && SsiAuthorization.isEvent(command)) {
            queueAuthorization(command, packet.getData());
            return;
        }
        if (family == 0x0013 && (command == 0x0006 || command == 0x000F)) {
            handleRosterResponse(packet);
            return;
        }
        if (family == 0x0004 && command == 0x0007) {
            handleIncomingMessage(packet.getData());
            return;
        }
        if (family == 0x0003 && command == 0x000B) {
            presence.handleUserOnline(packet.getData());
            return;
        }
        if (family == 0x0003 && command == 0x000C) {
            presence.handleUserOffline(packet.getData());
            return;
        }
        if (family == 0x000B && command == 0x0001) {
            AppLogger.log("STARTUP", "Startup handshake complete on BOS service ready SNAC");
            startup.markStartupReady();
        }
    }

    private void installMainHandlers() {
        MainSession session = mainSession;
        SessionReplies replies = sessionReplies;
        long attempt = mainSessionAttempt;
        session.getDispatcher().setSnacHandler(packet -> {
            if (mainSession == session) {
                readAdvertisedServices(attempt, packet);
                handleSnac(replies, packet);
            }
        });
        session.getDispatcher().setFromIcqSrvHandler(packet -> {
            if (mainSession == session) handleFromIcqSrv(replies, packet);
        });
        session.getDispatcher().setDisconnectHandler(packet -> {
            replies.close();
            new Thread(() -> onMainSessionDisconnected(session, packet.getDescription()), "icq-disconnect").start();
        });
    }

    private synchronized void onMainSessionDisconnected(MainSession session, String reason) {
        if (mainSession != session) {
            return;
        }
        mainSession = null;
        typingPresence.reset();
        fileTransfers.sessionClosed(selfUin);
        messages.abandonOutgoing();
        relayPeers.clear();
        try {
            session.disconnect();
        } catch (IOException ex) {
            AppLogger.logWarn("NET", "Could not close the lost connection", ex);
        }
        AppState st = AppState.get(appContext);
        AppLogger.log("NET", "Main session lost");
        for (Contact contact : st.getContacts()) {
            contact.setStatus("Offline");
        }
        st.setConnected(false);
        st.save(appContext);
        sessionReplies.close();
        ContactStatusDelegate contactDelegate = contactStatusDelegate;
        if (contactDelegate != null) {
            contactDelegate.onStatusChanged("");
        }
        if (!ConnectionState.invalidate(mainSessionAttempt)) return;
        lastDisconnectReason = reason == null || reason.trim().isEmpty() ? "Server closed the connection" : reason;
        for (NetworkDisconnectDelegate delegate : networkDisconnectDelegates) {
            try {
                delegate.onNetworkDisconnect(lastDisconnectReason);
            } catch (RuntimeException ex) {
                AppLogger.logWarn("NET", "Disconnect delegate failed", ex);
            }
        }
    }

    public void onDefaultNetworkChanged(long generation) {
        MainSession session = mainSession;
        SessionReplies replies = sessionReplies;
        if (session == null || session != mainSession || replies != sessionReplies
                || mainSessionAttempt != generation || !ConnectionState.isCurrent(generation)) return;
        replies.close();
        onMainSessionDisconnected(session, "Network changed or was lost");
    }

    private record PeerReceipt(long cookie, int sequence) {}
    private final Set<String> relayPeers = ConcurrentHashMap.newKeySet();
    private final java.util.concurrent.ExecutorService incomingEvents =
            java.util.concurrent.Executors.newSingleThreadExecutor(work -> new Thread(work, "icq-incoming-events"));
    private long nextMessageReference = 0x20000;

    public synchronized ChatMessage sendTextMessage(String toUin, String text, String expectedAccount)
            throws IOException {
        ChatMessage message = messages.sendTextMessage(toUin, text, expectedAccount);
        String scope = AppState.get(appContext).historyScope();
        long attempt = mainSessionAttempt;
        userInfoTimeout.postDelayed(() -> new Thread(
                () -> submitQueuedMessage(scope, attempt, expectedAccount, message),
                "submit-chat-message").start(), 5000);
        return message;
    }

    private synchronized void submitQueuedMessage(String scope, long attempt, String account, ChatMessage message) {
        AppState state = AppState.get(appContext);
        boolean sameScope = scope.equals(state.historyScope());
        if (sameScope && state.currentDelivery(message.getId()) != ChatMessage.Delivery.QUEUED) return;
        try {
            messages.submitQueued(scope, message, sameScope && attempt == mainSessionAttempt
                    && account.equals(selfUin));
            if (message.getDelivery() == ChatMessage.Delivery.WAITING) allowSender(account, message.getContactUin());
        } catch (IOException ex) {
            state.updateDelivery(scope, message, ChatMessage.Delivery.FAILED);
            AppLogger.logWarn("MSG", "Could not submit queued message", ex);
        }
    }

    public synchronized boolean cancelQueuedMessage(String scope, ChatMessage message) {
        AppState state = AppState.get(appContext);
        if (!scope.equals(state.historyScope())
                || state.currentDelivery(message.getId()) != ChatMessage.Delivery.QUEUED) return false;
        messages.cancelQueued(scope, message);
        return true;
    }

    public synchronized void retryTextMessage(ChatMessage message, String expectedAccount) throws IOException {
        messages.retryTextMessage(message, expectedAccount);
        if (message.getDelivery() == ChatMessage.Delivery.WAITING) allowSender(expectedAccount, message.getContactUin());
    }

    private synchronized FileTransferCoordinator.SessionEndpoint fileSessionEndpoint(long attempt) throws IOException {
        checkFileSession(attempt);
        return new FileTransferCoordinator.SessionEndpoint(selfUin, mainSession.getSession().getLocalAddress());
    }

    private synchronized long nextFileReference(long attempt) throws IOException {
        checkFileSession(attempt);
        return nextMessageReference++ & 0xFFFFFFFFL;
    }

    private synchronized void sendFilePacket(long attempt, long reference, byte[] payload) throws IOException {
        checkFileSession(attempt);
        sendSnac(0x0004, 0x0006, reference, payload);
    }

    private void checkFileSession(long attempt) throws IOException {
        if (mainSessionAttempt != attempt || !ConnectionState.isCurrent(attempt)) {
            throw new IOException("The connection changed before the transfer could start");
        }
        ensureConnected();
    }

    public void sendDirectFile(Contact contact, android.net.Uri uri, FileTransferTask task, long attempt) throws IOException {
        fileTransfers.send(contact, uri, task, attempt);
    }

    public synchronized void searchUsers(String query, SearchCallback callback) throws IOException {
        ensureConnected();
        meta.search(metaSession(), query, callback);
    }

    public record SearchFilters(int gender, int minimumAge, int maximumAge, int marital) {
        public boolean isEmpty() {
            return gender == 0 && minimumAge == 0 && maximumAge == 0 && marital == 0;
        }
    }

    public synchronized void searchUsers(String query, SearchFilters filters, SearchCallback callback) throws IOException {
        ensureConnected();
        meta.search(metaSession(), query, filters, callback);
    }

    public synchronized void requestUserInfo(String uin, UserInfoCallback callback) throws IOException {
        ensureConnected();
        meta.requestUserInfo(metaSession(), uin, callback);
    }

    public synchronized void requestOwnProfile(UserInfoCallback callback) throws IOException {
        ensureConnected();
        meta.requestOwnProfile(metaSession(), callback);
    }

    public synchronized void saveOwnProfile(UserInfo profile, boolean publishEmail, SaveProfileCallback callback)
            throws IOException {
        ensureConnected();
        meta.saveOwnProfile(metaSession(), profile, publishEmail, callback);
    }

    public static String cachedOwnNickname(Context context, String uin) {
        return MetaService.cachedOwnNickname(context, uin);
    }

    private MetaService.Session metaSession() {
        return new MetaService.Session(mainSession, sessionReplies, mainSessionAttempt, selfUin);
    }

    public record PendingAuthorization(String uin, String reason, String token) {}
    public record AuthorizationDecision(String uin, boolean granted, long timestamp, String requestReason, String responseReason) {}

    public synchronized void requestAuthorization(String uin, String reason) throws IOException {
        ensureConnected();
        authorization.request(selfUin, uin, reason);
    }

    public synchronized void grantFutureAuthorization(String uin, String reason) throws IOException {
        authorization.grant(uin, reason);
        authorization.recordGrant(selfUin, uin, true);
    }

    public static final String REQUEST_AUTH_ON_ADD = "request_auth_on_add";
    public static final String ADD_CONTACT_ON_ACCEPT = "add_contact_on_accept";

    public record AuthorizationResponse(boolean autoAdd, IOException addError) { }

    public synchronized AuthorizationResponse respondToAuthorization(String account, String uin, String token,
                                                           boolean granted, String reason) throws IOException {
        if (!account.equals(selfUin)) throw new IOException("Active account has changed");
        authorization.respond(selfUin, uin, token, granted, reason);
        boolean autoAdd = granted && PreferenceManager.getDefaultSharedPreferences(appContext)
                .getBoolean(ADD_CONTACT_ON_ACCEPT, true);
        if (autoAdd) {
            try {
                addConversationContact(account, uin);
            } catch (IOException ex) {
                AppLogger.logWarn("ROSTER", "Authorization accepted, but contact could not be added", ex);
                return new AuthorizationResponse(true, ex);
            }
        }
        return new AuthorizationResponse(autoAdd, null);
    }

    public static final String QUIET_AUTHORIZATION_REQUESTS = "quiet_authorization_requests";

    public static boolean quietAuthorizationRequests(Context context) {
        return PreferenceManager.getDefaultSharedPreferences(context)
                .getBoolean(QUIET_AUTHORIZATION_REQUESTS, false);
    }

    public static List<PendingAuthorization> pendingAuthorizations(Context context) {
        return SsiAuthorizationManager.pendingAuthorizations(context);
    }

    public static String pendingAuthorizationReason(Context context, String uin) {
        return SsiAuthorizationManager.pendingAuthorizationReason(context, uin);
    }

    public static SharedPreferences authorizationRequests(Context context) {
        return SsiAuthorizationManager.authorizationRequests(context);
    }

    public static int localAuthorizationCount(Context context, String account) {
        return SsiAuthorizationManager.localRequestCount(context, account);
    }

    public synchronized void clearLocalAccountData(String account) {
        String active = PreferenceManager.getDefaultSharedPreferences(appContext).getString("acc_uin", "").trim();
        if (account.isEmpty() || !account.equals(active) || isConnected()) {
            throw new IllegalStateException("Select the account and disconnect before clearing its local data");
        }
        AppState state = AppState.get(appContext);
        state.clearLocalAccountData(appContext);
        SsiAuthorizationManager.clearLocalRequests(appContext, account);
        appContext.getSharedPreferences("own_nicknames", Context.MODE_PRIVATE).edit().remove(account).apply();
    }

    public static boolean hasPendingOutgoingAuthorization(Context context, String uin) {
        return SsiAuthorizationManager.hasPendingOutgoing(context, uin);
    }

    public static boolean hasGrantedAuthorization(Context context, String uin) {
        return SsiAuthorizationManager.hasGranted(context, uin);
    }

    public static boolean hasReceivedAuthorization(Context context, Contact contact) {
        return contact.getServerItemId() > 0 ? contact.isAuthorized()
                : SsiAuthorizationManager.hasReceivedGrant(context, contact.getUin());
    }

    public static List<AuthorizationDecision> authorizationDecisions(Context context) {
        return SsiAuthorizationManager.authorizationDecisions(context);
    }

    public synchronized void removeMyselfFromContactList(String uin,
            java.util.function.Consumer<CommandResult> callback) throws IOException {
        ensureConnected();
        if (uin == null || !uin.matches("[0-9]{1,10}") || selfUin.equals(uin)) {
            throw new IOException("Enter another user's ICQ number");
        }
        byte[] uinRaw = uin.getBytes(StandardCharsets.US_ASCII);
        byte[] buf = new byte[1 + uinRaw.length];
        buf[0] = (byte) uinRaw.length;
        System.arraycopy(uinRaw, 0, buf, 1, uinRaw.length);
        String account = selfUin;
        var ticket = new ServerCommandTracker.Ticket(0x13, roster.nextReference(), 0, null, result -> {
            if (result == CommandResult.CONFIRMED) authorization.recordGrant(account, uin, false);
            if (callback != null) callback.accept(result);
        });
        sendTracked(ticket, 0x0016, buf);
    }

    public synchronized void refreshStatus(java.util.function.Consumer<CommandResult> callback,
                                           boolean verifyStatus) throws IOException {
        ensureConnected();
        sendClientCapabilities();
        long setter = nextMessageReference++ & 0xFFFFFFFFL;
        long query = verifyStatus ? nextMessageReference++ & 0xFFFFFFFFL : 0;
        var state = AppState.get(appContext);
        int expected = mapStatusForSend(state.getStatus());
        if (state.isBirthdayBalloonEnabled()) expected |= IcqPresence.BIRTHDAY;
        var ticket = new ServerCommandTracker.Ticket(1, setter, query, verifyStatus ? expected : null, callback);
        sendTracked(ticket, 0x001E, clientStatusPayload(state, expected));
        statusTextPublished = QipXStatus.fromName(state.getXStatus()) != QipXStatus.NONE && !state.getOwnXStatusText().isEmpty();
        if (verifyStatus) {
            try {
                sendSnac(1, 0x000E, query, new byte[0]);
            } catch (IOException ex) {
                AppLogger.logWarn("STATUS", "Could not request status confirmation", ex);
            }
        }
    }

    private void sendTracked(ServerCommandTracker.Ticket ticket, int command, byte[] payload) throws IOException {
        var tracker = sessionReplies.commands;
        var request = tracker.register(ticket);
        try {
            sendSnac(ticket.family(), command, ticket.reference(), payload);
            tracker.sent(ticket);
        } catch (IOException ex) {
            request.complete(CommandResult.FAILED);
            throw ex;
        }
    }

    public synchronized void addConversationContact(String expectedAccount, String uin) throws IOException {
        ensureConnected();
        if (!expectedAccount.equals(selfUin)) throw new IOException("Active account has changed");
        if (uin == null || !uin.matches("[0-9]{1,10}") || selfUin.equals(uin)) {
            throw new IOException("Invalid contact UIN");
        }
        Contact existing = AppState.get(appContext).findContact(uin);
        if (existing != null && existing.getServerItemId() > 0) return;
        boolean authorized = existing != null && existing.isAuthorized();
        Contact contact = new Contact(uin, existing == null ? uin : existing.getName(),
                existing == null ? "Unknown" : existing.getStatus(), authorized);
        roster.addContactToServer(contact, !authorized);
    }

    public synchronized void addContactToServer(Contact contact, boolean requestAuth) throws IOException {
        roster.addContactToServer(contact, requestAuth);
    }

    public synchronized void createContactGroup(String name) throws IOException {
        roster.createContactGroup(name);
    }

    public synchronized void renameContactGroup(int groupId, String name) throws IOException {
        roster.renameContactGroup(groupId, name);
    }

    public synchronized void deleteContactGroup(int groupId, int destinationId) throws IOException {
        roster.deleteContactGroup(groupId, destinationId);
    }

    public synchronized void moveContactToGroup(String uin, int destination) throws IOException {
        roster.moveContactToGroup(uin, destination);
    }

    public synchronized void deleteContactFromServer(Contact contact) throws IOException {
        roster.deleteContactFromServer(contact);
    }

    public synchronized void renameContactOnServer(Contact contact, String newName) throws IOException {
        roster.renameContactOnServer(contact, newName);
    }

    public synchronized void changePrivateStatus(String label) throws IOException {
        roster.changePrivateStatus(label);
    }

    public synchronized void setPrivacyRule(String uin, SsiPrivacy.Rule rule, boolean add) throws IOException {
        roster.setPrivacyRule(uin, rule, add);
    }

    private void sendInitialSnacs() throws IOException {
        if (mainSession == null) {
            return;
        }

        int[] familiesAndVersions = {
                0x0022, 0x0001,
                0x0001, 0x0004,
                0x0013, 0x0004,
                0x0002, 0x0001,
                0x0003, 0x0001,
                0x0015, 0x0001,
                0x0004, 0x0001,
                0x0006, 0x0001,
                0x0009, 0x0001,
                0x000A, 0x0001,
                0x000B, 0x0001
        };
        ByteArrayOutputStream fv = new ByteArrayOutputStream();
        for (int v : familiesAndVersions) {
            writeWord(fv, v, true);
        }
        sendSnac(0x0001, 0x0017, fv.toByteArray());

        sendSnac(0x0001, 0x000E, new byte[0]);
        sendSnac(0x0013, 0x0004, new byte[0]);
        sendSnac(0x0002, 0x0002, new byte[0]);
        byte[] reqBuddyPayload = new byte[6];
        putWord(reqBuddyPayload, 0, 0x0005);
        putWord(reqBuddyPayload, 2, 0x0002);
        putWord(reqBuddyPayload, 4, 0x0003);
        sendSnac(0x0003, 0x0002, reqBuddyPayload);
        sendSnac(0x0004, 0x0004, new byte[0]);
        sendSnac(0x0006, 0x0002, new byte[0]);
        sendSnac(0x0009, 0x0002, new byte[0]);
        sendSnac(0x000A, 0x0002, new byte[0]);
        sendSnac(0x000B, 0x0002, new byte[0]);

        sendClientUserInfo();
        sendSetIcbm();
        sendClientStatus();
        sendSnac(0x0001, 0x0002, CLI_READY_DATA);
        meta.bootstrap(metaSession());

        AppLogger.log("MSG", "Skip initial offline messages request during main session startup");
    }

    private void sendSnac(int family, int command, byte[] data) throws IOException {
        sendSnac(family, command, command, data);
    }

    private void sendSnac(int family, int command, long reference, byte[] data) throws IOException {
        SnacPacket p = new SnacPacket(family, command, reference, new byte[0], data == null ? new byte[0] : data);
        p.setSequence(mainSession.getSession().nextFlapSequence());
        mainSession.sendPacket(p);
        AppLogger.log("SNAC", "-> family=" + hexWord(family) + " cmd=" + hexWord(command) + " len=" + (data == null ? 0 : data.length));
    }

    private void handleSnac(SessionReplies replies, SnacPacket packet) {
        int family = packet.getFamily();
        int command = packet.getCommand();
        byte[] data = packet.getData();

        AppLogger.log("SNAC", "<- family=" + hexWord(family) + " cmd=" + hexWord(command) + " len=" + (data == null ? 0 : data.length));

        if (command == 1 && replies.commands.reject(family, packet.getReference())) return;
        if (family == 1 && command == 0x000F) {
            observeOwnStatus(replies, packet.getReference(), data);
            return;
        }
        if (family == 0x13 && command == 0x000E
                && replies.commands.rosterAck(packet.getReference(), data != null && data.length >= 2 && getWord(data, 0) == 0)) {
            return;
        }
        if (family == 0x0002 && command == 0x0006) {
            AppLogger.log("STATUS", "Routing 0x0002/0x0006 (primary QIP status channel) through status parser");
            presence.handleUserOnline(data);
            return;
        }
        if (family == 0x0003 && command == 0x000B) {
            presence.handleUserOnline(data);
            return;
        }
        if (family == 0x0003 && command == 0x000C) {
            presence.handleUserOffline(data);
            return;
        }
        if (family == 0x0004 && command == 0x000C) {
            messages.handleMessageAck(packet.getReference(), data);
            return;
        }
        if (family == 0x0004 && command == 0x0001) {
            if (fileTransfers.handleServerError(packet.getReference(), data)) return;
            messages.reject(packet.getReference());
            return;
        }
        if (family == 0x0004 && command == 0x000B) {
            if (!messages.handleDeliveryReceipt(data) && data != null) receiveExtendedStatusText(replies, data);
            return;
        }
        if (family == TypingNotification.FAMILY && command == TypingNotification.COMMAND) {
            var event = TypingNotification.decode(data);
            if (event == null) {
                AppLogger.logWarn("TYPING", "Ignored malformed typing event");
            } else if (!selfUin.equals(event.peer()) && !AppState.get(appContext).isIgnored(event.peer())) {
                AppLogger.log("TYPING", "Received " + typingStateName(event.state()) + " from peer=" + event.peer());
                typingPresence.update(mainSessionAttempt, event.peer(), event.state() == TypingNotification.TYPING);
            }
            return;
        }
        if (family == 0x0004 && command == 0x0007) {
            handleIncomingMessage(data);
            return;
        }
        if (family == 0x0013 && (command == 0x000E || command == 0x0001)) {
            roster.handleRosterUpdateAck(replies, packet.getReference(), command == 0x000E ? data : null);
            return;
        }
        if (family == 0x0013 && (command == 0x0006 || command == 0x000F)) {
            handleRosterResponse(packet);
            return;
        }
        if (family == SsiAuthorization.FAMILY && SsiAuthorization.isEvent(command)) {
            queueAuthorization(command, data);
            return;
        }
        if (family == 0x0013 && command == 0x001C) {
            handleAddedYou(data);
        }
    }

    private void observeOwnStatus(SessionReplies replies, long reference, byte[] data) {
        if (data == null || data.length < 5) return;
        int length = getByte(data, 0);
        int offset = length + 1;
        if (offset + 4 > data.length || !selfUin.equals(new String(data, 1, length, StandardCharsets.US_ASCII))) return;
        int count = getWord(data, offset + 2);
        offset += 4;
        for (int i = 0; i < count && offset + 4 <= data.length; i++) {
            int type = getWord(data, offset);
            int size = getWord(data, offset + 2);
            offset += 4;
            if (size > data.length - offset) return;
            if (type == 6 && size == 4) {
                replies.commands.observeStatus(reference, getDword(data, offset));
                return;
            }
            offset += size;
        }
    }

    private void handleFromIcqSrv(SessionReplies replies, FromIcqSrvPacket packet) {
        AppLogger.log("ICQSRV", "<- subcmd=" + hexWord(packet.getSubcommand()) + " len=" + (packet.getData() == null ? 0 : packet.getData().length));
        if (packet.getSubcommand() == FromIcqSrvPacket.SRV_META_SUBCMD) {
            meta.receive(replies, packet);
            return;
        }
        if (packet.getSubcommand() == FromIcqSrvPacket.SRV_DONEOFFLINEMSGS_SUBCMD) {
            long attempt = mainSessionAttempt;
            incomingEvents.execute(() -> {
                if (offlineStorageFailedAttempt != attempt) acknowledgeOfflineMessages(attempt);
            });
            return;
        }
        if (packet.getSubcommand() != FromIcqSrvPacket.SRV_OFFLINEMSG_SUBCMD) {
            return;
        }
        byte[] buf = packet.getData();
        if (buf == null || buf.length < 14) {
            return;
        }
        long uinRaw = getDwordLE(buf, 0) & 0xFFFFFFFFL;
        String fromUin = String.valueOf(uinRaw);
        SsiAuthorization.LegacyEvent authorization =
                SsiAuthorization.decodeLegacy(fromUin, getByte(buf, 10), buf, 12);
        if (authorization != null) {
            queueAuthorization(authorization.command(), authorization.event());
            return;
        }
        int textLen = getWordLE(buf, 12);
        if (14 + textLen > buf.length) {
            return;
        }
        String text = new String(buf, 14, textLen, StandardCharsets.ISO_8859_1).replace('\r', '\n');
        onIncomingText(fromUin, text, null, false);
    }

    private void handleIncomingMessage(byte[] buf) {
        if (buf == null || buf.length < 11) {
            return;
        }
        int marker = 8;
        int format = getWord(buf, marker);
        AppLogger.log("MSG", "Incoming ICBM channel " + format);
        marker += 2;
        int uinLen = getByte(buf, marker);
        marker += 1;
        if (buf.length < marker + uinLen + 4) {
            return;
        }
        String fromUin = new String(buf, marker, uinLen, StandardCharsets.ISO_8859_1);
        if (AppState.get(appContext).isIgnored(fromUin)) return;
        marker += uinLen;

        marker += 2; // warning
        int tlvCount = getWord(buf, marker);
        marker += 2;
        for (int i = 0; i < tlvCount; i++) {
            if (marker + 4 > buf.length) {
                return;
            }
            int len = getWord(buf, marker + 2);
            marker += 4 + len;
            if (marker > buf.length) {
                return;
            }
        }

        while (marker + 4 <= buf.length) {
            int tlvType = getWord(buf, marker);
            int tlvLen = getWord(buf, marker + 2);
            marker += 4;
            if (marker + tlvLen > buf.length) {
                return;
            }
            if (tlvType == 0x0002 || tlvType == 0x0005) {
                byte[] msgBuf = new byte[tlvLen];
                System.arraycopy(buf, marker, msgBuf, 0, tlvLen);
                if (format == 0x0001) {
                    parseFormat1Message(fromUin, msgBuf);
                } else if (format == 0x0002) {
                    if (OscarFileTransfer.matches(msgBuf)) {
                        fileTransfers.handleIncoming(selfUin, mainSessionAttempt, fromUin, copyBytes(buf, 0, 8), msgBuf);
                    } else if (!handleXtrazRequest(fromUin, copyBytes(buf, 0, 8), msgBuf)) {
                        long cookie = java.nio.ByteBuffer.wrap(buf).getLong();
                        var message = RelayText.readMessage(msgBuf, cookie);
                        if (message != null) {
                            onIncomingText(fromUin, message.text().replace('\r', '\n'),
                                    new PeerReceipt(cookie, message.sequence()));
                        } else parseFormat2Message(fromUin, msgBuf);
                    }
                } else if (format == 0x0004 && tlvType == 0x0005) {
                    SsiAuthorization.LegacyEvent authorization = SsiAuthorization.decodeChannel4(fromUin, msgBuf);
                    if (authorization != null) {
                        queueAuthorization(authorization.command(), authorization.event());
                    }
                }
                return;
            }
            marker += tlvLen;
        }
    }

    private void parseFormat1Message(String fromUin, byte[] msgBuf) {
        int marker = 0;
        byte[] message = null;
        while (marker + 4 <= msgBuf.length) {
            int type = getWord(msgBuf, marker);
            int len = getWord(msgBuf, marker + 2);
            marker += 4;
            if (marker + len > msgBuf.length) {
                break;
            }
            if (type == 0x0101) {
                message = new byte[len];
                System.arraycopy(msgBuf, marker, message, 0, len);
            }
            marker += len;
        }
        String text = IcbmText.decodeTextFragment(message);
        if (text != null) {
            onIncomingText(fromUin, text.replace('\r', '\n'));
        }
    }

    public synchronized void requestExtendedStatusText(String uin, Runnable onUpdated) throws IOException {
        ensureConnected();
        AppState state = AppState.get(appContext);
        Contact contact = state.findContact(uin);
        if (contact == null || !uin.matches("[0-9]{1,10}") || selfUin.equals(uin)
                || state.isIgnored(uin) || "Offline".equalsIgnoreCase(contact.getStatus())
                || QipXStatus.fromName(contact.getXStatus()) == QipXStatus.NONE) return;

        long key = random.nextLong();
        int sequence = random.nextInt(0x7FFF) + 1;
        byte[] cookie = java.nio.ByteBuffer.allocate(Long.BYTES).putLong(key).array();
        PendingXStatus pending = new PendingXStatus(uin, contact.getXStatus(), sequence, onUpdated);
        var request = sessionReplies.extendedStatuses.open(key, pending, 12_000, "Extended status reply timed out");
        try {
            sendSnac(0x0004, 0x0006, XtrazStatus.query(cookie, uin, sequence, selfUin));
        } catch (IOException ex) {
            request.fail(ex);
            throw ex;
        }
    }

    private void receiveExtendedStatusText(SessionReplies replies, byte[] data) {
        if (data.length < Long.BYTES) return;
        byte[] cookie = copyBytes(data, 0, Long.BYTES);
        long key = java.nio.ByteBuffer.wrap(cookie).getLong();
        var request = replies.extendedStatuses.find(key);
        if (request == null) return;
        PendingXStatus pending = request.context();
        XtrazStatus.Response response = XtrazStatus.readResponse(data, cookie, pending.uin(), pending.sequence());
        if (response == null || !request.complete(response)) return;
        AppState state = AppState.get(appContext);
        Contact contact = state.findContact(pending.uin());
        if (contact == null || !pending.status().equals(contact.getXStatus())
                || "Offline".equalsIgnoreCase(contact.getStatus())) return;
        String title = response.title().trim();
        String description = response.description().trim();
        String text = title.isEmpty() || title.equalsIgnoreCase(pending.status()) ? description
                : description.isEmpty() ? title : title + "\n" + description;
        if (text.isEmpty()) return;
        contact.setXStatusText(text);
        state.save(appContext);
        pending.onUpdated().run();
    }

    private boolean handleXtrazRequest(String sender, byte[] cookie, byte[] data) {
        XtrazStatus.Request request = XtrazStatus.readRequest(data, cookie, sender);
        if (request == null) {
            return false;
        }
        AppState state = AppState.get(appContext);
        QipXStatus status = QipXStatus.fromName(state.getXStatus());
        if (status == QipXStatus.NONE || !canShareStatusText(state, sender) || !selfUin.matches("[0-9]{1,10}")) {
            return true;
        }
        try {
            sendSnac(0x0004, 0x000B, XtrazStatus.reply(cookie, sender, request, selfUin, status,
                    state.getOwnXStatusText()));
        } catch (IOException ex) {
            AppLogger.logWarn("STATUS", "Could not answer Xtraz status request", ex);
        }
        return true;
    }

    private boolean canShareStatusText(AppState state, String sender) {
        Contact contact = state.findContact(sender);
        if (contact == null || !contact.isAuthorized() || state.isIgnored(sender)) {
            return false;
        }
        if ("Invisible".equalsIgnoreCase(state.getStatus())) {
            return false;
        }
        return switch (SsiPrivacy.Mode.fromLabel(state.getPrivateStatus())) {
            case EVERYONE, CONTACTS -> true;
            case PERMIT_LIST -> state.getVisibleList().contains(sender);
            case DENY_LIST -> !state.getInvisibleList().contains(sender);
            case NOBODY -> false;
        };
    }

    private void parseFormat2Message(String fromUin, byte[] msgBuf) {
        if (msgBuf == null || msgBuf.length < 40) {
            return;
        }

        int marker = indexOf(msgBuf, new byte[] {(byte) 0x8C, (byte) 0x82, 0x02, 0x22});
        if (marker < 0 || marker + 6 > msgBuf.length) {
            return;
        }

        int fileNameLen = getWordLE(msgBuf, marker + 4);
        int fileNameStart = marker + 6;
        if (fileNameLen <= 0 || fileNameStart + fileNameLen > msgBuf.length) {
            return;
        }
        int textLen = Math.max(0, fileNameLen - 1);
        String fileName = new String(msgBuf, fileNameStart, textLen, StandardCharsets.ISO_8859_1).trim();
        if (fileName.isEmpty()) {
            fileName = "unknown.bin";
        }

        appendSystemNotice(fromUin, "Incoming file offer: " + fileName + " (direct connection)");
        AppLogger.log("FILE", "Incoming file offer from " + fromUin + ": " + fileName);
    }

    private void queueAuthorization(int command, byte[] payload) {
        long attempt = mainSessionAttempt;
        String account = selfUin;
        incomingEvents.execute(() -> {
            if (ConnectionState.isCurrent(attempt)) authorization.receive(account, command, payload);
        });
    }

    private void queueAuthorization(int command, SsiAuthorization.Event event) {
        long attempt = mainSessionAttempt;
        String account = selfUin;
        incomingEvents.execute(() -> {
            if (ConnectionState.isCurrent(attempt)) authorization.receive(account, command, event);
        });
    }

    private final IncomingTextFilter incomingTextFilter = new IncomingTextFilter();
    public IncomingTextFilter.Counts filterCounts() {
        return incomingTextFilter.counts(ConnectionState.generation());
    }

    private void allowSender(String account, String peer) {
        appContext.getSharedPreferences("trusted_senders", Context.MODE_PRIVATE).edit()
                .putBoolean(account + "/" + AppState.get(appContext).historyScope() + "/" + peer, true).apply();
    }

    private boolean isTrustedSender(String account, String peer) {
        return appContext.getSharedPreferences("trusted_senders", Context.MODE_PRIVATE)
                .getBoolean(account + "/" + AppState.get(appContext).historyScope() + "/" + peer, false);
    }

    private synchronized void sendFilterReply(long attempt, String peer, String reply) {
        if (!ConnectionState.isCurrent(attempt) || mainSessionAttempt != attempt || mainSession == null) return;
        try {
            messages.sendFilterReply(peer, reply);
        } catch (IOException ex) {
            AppLogger.logWarn("MSG", "Could not send anti-spam reply", ex);
        }
    }

    private long offlineStorageFailedAttempt = -1; // Accessed by incomingEvents only.

    private static String typingStateName(int state) {
        return switch (state) {
            case TypingNotification.STOPPED -> "stopped";
            case TypingNotification.PAUSED -> "paused";
            case TypingNotification.TYPING -> "started";
            case TypingNotification.CLOSED -> "closed";
            default -> "unknown";
        };
    }

    public void sendTypingEvent(String account, String peer, int event) {
        long attempt = ConnectionState.generation();
        if (!peer.matches("[0-9]{1,10}")) return;
        incomingEvents.execute(() -> {
            synchronized (this) {
                if (!ConnectionState.isCurrent(attempt) || !isConnected() || !selfUin.equals(account)
                        || selfUin.equals(peer) || AppState.get(appContext).isIgnored(peer)) return;
                if (!PreferenceManager.getDefaultSharedPreferences(appContext).getBoolean("privacy_send_typing", false)) {
                    if (event == TypingNotification.TYPING) AppLogger.log("TYPING", "Outgoing indicator disabled");
                    return;
                }
                try {
                    sendSnac(TypingNotification.FAMILY, TypingNotification.COMMAND,
                            TypingNotification.encode(peer, event));
                    AppLogger.log("TYPING", "Sent " + typingStateName(event) + " to peer=" + peer);
                } catch (IOException ex) {
                    AppLogger.logWarn("TYPING", "Could not send typing state", ex);
                }
            }
        });
    }

    public void markNotificationRead(String account, String scope, String peer, long through, Runnable completed) {
        incomingEvents.execute(() -> {
            try {
                var app = AppState.get(appContext);
                synchronized (app) {
                    if (!scope.equals(app.historyScope()) || !account.equals(PreferenceManager
                            .getDefaultSharedPreferences(appContext).getString("acc_uin", "").trim())) return;
                    app.markContactMessagesReadThrough(peer, through);
                    AppLogger.log("NOTIFY", "Marked messages read from notification");
                    if (app.firstUnreadMessage(peer) == null) MessageNotifications.clear(appContext, peer);
                }
                IncomingMessageDelegate delegate = incomingMessageDelegate;
                if (delegate != null) delegate.onNewMessage(peer);
            } finally {
                completed.run();
            }
        });
    }

    private void onIncomingText(String fromUin, String text) {
        onIncomingText(fromUin, text, null);
    }

    private void onIncomingText(String fromUin, String text, PeerReceipt receipt) {
        onIncomingText(fromUin, text, receipt, true);
    }

    private void onIncomingText(String fromUin, String text, PeerReceipt receipt, boolean live) {
        long attempt = mainSessionAttempt;
        if (!ConnectionState.isCurrent(attempt)) return;
        String account = selfUin;
        if (live) {
            typingPresence.update(attempt, fromUin, false);
            MessageNotifications.clearTyping(appContext, fromUin);
        }
        var settings = PreferenceManager.getDefaultSharedPreferences(appContext);
        var revisions = appContext.getSharedPreferences("local_account_data", Context.MODE_PRIVATE);
        long revision = revisions.getLong(account, 0);
        long received = System.currentTimeMillis();
        long receivedAt = android.os.SystemClock.elapsedRealtimeNanos();
        if (live && settings.getBoolean(IncomingTextFilter.LIMIT_FLOOD, false)
                && !incomingTextFilter.allowLiveMessage(attempt, fromUin, android.os.SystemClock.elapsedRealtime())) return;
        incomingEvents.execute(() -> {
            try {
                AppState state = AppState.get(appContext);
                String filterReply = null;
                boolean filtered = false;
                boolean answered = false;
                synchronized (state) {
                    if (!account.equals(settings.getString("acc_uin", "").trim())
                            || revisions.getLong(account, 0) != revision || state.isIgnored(fromUin)
                            || state.clearedSinceReceipt(fromUin, receivedAt)) return;
                    Contact contact = state.findContact(fromUin);
                    boolean unknown = (contact == null || contact.getServerItemId() == 0)
                            && !isTrustedSender(account, fromUin) && !incomingTextFilter.isVerified(attempt, fromUin);
                    if (unknown && settings.getBoolean(IncomingTextFilter.CHALLENGE, false)) {
                        filtered = true;
                        if (live && fromUin.matches("[0-9]{1,10}")) {
                            long now = android.os.SystemClock.elapsedRealtime();
                            String question = settings.getString(IncomingTextFilter.QUESTION, "").trim();
                            String answer = question.isEmpty() ? "7" : settings.getString(IncomingTextFilter.ANSWER, "").trim();
                            if (answer.isEmpty()) answer = "7";
                            var localized = org.jimm.android.JimmApp.localizedContext(appContext);
                            if (incomingTextFilter.wasAsked(attempt, fromUin, now) && answer.equalsIgnoreCase(text.trim())) {
                                incomingTextFilter.verify(attempt, fromUin);
                                answered = true;
                                filterReply = localized.getString(R.string.filter_verified_reply);
                            } else if (incomingTextFilter.canAsk(attempt, fromUin, now)) {
                                filterReply = question.isEmpty() ? localized.getString(R.string.filter_default_question) : question;
                            }
                        }
                    } else if (unknown && settings.getBoolean(IncomingTextFilter.CONTACTS_ONLY, false)) {
                        filtered = true;
                    }
                    if (!filtered) {
                        if (contact == null) state.addContact(new Contact(fromUin, fromUin, "Unknown", true));
                        state.addMessage(new ChatMessage(fromUin, text, received, true, false));
                        state.save(appContext);
                    }
                }
                if (filtered) {
                    if (!answered) incomingTextFilter.countSpam(attempt);
                    if (filterReply != null) sendFilterReply(attempt, fromUin, filterReply);
                    return;
                }
                if (!account.equals(settings.getString("acc_uin", "").trim())
                        || revisions.getLong(account, 0) != revision || state.clearedSinceReceipt(fromUin, receivedAt)) return;
                if (receipt != null) acknowledgePeer(attempt, fromUin, receipt);
                AppLogger.log("MSG", "Incoming message from " + fromUin + " (" + text.length() + " characters)");
                MessageNotifications.show(appContext, account, fromUin, text, received);
                IncomingMessageDelegate delegate = incomingMessageDelegate;
                if (delegate != null) delegate.onNewMessage(fromUin);
            } catch (RuntimeException ex) {
                offlineStorageFailedAttempt = attempt;
                AppLogger.logError("MSG", "Could not process incoming message", ex);
            }
        });
    }

    private synchronized void acknowledgePeer(long attempt, String peer, PeerReceipt receipt) {
        if (!ConnectionState.isCurrent(attempt) || mainSessionAttempt != attempt || mainSession == null) return;
        try {
            sendSnac(4, 0x000B, RelayText.acknowledge(receipt.cookie(), peer, receipt.sequence()));
        } catch (IOException ex) {
            AppLogger.logWarn("MSG", "Could not send peer delivery confirmation", ex);
        }
    }

    private void handleAddedYou(byte[] buf) {
        if (buf == null || buf.length < 1) {
            return;
        }
        int uinLen = getByte(buf, 0);
        if (1 + uinLen > buf.length) {
            return;
        }
        String uin = new String(buf, 1, uinLen, StandardCharsets.ISO_8859_1);
        appendSystemNotice(uin, "You were added to contact list");
        AppLogger.log("AUTH", "Added-you notification from " + uin);
    }

    private void appendSystemNotice(String uin, String text) {
        AppState st = AppState.get(appContext);
        if (st.isIgnored(uin)) return;
        if (st.findContact(uin) == null) {
            st.addContact(new Contact(uin, uin, "Unknown", false));
        }
        st.addMessage(new ChatMessage(uin, text, System.currentTimeMillis(), true, false));
        st.save(appContext);
    }

    private void sendClientUserInfo() throws IOException {
        sendClientCapabilities();
        byte[] shortInfo = new byte[4];
        putDword(shortInfo, 0, 0x00040000);
        sendSnac(0x0002, 0x0004, shortInfo);
    }

    private void sendClientCapabilities() throws IOException {
        ByteArrayOutputStream caps = new ByteArrayOutputStream();
        caps.write(CAP_AIM_SERVERRELAY, 0, CAP_AIM_SERVERRELAY.length);
        caps.write(CAP_AIM_ISICQ, 0, CAP_AIM_ISICQ.length);
        caps.write(CAP_ICHAT, 0, CAP_ICHAT.length);
        caps.write(CAP_UTF8, 0, CAP_UTF8.length);
        caps.write(CAP_XTRAZ, 0, CAP_XTRAZ.length);
        caps.write(CAP_VERSION, 0, CAP_VERSION.length);
        caps.write(OscarFileTransfer.CAPABILITY, 0, OscarFileTransfer.CAPABILITY.length);
        AppState state = AppState.get(appContext);
        byte[] xStatus = QipXStatus.fromName(state.getXStatus()).capability();
        caps.write(xStatus, 0, xStatus.length);
        if (state.isBirthdayBalloonEnabled()) {
            byte[] birthday = IcqPresence.qipBirthdayCapability();
            caps.write(birthday, 0, birthday.length);
        }

        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        writeTlv(payload, 0x0005, caps.toByteArray());
        sendSnac(0x0002, 0x0004, payload.toByteArray());
    }

    private void sendSetIcbm() throws IOException {
        sendSnac(0x0004, 0x0002, CLI_SETICBM_DATA);
        byte[] parameters = CLI_SETICBM_DATA.clone();
        parameters[5] = 3;
        for (byte channel : new byte[]{2, 4}) {
            parameters[1] = channel;
            sendSnac(0x0004, 0x0002, parameters);
        }
    }

    private void sendClientStatus() throws IOException {
        AppState st = AppState.get(appContext);
        int mappedStatus = mapStatusForSend(st.getStatus());
        if (st.isBirthdayBalloonEnabled()) {
            mappedStatus |= IcqPresence.BIRTHDAY;
        }

        sendSnac(0x0001, 0x001E, clientStatusPayload(st, mappedStatus));
        statusTextPublished = QipXStatus.fromName(st.getXStatus()) != QipXStatus.NONE && !st.getOwnXStatusText().isEmpty();
    }

    private byte[] clientStatusPayload(AppState st, int mappedStatus) {
        ByteArrayOutputStream status = new ByteArrayOutputStream();
        writeWord(status, 0x0006, true);
        writeWord(status, 4, true);

        writeDword(status, mappedStatus, true);
        String text = QipXStatus.fromName(st.getXStatus()) == QipXStatus.NONE ? "" : st.getOwnXStatusText();
        if (statusTextPublished || !text.isEmpty()) {
            writeTlv(status, 0x001D, IcqPresence.statusText(text));
        }
        appendDirectConnectionInfo(status);
        return status.toByteArray();
    }

    private synchronized void registerPresence(MainSession session, long attempt) {
        if (session == null || mainSession != session || !ConnectionState.isCurrent(attempt)
                || !session.isConnected() || presenceRegistered) return;
        try {
            sendBuddyListRegistration();
            presenceRegistered = true;
            ConnectionState.contactSync(attempt, ConnectionState.ContactSync.READY);
        } catch (IOException ex) {
            ConnectionState.contactSync(attempt, ConnectionState.ContactSync.PRESENCE_FAILED);
            AppLogger.logError("STATUS", "Could not register contacts for presence updates", ex);
        }
    }

    private synchronized void subscribeCachedContacts(MainSession session, long attempt) {
        if (mainSession != session || !ConnectionState.isCurrent(attempt) || !session.isConnected()
                || ConnectionState.contactSync() != ConnectionState.ContactSync.ROSTER_TIMEOUT) return;
        try {
            sendBuddyListRegistration();
        } catch (IOException ex) {
            AppLogger.logWarn("STATUS", "Could not subscribe to cached contacts", ex);
        }
    }

    private void sendBuddyListRegistration() throws IOException {
        List<Contact> contacts = AppState.get(appContext).getContacts();
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        int count = 0;
        for (Contact contact : contacts) {
            if (contact.getServerItemId() == 0) continue;
            String uin = contact.getUin();
            if (uin == null || !uin.matches("[0-9]{1,10}") || selfUin.equals(uin)) {
                continue;
            }
            byte[] raw = uin.getBytes(StandardCharsets.US_ASCII);
            payload.write(raw.length);
            payload.write(raw, 0, raw.length);
            count++;
            if (count % 64 == 0) {
                sendSnac(0x0003, 0x0004, payload.toByteArray());
                payload.reset();
            }
        }
        if (payload.size() > 0) {
            sendSnac(0x0003, 0x0004, payload.toByteArray());
        }
        AppLogger.log("STATUS", "Registered buddy list for presence updates: count=" + count);
    }

    private void appendDirectConnectionInfo(ByteArrayOutputStream status) {
        MainSession current = mainSession;
        if (current == null) return;
        byte[] details = fileTransfers.legacyConnectionInfo(current.getSession().getLocalAddress());
        if (details != null) writeTlv(status, 0x000C, details);
    }

    private void publishFileOffer(String account, PendingFileOffer offer) {
        if (!org.jimm.android.FilePreferences.receivesFiles(appContext)) {
            offer.reject();
            return;
        }
        pendingOffers.put(offer.getId(), offer);
        FileTransfers.offer(account, offer);
        FileOfferDelegate delegate = fileOfferDelegate;
        if (delegate != null) delegate.onFileOffer(offer);
        else if (!ChatNotifications.isMuted(appContext, offer.getFromUin())) showFileOfferNotification(offer, false);
    }

    private void recordIncomingFile(long attempt, String peer, String name, int size) {
        if (!ConnectionState.isCurrent(attempt)) return;
        appendSystemNotice(peer, "File received: " + name + " (" + size + " bytes)");
        IncomingMessageDelegate delegate = incomingMessageDelegate;
        if (delegate != null) delegate.onNewMessage(peer);
    }

    private void finishFileOffer(PendingFileOffer offer) {
        pendingOffers.remove(offer.getId(), offer);
        FileTransfers.finish(offer.getId(), offer.getResult());
        NotificationManager manager = appContext.getSystemService(NotificationManager.class);
        if (manager != null) manager.cancel(offer.getId(), 1);
    }

    private void showFileOfferNotification(PendingFileOffer offer, boolean receiving) {
        Context localized = org.jimm.android.JimmApp.localizedContext(appContext);
        try {
            NotificationManager nm = (NotificationManager) appContext.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            boolean quiet = org.jimm.android.QuietHours.active(appContext);
            String channel = quiet ? FILE_OFFER_CHANNEL_ID + "_quiet" : FILE_OFFER_CHANNEL_ID;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        channel, localized.getString(R.string.incoming_files_channel),
                        quiet ? NotificationManager.IMPORTANCE_LOW : NotificationManager.IMPORTANCE_HIGH);
                if (quiet) ch.setSound(null, null);
                nm.createNotificationChannel(ch);
            }

            Intent acceptIntent = org.jimm.android.ReceiveFileActivity.intent(appContext, offer.getId());
            Intent rejectIntent = new Intent(appContext, FileOfferReceiver.class).setAction(receiving
                    ? FileOfferReceiver.ACTION_CANCEL : FileOfferReceiver.ACTION_REJECT)
                    .putExtra(FileOfferReceiver.EXTRA_OFFER_ID, offer.getId());

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent piAccept = PendingIntent.getActivity(appContext, offer.getId().hashCode(), acceptIntent, flags);
            PendingIntent piReject = PendingIntent.getBroadcast(appContext, ~offer.getId().hashCode(), rejectIntent, flags);

            android.app.Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder = new android.app.Notification.Builder(appContext, channel);
            } else {
                //noinspection deprecation
                builder = new android.app.Notification.Builder(appContext);
            }
            builder.setSmallIcon(android.R.drawable.ic_menu_upload)
                    .setContentTitle(localized.getString(R.string.transfer_offer_from, offer.getFromUin()))
                    .setContentText(localized.getString(R.string.transfer_file_size, offer.getFileName(), offer.getTotalSize()))
                    .setOnlyAlertOnce(true)
                    .setAutoCancel(!receiving)
                    .setOngoing(receiving);
            if (receiving) {
                builder.setContentTitle(localized.getString(R.string.transfer_receiving)).setContentIntent(piAccept)
                        .addAction(android.R.drawable.ic_delete, localized.getString(android.R.string.cancel), piReject);
            } else {
                builder.addAction(android.R.drawable.ic_menu_save, localized.getString(R.string.transfer_accept), piAccept)
                        .addAction(android.R.drawable.ic_delete, localized.getString(R.string.transfer_reject), piReject);
            }

            nm.notify(offer.getId(), 1, builder.build());
        } catch (Exception e) {
            AppLogger.logError("FILE", "Failed to show file offer notification", e);
        }
    }

    private int mapStatusForSend(String status) {
        if (status == null) {
            return 0x00000000;
        }
        switch (status) {
            case "Online":
                return 0x00000000;
            case "Away":
                return 0x00000001;
            case "Do not disturb":
                return 0x00000002;
            case "Occupied":
                return 0x00000010;
            case "Not available":
                return 0x00000004;
            case "Free for chat":
                return 0x00000020;
            case "Invisible":
                return 0x00000100;
            case "Eating":
            case "Lunch":
                return 0x00002001;
            case "Angry":
            case "Evil":
                return 0x00003000;
            case "Depression":
                return 0x00004000;
            case "At home":
                return 0x00005000;
            case "At work":
                return 0x00006000;
            case "Offline":
                return 0xFFFF;
            default:
                return 0x00000000;
        }
    }

    private synchronized void acknowledgeOfflineMessages(long attempt) {
        if (!ConnectionState.isCurrent(attempt) || mainSessionAttempt != attempt) return;
        try {
            ensureConnected();
            ToIcqSrvPacket ack = mainSession.getSession().buildToIcqSrvPacket(0, selfUin, ToIcqSrvPacket.CLI_ACKOFFLINEMSGS_SUBCMD, new byte[0]);
            mainSession.sendPacket(ack);
            AppLogger.log("MSG", "Offline messages acknowledged");
        } catch (IOException ex) {
            AppLogger.logError("MSG", "Failed to acknowledge offline messages", ex);
        }
    }

    private void ensureConnected() throws IOException {
        if (mainSession == null || !mainSession.isConnected()) {
            throw new IOException("Main session is not connected");
        }
    }

    private void resetStartupState() {
        synchronized (startup) {
            startup.reset();
            roster.reset();
            presenceRegistered = false;
            statusTextPublished = false;
        }

    }

    private void handleRosterResponse(SnacPacket packet) {
        SsiRoster.RosterRead result = roster.readRoster(packet, privacySessionHost + "|" + selfUin);
        if (result.updated()) {
            ContactStatusDelegate delegate = contactStatusDelegate;
            if (delegate != null) delegate.onStatusChanged("");
        }
        if (result.last()) {
            if (!result.complete()) {
                ConnectionState.contactSync(mainSessionAttempt, ConnectionState.ContactSync.ROSTER_FAILED);
            }
            activateRosterIfReady();
        }
    }

    private void activateRosterIfReady() {
        boolean hasRoster;
        synchronized (startup) {
            if (!startup.isReady() || !roster.claimActivation()) {
                return;
            }
            hasRoster = roster.isComplete();
        }
        MainSession session = mainSession;
        long attempt = mainSessionAttempt;
        try {
            sendSnac(0x0013, 0x0007, new byte[0]);
            if (hasRoster) {
                ConnectionState.contactSync(attempt, ConnectionState.ContactSync.SUBSCRIBING);
                userInfoTimeout.postDelayed(() -> ConnectionState.expireContactSync(attempt,
                        ConnectionState.ContactSync.SUBSCRIBING, ConnectionState.ContactSync.PRESENCE_TIMEOUT),
                        PRESENCE_SYNC_TIMEOUT_MS);
                new Thread(() -> {
                    registerPresence(session, attempt);
                    applyDefaultPrivacy(session);
                }, "restore-roster").start();
            }
        } catch (IOException ex) {
            ConnectionState.contactSync(attempt, ConnectionState.ContactSync.PRESENCE_FAILED);
            AppLogger.logError("ROSTER", "Could not activate server roster for this session", ex);
        }
    }

    private synchronized void applyDefaultPrivacy(MainSession session) {
        synchronized (startup) {
            if (session != mainSession || !roster.needsDefaultPrivacy()) {
                return;
            }
        }
        String account = privacySessionHost + "|" + selfUin;
        if (!privacyDefaultsAttempted.add(account)) {
            return;
        }
        try {
            changePrivateStatus(SsiPrivacy.Mode.DEFAULT.label());
        } catch (IOException ex) {
            AppLogger.logWarn("PRIV", "Server did not confirm the default privacy mode", ex);
        }
    }

    private static void writeLenAndString(ByteArrayOutputStream out, String value, boolean utf8) {
        byte[] raw = utf8
                ? (value == null ? new byte[0] : value.getBytes(StandardCharsets.UTF_8))
                : (value == null ? new byte[0] : value.getBytes(StandardCharsets.ISO_8859_1));
        writeWord(out, raw.length, true);
        if (raw.length > 0) {
            out.write(raw, 0, raw.length);
        }
    }

    private static int indexOf(byte[] data, byte[] needle) {
        if (data == null || needle == null || needle.length == 0 || data.length < needle.length) {
            return -1;
        }
        for (int i = 0; i <= data.length - needle.length; i++) {
            boolean ok = true;
            for (int j = 0; j < needle.length; j++) {
                if (data[i + j] != needle[j]) {
                    ok = false;
                    break;
                }
            }
            if (ok) {
                return i;
            }
        }
        return -1;
    }

    private static void putWord(byte[] buf, int offset, int value) {
        buf[offset] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 1] = (byte) (value & 0xFF);
    }

    private static void putWordLE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 8) & 0xFF);
    }

    private static void putDword(byte[] buf, int offset, int value) {
        buf[offset] = (byte) ((value >>> 24) & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 16) & 0xFF);
        buf[offset + 2] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 3] = (byte) (value & 0xFF);
    }

    private static void putDwordLE(byte[] buf, int offset, int value) {
        buf[offset] = (byte) (value & 0xFF);
        buf[offset + 1] = (byte) ((value >>> 8) & 0xFF);
        buf[offset + 2] = (byte) ((value >>> 16) & 0xFF);
        buf[offset + 3] = (byte) ((value >>> 24) & 0xFF);
    }

    private static final class HostPort {
        final String host;
        final int port;

        HostPort(String host, int port) {
            this.host = host;
            this.port = port;
        }
    }

    private HostPort parseHostPort(String server) {
        String s = server == null ? "" : server.trim();
        if (s.isEmpty()) {
            return new HostPort("login.icq.com", 5190);
        }
        int colon = s.lastIndexOf(':');
        if (colon > 0 && colon < s.length() - 1) {
            String h = s.substring(0, colon).trim();
            String pRaw = s.substring(colon + 1).trim();
            try {
                return new HostPort(h, Integer.parseInt(pRaw));
            } catch (NumberFormatException ignored) {
                AppLogger.logWarn("NET", "Invalid reconnect port in host string: '" + pRaw + "'", ignored);
            }
        }
        return new HostPort(s, 5190);
    }

}

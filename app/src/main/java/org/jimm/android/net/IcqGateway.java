package org.jimm.android.net;

import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.media.RingtoneManager;
import android.net.Uri;
import android.os.Build;

import androidx.preference.PreferenceManager;

import org.jimm.android.ChatActivity;
import org.jimm.android.R;
import org.jimm.android.FileOfferReceiver;
import org.jimm.android.logging.AppLogger;
import org.jimm.android.model.ChatMessage;
import org.jimm.android.model.Contact;
import org.jimm.android.state.AppState;
import org.jimm.legacy.protocol.FromIcqSrvPacket;
import org.jimm.legacy.protocol.Packet;
import org.jimm.legacy.protocol.ProtocolException;
import org.jimm.legacy.protocol.SnacPacket;
import org.jimm.legacy.protocol.ToIcqSrvPacket;
import org.jimm.legacy.transport.LegacyIcqSession;
import org.jimm.legacy.transport.MainSession;

import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

public final class IcqGateway {
    private static final byte[] CLI_SETICBM_DATA = new byte[] {
            0x00, 0x00, 0x00, 0x00, 0x00, 0x0B, 0x1F, 0x40,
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
    private static final byte[] CAP_UTF8 = hex("09,46,13,4E,4C,7F,11,D1,82,22,44,45,53,54,00,00");
    private static final byte[] CAP_VERSION = hex("2A,4A,69,6D,6D,20,32,30,00,00,00,00,00,00,00,00");
        private static final byte[] CAP_OLD_HEAD = hex("09,46");
        private static final byte[] CAP_OLD_TAIL = hex("4C,7F,11,D1,82,22,44,45,53,54,00,00");
        private static final byte[] XSTATUS_CONSTS = hex(
            "63,62,73,37,A0,3F,49,FF,80,E5,F7,09,CD,E0,A4,EE," +
            "5A,58,1E,A1,E5,80,43,0C,A0,6F,61,22,98,B7,E4,C7," +
            "83,C9,B7,8E,77,E7,43,78,B2,C5,FB,6C,FC,C3,5B,EC," +
            "E6,01,E4,1C,33,73,4B,D1,BC,06,81,1D,6C,32,3D,81," +
            "8C,50,DB,AE,81,ED,47,86,AC,CA,16,CC,32,13,C7,B7," +
            "3F,B0,BD,36,AF,3B,4A,60,9E,EF,CF,19,0F,6A,5A,7F," +
            "F8,E8,D7,B2,82,C4,41,42,90,F8,10,C6,CE,0A,89,A6," +
            "80,53,7D,E2,A4,67,4A,76,B3,54,6D,FD,07,5F,5E,C6," +
            "F1,8A,B5,2E,DC,57,49,1D,99,DC,64,44,50,24,57,AF," +
            "1B,78,AE,31,FA,0B,4D,38,93,D1,99,7E,EE,AF,B2,18," +
            "61,BE,E0,DD,8B,DD,47,5D,8D,EE,5F,4B,AA,CF,19,A7," +
            "48,8E,14,89,8A,CA,4A,08,82,AA,77,CE,7A,16,52,08," +
            "10,7A,9A,18,12,32,4D,A4,B6,CD,08,79,DB,78,0F,09," +
            "6F,49,30,98,4F,7C,4A,FF,A2,76,34,A0,3B,CE,AE,A7," +
            "12,92,E5,50,1B,64,4F,66,B2,06,B2,9A,F3,78,E4,8D," +
            "D4,A6,11,D0,8F,01,4E,C0,92,23,C5,B6,BE,C6,CC,F0," +
            "60,9D,52,F8,A2,9A,49,A6,B2,A0,25,24,C5,E9,D2,60," +
            "1F,7A,40,71,BF,3B,4E,60,BC,32,4C,57,87,B0,4C,F1," +
            "78,5E,8C,48,40,D3,4C,65,88,6F,04,CF,3F,3F,43,DF," +
            "A6,ED,55,7E,6B,F7,44,D4,A5,D4,D2,E7,D9,5C,E8,1F," +
            "12,D0,7E,3E,F8,85,48,9E,8E,97,A7,2A,65,51,E5,8D," +
            "BA,74,DB,3E,9E,24,43,4B,87,B6,2F,6B,8D,FE,E5,0F," +
            "63,4F,6B,D8,AD,D2,4A,A1,AA,B9,11,5B,C2,6D,05,A1," +
            "01,D8,D7,EE,AC,3B,49,2A,A5,8D,D3,D8,77,E6,6B,92," +
            "2C,E0,E4,E5,7C,64,43,70,9C,3A,7A,1C,E8,78,A7,DC," +
            "10,11,17,C9,A3,B0,40,F9,81,AC,49,E1,59,FB,D5,D4," +
            "16,0C,60,BB,DD,44,43,F3,91,40,05,0F,00,E6,C0,09," +
            "64,43,C6,AF,22,60,45,17,B5,8C,D7,DF,8E,29,03,52," +
            "16,F5,B7,6F,A9,D2,40,35,8C,C5,C0,84,70,3C,98,FA," +
            "63,14,36,FF,3F,8A,40,D0,A5,CB,7B,66,E0,51,B3,64," +
            "B7,08,67,F5,38,25,43,27,A1,FF,CF,4C,C1,93,97,97," +
            "DD,CF,0E,A9,71,95,40,48,A9,C6,41,32,06,D6,F2,80," +
            "3F,B0,BD,36,AF,3B,4A,60,9E,EF,CF,19,0F,6A,5A,7E," +
            "E6,01,E4,1C,33,73,4B,D1,BC,06,81,1D,6C,32,3D,82," +
            "D4,E2,B0,BA,33,4E,4F,A5,98,D0,11,7D,BF,4D,3C,C8," +
            "00,72,D9,08,4A,D1,43,DD,91,99,6F,02,69,66,02,6F"
        );
            private static final String[] XSTATUS_NAMES = {
                "Angry", "Duck", "Tired", "Party", "Beer", "Thinking",
                "Eating", "TV", "Friends", "Coffee", "Music", "Business",
                "Camera", "Funny", "Phone", "Games", "College", "Shopping",
                "Sick", "Sleeping", "Surfing", "Internet", "Engineering", "Typing",
                "Unknown", "PPC", "Mobile", "Man", "WC", "Question",
                "Way", "Heart", "Cigarette", "Sex", "Search", "Diary"
            };

    private static final int SEARCH_TLV_UIN = 0x0136;
    private static final int SEARCH_TLV_NICK = 0x0154;
    private static final int SEARCH_TLV_ONLY_ONLINE = 0x0230;
    private static final int ROSTER_ACK_TIMEOUT_MS = 10_000;
    private static final String FILE_OFFER_CHANNEL_ID = "file_offers";
    private static final String MESSAGE_CHANNEL_ID = "incoming_messages";
    private static final int MESSAGE_NOTIFICATION_ID = 1;
    private static final AtomicInteger offerNotifId = new AtomicInteger(1000);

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

    /** Called by {@link FileOfferReceiver} when the user taps Accept in the notification. */
    public static void acceptFileOffer(String offerId) {
        PendingFileOffer offer = pendingOffers.remove(offerId);
        if (offer != null) {
            offer.accept();
        }
    }

    /** Called by {@link FileOfferReceiver} when the user taps Reject in the notification. */
    public static void rejectFileOffer(String offerId) {
        PendingFileOffer offer = pendingOffers.remove(offerId);
        if (offer != null) {
            offer.reject();
        }
    }

    public static void clearMessageNotification(Context context, String uin) {
        if (context == null || uin == null || uin.length() == 0) {
            return;
        }
        try {
            NotificationManager nm = (NotificationManager) context.getApplicationContext()
                    .getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm != null) {
                nm.cancel(uin, MESSAGE_NOTIFICATION_ID);
            }
        } catch (Exception ignored) {
            // Notification cleanup should never break chat open flow.
        }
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
    public interface NetworkDisconnectDelegate {
        void onNetworkDisconnect();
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
        void onComplete(String error);
    }

    public static final class UserInfo {
        private final String uin;
        private String nick = "";
        private String firstName = "";
        private String lastName = "";
        private String email = "";
        private String city = "";
        private String state = "";
        private String homePhone = "";
        private String workPhone = "";
        private String cellPhone = "";
        private String homePage = "";
        private String age = "";
        private String gender = "";
        private String birthday = "";

        public UserInfo(String uin) {
            this.uin = uin == null ? "" : uin;
        }

        public String getUin() { return uin; }
        public String getNick() { return nick; }
        public String getFirstName() { return firstName; }
        public String getLastName() { return lastName; }
        public String getEmail() { return email; }
        public String getCity() { return city; }
        public String getState() { return state; }
        public String getHomePhone() { return homePhone; }
        public String getWorkPhone() { return workPhone; }
        public String getCellPhone() { return cellPhone; }
        public String getHomePage() { return homePage; }
        public String getAge() { return age; }
        public String getGender() { return gender; }
        public String getBirthday() { return birthday; }

        public void setNick(String nick) { this.nick = nick == null ? "" : nick; }
        public void setFirstName(String firstName) { this.firstName = firstName == null ? "" : firstName; }
        public void setLastName(String lastName) { this.lastName = lastName == null ? "" : lastName; }
        public void setEmail(String email) { this.email = email == null ? "" : email; }
        public void setCity(String city) { this.city = city == null ? "" : city; }
        public void setState(String state) { this.state = state == null ? "" : state; }
        public void setHomePhone(String homePhone) { this.homePhone = homePhone == null ? "" : homePhone; }
        public void setWorkPhone(String workPhone) { this.workPhone = workPhone == null ? "" : workPhone; }
        public void setCellPhone(String cellPhone) { this.cellPhone = cellPhone == null ? "" : cellPhone; }
        public void setHomePage(String homePage) { this.homePage = homePage == null ? "" : homePage; }
        public void setAge(String age) { this.age = age == null ? "" : age; }
        public void setGender(String gender) { this.gender = gender == null ? "" : gender; }
        public void setBirthday(String birthday) { this.birthday = birthday == null ? "" : birthday; }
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
    private MainSession mainSession;
    private String selfUin = "";
    private final Random random = new Random();
    private final Object searchLock = new Object();
    private SearchCallback pendingSearchCallback;
    private final List<SearchResult> pendingSearchResults = new ArrayList<>();
    private final Object userInfoLock = new Object();
    private UserInfoCallback pendingUserInfoCallback;
    private UserInfo pendingUserInfo;
    private String pendingUserInfoUin = "";
    private long pendingUserInfoStartedAtMs;
    private final Object profileSaveLock = new Object();
    private PendingProfileSave pendingProfileSave;
    private final Object rosterAckLock = new Object();
    private PendingRosterAck pendingRosterAck;
    private final Object startupLock = new Object();
    private final Object bootstrapSearchLock = new Object();
    private boolean startupReady;
    private boolean startupHandshakeStarted;
    private String startupFailure;
    private volatile boolean bootstrapSearchPending;
    private DirectFileTransferReceiver directFileTransferReceiver;
    private int localDcPort;

    private static final class PendingRosterAck {
        final String action;
        int resultCode = -1;
        boolean completed;

        PendingRosterAck(String action) {
            this.action = action;
        }
    }

    private static final class PendingProfileSave {
        int resultCode = -1;
        boolean completed;
    }

    private IcqGateway(Context context) {
        this.appContext = context.getApplicationContext();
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

    public synchronized void startMainSession(LegacyIcqSession.AuthCookie authCookie, String uin, int timeoutMs) throws IOException, ProtocolException {
        stopMainSession();

        HostPort hp = parseHostPort(authCookie.getServer());
        selfUin = uin == null ? "" : uin;

        mainSession = new MainSession();
        installStartupHandlers();

        mainSession.connectWithCookie(hp.host, hp.port, timeoutMs, authCookie.getCookie());
        resetStartupState();
        sendInitialSnacs();
        awaitStartupReady(timeoutMs);
        installMainHandlers();
        // Some legacy BOS servers reset the socket if we send buddy registration
        // right after startup handshake; skip this eager packet for compatibility.
        AppLogger.log("STATUS", "Skip eager buddy list registration during startup");

        AppState st = AppState.get(appContext);
        st.setConnected(true);
        st.setServer(authCookie.getServer());
        st.setCurrentUin(selfUin);
        st.save(appContext);
        AppLogger.log("NET", "Main session connected: " + authCookie.getServer());
    }

    public synchronized void stopMainSession() {
        if (mainSession == null) {
            return;
        }
        try {
            mainSession.disconnect();
        } catch (IOException ignored) {
            AppLogger.logWarn("NET", "Failed to disconnect main session cleanly", ignored);
        }
        mainSession = null;

        AppState st = AppState.get(appContext);
        for (Contact c : st.getContacts()) {
            c.setStatus("Offline");
        }
        st.setConnected(false);
        st.save(appContext);
        stopDirectFileReceiver();
        clearPendingRosterAck();
        AppLogger.log("NET", "Main session stopped");
        ContactStatusDelegate cd = contactStatusDelegate;
        if (cd != null) {
            cd.onStatusChanged("");
        }
    }

    private void installStartupHandlers() {
        mainSession.getDispatcher().setSnacHandler(packet -> {
            AppLogger.log("STARTUP", "<- family=" + hexWord(packet.getFamily()) + " cmd=" + hexWord(packet.getCommand()) + " len=" + (packet.getData() == null ? 0 : packet.getData().length));
            handleStartupSnac(packet);
        });
        mainSession.getDispatcher().setFromIcqSrvHandler(packet -> {
            AppLogger.log("STARTUP", "<- icqsrv subcmd=" + hexWord(packet.getSubcommand()) + " len=" + (packet.getData() == null ? 0 : packet.getData().length));
            if (packet.getSubcommand() == FromIcqSrvPacket.SRV_META_SUBCMD && bootstrapSearchPending) {
                handleBootstrapSearchMeta(packet);
            }
        });
        mainSession.getDispatcher().setDisconnectHandler(packet -> {
            AppLogger.log("NET", "Disconnect packet received during startup");
            failStartup("Main session disconnected during startup");
        });
    }

    private void handleStartupSnac(SnacPacket packet) {
        if (packet == null) {
            return;
        }
        int family = packet.getFamily();
        int command = packet.getCommand();
        if (family == 0x000B && command == 0x0001) {
            AppLogger.log("STARTUP", "Startup handshake complete on BOS service ready SNAC");
            markStartupReady();
            maybeStartDirectReceiverAfterBootstrap();
        }
    }

    private void installMainHandlers() {
        mainSession.getDispatcher().setSnacHandler(this::handleSnac);
        mainSession.getDispatcher().setFromIcqSrvHandler(this::handleFromIcqSrv);
        mainSession.getDispatcher().setDisconnectHandler(packet -> {
            AppLogger.log("NET", "Disconnect packet received");
            failStartup("Main session disconnected during startup");
            AppState st = AppState.get(appContext);
            for (Contact c : st.getContacts()) {
                c.setStatus("Offline");
            }
            st.setConnected(false);
            st.save(appContext);
            stopDirectFileReceiver();
            ContactStatusDelegate cd = contactStatusDelegate;
            if (cd != null) {
                cd.onStatusChanged("");
            }
            for (NetworkDisconnectDelegate nd : networkDisconnectDelegates) {
                try {
                    nd.onNetworkDisconnect();
                } catch (Throwable t) {
                    AppLogger.logWarn("NET", "Disconnect delegate failed", t);
                }
            }
        });
    }

    public synchronized void sendTextMessage(String toUin, String text) throws IOException {
        if (mainSession == null || !mainSession.isConnected()) {
            throw new IOException("Main session is not connected");
        }

        byte[] uinRaw = toUin.getBytes(StandardCharsets.ISO_8859_1);
        byte[] textRaw = text.getBytes(StandardCharsets.ISO_8859_1);

        ByteArrayOutputStream buf = new ByteArrayOutputStream();
        writeDword(buf, random.nextInt(), true);
        writeDword(buf, 0x00000001, true);
        writeWord(buf, 0x0001, true);
        buf.write(uinRaw.length & 0xFF);
        buf.write(uinRaw, 0, uinRaw.length);

        ByteArrayOutputStream tlv2 = new ByteArrayOutputStream();
        writeWord(tlv2, 0x0501, true);
        writeWord(tlv2, 0x0001, true);
        tlv2.write(0x01);
        writeWord(tlv2, 0x0101, true);
        writeWord(tlv2, 4 + textRaw.length, true);
        writeDword(tlv2, 0x00000000, true);
        tlv2.write(textRaw, 0, textRaw.length);

        writeTlv(buf, 0x0002, tlv2.toByteArray());
        writeTlv(buf, 0x0006, new byte[0]);

        SnacPacket packet = new SnacPacket(0x0004, 0x0006, 0, new byte[0], buf.toByteArray());
        packet.setSequence(mainSession.getSession().nextFlapSequence());
        mainSession.sendPacket(packet);

        AppState st = AppState.get(appContext);
        st.addMessage(new ChatMessage(toUin, text, System.currentTimeMillis(), false, true));
        st.save(appContext);
        AppLogger.log("MSG", "Outgoing message to " + toUin + ": " + text);
    }

    public synchronized void sendDirectFile(Contact contact, String filePath, String description) throws IOException {
        ensureConnected();
        if (contact == null) {
            throw new IOException("Contact is not selected");
        }
        File file = new File(filePath == null ? "" : filePath.trim());
        if (!file.isFile()) {
            throw new IOException("File not found: " + file.getAbsolutePath());
        }
        if (file.length() > Integer.MAX_VALUE) {
            throw new IOException("File is too large");
        }
        if (contact.getDcPort() <= 0) {
            throw new IOException("Contact has no DC endpoint");
        }

        sendTextMessage(contact.getUin(), "[File transfer] " + file.getName() + " (" + file.length() + " bytes)" +
                ((description == null || description.trim().isEmpty()) ? "" : " - " + description.trim()));

        DirectFileTransferSender sender = new DirectFileTransferSender(selfUin, contact);
        sender.sendFile(file);
        AppLogger.log("FILE", "Direct file transfer completed: to=" + contact.getUin() + ", file=" + file.getName() + ", size=" + file.length());
    }

    public synchronized void searchUsers(String query, SearchCallback callback) throws IOException {
        if (mainSession == null || !mainSession.isConnected()) {
            callback.onComplete(new ArrayList<>(), "Not connected");
            return;
        }
        String normalized = query == null ? "" : query.trim();
        if (normalized.isEmpty()) {
            callback.onComplete(new ArrayList<>(), null);
            return;
        }

        synchronized (searchLock) {
            pendingSearchCallback = callback;
            pendingSearchResults.clear();
        }

        if (bootstrapSearchPending) {
            AppLogger.log("SEARCH", "Deferring user search until bootstrap search completes: '" + normalized + "'");
            new Thread(() -> awaitBootstrapAndSendSearch(normalized, callback), "deferred-search").start();
            return;
        }

        dispatchSearchRequest(normalized, callback);
    }

    private void awaitBootstrapAndSendSearch(String normalized, SearchCallback callback) {
        long deadline = System.currentTimeMillis() + 5_000L;
        synchronized (bootstrapSearchLock) {
            while (bootstrapSearchPending) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    break;
                }
                try {
                    bootstrapSearchLock.wait(remaining);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    break;
                }
            }
        }
        try {
            dispatchSearchRequest(normalized, callback);
        } catch (IOException io) {
            synchronized (searchLock) {
                pendingSearchCallback = null;
                pendingSearchResults.clear();
            }
            String message = io.getMessage() == null ? "Network error" : io.getMessage();
            if (message.toLowerCase().contains("broken pipe")) {
                message = "Connection lost";
            }
            AppLogger.logError("SEARCH", "Deferred server search failed for '" + normalized + "'", io);
            callback.onComplete(new ArrayList<>(), message);
        }
    }

    private synchronized void dispatchSearchRequest(String normalized, SearchCallback callback) throws IOException {
        if (mainSession == null || !mainSession.isConnected()) {
            throw new IOException("Not connected");
        }

        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        if (normalized.matches("\\d+")) {
            writeWord(payload, 0x0569, false);
            writeWord(payload, SEARCH_TLV_UIN, false);
            writeWord(payload, 0x0004, false);
            writeDword(payload, (int) Long.parseLong(normalized), false);
        } else {
            writeWord(payload, 0x055F, true);
            writeAsciizSearchTlv(payload, SEARCH_TLV_NICK, normalized);
        }
        writeWord(payload, SEARCH_TLV_ONLY_ONLINE, false);
        writeWord(payload, 1, false);
        payload.write(0);

        ToIcqSrvPacket packet = mainSession.getSession().buildToIcqSrvPacket(0x0002, selfUin, ToIcqSrvPacket.CLI_META_SUBCMD, payload.toByteArray());
        try {
            mainSession.sendPacket(packet);
        } catch (IOException io) {
            synchronized (searchLock) {
                pendingSearchCallback = null;
                pendingSearchResults.clear();
            }
            String message = io.getMessage() == null ? "Network error" : io.getMessage();
            if (message.toLowerCase().contains("broken pipe")) {
                message = "Connection lost";
            }
            AppLogger.logError("SEARCH", "Failed to send server search for '" + normalized + "'", io);
            callback.onComplete(new ArrayList<>(), message);
            return;
        }
        AppLogger.log("SEARCH", "Server search requested: '" + normalized + "'");
    }

    public synchronized void requestUserInfo(String uin, UserInfoCallback callback) throws IOException {
        ensureConnected();
        if (uin == null || !uin.matches("\\d+")) {
            callback.onComplete(null, "Invalid UIN");
            return;
        }

        byte[] payload = new byte[6];
        putWordLE(payload, 0, ToIcqSrvPacket.CLI_META_REQMOREINFO_TYPE);
        putDwordLE(payload, 2, (int) Long.parseLong(uin));

        synchronized (userInfoLock) {
            pendingUserInfoCallback = callback;
            pendingUserInfo = new UserInfo(uin);
            pendingUserInfoUin = uin;
            pendingUserInfoStartedAtMs = System.currentTimeMillis();
        }

        ToIcqSrvPacket packet = mainSession.getSession().buildToIcqSrvPacket(0x0002, selfUin, ToIcqSrvPacket.CLI_META_SUBCMD, payload);
        mainSession.sendPacket(packet);
        AppLogger.log("INFO", "User info request sent: " + uin);
    }

    public synchronized void requestOwnProfile(UserInfoCallback callback) throws IOException {
        if (selfUin == null || !selfUin.matches("\\d+")) {
            callback.onComplete(null, "Current UIN is not set");
            return;
        }
        requestUserInfo(selfUin, callback);
    }

    public synchronized void saveOwnProfile(UserInfo profile, SaveProfileCallback callback) throws IOException {
        ensureConnected();
        if (profile == null) {
            callback.onComplete("Profile is empty");
            return;
        }

        beginProfileSaveWait();
        try {
            ByteArrayOutputStream payload = new ByteArrayOutputStream();
            writeWord(payload, ToIcqSrvPacket.CLI_SET_FULLINFO, false);

            writeAsciizMetaTlv(payload, 0x0154, profile.nick);
            writeAsciizMetaTlv(payload, 0x0140, profile.firstName);
            writeAsciizMetaTlv(payload, 0x014A, profile.lastName);
            writeAsciizMetaTlv(payload, 0x0190, profile.city);
            writeAsciizMetaTlv(payload, 0x015E, profile.email);
            writeBirthdayMetaTlv(payload, profile.birthday);

            writeWord(payload, 0x017C, false);
            writeWord(payload, 1, false);
            payload.write(parseGender(profile.gender));

            writeAsciizMetaTlv(payload, 0x028A, profile.cellPhone);
            writeAsciizMetaTlv(payload, 0x0276, profile.homePhone);
            writeAsciizMetaTlv(payload, 0x02C6, profile.workPhone);

            ToIcqSrvPacket packet = mainSession.getSession().buildToIcqSrvPacket(0x0002, selfUin, ToIcqSrvPacket.CLI_META_SUBCMD, payload.toByteArray());
            mainSession.sendPacket(packet);

            String error = awaitProfileSaveAck();
            callback.onComplete(error);
            AppLogger.log("INFO", error == null ? "Own profile saved" : "Own profile save failed: " + error);
        } finally {
            clearPendingProfileSave();
        }
    }

    public synchronized void requestAuthorization(String uin, String reason) throws IOException {
        ensureConnected();
        byte[] uinRaw = uin.getBytes(StandardCharsets.ISO_8859_1);
        byte[] reasonRaw = (reason == null ? "" : reason).getBytes(StandardCharsets.ISO_8859_1);
        byte[] buf = new byte[1 + uinRaw.length + 2 + reasonRaw.length + 2];
        int marker = 0;
        buf[marker++] = (byte) uinRaw.length;
        System.arraycopy(uinRaw, 0, buf, marker, uinRaw.length);
        marker += uinRaw.length;
        putWord(buf, marker, reasonRaw.length);
        marker += 2;
        System.arraycopy(reasonRaw, 0, buf, marker, reasonRaw.length);
        marker += reasonRaw.length;
        putWord(buf, marker, 0x0000);

        sendSnac(0x0013, 0x0018, buf);
        AppLogger.log("AUTH", "Authorization request sent to " + uin + (reasonRaw.length == 0 ? "" : ": " + reason));
    }

    public synchronized void sendAuthorizationReply(String uin, boolean granted, String reason) throws IOException {
        ensureConnected();
        byte[] uinRaw = uin.getBytes(StandardCharsets.ISO_8859_1);
        byte[] reasonRaw = (reason == null ? "" : reason).getBytes(StandardCharsets.ISO_8859_1);
        byte[] buf = new byte[1 + uinRaw.length + 1 + 2 + reasonRaw.length];
        int marker = 0;
        buf[marker++] = (byte) uinRaw.length;
        System.arraycopy(uinRaw, 0, buf, marker, uinRaw.length);
        marker += uinRaw.length;
        buf[marker++] = granted ? (byte) 0x01 : (byte) 0x00;
        putWord(buf, marker, granted ? 0 : reasonRaw.length);
        marker += 2;
        if (!granted && reasonRaw.length > 0) {
            System.arraycopy(reasonRaw, 0, buf, marker, reasonRaw.length);
        }

        sendSnac(0x0013, 0x001A, buf);
        AppLogger.log("AUTH", (granted ? "Authorization granted for " : "Authorization denied for ") + uin);
    }

    public synchronized void removeMyselfFromContactList(String uin) throws IOException {
        ensureConnected();
        byte[] uinRaw = uin.getBytes(StandardCharsets.ISO_8859_1);
        byte[] buf = new byte[1 + uinRaw.length];
        buf[0] = (byte) uinRaw.length;
        System.arraycopy(uinRaw, 0, buf, 1, uinRaw.length);
        sendSnac(0x0013, 0x0016, buf);
        AppLogger.log("AUTH", "Remove-me request sent to " + uin);
    }

    public synchronized void refreshStatus() throws IOException {
        ensureConnected();
        sendClientStatus();
        AppLogger.log("STATUS", "Status refreshed: status=" + AppState.get(appContext).getStatus() + ", xstatus=" + AppState.get(appContext).getXStatus());
    }

    public synchronized void addContactToServer(Contact contact, boolean requestAuth) throws IOException {
        ensureConnected();
        if (contact == null || contact.getUin() == null || !contact.getUin().matches("\\d+")) {
            throw new IOException("Invalid contact UIN");
        }

        ensureServerRosterIds(contact);
        beginRosterAckWait("add contact " + contact.getUin());
        boolean addStartSent = false;
        try {
            sendSnac(0x0013, 0x0011, new byte[0]);
            addStartSent = true;
            sendSnac(0x0013, 0x0008, packRosterBuddy(contact, true, requestAuth));
            awaitRosterAck();

            beginRosterAckWait("sync group " + contact.getServerGroupId());
            sendSnac(0x0013, 0x0009, packRosterGroup(contact.getServerGroupId(), buildGroupItemIds(contact.getServerGroupId(), null)));
            awaitRosterAck();

            if (requestAuth) {
                requestAuthorization(contact.getUin(), "");
            }
            AppLogger.log("ROSTER", "Contact add acked: uin=" + contact.getUin() + ", group=" + contact.getServerGroupId() + ", id=" + contact.getServerItemId());
        } finally {
            if (addStartSent) {
                try {
                    sendSnac(0x0013, 0x0012, new byte[0]);
                } catch (IOException ex) {
                    AppLogger.logError("ROSTER", "Failed to send ADDEND after add", ex);
                }
            }
            clearPendingRosterAck();
        }
    }

    public synchronized void deleteContactFromServer(Contact contact) throws IOException {
        ensureConnected();
        if (contact == null || contact.getUin() == null || !contact.getUin().matches("\\d+")) {
            throw new IOException("Invalid contact UIN");
        }

        ensureServerRosterIds(contact);
        beginRosterAckWait("delete contact " + contact.getUin());
        boolean addStartSent = false;
        try {
            sendSnac(0x0013, 0x0011, new byte[0]);
            addStartSent = true;
            sendSnac(0x0013, 0x000A, packRosterBuddy(contact, false, false));
            awaitRosterAck();

            beginRosterAckWait("sync group " + contact.getServerGroupId());
            sendSnac(0x0013, 0x0009, packRosterGroup(contact.getServerGroupId(), buildGroupItemIds(contact.getServerGroupId(), contact.getServerItemId())));
            awaitRosterAck();

            AppLogger.log("ROSTER", "Contact delete acked: uin=" + contact.getUin() + ", group=" + contact.getServerGroupId() + ", id=" + contact.getServerItemId());
        } finally {
            if (addStartSent) {
                try {
                    sendSnac(0x0013, 0x0012, new byte[0]);
                } catch (IOException ex) {
                    AppLogger.logError("ROSTER", "Failed to send ADDEND after delete", ex);
                }
            }
            clearPendingRosterAck();
        }
    }

    public synchronized void renameContactOnServer(Contact contact, String newName) throws IOException {
        ensureConnected();
        if (contact == null || contact.getUin() == null || !contact.getUin().matches("\\d+")) {
            throw new IOException("Invalid contact UIN");
        }

        ensureServerRosterIds(contact);
        contact.setName(newName == null ? "" : newName);
        beginRosterAckWait("rename contact " + contact.getUin());
        try {
            sendSnac(0x0013, 0x0009, packRosterBuddy(contact, true, false));
            awaitRosterAck();
            AppLogger.log("ROSTER", "Contact rename acked: uin=" + contact.getUin() + ", name=" + contact.getName());
        } finally {
            clearPendingRosterAck();
        }
    }

    public synchronized void setPrivacyRule(String uin, int privacyType, boolean add) throws IOException {
        ensureConnected();
        if (uin == null || !uin.matches("\\d+")) {
            throw new IOException("Invalid UIN");
        }

        int itemId = deterministicPrivacyId(uin, privacyType);
        ByteArrayOutputStream data = new ByteArrayOutputStream();
        writeLenAndString(data, uin, true);
        writeWord(data, 0x0000, true);
        writeWord(data, itemId, true);
        writeWord(data, privacyType, true);
        writeWord(data, 0x0000, true);

        beginRosterAckWait((add ? "add" : "delete") + " privacy rule " + uin + " " + hexWord(privacyType));
        boolean addStartSent = false;
        try {
            sendSnac(0x0013, 0x0011, new byte[0]);
            addStartSent = true;
            sendSnac(0x0013, add ? 0x0008 : 0x000A, data.toByteArray());
            awaitRosterAck();
            AppLogger.log("PRIV", (add ? "Add" : "Delete") + " privacy rule acked: uin=" + uin + ", type=" + hexWord(privacyType));
        } finally {
            if (addStartSent) {
                try {
                    sendSnac(0x0013, 0x0012, new byte[0]);
                } catch (IOException ex) {
                    AppLogger.logError("PRIV", "Failed to send ADDEND after privacy rule update", ex);
                }
            }
            clearPendingRosterAck();
        }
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
        sendBootstrapSearchWarmup();

        AppLogger.log("MSG", "Skip initial offline messages request during main session startup");
    }

    private void completeStartupAfterRoster() throws IOException {
        synchronized (startupLock) {
            if (startupHandshakeStarted) {
                return;
            }
            startupHandshakeStarted = true;
        }

        sendSnac(0x0013, 0x0007, new byte[0]);
        sendClientUserInfo();
        sendSetIcbm();
        sendClientStatus();
        sendSnac(0x0001, 0x0002, CLI_READY_DATA);

        // The legacy server closes the freshly opened main session when offline-message
        // retrieval is requested immediately after CLI_READY. Keep the session stable first;
        // offline sync can be reintroduced later behind a safer trigger.
        AppLogger.log("MSG", "Skip initial offline messages request during main session startup");
        synchronized (startupLock) {
            startupReady = true;
            startupLock.notifyAll();
        }
    }

    private void sendSnac(int family, int command, byte[] data) throws IOException {
        SnacPacket p = new SnacPacket(family, command, command, new byte[0], data == null ? new byte[0] : data);
        p.setSequence(mainSession.getSession().nextFlapSequence());
        mainSession.sendPacket(p);
        AppLogger.log("SNAC", "-> family=" + hexWord(family) + " cmd=" + hexWord(command) + " len=" + (data == null ? 0 : data.length));
    }

    private void handleSnac(SnacPacket packet) {
        int family = packet.getFamily();
        int command = packet.getCommand();
        byte[] data = packet.getData();

        AppLogger.log("SNAC", "<- family=" + hexWord(family) + " cmd=" + hexWord(command) + " len=" + (data == null ? 0 : data.length));

        if (family == 0x0002 && command == 0x0006) {
            AppLogger.log("STATUS", "Routing 0x0002/0x0006 (primary QIP status channel) through status parser");
            handleUserOnline(data);
            return;
        }
        if (family == 0x0003 && command == 0x000B) {
            handleUserOnline(data);
            return;
        }
        if (family == 0x0003 && command == 0x000C) {
            handleUserOffline(data);
            return;
        }
        if (family == 0x0004 && command == 0x0007) {
            handleIncomingMessage(data);
            return;
        }
        if (family == 0x0013 && command == 0x0019) {
            handleAuthorizationRequest(data);
            return;
        }
        if (family == 0x0013 && command == 0x000E) {
            handleRosterUpdateAck(data);
            return;
        }
        if (family == 0x0013 && (command == 0x0006 || command == 0x000F)) {
            handleStartupRosterSignal(command);
            return;
        }
        if (family == 0x0013 && command == 0x001B) {
            handleAuthorizationReply(data);
            return;
        }
        if (family == 0x0013 && command == 0x001C) {
            handleAddedYou(data);
        }
    }

    private void handleFromIcqSrv(FromIcqSrvPacket packet) {
        AppLogger.log("ICQSRV", "<- subcmd=" + hexWord(packet.getSubcommand()) + " len=" + (packet.getData() == null ? 0 : packet.getData().length));
        if (packet.getSubcommand() == FromIcqSrvPacket.SRV_META_SUBCMD) {
            if (bootstrapSearchPending && !hasPendingUserInfo()) {
                if (handleBootstrapSearchMeta(packet)) {
                    return;
                }
            }
            if (handleMetaSetFullInfoAck(packet)) {
                return;
            }
            if (isLikelySearchMeta(packet)) {
                handleSearchMeta(packet);
            } else if (hasPendingUserInfo()) {
                handleUserInfoMeta(packet);
            } else {
                handleSearchMeta(packet);
            }
            return;
        }
        if (packet.getSubcommand() == FromIcqSrvPacket.SRV_DONEOFFLINEMSGS_SUBCMD) {
            acknowledgeOfflineMessages();
            return;
        }
        if (packet.getSubcommand() != FromIcqSrvPacket.SRV_OFFLINEMSG_SUBCMD) {
            return;
        }
        byte[] buf = packet.getData();
        if (buf == null || buf.length <= 14) {
            return;
        }
        long uinRaw = getDwordLE(buf, 0) & 0xFFFFFFFFL;
        String fromUin = String.valueOf(uinRaw);
        int textLen = getWordLE(buf, 12);
        if (14 + textLen > buf.length) {
            return;
        }
        String text = new String(buf, 14, textLen, StandardCharsets.ISO_8859_1).replace('\r', '\n');
        onIncomingText(fromUin, text);
    }

    private boolean hasPendingUserInfo() {
        synchronized (userInfoLock) {
            if (pendingUserInfoCallback == null) {
                return false;
            }
            if (pendingUserInfoStartedAtMs > 0 && (System.currentTimeMillis() - pendingUserInfoStartedAtMs) > 20_000L) {
                AppLogger.log("INFO", "Pending user info callback expired");
                pendingUserInfoCallback = null;
                pendingUserInfo = null;
                pendingUserInfoUin = "";
                pendingUserInfoStartedAtMs = 0L;
                return false;
            }
            return true;
        }
    }

    private boolean isLikelySearchMeta(FromIcqSrvPacket packet) {
        byte[] data = packet.getData();
        if (data == null || data.length < 2) {
            return false;
        }
        int replyType = getWord(data, 0);
        return replyType == 0xA401 || replyType == 0xAE01;
    }

    private void handleUserInfoMeta(FromIcqSrvPacket packet) {
        byte[] data = packet.getData();
        if (data == null || data.length < 3) {
            finishUserInfo(null, "Empty user info response");
            return;
        }

        int marker = 0;
        int type = getWordLE(data, marker);
        marker += 2;
        int successByte = getByte(data, marker);
        marker += 1;

        UserInfo info;
        synchronized (userInfoLock) {
            info = pendingUserInfo;
        }
        if (info == null) {
            finishUserInfo(null, "User info state lost");
            return;
        }

        try {
            if (type == 0x00C8) {
                info.nick = readAsciizLE(data, marker);
                marker += skipAsciizLE(data, marker);
                info.firstName = readAsciizLE(data, marker);
                marker += skipAsciizLE(data, marker);
                info.lastName = readAsciizLE(data, marker);
                marker += skipAsciizLE(data, marker);
                info.email = readAsciizLE(data, marker);
                marker += skipAsciizLE(data, marker);
                info.city = readAsciizLE(data, marker);
                marker += skipAsciizLE(data, marker);
                info.state = readAsciizLE(data, marker);
                marker += skipAsciizLE(data, marker);
                info.homePhone = readAsciizLE(data, marker);
                marker += skipAsciizLE(data, marker);
                marker += skipAsciizLE(data, marker); // fax
                marker += skipAsciizLE(data, marker); // address
                info.cellPhone = readAsciizLE(data, marker);
            } else if (type == 0x00DC) {
                if (marker + 2 <= data.length) {
                    int age = getWordLE(data, marker);
                    info.age = age == 0 ? "" : String.valueOf(age);
                    marker += 2;
                }
                if (marker < data.length) {
                    info.gender = mapGender(getByte(data, marker));
                    marker += 1;
                }
                info.homePage = readAsciizLE(data, marker);
                marker += skipAsciizLE(data, marker);
                if (marker + 4 <= data.length) {
                    int year = getWordLE(data, marker);
                    marker += 2;
                    int month = getByte(data, marker);
                    marker += 1;
                    int day = getByte(data, marker);
                    if (year > 0 && month > 0 && day > 0) {
                        info.birthday = String.format("%02d.%02d.%04d", day, month, year);
                    }
                }
            } else if (type == 0x00FA) {
                if (successByte != 0x0A) {
                    finishUserInfo(null, "User not found");
                    return;
                }
                finishUserInfo(info, null);
                return;
            }
        } catch (Exception ex) {
            AppLogger.logError("INFO", "Failed to parse user info response", ex);
            finishUserInfo(null, "Failed to parse user info: " + ex.getMessage());
            return;
        }
    }

    private void handleSearchMeta(FromIcqSrvPacket packet) {
        SearchCallback callback;
        synchronized (searchLock) {
            callback = pendingSearchCallback;
        }
        if (callback == null) {
            return;
        }

        byte[] data = packet.getData();
        AppLogger.log("SEARCH", "handleSearchMeta: dataLen=" + (data == null ? 0 : data.length)
                + (data != null && data.length >= 4 ? " bytes=[" + String.format("%02X %02X %02X %02X", data[0]&0xFF, data[1]&0xFF, data[2]&0xFF, data[3]&0xFF) + "]" : ""));
        if (data == null || data.length < 2) {
            finishSearch(new ArrayList<>(), "Empty search response");
            return;
        }

        int marker = 0;
        int replyType = getWord(data, marker);
        marker += 2;
        boolean isLast = replyType == 0xAE01;
        AppLogger.log("SEARCH", "handleSearchMeta: replyType=" + hexWord(replyType) + " isLast=" + isLast);
        if (replyType != 0xA401 && replyType != 0xAE01) {
            finishSearch(new ArrayList<>(), "Unexpected search reply " + hexWord(replyType));
            return;
        }
        int successByte = marker < data.length ? getByte(data, marker) : -1;
        AppLogger.log("SEARCH", "handleSearchMeta: successByte=" + String.format("0x%02X", successByte));
        if (successByte != 0x0A) {
            // No (more) results
            finishSearch(copySearchResults(), successByte == -1 ? "Empty response" : null);
            return;
        }

        marker += 3;
        if (marker + 4 > data.length) {
            finishSearch(copySearchResults(), "Corrupted search response");
            return;
        }

        String uin = String.valueOf(getDwordLE(data, marker) & 0xFFFFFFFFL);
        marker += 4;
        String nick = readSearchString(data, marker);
        marker += 2 + getWordLE(data, marker);
        String firstName = readSearchString(data, marker);
        marker += 2 + getWordLE(data, marker);
        String lastName = readSearchString(data, marker);
        marker += 2 + getWordLE(data, marker);
        String email = readSearchString(data, marker);
        marker += 2 + getWordLE(data, marker);
        if (marker + 4 > data.length) {
            finishSearch(copySearchResults(), "Corrupted search payload");
            return;
        }
        boolean requiresAuthorization = getByte(data, marker) == 0;
        marker += 1;
        String status = mapStatus(getWordLE(data, marker));
        addSearchResult(new SearchResult(uin, nick, (firstName + " " + lastName).trim(), email, requiresAuthorization, status));

        if (isLast) {
            finishSearch(copySearchResults(), null);
        }
    }

    private void handleUserOnline(byte[] buf) {
        if (buf == null || buf.length < 4) {
            AppLogger.log("NET", "handleUserOnline: buf too short len=" + (buf == null ? 0 : buf.length));
            return;
        }
        int uinLen = getByte(buf, 0);
        if (buf.length < 1 + uinLen + 2 + 2) {
            AppLogger.log("NET", "handleUserOnline: buf too short for UIN uinLen=" + uinLen + " bufLen=" + buf.length);
            return;
        }
        String uin = new String(buf, 1, uinLen, StandardCharsets.ISO_8859_1);
        AppLogger.log("NET", "handleUserOnline: uin='" + uin + "' bufLen=" + buf.length);
        boolean traceStatus = "100002".equals(uin) || "100005".equals(uin);
        if (traceStatus) {
            AppLogger.log("STATUS", "TRACE packet for " + uin + ": " + toHex(buf));
        }
        AppState st = AppState.get(appContext);
        Contact contact = st.findContact(uin);
        if (contact == null) {
            contact = new Contact(uin, "User " + uin, "Online", true);
            st.addContact(contact);
        }
        int marker = 1 + uinLen + 2;
        int tlvCount = getWord(buf, marker);
        marker += 2;
        String status = "Online";
        String qipStatus = null;
        String xStatus = "None";
        String xStatusText = "";
        int statusRawCode = 0x0000;
        int statusFlags = 0x0000;
        int statusWordPart = -1;
        byte[] capabilitiesOld = null;
        byte[] capabilitiesNew = null;
        int parsedTlvs = 0;
        boolean extraTlvSeen = false;
        while (marker + 4 <= buf.length && parsedTlvs < 256) {
            if (parsedTlvs >= tlvCount) {
                extraTlvSeen = true;
            }
            if (marker + 4 > buf.length) {
                break;
            }
            int type = getWord(buf, marker);
            int len = getWord(buf, marker + 2);
            marker += 4;
            if (marker + len > buf.length) {
                break;
            }
            if (traceStatus) {
                int previewLen = Math.min(len, 12);
                AppLogger.log("STATUS", "TRACE TLV for " + uin + ": type=" + hexWord(type)
                        + ", len=" + len
                        + ", data=" + toHex(copyBytes(buf, marker, previewLen))
                        + (len > previewLen ? "..." : ""));
            }
            if (type == 0x000A && len >= 4) {
                contact.setDcExternalIp(ipFromDword(getDword(buf, marker)));
            }
            if (type == 0x0006 && len >= 4) {
                int statusRawBe = getDword(buf, marker);
                int statusRawLe = getDwordLE(buf, marker);
                int statusCode = statusRawBe;
                int statusWord = statusRawBe & 0xFFFF;
                statusFlags = (statusRawBe >>> 16) & 0xFFFF;
                statusRawCode = statusCode;
                status = mapStatus(statusWord);
                qipStatus = mapQipStatus(statusWord);
                AppLogger.log("NET", "handleUserOnline: status TLV for " + uin
                    + " rawBE=" + String.format("0x%08X", statusRawBe)
                    + ", rawLE=" + String.format("0x%08X", statusRawLe)
                    + ", flags=" + String.format("0x%04X", statusFlags)
                    + ", statusWord=" + String.format("0x%04X", statusWord));
                AppLogger.log("STATUS", "QIP Status check: uin=" + uin + ", raw="
                        + String.format("0x%08X", statusCode) + ", detected=" + (qipStatus == null ? "none" : qipStatus));
                if (qipStatus != null) {
                    AppLogger.log("STATUS", "QIP Status: uin=" + uin + ", raw="
                            + String.format("0x%08X", statusCode) + ", qipStatus=" + qipStatus);
                }
            } else if (type == 0x0006 && len == 2) {
                int statusWordBe = getWord(buf, marker);
                int statusWordLe = getWordLE(buf, marker);
                statusWordPart = statusWordBe;
                AppLogger.log("NET", "handleUserOnline: status TLV(2) for " + uin
                        + " wordBE=" + String.format("0x%04X", statusWordBe)
                        + ", wordLE=" + String.format("0x%04X", statusWordLe));
            }
            if (type == 0x000D && len > 0) {
                capabilitiesOld = copyBytes(buf, marker, len);
            }
            if (type == 0x0019 && len > 0) {
                capabilitiesNew = copyBytes(buf, marker, len);
            }
            if (type == 0x001D && len > 0) {
                AppLogger.log("NET", "handleUserOnline: xstatus TLV for " + uin + " len=" + len + " raw=" + toHex(copyBytes(buf, marker, len)));
                XStatusData parsed = parseXStatusTlv(buf, marker, len);
                if (parsed != null) {
                    xStatus = parsed.name;
                    xStatusText = parsed.message;
                    AppLogger.log("STATUS", "QIP xStatus TLV: uin=" + uin + ", xStatus=" + xStatus
                            + (xStatusText.isEmpty() ? "" : ", text=" + xStatusText));
                }
            }
            if (type == 0x000C && len >= 21) {
                contact.setDcInternalIp(ipFromBytes(buf, marker));
                contact.setDcPort(getDword(buf, marker + 4));
                contact.setDcType(getByte(buf, marker + 8));
                contact.setDcProtocol(getWord(buf, marker + 9));
                contact.setDcAuthCookie(getDword(buf, marker + 11));
            }
            marker += len;
            parsedTlvs++;
        }

        if (extraTlvSeen) {
            AppLogger.log("STATUS", "handleUserOnline: parsed extra TLVs beyond header count for " + uin
                    + " (declared=" + tlvCount + ", parsed=" + parsedTlvs + ")");
        }

        if (statusWordPart >= 0) {
            int combined = (statusRawCode & 0xFFFF0000) | (statusWordPart & 0xFFFF);
            if (combined != statusRawCode) {
                statusRawCode = combined;
            int combinedWord = statusRawCode & 0xFFFF;
            status = mapStatus(combinedWord);
            qipStatus = mapQipStatus(combinedWord);
                AppLogger.log("STATUS", "QIP Status combined from TLV16: uin=" + uin
                        + ", combinedRaw=" + String.format("0x%08X", statusRawCode)
                        + ", flags=" + String.format("0x%04X", statusFlags)
                        + ", detected=" + (qipStatus == null ? "none" : qipStatus));
                if (qipStatus != null) {
                    AppLogger.log("STATUS", "QIP Status: uin=" + uin + ", raw="
                            + String.format("0x%08X", statusRawCode) + ", qipStatus=" + qipStatus);
                }
            }
        }
        if ("None".equals(xStatus)) {
            int xStatusCode = detectXStatus(capabilitiesOld, capabilitiesNew);
            if (xStatusCode >= 0) {
                xStatus = mapXStatusName(xStatusCode);
                AppLogger.log("STATUS", "QIP xStatus capabilities: uin=" + uin + ", code=" + xStatusCode + ", xStatus=" + xStatus);
            } else {
                AppLogger.log("STATUS", "QIP xStatus not detected: uin=" + uin
                        + ", tlv001D=absent"
                        + ", capsOldLen=" + (capabilitiesOld == null ? 0 : capabilitiesOld.length)
                        + ", capsNewLen=" + (capabilitiesNew == null ? 0 : capabilitiesNew.length)
                        + ", statusRaw=" + String.format("0x%08X", statusRawCode));
            }
        }

        if (qipStatus == null) {
            String inferred = inferQipStatusFromXStatus(xStatus);
            if (inferred != null) {
                qipStatus = inferred;
                AppLogger.log("STATUS", "QIP Status inferred from xStatus: uin=" + uin
                        + ", statusRaw=" + String.format("0x%08X", statusRawCode)
                        + ", xStatus=" + xStatus + ", qipStatus=" + qipStatus);
            }
        }

        if (qipStatus == null) {
            String fromCaps = detectQipStatusFromCapabilities(capabilitiesOld);
            if (fromCaps != null) {
                qipStatus = fromCaps;
                AppLogger.log("STATUS", "QIP Status capabilities: uin=" + uin
                        + ", qipStatus=" + qipStatus
                        + ", capsOldLen=" + (capabilitiesOld == null ? 0 : capabilitiesOld.length));
            }
        }

        if (qipStatus != null) {
            status = qipStatus;
        }

        if (isQipExtraStatus(statusRawCode)) {
            AppLogger.log("STATUS", "QIP extra status code: uin=" + uin + ", raw=" + String.format("0x%08X", statusRawCode) + ", mapped=" + status);
        }
        setContactStatus(uin, status, xStatus, xStatusText, true);
    }

    private void handleUserOffline(byte[] buf) {
        if (buf == null || buf.length < 1) {
            return;
        }
        int uinLen = getByte(buf, 0);
        if (buf.length < 1 + uinLen) {
            return;
        }
        String uin = new String(buf, 1, uinLen, StandardCharsets.ISO_8859_1);
        setContactStatus(uin, "Offline", true);
    }

    private void handleIncomingMessage(byte[] buf) {
        if (buf == null || buf.length < 11) {
            return;
        }
        int marker = 8;
        int format = getWord(buf, marker);
        marker += 2;
        int uinLen = getByte(buf, marker);
        marker += 1;
        if (buf.length < marker + uinLen + 4) {
            return;
        }
        String fromUin = new String(buf, marker, uinLen, StandardCharsets.ISO_8859_1);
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
                    parseFormat2Message(fromUin, msgBuf);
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
        if (message == null || message.length < 4) {
            return;
        }
        String text;
        if (getWord(message, 0) == 0x0002) {
            text = new String(message, 4, message.length - 4, StandardCharsets.UTF_16BE);
        } else {
            text = new String(message, 4, message.length - 4, StandardCharsets.ISO_8859_1);
        }
        onIncomingText(fromUin, text.replace('\r', '\n'));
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

    private void onIncomingText(String fromUin, String text) {
        AppState st = AppState.get(appContext);
        Contact c = st.findContact(fromUin);
        if (c == null) {
            st.addContact(new Contact(fromUin, "User " + fromUin, "Unknown", true));
        }
        st.addMessage(new ChatMessage(fromUin, text, System.currentTimeMillis(), true, false));
        st.save(appContext);
        AppLogger.log("MSG", "Incoming message from " + fromUin + ": " + text);
        showIncomingMessageNotification(fromUin, text);
        IncomingMessageDelegate d = incomingMessageDelegate;
        if (d != null) {
            d.onNewMessage(fromUin);
        }
    }

    private void showIncomingMessageNotification(String fromUin, String text) {
        SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(appContext);
        boolean enabled = prefs.getBoolean("notif_enabled", true);
        if (!enabled) {
            return;
        }
        boolean soundEnabled = prefs.getBoolean("notif_sound", true);
        boolean vibrateEnabled = prefs.getBoolean("notif_vibrate", true);

        NotificationManager nm = (NotificationManager) appContext.getSystemService(Context.NOTIFICATION_SERVICE);
        if (nm == null) {
            return;
        }

        String displayName = fromUin;
        Contact contact = AppState.get(appContext).findContact(fromUin);
        if (contact != null && contact.getName() != null && contact.getName().length() > 0) {
            displayName = contact.getName();
        }

        int piFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            piFlags |= PendingIntent.FLAG_IMMUTABLE;
        }

        Intent openChat = new Intent(appContext, ChatActivity.class)
                .putExtra(ChatActivity.EXTRA_CONTACT_UIN, fromUin)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_CLEAR_TOP);
        PendingIntent openChatPi = PendingIntent.getActivity(
                appContext,
                fromUin.hashCode(),
                openChat,
                piFlags
        );

        android.app.Notification.Builder builder;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel ch = new NotificationChannel(
                    MESSAGE_CHANNEL_ID,
                    "Incoming messages",
                    NotificationManager.IMPORTANCE_HIGH
            );
            ch.enableVibration(vibrateEnabled);
            if (vibrateEnabled) {
                ch.setVibrationPattern(new long[] {0, 220, 120, 220});
            }
            Uri soundUri = soundEnabled
                    ? RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION)
                    : null;
            ch.setSound(soundUri, null);
            nm.createNotificationChannel(ch);
            builder = new android.app.Notification.Builder(appContext, MESSAGE_CHANNEL_ID);
        } else {
            //noinspection deprecation
            builder = new android.app.Notification.Builder(appContext);
            int defaults = 0;
            if (soundEnabled) {
                defaults |= android.app.Notification.DEFAULT_SOUND;
            }
            if (vibrateEnabled) {
                defaults |= android.app.Notification.DEFAULT_VIBRATE;
            }
            if (defaults != 0) {
                //noinspection deprecation
                builder.setDefaults(defaults);
            }
        }

        String body = text == null ? "" : text;
        if (body.length() > 200) {
            body = body.substring(0, 200) + "...";
        }

        builder.setSmallIcon(R.drawable.ic_menu_unread_message)
                .setContentTitle(displayName)
                .setContentText(body)
                .setContentIntent(openChatPi)
                .setAutoCancel(true)
                .setWhen(System.currentTimeMillis());

        nm.notify(fromUin, MESSAGE_NOTIFICATION_ID, builder.build());
    }

    private void setContactStatus(String uin, String status, boolean authorized) {
        setContactStatus(uin, status, "None", "", authorized);
    }

    private void setContactStatus(String uin, String status, String xStatus, String xStatusText, boolean authorized) {
        AppState st = AppState.get(appContext);
        Contact c = st.findContact(uin);
        if (c == null) {
            c = new Contact(uin, "User " + uin, status, authorized);
            st.addContact(c);
        } else {
            c.setStatus(status);
            c.setAuthorized(authorized);
        }
        c.setXStatus(xStatus);
        c.setXStatusText(xStatusText);
        st.save(appContext);
        String xStatusLog = c.getXStatus();
        if (c.getXStatusText() != null && c.getXStatusText().length() > 0) {
            xStatusLog = xStatusLog + " (" + c.getXStatusText() + ")";
        }
        AppLogger.log("NET", "Status update: " + uin + " -> " + status + ", xStatus=" + xStatusLog);
        ContactStatusDelegate cd = contactStatusDelegate;
        if (cd != null) {
            cd.onStatusChanged(uin);
        }
    }

    private static final class XStatusData {
        final String name;
        final String message;

        XStatusData(String name, String message) {
            this.name = name;
            this.message = message;
        }
    }

    private XStatusData parseXStatusTlv(byte[] data, int offset, int len) {
        int end = offset + len;
        int marker = offset;
        int xStatusCode = -1;
        String xStatusMessage = "";
        while (marker + 4 <= end && marker + 4 <= data.length) {
            int bartId = getWord(data, marker);
            int bartFlag = getByte(data, marker + 2);
            int bartLen = getByte(data, marker + 3);
            marker += 4;
            if (marker + bartLen > end || marker + bartLen > data.length) {
                break;
            }
            if (bartId == 0x0002 && bartLen >= 2) {
                int textLen = getWord(data, marker);
                if (textLen > 0 && marker + 2 + textLen <= data.length && marker + 2 + textLen <= end) {
                    xStatusMessage = new String(data, marker + 2, textLen, StandardCharsets.UTF_8);
                }
            } else if (bartId == 0x000E && bartLen > 0) {
                String markerText = new String(data, marker, bartLen, StandardCharsets.ISO_8859_1);
                int moodIdx = markerText.indexOf("icqmood");
                if (moodIdx >= 0) {
                    try {
                        xStatusCode = Integer.parseInt(markerText.substring(moodIdx + 7));
                    } catch (NumberFormatException ignored) {
                        xStatusCode = -1;
                    }
                }
            }
            marker += bartLen;
        }
        if (xStatusCode < 0 && xStatusMessage.length() == 0) {
            return null;
        }
        return new XStatusData(mapXStatusName(xStatusCode), xStatusMessage);
    }

    private String mapXStatusName(int code) {
        if (code < 0) {
            return "None";
        }
        if (code < XSTATUS_NAMES.length) {
            return XSTATUS_NAMES[code];
        }
        return "Mood " + code;
    }

    private int detectXStatus(byte[] capabilitiesOld, byte[] capabilitiesNew) {
        int direct = detectXStatusInCaps(capabilitiesOld);
        if (direct >= 0) {
            return direct;
        }
        if (capabilitiesNew == null || capabilitiesNew.length < 2) {
            return -1;
        }
        byte[] expanded = new byte[(capabilitiesNew.length / 2) * 16];
        int writePos = 0;
        for (int i = 0; i + 1 < capabilitiesNew.length; i += 2) {
            System.arraycopy(CAP_OLD_HEAD, 0, expanded, writePos, CAP_OLD_HEAD.length);
            expanded[writePos + 2] = capabilitiesNew[i];
            expanded[writePos + 3] = capabilitiesNew[i + 1];
            System.arraycopy(CAP_OLD_TAIL, 0, expanded, writePos + 4, CAP_OLD_TAIL.length);
            writePos += 16;
        }
        return detectXStatusInCaps(expanded);
    }

    private int detectXStatusInCaps(byte[] caps) {
        if (caps == null || caps.length < 16) {
            return -1;
        }
        // Some clients prepend/pack capabilities in non-16-byte-aligned blocks.
        // Use a sliding window to avoid missing valid xStatus capability GUIDs.
        for (int i = 0; i + 15 < caps.length; i++) {
            for (int j = 0; j + 15 < XSTATUS_CONSTS.length; j += 16) {
                boolean match = true;
                for (int k = 0; k < 16; k++) {
                    if (caps[i + k] != XSTATUS_CONSTS[j + k]) {
                        match = false;
                        break;
                    }
                }
                if (match) {
                    return j / 16;
                }
            }
        }
        return -1;
    }

    private void handleAuthorizationRequest(byte[] buf) {
        if (buf == null || buf.length < 3) {
            return;
        }
        int marker = 0;
        int uinLen = getByte(buf, marker++);
        if (marker + uinLen + 2 > buf.length) {
            return;
        }
        String uin = new String(buf, marker, uinLen, StandardCharsets.ISO_8859_1);
        marker += uinLen;
        int reasonLen = getWord(buf, marker);
        marker += 2;
        String reason = marker + reasonLen <= buf.length
                ? new String(buf, marker, reasonLen, StandardCharsets.ISO_8859_1)
                : "";
        appendSystemNotice(uin, "Authorization requested" + (reason.isEmpty() ? "" : ": " + reason));
        AppLogger.log("AUTH", "Authorization request from " + uin + (reason.isEmpty() ? "" : ": " + reason));
    }

    private void handleAuthorizationReply(byte[] buf) {
        if (buf == null || buf.length < 2) {
            return;
        }
        int marker = 0;
        int uinLen = getByte(buf, marker++);
        if (marker + uinLen + 1 > buf.length) {
            return;
        }
        String uin = new String(buf, marker, uinLen, StandardCharsets.ISO_8859_1);
        marker += uinLen;
        boolean granted = getByte(buf, marker) == 0x01;
        Contact contact = AppState.get(appContext).findContact(uin);
        if (contact != null && granted) {
            contact.setAuthorized(true);
            AppState.get(appContext).save(appContext);
        }
        appendSystemNotice(uin, granted ? "Authorization granted" : "Authorization denied");
        AppLogger.log("AUTH", "Authorization reply from " + uin + ": " + (granted ? "granted" : "denied"));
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
        if (st.findContact(uin) == null) {
            st.addContact(new Contact(uin, "User " + uin, "Unknown", false));
        }
        st.addMessage(new ChatMessage(uin, text, System.currentTimeMillis(), true, false));
        st.save(appContext);
    }

    private String mapStatus(int raw) {
        if (raw == -1 || raw == 0xFFFFFFFF) return "Offline";

        int s = raw & 0xFFFF;

        if (s == 0x0000) return "Online";
        if (s == 0x0001) return "Away";
        if (s == 0x0002) return "Do not disturb";
        if (s == 0x0004) return "Not available";
        if (s == 0x0010) return "Occupied";
        if (s == 0x0020) return "Free for chat";
        if (s == 0x0100) return "Invisible";

        if ((s & 0x0002) != 0) return "Do not disturb";
        if ((s & 0x0100) != 0) return "Invisible";
        if ((s & 0x0020) != 0) return "Free for chat";
        if ((s & 0x0010) != 0) return "Occupied";
        if ((s & 0x0004) != 0) return "Not available";
        if ((s & 0x0001) != 0) return "Away";
        return "Online";
    }

    private String mapQipStatus(int raw) {
        int s = raw & 0xFFFF;

        int extended = s & 0x7000;
        if (extended == 0x3000) return "Angry";
        if (extended == 0x4000) return "Depression";
        if (extended == 0x5000) return "At home";
        if (extended == 0x6000) return "At work";
        if ((s & 0x2000) != 0) return "Eating";
        return null;
    }

    private String detectQipStatusFromCapabilities(byte[] capabilitiesOld) {
        if (capabilitiesOld == null || capabilitiesOld.length < 16) {
            return null;
        }
        final byte[] marker = hex("B7,07,43,78,F5,0C,77,77,97,77,57,78,50,2D,05");
        for (int i = 0; i + 15 < capabilitiesOld.length; i++) {
            boolean markerMatch = true;
            for (int k = 0; k < marker.length; k++) {
                if (capabilitiesOld[i + k] != marker[k]) {
                    markerMatch = false;
                    break;
                }
            }
            if (!markerMatch) {
                continue;
            }
            int code = capabilitiesOld[i + 15] & 0xFF;
            switch (code) {
                case 0x70:
                    return "Depression";
                case 0x71:
                    return "Angry";
                case 0x72:
                    return "At home";
                case 0x73:
                    return "At work";
                case 0x74:
                    return "Eating";
                case 0x75:
                    return "Free for chat";
                case 0x76:
                    return "At home";
                case 0x77:
                    return "At work";
                case 0x78:
                    return "Eating";
                case 0x79:
                    return "Angry";
                default:
                    AppLogger.log("STATUS", "QIP capabilities marker found with unknown code=0x"
                            + String.format("%02X", code));
                    return null;
            }
        }
        return null;
    }

    private String inferQipStatusFromXStatus(String xStatus) {
        if (xStatus == null || "None".equals(xStatus)) {
            return null;
        }
        if ("Thinking".equals(xStatus)) return "Free for chat";
        if ("Angry".equals(xStatus)) return "Angry";
        if ("Depression".equals(xStatus)) return "Depression";
        if ("At home".equals(xStatus)) return "At home";
        if ("At work".equals(xStatus)) return "At work";
        if ("Eating".equals(xStatus)) return "Eating";
        return null;
    }

    private void sendClientUserInfo() throws IOException {
        ByteArrayOutputStream caps = new ByteArrayOutputStream();
        caps.write(0x00);
        caps.write(0x05);
        caps.write(0x00);
        caps.write(0x00);
        caps.write(CAP_AIM_SERVERRELAY, 0, CAP_AIM_SERVERRELAY.length);
        caps.write(CAP_AIM_ISICQ, 0, CAP_AIM_ISICQ.length);
        caps.write(CAP_ICHAT, 0, CAP_ICHAT.length);
        caps.write(CAP_UTF8, 0, CAP_UTF8.length);
        caps.write(CAP_VERSION, 0, CAP_VERSION.length);
        byte[] packet = caps.toByteArray();
        putWord(packet, 2, packet.length - 4);

        sendSnac(0x0002, 0x0004, packet);
        byte[] shortInfo = new byte[4];
        putDword(shortInfo, 0, 0x00040000);
        sendSnac(0x0002, 0x0004, shortInfo);
    }

    private void sendSetIcbm() throws IOException {
        sendSnac(0x0004, 0x0002, CLI_SETICBM_DATA);
    }

    private void sendClientStatus() throws IOException {
        AppState st = AppState.get(appContext);
        int mappedStatus = mapStatusForSend(st.getStatus());

        ByteArrayOutputStream status = new ByteArrayOutputStream();
        writeWord(status, 0x0006, true);
        writeWord(status, 4, true);

        writeDword(status, mappedStatus, true);
        appendXStatus(status, st.getXStatus());

        byte[] payload = status.toByteArray();
        sendSnac(0x0001, 0x001E, payload);
        // QIP clients may expect status update through Location family as well.
        sendSnac(0x0002, 0x0004, payload);
    }

    private void sendBuddyListRegistration() throws IOException {
        List<Contact> contacts = AppState.get(appContext).getContacts();
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        int count = 0;
        for (Contact contact : contacts) {
            if (contact == null) {
                continue;
            }
            String uin = contact.getUin();
            if (uin == null || !uin.matches("\\d+")) {
                continue;
            }
            byte[] raw = uin.getBytes(StandardCharsets.ISO_8859_1);
            payload.write(raw.length & 0xFF);
            payload.write(raw, 0, raw.length);
            count++;
        }
        if (count == 0) {
            AppLogger.log("STATUS", "No buddy list entries to register for presence updates");
            return;
        }
        sendSnac(0x0003, 0x0004, payload.toByteArray());
        AppLogger.log("STATUS", "Registered buddy list for presence updates: count=" + count);
    }

    private void sendBootstrapSearchWarmup() throws IOException {
        if (selfUin == null || !selfUin.matches("\\d+")) {
            bootstrapSearchPending = false;
            return;
        }
        ByteArrayOutputStream payload = new ByteArrayOutputStream();
        writeWord(payload, 0x0569, false);
        writeWord(payload, SEARCH_TLV_UIN, false);
        writeWord(payload, 0x0004, false);
        writeDword(payload, (int) Long.parseLong(selfUin), false);
        writeWord(payload, SEARCH_TLV_ONLY_ONLINE, false);
        writeWord(payload, 1, false);
        payload.write(1);
        ToIcqSrvPacket packet = mainSession.getSession().buildToIcqSrvPacket(0x0002, selfUin, ToIcqSrvPacket.CLI_META_SUBCMD, payload.toByteArray());
        bootstrapSearchPending = true;
        AppLogger.log("SEARCH", "Bootstrap search warmup packet=" + toHex(packet.toByteArray()));
        mainSession.sendPacket(packet);
        AppLogger.log("SEARCH", "Bootstrap search warmup sent for self UIN");
    }

    private boolean handleBootstrapSearchMeta(FromIcqSrvPacket packet) {
        byte[] data = packet.getData();
        if (data == null || data.length < 3) {
            bootstrapSearchPending = false;
            markStartupReady();
            maybeStartDirectReceiverAfterBootstrap();
            synchronized (bootstrapSearchLock) {
                bootstrapSearchLock.notifyAll();
            }
            return true;
        }
        int replyType = getWord(data, 0);
        if (replyType != 0xA401 && replyType != 0xAE01) {
            return false;
        }
        boolean isLast = replyType == 0xAE01;
        int successByte = getByte(data, 2);
        AppLogger.log("SEARCH", "Bootstrap search reply: type=" + hexWord(replyType) + ", success=" + String.format("0x%02X", successByte));
        if (isLast || successByte != 0x0A) {
            bootstrapSearchPending = false;
            markStartupReady();
            maybeStartDirectReceiverAfterBootstrap();
            synchronized (bootstrapSearchLock) {
                bootstrapSearchLock.notifyAll();
            }
        }
        return true;
    }

    private void markStartupReady() {
        synchronized (startupLock) {
            if (startupReady) {
                return;
            }
            startupReady = true;
            startupLock.notifyAll();
        }
    }

    private synchronized void maybeStartDirectReceiverAfterBootstrap() {
        if (bootstrapSearchPending || mainSession == null || !mainSession.isConnected() || directFileTransferReceiver != null) {
            return;
        }
        startDirectFileReceiver();
    }

    private void appendDirectConnectionInfo(ByteArrayOutputStream status) {
        if (localDcPort <= 0) {
            return;
        }
        byte[] dc = new byte[27];
        putDword(dc, 0, 0); // internal ip placeholder
        putDword(dc, 4, localDcPort);
        dc[8] = 0x04; // tcp flags
        putWord(dc, 9, 0x0008);
        putDword(dc, 11, random.nextInt()); // auth cookie
        putDword(dc, 15, 0x00000000);
        putDword(dc, 19, 0x00000000);
        putDword(dc, 23, 0x00000000);
        writeWord(status, 0x000C, false);
        writeWord(status, dc.length, false);
        status.write(dc, 0, dc.length);
    }

    private synchronized void startDirectFileReceiver() {
        stopDirectFileReceiver();
        try {
            File targetDir = new File(appContext.getFilesDir(), "received_files");
            directFileTransferReceiver = new DirectFileTransferReceiver(targetDir, new DirectFileTransferReceiver.Listener() {
                @Override
                public PendingFileOffer onFileOffer(String fromUin, String fileName, int totalSize) {
                    String offerId = fromUin + "_" + System.currentTimeMillis();
                    PendingFileOffer offer = new PendingFileOffer(offerId, fromUin, fileName, totalSize);
                    pendingOffers.put(offerId, offer);
                    AppLogger.log("FILE", "File offer from " + fromUin + ": " + fileName + " (" + totalSize + " bytes)");

                    FileOfferDelegate delegate = fileOfferDelegate;
                    if (delegate != null) {
                        delegate.onFileOffer(offer);
                    } else {
                        showFileOfferNotification(offer);
                    }
                    return offer;
                }

                @Override
                public void onFileReceived(String fromUin, String fileName, File savedFile, int bytesReceived) {
                    pendingOffers.values().removeIf(o -> o.getFromUin().equals(fromUin));
                    appendSystemNotice(fromUin, "File received: " + fileName + " (" + bytesReceived + " bytes)");
                    AppLogger.log("FILE", "Incoming file saved from " + fromUin + ": " + savedFile.getAbsolutePath());
                }

                @Override
                public void onReceiveError(String error) {
                    AppLogger.log("FILE", error);
                }
            });
            localDcPort = directFileTransferReceiver.start();
            AppLogger.log("FILE", "Direct receiver started on port " + localDcPort);
        } catch (IOException ex) {
            localDcPort = 0;
            directFileTransferReceiver = null;
            AppLogger.logError("FILE", "Direct receiver start failed", ex);
        }
    }

    private void showFileOfferNotification(PendingFileOffer offer) {
        try {
            NotificationManager nm = (NotificationManager) appContext.getSystemService(Context.NOTIFICATION_SERVICE);
            if (nm == null) return;

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                NotificationChannel ch = new NotificationChannel(
                        FILE_OFFER_CHANNEL_ID, "Incoming Files",
                        NotificationManager.IMPORTANCE_HIGH);
                nm.createNotificationChannel(ch);
            }

            Intent acceptIntent = new Intent(FileOfferReceiver.ACTION_ACCEPT)
                    .setPackage(appContext.getPackageName())
                    .putExtra(FileOfferReceiver.EXTRA_OFFER_ID, offer.getId());
            Intent rejectIntent = new Intent(FileOfferReceiver.ACTION_REJECT)
                    .setPackage(appContext.getPackageName())
                    .putExtra(FileOfferReceiver.EXTRA_OFFER_ID, offer.getId());

            int flags = PendingIntent.FLAG_UPDATE_CURRENT;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags |= PendingIntent.FLAG_IMMUTABLE;
            }
            PendingIntent piAccept = PendingIntent.getBroadcast(appContext, offer.getId().hashCode(), acceptIntent, flags);
            PendingIntent piReject = PendingIntent.getBroadcast(appContext, ~offer.getId().hashCode(), rejectIntent, flags);

            android.app.Notification.Builder builder;
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder = new android.app.Notification.Builder(appContext, FILE_OFFER_CHANNEL_ID);
            } else {
                //noinspection deprecation
                builder = new android.app.Notification.Builder(appContext);
            }
            builder.setSmallIcon(android.R.drawable.ic_menu_upload)
                    .setContentTitle("File offer from " + offer.getFromUin())
                    .setContentText(offer.getFileName() + " (" + offer.getTotalSize() + " bytes)")
                    .setAutoCancel(true)
                    .addAction(android.R.drawable.ic_menu_save, "Accept", piAccept)
                    .addAction(android.R.drawable.ic_delete, "Reject", piReject);

            nm.notify(offerNotifId.getAndIncrement(), builder.build());
        } catch (Exception e) {
            AppLogger.logError("FILE", "Failed to show file offer notification", e);
        }
    }

    private synchronized void stopDirectFileReceiver() {
        if (directFileTransferReceiver != null) {
            directFileTransferReceiver.stop();
            directFileTransferReceiver = null;
        }
        localDcPort = 0;
    }

    private void appendXStatus(ByteArrayOutputStream status, String xStatus) {
        if (xStatus == null || xStatus.isEmpty() || "None".equals(xStatus)) {
            return;
        }
        byte[] moodId = xStatus.getBytes(StandardCharsets.UTF_8);
        byte[] message = ("icqmood" + mapXStatusForSend(xStatus)).getBytes(StandardCharsets.ISO_8859_1);

        writeWord(status, 0x001D, false);
        writeWord(status, 12 + moodId.length + message.length, false);
        writeWord(status, 0x0002, true);
        status.write(0x04);
        status.write(moodId.length + 0x04);
        writeWord(status, moodId.length, true);
        status.write(moodId, 0, moodId.length);
        writeWord(status, 0x0000, true);
        writeWord(status, 0x000E, true);
        writeWord(status, message.length, true);
        status.write(message, 0, message.length);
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

    private boolean isQipExtraStatus(int raw) {
        return mapQipStatus(raw) != null
                || raw == 0x00002000
                || raw == 0x00002001
                || raw == 0x00003000
                || raw == 0x00004000
                || raw == 0x00005000
                || raw == 0x00006000
                || raw == 0x10002001
                || raw == 0x10003000
                || raw == 0x10004000
                || raw == 0x10005000
                || raw == 0x10006000;
    }

    private int mapXStatusForSend(String xStatus) {
        if (xStatus == null) {
            return 0;
        }
        if (xStatus == null || xStatus.trim().isEmpty() || "None".equals(xStatus)) {
            return 0;
        }
        String normalized = xStatus.trim();
        for (int i = 0; i < XSTATUS_NAMES.length; i++) {
            if (XSTATUS_NAMES[i].equalsIgnoreCase(normalized)) {
                return i;
            }
        }
        return 0;
    }

    private void acknowledgeOfflineMessages() {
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
        synchronized (startupLock) {
            startupReady = false;
            startupHandshakeStarted = false;
            startupFailure = null;
        }
        bootstrapSearchPending = false;
        synchronized (bootstrapSearchLock) {
            bootstrapSearchLock.notifyAll();
        }
    }

    private void awaitStartupReady(int timeoutMs) throws IOException {
        long deadline = System.currentTimeMillis() + Math.max(10_000L, timeoutMs);
        synchronized (startupLock) {
            while (!startupReady && startupFailure == null) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    startupFailure = "Main session startup timed out";
                    break;
                }
                try {
                    startupLock.wait(remaining);
                } catch (InterruptedException ex) {
                    Thread.currentThread().interrupt();
                    throw new IOException("Interrupted while waiting for main session startup", ex);
                }
            }
            if (!startupReady) {
                throw new IOException(startupFailure == null ? "Main session startup failed" : startupFailure);
            }
        }
    }

    private void handleStartupRosterSignal(int command) {
        synchronized (startupLock) {
            if (startupReady) {
                return;
            }
        }
        AppLogger.log("ROSTER", "Startup roster signal received: cmd=" + hexWord(command));
    }

    private void failStartup(String message) {
        synchronized (startupLock) {
            if (startupReady || startupFailure != null) {
                return;
            }
            startupFailure = message;
            startupLock.notifyAll();
        }
    }

    private void beginRosterAckWait(String action) throws IOException {
        synchronized (rosterAckLock) {
            if (pendingRosterAck != null) {
                throw new IOException("Another roster operation is in progress");
            }
            pendingRosterAck = new PendingRosterAck(action);
        }
    }

    private void awaitRosterAck() throws IOException {
        final long deadline = System.currentTimeMillis() + ROSTER_ACK_TIMEOUT_MS;
        final PendingRosterAck ack;
        synchronized (rosterAckLock) {
            ack = pendingRosterAck;
            while (ack != null && !ack.completed) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    pendingRosterAck = null;
                    throw new IOException("Roster update ACK timeout for " + ack.action);
                }
                try {
                    rosterAckLock.wait(remaining);
                } catch (InterruptedException ex) {
                    AppLogger.logWarn("ROSTER", "Interrupted while waiting roster ACK", ex);
                    Thread.currentThread().interrupt();
                    pendingRosterAck = null;
                    throw new IOException("Roster update interrupted for " + ack.action, ex);
                }
            }
            if (ack == null) {
                throw new IOException("Roster ACK state lost");
            }
            pendingRosterAck = null;
            if (ack.resultCode != 0) {
                throw new IOException("Roster update rejected: " + describeRosterAckError(ack.resultCode) + " (code=" + hexWord(ack.resultCode) + ")");
            }
        }
    }

    private void clearPendingRosterAck() {
        synchronized (rosterAckLock) {
            pendingRosterAck = null;
            rosterAckLock.notifyAll();
        }
    }

    private void handleRosterUpdateAck(byte[] data) {
        int resultCode = (data != null && data.length >= 2) ? getWord(data, 0) : 0xFFFF;
        PendingRosterAck ack;
        synchronized (rosterAckLock) {
            ack = pendingRosterAck;
            if (ack == null) {
                AppLogger.log("ROSTER", "Unexpected update ACK without pending operation: code=" + hexWord(resultCode));
                return;
            }
            ack.resultCode = resultCode;
            ack.completed = true;
            rosterAckLock.notifyAll();
        }
        AppLogger.log("ROSTER", "Update ACK for " + ack.action + ": code=" + hexWord(resultCode) + " (" + describeRosterAckError(resultCode) + ")");
    }

    private static String describeRosterAckError(int code) {
        switch (code) {
            case 0x0000:
                return "ok";
            case 0x0002:
                return "item already exists";
            case 0x0003:
                return "item not found";
            case 0x000A:
                return "list overflow";
            case 0x000C:
                return "invalid operation";
            case 0x000D:
                return "limit exceeded";
            default:
                return "unknown error";
        }
    }

    private void ensureServerRosterIds(Contact contact) {
        if (contact.getServerGroupId() <= 0) {
            contact.setServerGroupId(1);
        }
        if (contact.getServerItemId() <= 0) {
            int generated = (Math.abs(contact.getUin().hashCode()) % 0x7FFF) + 1;
            contact.setServerItemId(generated);
        }
    }

    private byte[] packRosterBuddy(Contact contact, boolean includeName, boolean requestAuth) {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();

        writeLenAndString(stream, contact.getUin(), true);
        writeWord(stream, contact.getServerGroupId(), true);
        writeWord(stream, contact.getServerItemId(), true);
        writeWord(stream, 0x0000, true);

        ByteArrayOutputStream addData = new ByteArrayOutputStream();
        if (requestAuth) {
            writeWord(addData, 0x0066, true);
            writeWord(addData, 0x0000, true);
        }
        if (includeName && contact.getServerGroupId() != 0) {
            writeWord(addData, 0x0131, true);
            writeLenAndString(addData, contact.getName() == null ? "" : contact.getName(), true);
        }

        writeWord(stream, addData.size(), true);
        byte[] addRaw = addData.toByteArray();
        if (addRaw.length > 0) {
            stream.write(addRaw, 0, addRaw.length);
        }
        return stream.toByteArray();
    }

    private byte[] packRosterGroup(int groupId, List<Integer> itemIds) {
        ByteArrayOutputStream stream = new ByteArrayOutputStream();
        writeLenAndString(stream, "General", true);
        writeWord(stream, groupId, true);
        writeWord(stream, 0x0000, true);
        writeWord(stream, 0x0001, true);

        if (itemIds == null || itemIds.isEmpty()) {
            writeWord(stream, 0x0000, true);
            return stream.toByteArray();
        }

        writeWord(stream, itemIds.size() * 2 + 4, true);
        writeWord(stream, 0x00C8, true);
        writeWord(stream, itemIds.size() * 2, true);
        for (int itemId : itemIds) {
            writeWord(stream, itemId, true);
        }
        return stream.toByteArray();
    }

    private List<Integer> buildGroupItemIds(int groupId, Integer excludedItemId) {
        List<Contact> contacts = AppState.get(appContext).getContacts();
        List<Integer> ids = new ArrayList<>();
        for (Contact c : contacts) {
            if (c.getServerGroupId() != groupId) {
                continue;
            }
            int id = c.getServerItemId();
            if (id <= 0 || id > 0x7FFF) {
                continue;
            }
            if (excludedItemId != null && excludedItemId == id) {
                continue;
            }
            ids.add(id);
        }
        Collections.sort(ids);
        return ids;
    }

    private void addSearchResult(SearchResult result) {
        synchronized (searchLock) {
            pendingSearchResults.add(result);
        }
    }

    private List<SearchResult> copySearchResults() {
        synchronized (searchLock) {
            return new ArrayList<>(pendingSearchResults);
        }
    }

    private void finishSearch(List<SearchResult> results, String error) {
        SearchCallback callback;
        synchronized (searchLock) {
            callback = pendingSearchCallback;
            pendingSearchCallback = null;
            pendingSearchResults.clear();
        }
        if (callback != null) {
            callback.onComplete(results, error);
        }
        AppLogger.log("SEARCH", error == null ? "Server search completed: results=" + results.size() : "Server search failed: " + error);
    }

    private void finishUserInfo(UserInfo result, String error) {
        UserInfoCallback callback;
        synchronized (userInfoLock) {
            callback = pendingUserInfoCallback;
            pendingUserInfoCallback = null;
            pendingUserInfo = null;
            pendingUserInfoUin = "";
            pendingUserInfoStartedAtMs = 0L;
        }
        if (callback != null) {
            callback.onComplete(result, error);
        }
        AppLogger.log("INFO", error == null ? "User info received" : "User info failed: " + error);
    }

    private boolean handleMetaSetFullInfoAck(FromIcqSrvPacket packet) {
        PendingProfileSave pending;
        synchronized (profileSaveLock) {
            pending = pendingProfileSave;
        }
        if (pending == null) {
            return false;
        }

        byte[] data = packet.getData();
        if (data == null || data.length < 3) {
            return false;
        }
        int type = getWordLE(data, 0);
        if (type != FromIcqSrvPacket.META_SET_FULLINFO_ACK) {
            return false;
        }

        int result = getByte(data, 2);
        synchronized (profileSaveLock) {
            if (pendingProfileSave == null) {
                return true;
            }
            pendingProfileSave.resultCode = result;
            pendingProfileSave.completed = true;
            profileSaveLock.notifyAll();
        }
        return true;
    }

    private static String readAsciizLE(byte[] data, int offset) {
        int total = skipAsciizLE(data, offset);
        if (total <= 2 || offset + total > data.length) {
            return "";
        }
        int len = getWordLE(data, offset);
        int textLen = Math.max(0, len - 1);
        if (offset + 2 + textLen > data.length) {
            textLen = Math.max(0, data.length - (offset + 2));
        }
        return new String(data, offset + 2, textLen, StandardCharsets.UTF_8).replace("\u0000", "").trim();
    }

    private static int skipAsciizLE(byte[] data, int offset) {
        if (offset + 2 > data.length) {
            return 0;
        }
        int len = getWordLE(data, offset);
        int total = 2 + Math.max(0, len);
        if (offset + total > data.length) {
            return Math.max(0, data.length - offset);
        }
        return total;
    }

    private static String mapGender(int genderCode) {
        if (genderCode == 1) {
            return "Female";
        }
        if (genderCode == 2) {
            return "Male";
        }
        return "Unknown";
    }

    private static int parseGender(String value) {
        String normalized = value == null ? "" : value.trim().toLowerCase();
        if ("female".equals(normalized)) {
            return 1;
        }
        if ("male".equals(normalized)) {
            return 2;
        }
        return 0;
    }

    private static void writeAsciizMetaTlv(ByteArrayOutputStream out, int tlvType, String value) {
        writeWord(out, tlvType, false);
        byte[] raw = value == null ? new byte[0] : value.getBytes(StandardCharsets.ISO_8859_1);
        writeWord(out, raw.length + 3, false);
        writeWord(out, raw.length + 1, false);
        if (raw.length > 0) {
            out.write(raw, 0, raw.length);
        }
        out.write(0);
    }

    private static void writeBirthdayMetaTlv(ByteArrayOutputStream out, String birthday) {
        if (birthday == null || birthday.trim().isEmpty()) {
            return;
        }
        String[] parts = birthday.trim().split("\\.");
        if (parts.length != 3) {
            return;
        }
        try {
            int day = Integer.parseInt(parts[0]);
            int month = Integer.parseInt(parts[1]);
            int year = Integer.parseInt(parts[2]);
            if (day <= 0 || month <= 0 || year <= 0) {
                return;
            }
            writeWord(out, 0x023A, false);
            writeWord(out, 6, false);
            writeWord(out, year, false);
            writeWord(out, month, false);
            writeWord(out, day, false);
        } catch (NumberFormatException ignored) {
            AppLogger.logWarn("INFO", "Invalid birthday while building profile update: '" + birthday + "'", ignored);
        }
    }

    private void beginProfileSaveWait() throws IOException {
        synchronized (profileSaveLock) {
            if (pendingProfileSave != null) {
                throw new IOException("Another profile save is in progress");
            }
            pendingProfileSave = new PendingProfileSave();
        }
    }

    private String awaitProfileSaveAck() throws IOException {
        long deadline = System.currentTimeMillis() + 10_000L;
        synchronized (profileSaveLock) {
            while (pendingProfileSave != null && !pendingProfileSave.completed) {
                long remaining = deadline - System.currentTimeMillis();
                if (remaining <= 0) {
                    return "META save ACK timeout";
                }
                try {
                    profileSaveLock.wait(remaining);
                } catch (InterruptedException ex) {
                    AppLogger.logWarn("INFO", "Interrupted while waiting profile save ACK", ex);
                    Thread.currentThread().interrupt();
                    throw new IOException("Profile save interrupted", ex);
                }
            }
            if (pendingProfileSave == null) {
                return "Profile save state lost";
            }
            if (pendingProfileSave.resultCode == 0x0A) {
                return null;
            }
            return "Server rejected profile save: code=" + hexWord(pendingProfileSave.resultCode);
        }
    }

    private void clearPendingProfileSave() {
        synchronized (profileSaveLock) {
            pendingProfileSave = null;
            profileSaveLock.notifyAll();
        }
    }

    private static String ipFromDword(int dword) {
        int b0 = (dword >>> 24) & 0xFF;
        int b1 = (dword >>> 16) & 0xFF;
        int b2 = (dword >>> 8) & 0xFF;
        int b3 = dword & 0xFF;
        return b0 + "." + b1 + "." + b2 + "." + b3;
    }

    private static String ipFromBytes(byte[] buf, int offset) {
        if (buf == null || offset + 4 > buf.length) {
            return "";
        }
        int b0 = getByte(buf, offset);
        int b1 = getByte(buf, offset + 1);
        int b2 = getByte(buf, offset + 2);
        int b3 = getByte(buf, offset + 3);
        return b0 + "." + b1 + "." + b2 + "." + b3;
    }

    private static String readSearchString(byte[] data, int marker) {
        int len = getWordLE(data, marker);
        if (len <= 0 || marker + 2 + len > data.length) {
            return "";
        }
        int textLen = len;
        if (data[marker + 1 + len] == 0) {
            textLen = len - 1;
        }
        if (textLen < 0) {
            textLen = 0;
        }
        return new String(data, marker + 2, textLen, StandardCharsets.ISO_8859_1);
    }

    private static void writeAsciizSearchTlv(ByteArrayOutputStream out, int type, String value) {
        writeWord(out, type, false);
        byte[] raw = value.getBytes(StandardCharsets.ISO_8859_1);
        writeWord(out, raw.length + 3, false);
        writeWord(out, raw.length + 1, false);
        out.write(raw, 0, raw.length);
        out.write(0);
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

    private static int deterministicPrivacyId(String uin, int privacyType) {
        String key = uin + ":" + privacyType;
        return (Math.abs(key.hashCode()) % 0x7FFF) + 1;
    }

    private static String hexWord(int value) {
        return String.format("0x%04X", value & 0xFFFF);
    }

    private static String toHex(byte[] data) {
        if (data == null || data.length == 0) {
            return "";
        }
        StringBuilder sb = new StringBuilder(data.length * 2);
        for (byte b : data) {
            sb.append(String.format("%02X", b & 0xFF));
        }
        return sb.toString();
    }

    private static byte[] hex(String csv) {
        String[] parts = csv.split(",");
        byte[] out = new byte[parts.length];
        for (int i = 0; i < parts.length; i++) {
            out[i] = (byte) Integer.parseInt(parts[i].trim(), 16);
        }
        return out;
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

    private static int getByte(byte[] b, int o) { return b[o] & 0xFF; }
    private static byte[] copyBytes(byte[] src, int offset, int len) {
        if (src == null || len <= 0 || offset < 0 || offset + len > src.length) {
            return new byte[0];
        }
        byte[] out = new byte[len];
        System.arraycopy(src, offset, out, 0, len);
        return out;
    }
    private static int getWord(byte[] b, int o) { return ((b[o] & 0xFF) << 8) | (b[o + 1] & 0xFF); }
    private static int getWordLE(byte[] b, int o) { return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8); }
    private static int getDword(byte[] b, int o) { return ((b[o] & 0xFF) << 24) | ((b[o + 1] & 0xFF) << 16) | ((b[o + 2] & 0xFF) << 8) | (b[o + 3] & 0xFF); }
    private static int getDwordLE(byte[] b, int o) { return (b[o] & 0xFF) | ((b[o + 1] & 0xFF) << 8) | ((b[o + 2] & 0xFF) << 16) | ((b[o + 3] & 0xFF) << 24); }

    private static void writeWord(ByteArrayOutputStream out, int val, boolean bigEndian) {
        if (bigEndian) {
            out.write((val >>> 8) & 0xFF);
            out.write(val & 0xFF);
        } else {
            out.write(val & 0xFF);
            out.write((val >>> 8) & 0xFF);
        }
    }

    private static void writeDword(ByteArrayOutputStream out, int val, boolean bigEndian) {
        if (bigEndian) {
            out.write((val >>> 24) & 0xFF);
            out.write((val >>> 16) & 0xFF);
            out.write((val >>> 8) & 0xFF);
            out.write(val & 0xFF);
        } else {
            out.write(val & 0xFF);
            out.write((val >>> 8) & 0xFF);
            out.write((val >>> 16) & 0xFF);
            out.write((val >>> 24) & 0xFF);
        }
    }

    private static void writeTlv(ByteArrayOutputStream out, int type, byte[] value) {
        writeWord(out, type, true);
        writeWord(out, value == null ? 0 : value.length, true);
        if (value != null && value.length > 0) {
            out.write(value, 0, value.length);
        }
    }
}

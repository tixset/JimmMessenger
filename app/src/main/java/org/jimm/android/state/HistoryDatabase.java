package org.jimm.android.state;

import android.content.Context;

import androidx.annotation.NonNull;
import androidx.room.Dao;
import androidx.room.Database;
import androidx.room.Entity;
import androidx.room.Index;
import androidx.room.Insert;
import androidx.room.OnConflictStrategy;
import androidx.room.Query;
import androidx.room.Room;
import androidx.room.RoomDatabase;

import org.jimm.android.model.ChatMessage;

import java.util.ArrayList;
import java.util.List;

@Database(entities = {HistoryDatabase.Message.class, HistoryDatabase.Imported.class}, version = 6, exportSchema = false)
public abstract class HistoryDatabase extends RoomDatabase {
    @Entity(tableName = "messages", primaryKeys = {"scope", "id"},
            indices = {@Index({"scope", "peer", "timestamp"}), @Index({"scope", "incoming", "seen"})})
    public static class Message {
        @NonNull public String scope = "";
        @NonNull public String id = "";
        @NonNull public String peer = "";
        @NonNull public String body = "";
        @NonNull public String searchBody = "";
        public long timestamp;
        public boolean incoming;
        public boolean seen;
        public String delivery;
        @androidx.room.ColumnInfo(defaultValue = "0")
        public boolean system;
        @NonNull @androidx.room.ColumnInfo(defaultValue = "''")
        public String author = "";
        @NonNull @androidx.room.ColumnInfo(defaultValue = "''")
        public String groupEvent = "";
        @androidx.room.ColumnInfo(defaultValue = "0")
        public boolean protectedText;
        @NonNull @androidx.room.ColumnInfo(defaultValue = "''")
        public String attachment = "";

        static Message from(String scope, ChatMessage message) {
            Message row = new Message();
            row.scope = scope;
            row.id = message.getId();
            row.peer = message.getContactUin();
            row.body = message.getText();
            row.searchBody = message.isProtectedText() ? "" : row.body.toLowerCase(java.util.Locale.ROOT);
            row.timestamp = message.getTimestamp();
            row.incoming = message.isIncoming();
            row.seen = message.isRead();
            row.delivery = message.getDelivery().name();
            row.system = message.isSystem();
            row.author = message.getAuthor();
            row.groupEvent = message.getGroupEvent();
            row.protectedText = message.isProtectedText();
            row.attachment = message.getAttachment();
            return row;
        }

        ChatMessage toMessage() {
            return new ChatMessage(id, peer, body, timestamp, incoming, seen, ChatMessage.Delivery.restore(delivery), system, author, groupEvent, protectedText, attachment);
        }
    }

    @Entity(tableName = "imports", primaryKeys = {"scope"})
    public static class Imported {
        @NonNull public String scope = "";
    }

    public static class LastMessage {
        @NonNull public String peer = "";
        public long timestamp;
    }

    public static final class UnreadCount {
        public String peer;
        public int count;
    }

    @Dao
    public interface Messages {
        @Insert(onConflict = OnConflictStrategy.REPLACE) void put(Message row);
        @Insert void insert(List<Message> rows);
        @Insert void markImported(Imported imported);
        @Query("SELECT EXISTS(SELECT 1 FROM imports WHERE scope = :scope)") boolean imported(String scope);
        @Query("SELECT * FROM messages WHERE scope = :scope AND peer = :peer ORDER BY timestamp DESC, id DESC LIMIT :limit")
        List<Message> recent(String scope, String peer, int limit);
        @Query("SELECT * FROM messages WHERE scope = :scope AND peer = :peer AND protectedText = 0 "
                + "AND (instr(searchBody, 'http://') > 0 OR instr(searchBody, 'https://') > 0) "
                + "AND (:id IS NULL OR timestamp < :time OR (timestamp = :time AND id < :id)) "
                + "ORDER BY timestamp DESC, id DESC LIMIT :limit")
        List<Message> linkCandidates(String scope, String peer, long time, String id, int limit);

        @Query("SELECT * FROM messages WHERE scope = :scope AND peer = :peer AND protectedText = 0 "
                + "AND (instr(searchBody, 'http://') > 0 OR instr(searchBody, 'https://') > 0) "
                + "AND (timestamp > :time OR (timestamp = :time AND id > :id)) "
                + "ORDER BY timestamp, id LIMIT :limit")
        List<Message> linksAfter(String scope, String peer, long time, String id, int limit);


        @Query("SELECT * FROM messages WHERE scope = :scope AND (:peer IS NULL OR peer = :peer) "
                + "AND timestamp >= :from AND timestamp < :until AND (:incoming IS NULL OR incoming = :incoming) "
                + "AND (:query = '' OR instr(searchBody, :query) > 0) ORDER BY timestamp DESC, id DESC LIMIT :limit")
        List<Message> searchFiltered(String scope, String peer, String query, long from, long until, Boolean incoming, int limit);

        @Query("UPDATE messages SET attachment = :uri WHERE scope = :scope AND peer = :peer AND id = :id AND attachment = ''")
        void attachSavedFile(String scope, String peer, String id, String uri);

        @Query("SELECT EXISTS(SELECT 1 FROM messages WHERE attachment = :uri)")
        boolean referencesAttachment(String uri);

        @Query("SELECT * FROM messages WHERE scope = :scope AND peer = :peer AND id = :id LIMIT 1")
        Message find(String scope, String peer, String id);
        @Query("SELECT * FROM messages WHERE scope = :scope AND peer = :peer AND timestamp >= :from AND timestamp < :to ORDER BY timestamp, id LIMIT 1")
        Message firstOnDate(String scope, String peer, long from, long to);

        @Query("UPDATE messages SET seen = 1 WHERE scope = :scope AND peer = :peer AND incoming = 1 AND timestamp <= :through")
        void markReadThrough(String scope, String peer, long through);

        @Query("SELECT * FROM messages WHERE scope = :scope AND peer = :peer AND incoming = 1 AND seen = 0 ORDER BY timestamp, id LIMIT 1")
        Message firstUnread(String scope, String peer);

        @Query("SELECT * FROM messages WHERE scope = :scope AND peer = :peer "
                + "AND (timestamp < :time OR (timestamp = :time AND id < :id)) "
                + "ORDER BY timestamp DESC, id DESC LIMIT :limit")
        List<Message> before(String scope, String peer, String id, long time, int limit);
        @Query("SELECT * FROM messages WHERE scope = :scope AND peer = :peer "
                + "AND (timestamp > :time OR (timestamp = :time AND id > :id)) "
                + "ORDER BY timestamp, id LIMIT :limit")
        List<Message> after(String scope, String peer, String id, long time, int limit);

        @Query("DELETE FROM messages WHERE scope = :scope AND timestamp < :cutoff AND delivery NOT IN ('QUEUED', 'WAITING')")
        void prune(String scope, long cutoff);

        @Query("SELECT * FROM messages WHERE scope = :scope AND incoming = 1 AND seen = 0 ORDER BY timestamp")
        List<Message> unread(String scope);
        @Query("SELECT DISTINCT peer FROM messages WHERE scope = :scope AND incoming = 1 AND seen = 0")
        List<String> unreadPeers(String scope);
        @Query("SELECT peer, COUNT(*) AS count FROM messages WHERE scope = :scope AND incoming = 1 AND seen = 0 GROUP BY peer")
        List<UnreadCount> unreadCounts(String scope);

        @Query("SELECT COUNT(*) FROM messages WHERE scope = :scope AND peer = :peer AND incoming = 1 AND seen = 0")
        int unreadCount(String scope, String peer);

        @Query("SELECT peer, MAX(timestamp) AS timestamp FROM messages WHERE scope = :scope GROUP BY peer")
        List<LastMessage> last(String scope);
        @Query("SELECT m.* FROM (SELECT DISTINCT peer FROM messages WHERE scope = :scope) peers "
                + "JOIN messages m ON m.rowid = (SELECT newest.rowid FROM messages newest "
                + "WHERE newest.scope = :scope AND newest.peer = peers.peer "
                + "ORDER BY newest.timestamp DESC, newest.id DESC LIMIT 1)")
        List<Message> latestConversations(String scope);
        @Query("UPDATE messages SET seen = 1 WHERE scope = :scope AND peer = :peer AND incoming = 1 AND seen = 0")
        void markRead(String scope, String peer);
        @Query("SELECT delivery FROM messages WHERE scope = :scope AND id = :id")
        String delivery(String scope, String id);
        @Query("UPDATE messages SET delivery = 'UNKNOWN' WHERE scope = :scope AND delivery IN ('QUEUED', 'WAITING')")
        void recoverInterrupted(String scope);
        @Query("UPDATE messages SET delivery = :delivery WHERE scope = :scope AND id = :id")
        void updateDelivery(String scope, String id, String delivery);
        @Query("SELECT COUNT(*) FROM messages WHERE scope = :scope") long countAccount(String scope);
        @Query("DELETE FROM messages WHERE scope = :scope") void clearAccount(String scope);
        @Query("DELETE FROM messages WHERE scope = :scope AND peer = :peer") void clear(String scope, String peer);
        @Query("DELETE FROM messages WHERE scope = :scope AND id = :id") void remove(String scope, String id);
    }

    private static final androidx.room.migration.Migration ADD_SYSTEM_FLAG =
            new androidx.room.migration.Migration(1, 2) {
                @Override public void migrate(@NonNull androidx.sqlite.db.SupportSQLiteDatabase database) {
                    database.execSQL("ALTER TABLE messages ADD COLUMN system INTEGER NOT NULL DEFAULT 0");
                }
            };

    private static final androidx.room.migration.Migration ADD_GROUP_AUTHOR =
            new androidx.room.migration.Migration(2, 3) {
                @Override public void migrate(@NonNull androidx.sqlite.db.SupportSQLiteDatabase database) {
                    database.execSQL("ALTER TABLE messages ADD COLUMN author TEXT NOT NULL DEFAULT ''");
                }
            };

    private static final androidx.room.migration.Migration ADD_GROUP_EVENT =
            new androidx.room.migration.Migration(3, 4) {
                @Override public void migrate(@NonNull androidx.sqlite.db.SupportSQLiteDatabase database) {
                    database.execSQL("ALTER TABLE messages ADD COLUMN groupEvent TEXT NOT NULL DEFAULT ''");
                }
            };

    private static final androidx.room.migration.Migration ADD_PROTECTED_MESSAGES =
            new androidx.room.migration.Migration(4, 5) {
                @Override public void migrate(@NonNull androidx.sqlite.db.SupportSQLiteDatabase database) {
                    database.execSQL("ALTER TABLE messages ADD COLUMN protectedText INTEGER NOT NULL DEFAULT 0");
                }
            };

    private static final androidx.room.migration.Migration ADD_ATTACHMENT =
            new androidx.room.migration.Migration(5, 6) {
                @Override public void migrate(@NonNull androidx.sqlite.db.SupportSQLiteDatabase database) {
                    database.execSQL("ALTER TABLE messages ADD COLUMN attachment TEXT NOT NULL DEFAULT ''");
                }
            };

    private static HistoryDatabase instance;
    public abstract Messages messages();

    static synchronized HistoryDatabase get(Context context) {
        if (instance == null) {
            instance = Room.databaseBuilder(context.getApplicationContext(), HistoryDatabase.class, "chat-history.db")
                    .addMigrations(ADD_SYSTEM_FLAG, ADD_GROUP_AUTHOR, ADD_GROUP_EVENT, ADD_PROTECTED_MESSAGES, ADD_ATTACHMENT).allowMainThreadQueries().build();
        }
        return instance;
    }

    void importOnce(String scope, java.util.function.Supplier<List<ChatMessage>> load) {
        runInTransaction(() -> {
            if (messages().imported(scope)) return;
            List<ChatMessage> old = load.get();
            List<Message> rows = new ArrayList<>();
            for (ChatMessage message : old) rows.add(Message.from(scope, message));
            messages().insert(rows);
            Imported imported = new Imported();
            imported.scope = scope;
            messages().markImported(imported);
        });
    }
}

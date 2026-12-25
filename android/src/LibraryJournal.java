package app.lockon.rustlab;

import android.database.Cursor;
import android.database.sqlite.SQLiteDatabase;
import android.database.sqlite.SQLiteDatabaseCorruptException;
import android.database.sqlite.SQLiteStatement;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Owned by MainActivity's serial worker. See core/src/journal.rs for the batch format. */
final class LibraryJournal implements AutoCloseable {
    // Keep each cursor row well below the Android CursorWindow limit even
    // for a single large snapshot. Row -1 contains the history metadata.
    private static final int PART = 256 * 1024;
    private static final int MAX = 64 * 1024 * 1024 + 1; // one extra newline before the first record
    private final SQLiteDatabase db;
    private int count;
    private long generation;

    LibraryJournal(File path) {
        // The default corruption handler can erase the database and retry.
        // Surface the error and leave the last profile available for recovery.
        db = SQLiteDatabase.openDatabase(path.getPath(), null, SQLiteDatabase.CREATE_IF_NECESSARY,
            ignored -> { throw new SQLiteDatabaseCorruptException("Could not read the deck library"); });
        // WAL avoids syncing a separate rollback journal on every tap. Keep
        // full durability on the writer even if this device falls back to DELETE.
        db.enableWriteAheadLogging();
        db.execSQL("PRAGMA synchronous=FULL");
    }

    static final class Profile {
        int selected;
        String settings, catalog, history;
    }

    private static final class JournalBuffer extends ByteArrayOutputStream {
        String decode() throws IOException {
            // Reject corrupt UTF-8 inside otherwise valid strings, including IDs.
            return StandardCharsets.UTF_8.newDecoder().decode(ByteBuffer.wrap(buf, 0, count)).toString();
        }
    }

    int count() { return count; }
    long generation() { return generation; }

    Profile load() throws IOException {
        // Schema creation and the first profile commit share a transaction.
        // A failed migration can retry from the untouched AtomicFile.
        if (db.getVersion() == 0) {
            count = 0;
            generation = 0;
            return null;
        }
        if (db.getVersion() != 1) throw new IOException("Unsupported library version");
        Profile profile = new Profile();
        int expected;
        long version;
        try (Cursor c = db.rawQuery("SELECT selected, settings, catalog, revisions, generation FROM profile WHERE id=1", null)) {
            if (!c.moveToFirst()) throw new IOException("Missing library profile");
            profile.selected = c.getInt(0);
            profile.settings = c.getString(1);
            profile.catalog = c.getString(2);
            expected = c.getInt(3);
            version = c.getLong(4);
        }
        JournalBuffer bytes = new JournalBuffer();
        int row = -2, part = 0;
        try (Cursor c = db.rawQuery("SELECT seq, part, data FROM journal ORDER BY seq, part", null)) {
            while (c.moveToNext()) {
                int seq = c.getInt(0);
                if (seq == row + 1) {
                    if (seq >= 0) bytes.write('\n');
                    row = seq;
                    part = 0;
                }
                if (seq != row || seq < -1 || c.getInt(1) != part++) throw new IOException("Missing library data");
                byte[] chunk = c.getBlob(2);
                if (chunk.length == 0 || bytes.size() + chunk.length > MAX) throw new IOException("Invalid library size");
                bytes.write(chunk);
            }
        }
        if (row < -1 || row + 1 != expected || version < 1) throw new IOException("Incomplete library");
        profile.history = bytes.decode();
        count = expected;
        generation = version;
        return profile;
    }

    void save(int selected, String settings, String catalog, byte[] batch) throws IOException {
        if (batch == null || batch.length < 5 || batch.length > MAX + 4) throw new IOException("Could not encode the library");
        if (settings.getBytes(StandardCharsets.UTF_8).length > 65535) throw new IOException("Settings too large");
        int from = ByteBuffer.wrap(batch).getInt();
        if (from < 0 || from > count || from < count - 1) throw new IOException("Library changed. Reopen the app.");
        int next = from;
        db.beginTransaction();
        try {
            if (generation == 0) {
                db.execSQL("CREATE TABLE profile (id INTEGER PRIMARY KEY, selected INTEGER, settings TEXT, catalog TEXT, revisions INTEGER, generation INTEGER)");
                db.execSQL("CREATE TABLE journal (seq INTEGER, part INTEGER, data BLOB NOT NULL, PRIMARY KEY(seq,part))");
                db.setVersion(1);
            }
            db.execSQL("DELETE FROM journal WHERE seq=-1 OR seq>=?", new Object[]{from});
            try (SQLiteStatement insert = db.compileStatement("INSERT INTO journal VALUES(?,?,?)")) {
                int start = 4;
                for (int i = start; i <= batch.length; i++) {
                    if (i < batch.length && batch[i] != '\n') continue;
                    if (i == start) throw new IOException("Empty journal record");
                    insert.bindLong(1, start == 4 ? -1 : next++);
                    for (int pos = start, part = 0; pos < i; pos += PART) {
                        insert.bindLong(2, part++);
                        insert.bindBlob(3, Arrays.copyOfRange(batch, pos, Math.min(i, pos + PART)));
                        insert.executeInsert();
                    }
                    start = i + 1;
                }
            }
            if (next < count) throw new IOException("Missing journal record");
            db.execSQL("INSERT OR REPLACE INTO profile VALUES(1,?,?,?,?,?)",
                new Object[]{selected, settings, catalog, next, generation + 1});
            db.setTransactionSuccessful();
        } finally {
            db.endTransaction();
        }
        count = next;
        generation++;
    }

    @Override public void close() { db.close(); }
}

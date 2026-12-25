package app.lockon.rustlab;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;

/** Run on Android with a fresh, disposable directory. No activity or permissions needed. */
public final class LibraryJournalTest {
    private static byte[] batch(int from, String rows) {
        byte[] bytes = rows.getBytes(StandardCharsets.UTF_8);
        return ByteBuffer.allocate(4 + bytes.length).putInt(from).put(bytes).array();
    }

    private static void check(boolean result) {
        if (!result) throw new AssertionError();
    }

    private static void failSave(LibraryJournal journal, int from, String data) throws Exception {
        try {
            journal.save(9, "other", "other", batch(from, data));
            throw new AssertionError("Accepted incomplete batch");
        } catch (IOException expected) {
            // A trailing newline simulates failure after inserting a partial batch.
        }
    }

    public static void main(String[] args) throws Exception {
        File db = new File(args[0], "journal-test.sqlite");
        check(!db.exists());
        char[] large = new char[1024 * 1024];
        Arrays.fill(large, '界');
        String first = new String(large);
        try (LibraryJournal journal = new LibraryJournal(db)) {
            check(journal.load() == null);
            failSave(journal, 0, "header\nfirst\n");
        }
        try (LibraryJournal journal = new LibraryJournal(db)) {
            check(journal.load() == null);
            journal.save(0, "old", "", batch(0, "header\n" + first));
            journal.save(1, "old", "", batch(1, "header\nsecond"));
            journal.save(1, "changed", "catalog", batch(1, "new\nedited"));
            check(journal.count() == 2 && journal.generation() == 3);
            failSave(journal, 1, "broken\npartial\n");
            failSave(journal, 0, "unexpected\nrewrite\nof prefix");
            failSave(journal, 3, "gap\nrow");
        }
        try (LibraryJournal journal = new LibraryJournal(db)) {
            LibraryJournal.Profile profile = journal.load();
            check(journal.count() == 2 && journal.generation() == 3);
            check(profile.selected == 1 && profile.settings.equals("changed") && profile.catalog.equals("catalog"));
            check(profile.history.equals("new\n" + first + "\nedited"));
            journal.save(0, "settings", "", batch(2, "metadata"));
            check(journal.load().history.equals("metadata\n" + first + "\nedited"));
            check(journal.generation() == 4 && journal.count() == 2);
            byte[] corrupt = batch(2, "metadata\n{\"name\":\"x\"}");
            corrupt[corrupt.length - 3] = (byte) 0xff;
            journal.save(0, "settings", "", corrupt);
            try {
                journal.load();
                throw new AssertionError("Silently replaced invalid UTF-8");
            } catch (java.nio.charset.CharacterCodingException expected) {
                // Only the Rust bridge writes journal bytes in production.
            }
        }
        System.out.println("PASS journal migration retry, chunking, append, amend, rollback, reopen and settings");
    }
}

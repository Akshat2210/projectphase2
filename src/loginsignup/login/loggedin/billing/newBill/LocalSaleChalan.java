package loginsignup.login.loggedin.billing.newBill;

import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.time.ZonedDateTime;
import java.time.ZoneId;
import java.util.*;
import java.math.BigDecimal;

/** Local, durable snapshots. No database calls or accounting changes. */
public final class LocalSaleChalan {
    private LocalSaleChalan() { }

    public record SavedChalan(long number, Path file) { }
    public record OwnedChalan(SavedChalan saved, Lease lease) { }

    public record Draft(long number, Map<String, Object> document) {
        public Map<String, Object> snapshot() throws IOException { return object(document.get("snapshot")); }
        public String status() { return String.valueOf(document.get("status")); }
        public String registryStatus() {
            String value = document.get("registryStatus") == null ? "" : document.get("registryStatus").toString().trim();
            return value.isEmpty() ? "LOCAL_ONLY" : value;
        }
    }

    public record RegistryMetadata(String draftId, String machineId, long localChalanNumber) { }

    /** Held while a NewBill window owns a local draft; a second window/process must wait. */
    public static final class Lease implements AutoCloseable {
        private final FileChannel channel;
        private final FileLock lock;
        private Lease(FileChannel channel, FileLock lock) { this.channel = channel; this.lock = lock; }
        public void close() throws IOException { try { lock.release(); } finally { channel.close(); } }
    }

    public static Lease acquire(String database, long number, Path draftsFolder) throws IOException {
        Path folder = directory(database, draftsFolder);
        Files.createDirectories(folder);
        FileChannel channel = FileChannel.open(folder.resolve("." + number + ".editing.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
        try {
            FileLock lock = channel.tryLock();
            if (lock == null) throw new IOException("This chalan is already open in another window.");
            return new Lease(channel, lock);
        } catch (IOException | RuntimeException error) {
            channel.close();
            throw new IOException("Could not open this chalan exclusively. It may already be open.", error);
        }
    }

    public static synchronized Draft read(String database, long number, Path draftsFolder) throws IOException {
        if (number <= 0) throw new IOException("Invalid chalan number.");
        Path file = directory(database, draftsFolder).resolve(number + ".json");
        Map<String, Object> document = object(new Json(Files.readString(file, StandardCharsets.UTF_8)).read());
        if (integer(document.get("schemaVersion")) != 1 || integer(document.get("chalanNumber")) != number
                || !database.equals(document.get("database"))) throw new IOException("Chalan identity or schema does not match its file.");
        Draft draft = new Draft(number, document);
        tableModel(draft); // Reject malformed rows before displaying or reserving database quantities.
        return draft;
    }

    public static synchronized java.util.List<Draft> list(String database, Path draftsFolder) throws IOException {
        Path folder = directory(database, draftsFolder);
        java.util.List<Draft> drafts = new ArrayList<>();
        if (!Files.exists(folder)) return drafts;
        try (DirectoryStream<Path> files = Files.newDirectoryStream(folder, "*.json")) {
            for (Path file : files) {
                String name = file.getFileName().toString();
                if (name.matches("[1-9][0-9]*\\.json")) {
                    try { drafts.add(read(database, Long.parseLong(name.substring(0, name.length() - 5)), draftsFolder)); }
                    catch (IOException | NumberFormatException error) { throw new IOException("Cannot read chalan " + name + ": " + error.getMessage(), error); }
                }
            }
        }
        drafts.sort(Comparator.comparingLong(Draft::number));
        return drafts;
    }

    public static javax.swing.table.DefaultTableModel tableModel(Draft draft) throws IOException {
        Map<String, Object> snapshot = draft.snapshot();
        java.util.List<?> headers = array(snapshot.get("columnHeaders"));
        java.util.List<?> rows = array(snapshot.get("rows"));
        if (headers.size() != 17 || rows.isEmpty()) throw new IOException("Invalid chalan table dimensions.");
        javax.swing.table.DefaultTableModel model = new javax.swing.table.DefaultTableModel(headers.toArray(), 0) {
            public boolean isCellEditable(int row, int column) { return false; }
        };
        for (Object row : rows) {
            java.util.List<?> cells = array(row);
            if (cells.size() != headers.size()) throw new IOException("Invalid chalan row width.");
            for (Object cell : cells) if (cell != null && !(cell instanceof String)) throw new IOException("Invalid chalan cell.");
            model.addRow(cells.toArray());
        }
        return model;
    }

    public static synchronized void markSubmitted(String database, long number, Path draftsFolder, long databaseChalanId, int billId, int billNumber,
                                     Map<String, Object> snapshot) throws IOException {
        Draft draft = read(database, number, draftsFolder);
        Map<String, Object> document = draft.document();
        snapshot.put("databaseBillId", billId);
        document.put("snapshot", snapshot);
        document.put("databaseBillId", billId);
        document.put("billNumber", billNumber);
        document.put("databaseChalanId", databaseChalanId);
        document.put("registryStatus", "SUBMITTED");
        document.put("status", "SUBMITTED");
        document.put("requiresReservationRevalidation", false);
        document.remove("failureMessage");
        document.put("updatedAt", ZonedDateTime.now(ZoneId.of("Asia/Kolkata")).toString());
        writeAtomically(directory(database, draftsFolder).resolve(number + ".json"), json(document, 0) + "\n", true);
    }

    public static synchronized SavedChalan updatePending(String database, long number, Path draftsFolder,
                                            Map<String, Object> snapshot) throws IOException {
        Draft draft = read(database, number, draftsFolder);
        if (!"PENDING_SUBMISSION".equals(draft.status())) throw new IOException("This chalan is not pending submission.");
        draft.document().put("snapshot", snapshot);
        draft.document().put("updatedAt", ZonedDateTime.now(ZoneId.of("Asia/Kolkata")).toString());
        Path file = directory(database, draftsFolder).resolve(number + ".json");
        writeAtomically(file, json(draft.document(), 0) + "\n", true);
        return new SavedChalan(number, file);
    }

    public static synchronized void markUncertain(String database, long number, Path draftsFolder, String message) throws IOException {
        Draft draft = read(database, number, draftsFolder);
        draft.document().put("status", "VERIFICATION_REQUIRED");
        draft.document().put("failureMessage", message);
        writeAtomically(directory(database, draftsFolder).resolve(number + ".json"), json(draft.document(), 0) + "\n", true);
    }

    /** A successful registry check proved that no bill was committed for this chalan, so it may be submitted again. */
    public static synchronized void markPendingAfterVerification(String database, long number, Path draftsFolder)
            throws IOException {
        Draft draft = read(database, number, draftsFolder);
        if ("SUBMITTED".equals(draft.status()))
            throw new IOException("A submitted chalan cannot be returned to pending.");
        draft.document().put("status", "PENDING_SUBMISSION");
        draft.document().put("registryStatus", "PENDING_BILL");
        draft.document().put("requiresReservationRevalidation", true);
        draft.document().remove("failureMessage");
        draft.document().put("updatedAt", ZonedDateTime.now(ZoneId.of("Asia/Kolkata")).toString());
        writeAtomically(directory(database, draftsFolder).resolve(number + ".json"), json(draft.document(), 0) + "\n", true);
    }

    /** Adds registry metadata to legacy local chalans without changing their bill-submission status. */
    public static synchronized Draft prepareForRegistry(String database, long number, Path draftsFolder) throws IOException {
        Draft draft = read(database, number, draftsFolder);
        Map<String, Object> document = draft.document();
        boolean changed = false;
        if (text(document.get("draftId")).isBlank()) {
            document.put("draftId", UUID.randomUUID().toString());
            changed = true;
        }
        if (text(document.get("machineId")).isBlank()) {
            document.put("machineId", machineId(draftsFolder));
            changed = true;
        }
        if (text(document.get("registryStatus")).isBlank()) {
            document.put("registryStatus", "LOCAL_ONLY");
            changed = true;
        }
        if (changed) {
            document.put("updatedAt", ZonedDateTime.now(ZoneId.of("Asia/Kolkata")).toString());
            writeAtomically(directory(database, draftsFolder).resolve(number + ".json"), json(document, 0) + "\n", true);
        }
        return new Draft(number, document);
    }

    public static RegistryMetadata registryMetadata(Draft draft) throws IOException {
        String draftId = text(draft.document().get("draftId"));
        String machineId = text(draft.document().get("machineId"));
        if (draftId.isBlank() || machineId.isBlank()) throw new IOException("Chalan registry metadata is incomplete.");
        try { UUID.fromString(draftId); }
        catch (IllegalArgumentException error) { throw new IOException("Chalan draft ID is invalid.", error); }
        return new RegistryMetadata(draftId, machineId, draft.number());
    }

    public static synchronized void markRegistered(String database, long number, Path draftsFolder,
                                                   long databaseChalanId, String registryStatus) throws IOException {
        Draft draft = read(database, number, draftsFolder);
        if (databaseChalanId <= 0 || registryStatus == null || registryStatus.isBlank())
            throw new IOException("Invalid registered-chalan details.");
        Object existingId = draft.document().get("databaseChalanId");
        if (existingId != null && !"NA".equals(existingId.toString())
                && new BigDecimal(existingId.toString()).compareTo(BigDecimal.valueOf(databaseChalanId)) != 0)
            throw new IOException("This chalan is already associated with another registry ID.");
        draft.document().put("databaseChalanId", databaseChalanId);
        // A delayed upload response must not downgrade a confirmed submission or uncertainty marker.
        if ("SUBMITTED".equals(draft.status())) draft.document().put("registryStatus", "SUBMITTED");
        else if ("VERIFICATION_REQUIRED".equals(draft.status())) draft.document().put("registryStatus", "VERIFICATION_REQUIRED");
        else if (!"SUBMITTED".equals(draft.registryStatus()) && !"VERIFICATION_REQUIRED".equals(draft.registryStatus()))
            draft.document().put("registryStatus", registryStatus);
        draft.document().put("updatedAt", ZonedDateTime.now(ZoneId.of("Asia/Kolkata")).toString());
        writeAtomically(directory(database, draftsFolder).resolve(number + ".json"), json(draft.document(), 0) + "\n", true);
    }

    @SuppressWarnings("unchecked")
    public static Map<String, Object> object(Object value) throws IOException {
        if (!(value instanceof Map<?, ?>)) throw new IOException("Expected JSON object.");
        return (Map<String, Object>) value;
    }
    public static java.util.List<?> array(Object value) throws IOException {
        if (!(value instanceof java.util.List<?> list)) throw new IOException("Expected JSON array.");
        return list;
    }
    public static int integer(Object value) throws IOException {
        try { return new BigDecimal(String.valueOf(value)).intValueExact(); }
        catch (RuntimeException error) { throw new IOException("Expected a whole number: " + value, error); }
    }

    private static Path directory(String database, Path draftsFolder) throws IOException {
        if (database == null || database.isBlank() || database.equals(".") || database.equals("..")
                || database.matches(".*[<>:\"/\\\\|?*\\p{Cntrl}].*") || database.endsWith(".") || database.endsWith(" "))
            throw new IOException("Invalid database folder name.");
        return draftsFolder.toAbsolutePath().normalize().resolve(database).resolve("sales");
    }

    private static String machineId(Path draftsFolder) throws IOException {
        Path root = draftsFolder.toAbsolutePath().normalize();
        Files.createDirectories(root);
        Path identityFile = root.resolve(".machine-id");
        if (Files.exists(identityFile)) {
            String existing = Files.readString(identityFile, StandardCharsets.UTF_8).trim();
            try { return UUID.fromString(existing).toString(); }
            catch (IllegalArgumentException error) { throw new IOException("The local machine ID is invalid.", error); }
        }
        String generated = UUID.randomUUID().toString();
        try {
            writeAtomically(identityFile, generated + "\n", false);
            return generated;
        } catch (FileAlreadyExistsException ignored) {
            String existing = Files.readString(identityFile, StandardCharsets.UTF_8).trim();
            try { return UUID.fromString(existing).toString(); }
            catch (IllegalArgumentException error) { throw new IOException("The local machine ID is invalid.", error); }
        }
    }

    private static String text(Object value) { return value == null ? "" : value.toString().trim(); }

    public static synchronized SavedChalan generateChalan(Map<String, Object> snapshot,
                                                          String database, Path draftsFolder) throws IOException {
        return createChalan(snapshot, database, draftsFolder, false).saved();
    }

    /** Acquire the editing lease before publishing JSON, so another window cannot claim the new draft. */
    public static synchronized OwnedChalan generateOwnedChalan(Map<String, Object> snapshot,
                                                              String database, Path draftsFolder) throws IOException {
        return createChalan(snapshot, database, draftsFolder, true);
    }

    private static OwnedChalan createChalan(Map<String, Object> snapshot, String database,
                                            Path draftsFolder, boolean own) throws IOException {
        if (database == null || database.isBlank() || database.equals(".") || database.equals("..")
                || database.matches(".*[<>:\"/\\\\|?*\\p{Cntrl}].*")
                || database.endsWith(".") || database.endsWith(" ")) {
            throw new IOException("Invalid database folder name.");
        }
        Path directory = draftsFolder.toAbsolutePath().normalize().resolve(database).resolve("sales");
        Files.createDirectories(directory);
        // Keep the lock file: removing it could let two processes lock different files.
        try (FileChannel channel = FileChannel.open(directory.resolve(".numbering.lock"),
                StandardOpenOption.CREATE, StandardOpenOption.WRITE);
             FileLock ignored = channel.lock()) {
            Path counter = directory.resolve(".last-number");
            long highest = 0;
            if (Files.exists(counter)) {
                try {
                    highest = Long.parseLong(Files.readString(counter).trim());
                    if (highest < 0) throw new NumberFormatException();
                } catch (NumberFormatException error) {
                    throw new IOException("The local chalan counter is invalid; numbering was stopped.", error);
                }
            }
            try (DirectoryStream<Path> files = Files.newDirectoryStream(directory, "*.json")) {
                for (Path file : files) {
                    String name = file.getFileName().toString();
                    if (name.matches("[1-9][0-9]*\\.json")) {
                        try { highest = Math.max(highest, Long.parseLong(name.substring(0, name.length() - 5))); }
                        catch (NumberFormatException error) { throw new IOException("Chalan number is too large.", error); }
                    }
                }
            }
            if (highest == Long.MAX_VALUE) throw new IOException("Chalan numbering is exhausted.");
            long number = highest + 1;
            if (own && number > Integer.MAX_VALUE) throw new IOException("Chalan number exceeds the supported bill-window range.");
            Map<String, Object> document = new LinkedHashMap<>();
            document.put("schemaVersion", 1);
            document.put("chalanNumber", number);
            document.put("draftNumber", number);
            document.put("draftId", UUID.randomUUID().toString());
            document.put("machineId", machineId(draftsFolder));
            document.put("createdAt", ZonedDateTime.now(ZoneId.of("Asia/Kolkata")).toString());
            document.put("database", database);
            document.put("status", "PENDING_SUBMISSION");
            document.put("registryStatus", "LOCAL_ONLY");
            document.put("requiresReservationRevalidation", true);
            document.put("snapshot", snapshot);
            String json = json(document, 0) + "\n";
            // Reserve before publishing so deleting an old JSON cannot reuse its number.
            writeAtomically(counter, Long.toString(number), true);
            Path target = directory.resolve(number + ".json");
            Lease lease = own ? acquire(database, number, draftsFolder) : null;
            try {
                writeAtomically(target, json, false);
                return new OwnedChalan(new SavedChalan(number, target), lease);
            } catch (IOException | RuntimeException failure) {
                if (lease != null) try { lease.close(); } catch (IOException closeError) { failure.addSuppressed(closeError); }
                throw failure;
            }
        }
    }

    private static void writeAtomically(Path target, String text, boolean replace) throws IOException {
        Path temporary = Files.createTempFile(target.getParent(), ".chalan-", ".tmp");
        try {
            try (FileChannel output = FileChannel.open(temporary, StandardOpenOption.WRITE)) {
                ByteBuffer bytes = StandardCharsets.UTF_8.encode(text);
                while (bytes.hasRemaining()) output.write(bytes);
                output.force(true);
            }
            if (!replace && Files.exists(target)) throw new FileAlreadyExistsException(target.toString());
            if (replace) Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            else Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE);
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String json(Object value, int depth) throws IOException {
        if (value == null) return "null";
        if (value instanceof String text) return quote(text);
        if (value instanceof Boolean || value instanceof Integer || value instanceof Long || value instanceof BigDecimal) return value.toString();
        String indent = "  ".repeat(depth + 1);
        StringBuilder result = new StringBuilder();
        if (value instanceof Map<?, ?> map) {
            result.append('{');
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (result.length() > 1) result.append(',');
                result.append('\n').append(indent).append(quote(entry.getKey().toString()))
                        .append(": ").append(json(entry.getValue(), depth + 1));
            }
            if (!map.isEmpty()) result.append('\n').append("  ".repeat(depth));
            return result.append('}').toString();
        }
        if (value instanceof Iterable<?> values) {
            result.append('[');
            for (Object element : values) {
                if (result.length() > 1) result.append(',');
                result.append('\n').append(indent).append(json(element, depth + 1));
            }
            if (result.length() > 1) result.append('\n').append("  ".repeat(depth));
            return result.append(']').toString();
        }
        throw new IOException("Unsupported chalan snapshot value: " + value.getClass().getName());
    }

    private static String quote(String text) {
        StringBuilder result = new StringBuilder("\"");
        for (char character : text.toCharArray()) {
            if (character == '"' || character == '\\') result.append('\\').append(character);
            else if (character < 32) result.append(String.format("\\u%04x", (int) character));
            else result.append(character);
        }
        return result.append('"').toString();
    }

    /** Strict local reader; keeps decimal strings and null table cells unchanged. */
    private static final class Json {
        private final String text;
        private int offset;
        Json(String text) { this.text = text; }
        Object read() throws IOException {
            Object result = value(0);
            whitespace();
            if (offset != text.length()) throw bad();
            return result;
        }
        private Object value(int depth) throws IOException {
            if (depth > 40) throw bad();
            whitespace();
            if (offset >= text.length()) throw bad();
            char current = text.charAt(offset);
            if (current == '"') return string();
            if (current == '{') {
                offset++;
                Map<String, Object> map = new LinkedHashMap<>();
                whitespace();
                if (take('}')) return map;
                do {
                    whitespace();
                    String key = string();
                    whitespace();
                    if (!take(':') || map.containsKey(key)) throw bad();
                    map.put(key, value(depth + 1));
                    whitespace();
                    if (take('}')) return map;
                } while (take(','));
                throw bad();
            }
            if (current == '[') {
                offset++;
                java.util.List<Object> list = new ArrayList<>();
                whitespace();
                if (take(']')) return list;
                do {
                    list.add(value(depth + 1));
                    whitespace();
                    if (take(']')) return list;
                } while (take(','));
                throw bad();
            }
            for (String literal : new String[]{"true", "false", "null"}) {
                if (text.startsWith(literal, offset)) {
                    offset += literal.length();
                    return literal.equals("null") ? null : Boolean.valueOf(literal);
                }
            }
            java.util.regex.Matcher matcher = java.util.regex.Pattern.compile("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?").matcher(text);
            matcher.region(offset, text.length());
            if (!matcher.lookingAt()) throw bad();
            offset = matcher.end();
            return new BigDecimal(matcher.group());
        }
        private String string() throws IOException {
            if (!take('"')) throw bad();
            StringBuilder out = new StringBuilder();
            while (offset < text.length()) {
                char next = text.charAt(offset++);
                if (next == '"') return out.toString();
                if (next < 32) throw bad();
                if (next != '\\') { out.append(next); continue; }
                if (offset >= text.length()) throw bad();
                char escape = text.charAt(offset++);
                switch (escape) {
                    case '"', '\\', '/' -> out.append(escape);
                    case 'b' -> out.append('\b');
                    case 'f' -> out.append('\f');
                    case 'n' -> out.append('\n');
                    case 'r' -> out.append('\r');
                    case 't' -> out.append('\t');
                    case 'u' -> {
                        if (offset + 4 > text.length()) throw bad();
                        try { out.append((char) Integer.parseInt(text.substring(offset, offset + 4), 16)); }
                        catch (NumberFormatException error) { throw bad(); }
                        offset += 4;
                    }
                    default -> throw bad();
                }
            }
            throw bad();
        }
        private boolean take(char expected) {
            if (offset < text.length() && text.charAt(offset) == expected) { offset++; return true; }
            return false;
        }
        private void whitespace() { while (offset < text.length() && " \n\r\t".indexOf(text.charAt(offset)) >= 0) offset++; }
        private IOException bad() { return new IOException("Invalid chalan JSON at character " + offset + "."); }
    }
}

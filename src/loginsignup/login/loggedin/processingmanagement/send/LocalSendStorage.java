package loginsignup.login.loggedin.processingmanagement.send;

import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

public class LocalSendStorage {
    private static final int SCHEMA_VERSION = 1;

    /**
     * Complete recoverable UI state for one unfinished Send window.
     * Values remain text where the user can leave a field incomplete while editing.
     */
    public static record SendState(
            String dateText,
            Integer sendFromGodownId,
            Integer sendToGodownId,
            int selectedPacketIndex,
            String selectedSource,
            List<PacketState> packets
    ) {
        public SendState {
            packets = packets == null ? List.of() : List.copyOf(packets);
        }
    }

    /** One editable packet in an unfinished Send. */
    public static record PacketState(
            String customerName,
            String remark,
            List<ItemState> items
    ) {
        public PacketState {
            items = items == null ? List.of() : List.copyOf(items);
        }
    }

    /**
     * One packet row plus the source identifiers needed to revalidate it before final submission.
     * Null source IDs describe an inventory item; parentSendItemId describes an incoming transfer.
     */
    public static record ItemState(
            String designId,
            Integer orderSlipId,
            Long orderSlipItemId,
            Long parentSendItemId,
            String itemName,
            String quantityText,
            String remark
    ) {
    }

    /** Writes the latest unfinished Send state without creating any database records. */
    public static synchronized void pushToJson(String database, SendState state) throws IOException {
        if (state == null) throw new IOException("Cannot save an empty Send state.");
        Path target = storageFile(database);
        Files.createDirectories(target.getParent());
        writeAtomically(target, json(document(database, state), 0) + "\n");
    }

    /** Returns null when this database has no unfinished Send state yet. */
    public static synchronized SendState readFromJson(String database) throws IOException {
        Path target = storageFile(database);
        if (!Files.isRegularFile(target)) return null;

        Map<String, Object> document = object(new Json(Files.readString(target, StandardCharsets.UTF_8)).read(), "document");
        if (integer(document.get("schemaVersion"), "schemaVersion") != SCHEMA_VERSION) {
            throw new IOException("Unsupported local Send state version.");
        }
        if (!database.equals(string(document.get("database"), "database"))) {
            throw new IOException("Local Send state belongs to a different database.");
        }

        List<PacketState> packets = new ArrayList<>();
        for (Object packetValue : array(document.get("packets"), "packets")) {
            Map<String, Object> packet = object(packetValue, "packet");
            List<ItemState> items = new ArrayList<>();
            for (Object itemValue : array(packet.get("items"), "packet items")) {
                Map<String, Object> item = object(itemValue, "item");
                items.add(new ItemState(
                        nullableString(item.get("designId"), "item designId"),
                        nullableInteger(item.get("orderSlipId"), "item orderSlipId"),
                        nullableLong(item.get("orderSlipItemId"), "item orderSlipItemId"),
                        nullableLong(item.get("parentSendItemId"), "item parentSendItemId"),
                        nullableString(item.get("itemName"), "item name"),
                        nullableString(item.get("quantityText"), "item quantity"),
                        nullableString(item.get("remark"), "item remark")
                ));
            }
            packets.add(new PacketState(
                    nullableString(packet.get("customerName"), "packet customer"),
                    nullableString(packet.get("remark"), "packet remark"),
                    items
            ));
        }
        return new SendState(
                nullableString(document.get("dateText"), "dateText"),
                nullableInteger(document.get("sendFromGodownId"), "sendFromGodownId"),
                nullableInteger(document.get("sendToGodownId"), "sendToGodownId"),
                integer(document.get("selectedPacketIndex"), "selectedPacketIndex"),
                nullableString(document.get("selectedSource"), "selectedSource"),
                packets
        );
    }

    /** Removes the local recovery copy after the corresponding Send has been confirmed. */
    public static synchronized void clearLocalSendState(String database) throws IOException {
        Files.deleteIfExists(storageFile(database));
    }

    private static Path storageFile(String database) throws IOException {
        if (database == null || database.isBlank() || database.equals(".") || database.equals("..")
                || database.matches(".*[<>:\"/\\\\|?*\\p{Cntrl}].*") || database.endsWith(" ")
                || database.endsWith(".") || database.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?")) {
            throw new IOException("The database name cannot be used for local Send storage.");
        }
        return Path.of("drafts", "send", database, "sendState.json").toAbsolutePath().normalize();
    }

    private static Map<String, Object> object(Object value, String label) throws IOException {
        if (value instanceof Map<?, ?> map) {
            Map<String, Object> result = new LinkedHashMap<>();
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (!(entry.getKey() instanceof String key)) throw new IOException("Invalid local Send " + label + " key.");
                result.put(key, entry.getValue());
            }
            return result;
        }
        throw new IOException("Invalid local Send " + label + ".");
    }

    private static List<?> array(Object value, String label) throws IOException {
        if (value instanceof List<?> list) return list;
        throw new IOException("Invalid local Send " + label + ".");
    }

    private static String string(Object value, String label) throws IOException {
        if (value instanceof String text) return text;
        throw new IOException("Invalid local Send " + label + ".");
    }

    private static String nullableString(Object value, String label) throws IOException {
        if (value == null) return null;
        return string(value, label);
    }

    private static int integer(Object value, String label) throws IOException {
        if (!(value instanceof BigDecimal number)) throw new IOException("Invalid local Send " + label + ".");
        try {
            return number.intValueExact();
        } catch (ArithmeticException invalid) {
            throw new IOException("Invalid local Send " + label + ".", invalid);
        }
    }

    private static Integer nullableInteger(Object value, String label) throws IOException {
        return value == null ? null : integer(value, label);
    }

    private static Long nullableLong(Object value, String label) throws IOException {
        if (value == null) return null;
        if (!(value instanceof BigDecimal number)) throw new IOException("Invalid local Send " + label + ".");
        try {
            return number.longValueExact();
        } catch (ArithmeticException invalid) {
            throw new IOException("Invalid local Send " + label + ".", invalid);
        }
    }

    private static Map<String, Object> document(String database, SendState state) {
        Map<String, Object> document = new LinkedHashMap<>();
        document.put("schemaVersion", SCHEMA_VERSION);
        document.put("database", database);
        document.put("dateText", state.dateText());
        document.put("sendFromGodownId", state.sendFromGodownId());
        document.put("sendToGodownId", state.sendToGodownId());
        document.put("selectedPacketIndex", state.selectedPacketIndex());
        document.put("selectedSource", state.selectedSource());

        List<Map<String, Object>> packets = new ArrayList<>();
        for (PacketState packet : state.packets()) {
            Map<String, Object> packetDocument = new LinkedHashMap<>();
            packetDocument.put("customerName", packet.customerName());
            packetDocument.put("remark", packet.remark());
            List<Map<String, Object>> items = new ArrayList<>();
            for (ItemState item : packet.items()) {
                Map<String, Object> itemDocument = new LinkedHashMap<>();
                itemDocument.put("designId", item.designId());
                itemDocument.put("orderSlipId", item.orderSlipId());
                itemDocument.put("orderSlipItemId", item.orderSlipItemId());
                itemDocument.put("parentSendItemId", item.parentSendItemId());
                itemDocument.put("itemName", item.itemName());
                itemDocument.put("quantityText", item.quantityText());
                itemDocument.put("remark", item.remark());
                items.add(itemDocument);
            }
            packetDocument.put("items", items);
            packets.add(packetDocument);
        }
        document.put("packets", packets);
        return document;
    }

    private static void writeAtomically(Path target, String content) throws IOException {
        Path temporary = Files.createTempFile(target.getParent(), ".send-state-", ".tmp");
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            try {
                Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
            } catch (AtomicMoveNotSupportedException unsupported) {
                Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING);
            }
        } finally {
            Files.deleteIfExists(temporary);
        }
    }

    private static String json(Object value, int depth) throws IOException {
        if (depth > 40) throw new IOException("Send state is nested too deeply.");
        if (value == null) return "null";
        if (value instanceof String text) return quote(text);
        if (value instanceof Number || value instanceof Boolean) return value.toString();

        String indent = "  ".repeat(depth + 1);
        if (value instanceof Map<?, ?> map) {
            StringBuilder result = new StringBuilder("{");
            for (Map.Entry<?, ?> entry : map.entrySet()) {
                if (result.length() > 1) result.append(',');
                result.append('\n').append(indent).append(quote(entry.getKey().toString()))
                        .append(": ").append(json(entry.getValue(), depth + 1));
            }
            if (!map.isEmpty()) result.append('\n').append("  ".repeat(depth));
            return result.append('}').toString();
        }
        if (value instanceof Iterable<?> values) {
            StringBuilder result = new StringBuilder("[");
            for (Object element : values) {
                if (result.length() > 1) result.append(',');
                result.append('\n').append(indent).append(json(element, depth + 1));
            }
            if (result.length() > 1) result.append('\n').append("  ".repeat(depth));
            return result.append(']').toString();
        }
        throw new IOException("Unsupported Send state value: " + value.getClass().getName());
    }

    private static String quote(String text) {
        StringBuilder result = new StringBuilder("\"");
        for (char character : text.toCharArray()) {
            if (character == '\"' || character == '\\') result.append('\\').append(character);
            else if (character < 32) result.append(String.format("\\u%04x", (int) character));
            else result.append(character);
        }
        return result.append('\"').toString();
    }

    /** Strict JSON reader for the local Send state document. */
    private static final class Json {
        private final String text;
        private int offset;

        private Json(String text) {
            this.text = text;
        }

        private Object read() throws IOException {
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
            if (current == '\"') return string();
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
                List<Object> list = new ArrayList<>();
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
            java.util.regex.Matcher number = java.util.regex.Pattern
                    .compile("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?")
                    .matcher(text);
            number.region(offset, text.length());
            if (!number.lookingAt()) throw bad();
            offset = number.end();
            return new BigDecimal(number.group());
        }

        private String string() throws IOException {
            if (!take('\"')) throw bad();
            StringBuilder result = new StringBuilder();
            while (offset < text.length()) {
                char next = text.charAt(offset++);
                if (next == '\"') return result.toString();
                if (next < 32) throw bad();
                if (next != '\\') {
                    result.append(next);
                    continue;
                }
                if (offset >= text.length()) throw bad();
                char escape = text.charAt(offset++);
                switch (escape) {
                    case '\"', '\\', '/' -> result.append(escape);
                    case 'b' -> result.append('\b');
                    case 'f' -> result.append('\f');
                    case 'n' -> result.append('\n');
                    case 'r' -> result.append('\r');
                    case 't' -> result.append('\t');
                    case 'u' -> {
                        if (offset + 4 > text.length()) throw bad();
                        try {
                            result.append((char) Integer.parseInt(text.substring(offset, offset + 4), 16));
                        } catch (NumberFormatException error) {
                            throw bad();
                        }
                        offset += 4;
                    }
                    default -> throw bad();
                }
            }
            throw bad();
        }

        private boolean take(char expected) {
            if (offset < text.length() && text.charAt(offset) == expected) {
                offset++;
                return true;
            }
            return false;
        }

        private void whitespace() {
            while (offset < text.length() && " \n\r\t".indexOf(text.charAt(offset)) >= 0) offset++;
        }

        private IOException bad() {
            return new IOException("Invalid local Send JSON at character " + offset + ".");
        }
    }
}

package loginsignup.login.loggedin.ordermanagement.pushpacket;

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

/** Writes PushPacket data in the same local Send-state format used by the process worktree. */
final class PushPacketStorage {
    private static final int SCHEMA_VERSION = 1;

    private PushPacketStorage() { }

    static synchronized Path append(String database, PushPacket packet) throws IOException {
        if (packet == null) throw new IOException("Cannot append an empty packet.");
        Path target = storageFile(database);
        State existing = Files.isRegularFile(target) ? read(target, database) : null;
        List<Packet> packets = new ArrayList<>(existing == null ? List.of() : existing.packets);
        List<Item> items = new ArrayList<>();
        for (PushPacket.Item item : packet.items()) {
            items.add(new Item(item.designId(), packet.orderSlipId(), item.orderSlipItemId(), null,
                    item.itemName(), String.valueOf(item.quantity()), item.remark()));
        }
        packets.add(new Packet(packet.customerName(), packet.packetRemark(), items));
        State updated = existing == null
                ? new State(null, null, null, 0, null, packets)
                : new State(existing.dateText, existing.fromGodown, existing.toGodown,
                        existing.selectedPacketIndex, existing.selectedSource, packets);
        Files.createDirectories(target.getParent());
        writeAtomically(target, json(document(database, updated), 0) + "\n");
        return target;
    }

    private record State(String dateText, Integer fromGodown, Integer toGodown,
                         int selectedPacketIndex, String selectedSource, List<Packet> packets) { }
    private record Packet(String customerName, String remark, List<Item> items) { }
    private record Item(String designId, Integer orderSlipId, Long orderSlipItemId, Long parentSendItemId,
                        String itemName, String quantityText, String remark) { }

    private static State read(Path target, String database) throws IOException {
        Map<String, Object> root = object(new Json(Files.readString(target, StandardCharsets.UTF_8)).read(), "document");
        if (integer(root.get("schemaVersion"), "schemaVersion") != SCHEMA_VERSION) throw new IOException("Unsupported local Send state version.");
        if (!database.equals(string(root.get("database"), "database"))) throw new IOException("Local Send state belongs to a different database.");
        List<Packet> packets = new ArrayList<>();
        for (Object packetValue : array(root.get("packets"), "packets")) {
            Map<String, Object> packet = object(packetValue, "packet");
            List<Item> items = new ArrayList<>();
            for (Object itemValue : array(packet.get("items"), "packet items")) {
                Map<String, Object> item = object(itemValue, "item");
                items.add(new Item(nullableString(item.get("designId"), "designId"), nullableInteger(item.get("orderSlipId"), "orderSlipId"),
                        nullableLong(item.get("orderSlipItemId"), "orderSlipItemId"), nullableLong(item.get("parentSendItemId"), "parentSendItemId"),
                        nullableString(item.get("itemName"), "itemName"), nullableString(item.get("quantityText"), "quantityText"),
                        nullableString(item.get("remark"), "remark")));
            }
            packets.add(new Packet(nullableString(packet.get("customerName"), "customerName"), nullableString(packet.get("remark"), "remark"), items));
        }
        return new State(nullableString(root.get("dateText"), "dateText"), nullableInteger(root.get("sendFromGodownId"), "sendFromGodownId"),
                nullableInteger(root.get("sendToGodownId"), "sendToGodownId"), integer(root.get("selectedPacketIndex"), "selectedPacketIndex"),
                nullableString(root.get("selectedSource"), "selectedSource"), packets);
    }

    private static Path storageFile(String database) throws IOException {
        if (database == null || database.isBlank() || database.equals(".") || database.equals("..")
                || database.matches(".*[<>:\"/\\\\|?*\\p{Cntrl}].*") || database.endsWith(" ") || database.endsWith(".")
                || database.matches("(?i)(CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9])(\\..*)?")) {
            throw new IOException("The database name cannot be used for local Send storage.");
        }
        return Path.of("drafts", "send", database, "sendState.json").toAbsolutePath().normalize();
    }

    private static Map<String, Object> document(String database, State state) {
        Map<String, Object> root = new LinkedHashMap<>();
        root.put("schemaVersion", SCHEMA_VERSION); root.put("database", database); root.put("dateText", state.dateText);
        root.put("sendFromGodownId", state.fromGodown); root.put("sendToGodownId", state.toGodown);
        root.put("selectedPacketIndex", state.selectedPacketIndex); root.put("selectedSource", state.selectedSource);
        List<Map<String, Object>> packets = new ArrayList<>();
        for (Packet packet : state.packets) {
            Map<String, Object> packetMap = new LinkedHashMap<>();
            packetMap.put("customerName", packet.customerName); packetMap.put("remark", packet.remark);
            List<Map<String, Object>> items = new ArrayList<>();
            for (Item item : packet.items) {
                Map<String, Object> itemMap = new LinkedHashMap<>();
                itemMap.put("designId", item.designId); itemMap.put("orderSlipId", item.orderSlipId); itemMap.put("orderSlipItemId", item.orderSlipItemId);
                itemMap.put("parentSendItemId", item.parentSendItemId); itemMap.put("itemName", item.itemName); itemMap.put("quantityText", item.quantityText); itemMap.put("remark", item.remark);
                items.add(itemMap);
            }
            packetMap.put("items", items); packets.add(packetMap);
        }
        root.put("packets", packets); return root;
    }

    private static void writeAtomically(Path target, String content) throws IOException {
        Path temporary = Files.createTempFile(target.getParent(), ".send-state-", ".tmp");
        try {
            Files.writeString(temporary, content, StandardCharsets.UTF_8);
            try { Files.move(temporary, target, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING); }
            catch (AtomicMoveNotSupportedException unsupported) { Files.move(temporary, target, StandardCopyOption.REPLACE_EXISTING); }
        } finally { Files.deleteIfExists(temporary); }
    }

    private static Map<String, Object> object(Object value, String label) throws IOException {
        if (!(value instanceof Map<?, ?> map)) throw invalid(label);
        Map<String, Object> result = new LinkedHashMap<>();
        for (Map.Entry<?, ?> entry : map.entrySet()) {
            if (!(entry.getKey() instanceof String key)) throw invalid(label + " key");
            result.put(key, entry.getValue());
        }
        return result;
    }
    private static List<?> array(Object value, String label) throws IOException { if (value instanceof List<?> list) return list; throw invalid(label); }
    private static String string(Object value, String label) throws IOException { if (value instanceof String text) return text; throw invalid(label); }
    private static String nullableString(Object value, String label) throws IOException { return value == null ? null : string(value, label); }
    private static int integer(Object value, String label) throws IOException { try { return number(value, label).intValueExact(); } catch (ArithmeticException error) { throw invalid(label, error); } }
    private static Integer nullableInteger(Object value, String label) throws IOException { return value == null ? null : integer(value, label); }
    private static Long nullableLong(Object value, String label) throws IOException { try { return value == null ? null : number(value, label).longValueExact(); } catch (ArithmeticException error) { throw invalid(label, error); } }
    private static BigDecimal number(Object value, String label) throws IOException { if (value instanceof BigDecimal number) return number; throw invalid(label); }
    private static IOException invalid(String label) { return new IOException("Invalid local Send " + label + "."); }
    private static IOException invalid(String label, Exception cause) { return new IOException("Invalid local Send " + label + ".", cause); }

    private static String json(Object value, int depth) throws IOException {
        if (depth > 40) throw new IOException("Send state is nested too deeply.");
        if (value == null) return "null";
        if (value instanceof String text) return quote(text);
        if (value instanceof Number || value instanceof Boolean) return value.toString();
        String indent = "  ".repeat(depth + 1);
        if (value instanceof Map<?, ?> map) {
            StringBuilder out = new StringBuilder("{");
            for (Map.Entry<?, ?> entry : map.entrySet()) { if (out.length() > 1) out.append(','); out.append('\n').append(indent).append(quote(entry.getKey().toString())).append(": ").append(json(entry.getValue(), depth + 1)); }
            if (!map.isEmpty()) out.append('\n').append("  ".repeat(depth)); return out.append('}').toString();
        }
        if (value instanceof Iterable<?> values) {
            StringBuilder out = new StringBuilder("[");
            for (Object element : values) { if (out.length() > 1) out.append(','); out.append('\n').append(indent).append(json(element, depth + 1)); }
            if (out.length() > 1) out.append('\n').append("  ".repeat(depth)); return out.append(']').toString();
        }
        throw new IOException("Unsupported Send state value.");
    }
    private static String quote(String text) { StringBuilder out = new StringBuilder("\""); for (char c : text.toCharArray()) { if (c == '"' || c == '\\') out.append('\\').append(c); else if (c < 32) out.append(String.format("\\u%04x", (int) c)); else out.append(c); } return out.append('"').toString(); }

    private static final class Json {
        private final String text; private int offset;
        Json(String text) { this.text = text; }
        Object read() throws IOException { Object result = value(0); whitespace(); if (offset != text.length()) throw bad(); return result; }
        Object value(int depth) throws IOException {
            if (depth > 40) throw bad(); whitespace(); if (offset >= text.length()) throw bad(); char current = text.charAt(offset);
            if (current == '"') return string();
            if (current == '{') { offset++; Map<String,Object> map = new LinkedHashMap<>(); whitespace(); if (take('}')) return map; do { whitespace(); String key = string(); whitespace(); if (!take(':') || map.containsKey(key)) throw bad(); map.put(key, value(depth + 1)); whitespace(); if (take('}')) return map; } while (take(',')); throw bad(); }
            if (current == '[') { offset++; List<Object> list = new ArrayList<>(); whitespace(); if (take(']')) return list; do { list.add(value(depth + 1)); whitespace(); if (take(']')) return list; } while (take(',')); throw bad(); }
            for (String literal : new String[]{"true","false","null"}) if (text.startsWith(literal, offset)) { offset += literal.length(); return literal.equals("null") ? null : Boolean.valueOf(literal); }
            java.util.regex.Matcher number = java.util.regex.Pattern.compile("-?(?:0|[1-9][0-9]*)(?:\\.[0-9]+)?(?:[eE][+-]?[0-9]+)?").matcher(text); number.region(offset, text.length()); if (!number.lookingAt()) throw bad(); offset = number.end(); return new BigDecimal(number.group());
        }
        String string() throws IOException { if (!take('"')) throw bad(); StringBuilder out = new StringBuilder(); while (offset < text.length()) { char next = text.charAt(offset++); if (next == '"') return out.toString(); if (next < 32) throw bad(); if (next != '\\') { out.append(next); continue; } if (offset >= text.length()) throw bad(); switch (text.charAt(offset++)) { case '"','\\','/' -> out.append(text.charAt(offset - 1)); case 'b' -> out.append('\b'); case 'f' -> out.append('\f'); case 'n' -> out.append('\n'); case 'r' -> out.append('\r'); case 't' -> out.append('\t'); case 'u' -> { if (offset + 4 > text.length()) throw bad(); try { out.append((char) Integer.parseInt(text.substring(offset, offset + 4), 16)); } catch (NumberFormatException e) { throw bad(); } offset += 4; } default -> throw bad(); } } throw bad(); }
        boolean take(char expected) { if (offset < text.length() && text.charAt(offset) == expected) { offset++; return true; } return false; }
        void whitespace() { while (offset < text.length() && " \n\r\t".indexOf(text.charAt(offset)) >= 0) offset++; }
        IOException bad() { return new IOException("Invalid local Send JSON at character " + offset + "."); }
    }
}

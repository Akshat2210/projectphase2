package loginsignup.login.loggedin.processingmanagement.send;

import java.io.IOException;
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
        if (database == null || database.isBlank() || database.equals(".") || database.equals("..")
                || database.matches(".*[<>:\"/\\\\|?*\\p{Cntrl}].*") || database.endsWith(" ")
                || database.endsWith(".")) {
            throw new IOException("The database name cannot be used for local Send storage.");
        }
        if (state == null) throw new IOException("Cannot save an empty Send state.");

        Path target = Path.of("drafts", "send", database, "sendState.json").toAbsolutePath().normalize();
        Files.createDirectories(target.getParent());
        writeAtomically(target, json(document(database, state), 0) + "\n");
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
}

package loginsignup.login.loggedin.ordermanagement.pushpacket;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.List;
import java.util.Objects;
import java.util.UUID;

/**
 * One locally saved packet prepared from an order slip for the processing Send flow.
 * It has no database side effects: it only represents the chosen order items.
 */
public record PushPacket(
        String packetId,
        int orderSlipId,
        String customerName,
        Instant createdAt,
        String packetRemark,
        List<Item> items
) {
    public PushPacket {
        if (packetId == null || packetId.isBlank()) throw new IllegalArgumentException("Packet ID is required.");
        try {
            UUID.fromString(packetId);
        } catch (IllegalArgumentException invalidId) {
            throw new IllegalArgumentException("Packet ID must be a UUID.", invalidId);
        }
        if (orderSlipId <= 0) throw new IllegalArgumentException("Order slip ID must be positive.");
        customerName = requiredText(customerName, "Customer name", 50);
        createdAt = Objects.requireNonNull(createdAt, "Created time is required.");
        packetRemark = optionalText(packetRemark, 1000);
        items = items == null ? List.of() : List.copyOf(items);
        if (items.isEmpty()) throw new IllegalArgumentException("A push packet must contain at least one item.");
    }

    public static PushPacket create(int orderSlipId, String customerName, String packetRemark, List<Item> items) {
        return new PushPacket(UUID.randomUUID().toString(), orderSlipId, customerName, Instant.now(), packetRemark, items);
    }

    public static PushPacket create(int orderSlipId, String customerName, List<Item> items) {
        return create(orderSlipId, customerName, null, items);
    }

    /** A selected order-slip item and the exact quantity/remark intended for processing. */
    public record Item(
            long orderSlipItemId,
            String designId,
            String itemName,
            int quantity,
            String remark
    ) {
        public Item {
            if (orderSlipItemId <= 0) throw new IllegalArgumentException("Order slip item ID must be positive.");
            designId = optionalText(designId, 50);
            itemName = requiredText(itemName, "Item name", 255);
            if (quantity <= 0) throw new IllegalArgumentException("Item quantity must be positive.");
            remark = optionalText(remark, 1000);
        }
    }

    /** Appends the packet to drafts/send/<database>/sendState.json without setting Send-screen fields. */
    public static Path appendToSendState(String database, PushPacket packet) throws IOException {
        return PushPacketStorage.append(database, packet);
    }

    private static String requiredText(String value, String label, int maximumLength) {
        String normalized = optionalText(value, maximumLength);
        if (normalized == null) throw new IllegalArgumentException(label + " is required.");
        return normalized;
    }

    private static String optionalText(String value, int maximumLength) {
        if (value == null) return null;
        String normalized = value.stripTrailing();
        if (normalized.isBlank()) return null;
        if (normalized.codePointCount(0, normalized.length()) > maximumLength) {
            throw new IllegalArgumentException("Text must be at most " + maximumLength + " characters.");
        }
        return normalized;
    }

}

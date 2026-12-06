package loginsignup.login.loggedin.processingmanagement.send;

import java.util.List;

public class LocalSendStorage {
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
}

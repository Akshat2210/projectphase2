package loginsignup.login.loggedin.billing.newBill;

import utils.DBStructure;
import javax.swing.table.DefaultTableModel;
import java.io.IOException;
import java.sql.*;
import java.util.*;

/** All database work uses the owning NewBill transaction; never commits independently. */
public final class SaleChalanSubmission {
    private SaleChalanSubmission() { }

    public record RegistryChalan(long chalanId, String status, Integer billId) { }

    /** Reads the central registry without changing a local-only chalan. */
    public static RegistryChalan findRegistry(Connection connection, LocalSaleChalan.Draft draft)
            throws SQLException, IOException {
        return findRegistry(connection, LocalSaleChalan.registryMetadata(draft), false);
    }

    /** Ensures a local chalan is registered and locks its pending registry row for this bill transaction. */
    public static RegistryChalan ensurePendingRegistry(Connection connection, LocalSaleChalan.Draft draft)
            throws SQLException, IOException {
        if (connection.getAutoCommit()) throw new SQLException("Chalan submission requires the bill transaction.");
        SaleChalanRegistry.registerPending(connection, draft);
        RegistryChalan registry = findRegistry(connection, LocalSaleChalan.registryMetadata(draft), true);
        if (registry.billId() != null || !"PENDING_BILL".equals(registry.status()))
            throw new SQLException("This chalan is " + registry.status() + " and cannot be submitted again.");
        return registry;
    }

    /** Changes the registry only after all ordinary bill writes have succeeded, before the common commit. */
    public static void markSubmitted(Connection connection, RegistryChalan registry, int billId) throws SQLException {
        if (connection.getAutoCommit()) throw new SQLException("Chalan submission requires the bill transaction.");
        String update = "UPDATE " + DBStructure.CHALAN_BILL_CONNECTION_TABLE + " SET "
                + DBStructure.CHALAN_BILL_CONNECTION_BILL_ID + "=?,"
                + DBStructure.CHALAN_BILL_CONNECTION_STATUS + "='SUBMITTED' WHERE "
                + DBStructure.CHALAN_BILL_CONNECTION_ID + "=? AND "
                + DBStructure.CHALAN_BILL_CONNECTION_STATUS + "='PENDING_BILL' AND "
                + DBStructure.CHALAN_BILL_CONNECTION_BILL_ID + " IS NULL";
        try (PreparedStatement statement = connection.prepareStatement(update)) {
            statement.setInt(1, billId);
            statement.setLong(2, registry.chalanId());
            if (statement.executeUpdate() != 1)
                throw new SQLException("The chalan was changed by another submission. No bill was saved.");
        }
    }

    private static RegistryChalan findRegistry(Connection connection, LocalSaleChalan.RegistryMetadata metadata, boolean lock)
            throws SQLException {
        String query = "SELECT " + DBStructure.CHALAN_BILL_CONNECTION_ID + ","
                + DBStructure.CHALAN_BILL_CONNECTION_MACHINE_ID + ","
                + DBStructure.CHALAN_BILL_CONNECTION_LOCAL_NUMBER + ","
                + DBStructure.CHALAN_BILL_CONNECTION_STATUS + ","
                + DBStructure.CHALAN_BILL_CONNECTION_BILL_ID + " FROM "
                + DBStructure.CHALAN_BILL_CONNECTION_TABLE + " WHERE "
                + DBStructure.CHALAN_BILL_CONNECTION_DRAFT_ID + "=?" + (lock ? " FOR UPDATE" : "");
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, metadata.draftId());
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) return null;
                if (!metadata.machineId().equals(rows.getString(2)) || metadata.localChalanNumber() != rows.getLong(3))
                    throw new SQLException("This chalan draft ID is registered with a different machine or local number.");
                int billId = rows.getInt(5);
                Integer nullableBillId = rows.wasNull() ? null : billId;
                return new RegistryChalan(rows.getLong(1), rows.getString(4), nullableBillId);
            }
        }
    }

    public static Map<Integer, Integer> associations(LocalSaleChalan.Draft draft, DefaultTableModel model) throws IOException {
        Map<Integer, Integer> associations = new TreeMap<>();
        Map<String, Object> saved = LocalSaleChalan.object(draft.snapshot().get("orderSlipAssociations"));
        for (Map.Entry<String, Object> entry : saved.entrySet()) {
            int serial = LocalSaleChalan.integer(entry.getKey());
            int itemId = LocalSaleChalan.integer(entry.getValue());
            if (serial <= 0 || serial >= model.getRowCount() || itemId <= 0
                    || LocalSaleChalan.integer(model.getValueAt(serial - 1, NewBill.SNO_INDEX)) != serial)
                throw new IOException("Invalid saved order-slip association.");
            associations.put(serial, itemId);
        }
        // A displayed order-slip quantity without its real item ID must never bypass inventory deduction.
        for (int row = 0; row < model.getRowCount() - 1; row++) {
            if (LocalSaleChalan.integer(model.getValueAt(row, NewBill.SNO_INDEX)) != row + 1)
                throw new IOException("Chalan item serial numbers are not sequential.");
            Object marker = model.getValueAt(row, NewBill.ORDER_SLIP_QUANTITY_INDEX);
            boolean linked = marker != null && !marker.toString().isBlank();
            if (linked != associations.containsKey(row + 1)) throw new IOException("Incomplete saved order-slip link.");
        }
        for (int column = 0; column < model.getColumnCount(); column++) {
            Object value = model.getValueAt(model.getRowCount() - 1, column);
            if (value != null && !value.toString().isBlank()) throw new IOException("The draft is missing its blank entry row.");
        }
        return associations;
    }

    public static void reserveOrderSlipItems(Connection connection, DefaultTableModel model,
                                             Map<Integer, Integer> associations, String customer) throws SQLException, IOException {
        if (connection.getAutoCommit()) throw new SQLException("Order-slip reservations require the bill transaction.");
        Map<Integer, Integer> totals = new TreeMap<>();
        for (Map.Entry<Integer, Integer> entry : associations.entrySet()) {
            int quantity = LocalSaleChalan.integer(model.getValueAt(entry.getKey() - 1, NewBill.QUANTITY_INDEX));
            if (quantity <= 0) throw new IOException("Saved order-slip quantities must be greater than zero.");
            try { totals.merge(entry.getValue(), quantity, Math::addExact); }
            catch (ArithmeticException error) { throw new IOException("Saved order-slip quantity is too large.", error); }
        }
        String query = "UPDATE " + DBStructure.ORDER_SLIPS_TABLE + " SET " + DBStructure.ORDER_SLIPS_BILLED_QUANTITY
                + "=COALESCE(" + DBStructure.ORDER_SLIPS_BILLED_QUANTITY + ",0)+? WHERE "
                + DBStructure.ORDER_SLIPS_ITEM_ID + "=? AND " + DBStructure.ORDER_SLIPS_CUSTOMER_NAME + "=? AND COALESCE("
                + DBStructure.ORDER_SLIPS_QUANTITY + ",0)-COALESCE(" + DBStructure.ORDER_SLIPS_BILLED_QUANTITY + ",0)>=?";
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            for (Map.Entry<Integer, Integer> entry : totals.entrySet()) {
                statement.setInt(1, entry.getValue());
                statement.setInt(2, entry.getKey());
                statement.setString(3, customer);
                statement.setInt(4, entry.getValue());
                if (statement.executeUpdate() != 1)
                    throw new SQLException("Order-slip item " + entry.getKey() + " no longer exists, belongs to another customer, or has insufficient remaining quantity. Close any original bill window still reserving it.");
            }
        }
    }
}

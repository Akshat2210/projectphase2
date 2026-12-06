package loginsignup.login.loggedin.billing.newBill;

import mainpack.MyClass;
import utils.CONSTANTS;
import utils.DBStructure;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Registers local sale chalans in MySQL. It deliberately performs no bill, stock, or journal work. */
public final class SaleChalanRegistry {
    private SaleChalanRegistry() { }

    public record RegisteredChalan(long chalanId, String status, Integer billId) { }

    public static RegisteredChalan registerPending(String database, LocalSaleChalan.Draft draft)
            throws SQLException, IOException {
        try (Connection connection = MyClass.createConnectionSilently()) {
            connection.setCatalog(database);
            if (!database.equals(connection.getCatalog()))
                throw new SQLException("Could not select the chalan database.");
            return registerPending(connection, draft);
        }
    }

    /** Uses a caller-owned connection so a bulk sync needs only one database connection. */
    public static RegisteredChalan registerPending(Connection connection, LocalSaleChalan.Draft draft)
            throws SQLException, IOException {
        return registerPending(connection, LocalSaleChalan.registryMetadata(draft));
    }

    /** Returns the sale bill number only when the registry BillID still points to a saved sale bill. */
    public static int findSaleBillNumber(Connection connection, int billId) throws SQLException {
        String query = "SELECT " + DBStructure.BILLS_BILL_NUMBER + " FROM " + DBStructure.BILLS_TABLE
                + " WHERE " + DBStructure.BILLS_BILL_ID + "=? AND " + DBStructure.BILLS_BILL_TYPE + "=?";
        try (PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setInt(1, billId);
            statement.setString(2, CONSTANTS.SALE_ENUM);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) throw new SQLException("The registered sale bill " + billId + " no longer exists.");
                return rows.getInt(1);
            }
        }
    }

    private static RegisteredChalan registerPending(Connection connection, LocalSaleChalan.RegistryMetadata metadata) throws SQLException {
        String insert = "INSERT INTO " + DBStructure.CHALAN_BILL_CONNECTION_TABLE + " ("
                + DBStructure.CHALAN_BILL_CONNECTION_DRAFT_ID + ","
                + DBStructure.CHALAN_BILL_CONNECTION_MACHINE_ID + ","
                + DBStructure.CHALAN_BILL_CONNECTION_LOCAL_NUMBER + ","
                + DBStructure.CHALAN_BILL_CONNECTION_STATUS + ") VALUES (?,?,?,'PENDING_BILL') "
                + "ON DUPLICATE KEY UPDATE " + DBStructure.CHALAN_BILL_CONNECTION_ID + "=LAST_INSERT_ID("
                + DBStructure.CHALAN_BILL_CONNECTION_ID + ")";
        try (PreparedStatement statement = connection.prepareStatement(insert)) {
            statement.setString(1, metadata.draftId());
            statement.setString(2, metadata.machineId());
            statement.setLong(3, metadata.localChalanNumber());
            statement.executeUpdate();
        }

        String select = "SELECT " + DBStructure.CHALAN_BILL_CONNECTION_ID + ","
                + DBStructure.CHALAN_BILL_CONNECTION_MACHINE_ID + ","
                + DBStructure.CHALAN_BILL_CONNECTION_LOCAL_NUMBER + ","
                + DBStructure.CHALAN_BILL_CONNECTION_STATUS + ","
                + DBStructure.CHALAN_BILL_CONNECTION_BILL_ID + " FROM "
                + DBStructure.CHALAN_BILL_CONNECTION_TABLE + " WHERE "
                + DBStructure.CHALAN_BILL_CONNECTION_DRAFT_ID + "=?";
        try (PreparedStatement statement = connection.prepareStatement(select)) {
            statement.setString(1, metadata.draftId());
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) throw new SQLException("The saved chalan registry row could not be found.");
                if (!metadata.machineId().equals(rows.getString(2)) || metadata.localChalanNumber() != rows.getLong(3))
                    throw new SQLException("This chalan draft ID is already registered with a different machine or local number.");
                int billId = rows.getInt(5);
                Integer nullableBillId = rows.wasNull() ? null : billId;
                return new RegisteredChalan(rows.getLong(1), rows.getString(4), nullableBillId);
            }
        }
    }
}

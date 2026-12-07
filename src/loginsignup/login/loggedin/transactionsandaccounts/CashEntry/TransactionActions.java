package loginsignup.login.loggedin.transactionsandaccounts.CashEntry;

import customexceptions.InvalidDataException;
import customexceptions.UncertainStateException;
import mainpack.MyClass;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Vector;

public class TransactionActions {
    public static Vector<Vector<Object>> fetchData(LocalDate date) throws SQLException {
        Vector<Vector<Object>> data = new Vector<>();
        String query = "SELECT transaction_id, date, customer_name, amount FROM transactions WHERE date = ?";
        try (Connection con = MyClass.createConnection(); PreparedStatement stmt = con.prepareStatement(query);) {
            stmt.setDate(1, Date.valueOf(date));  // Convert LocalDate to java.sql.Date
            try (ResultSet rs = stmt.executeQuery()) {
                while (rs.next()) {
                    int id = rs.getInt("transaction_id");
                    Date sqlDate = rs.getDate("date");
                    String party = utils.TextNormalization.trimNullable(rs.getString("customer_name"));
                    BigDecimal amount = rs.getBigDecimal("amount");
                    if (amount == null) amount = BigDecimal.ZERO;

                    // Depending on whether it's incoming or outgoing
                    Object[] row = new Object[]{
                            id,
                            sqlDate.toLocalDate(),  // back to LocalDate if needed
                            party,
                            amount.signum() >= 0 ? amount : null,
                            amount.signum() < 0 ? amount.negate() : null
                    };
                    data.add(new Vector<>(Arrays.asList(row)));
                }
                return data;
            }

        }

    }

    public record CashTransactionRequest(
            String customerName,
            BigDecimal signedAmount, // positive = In, negative = Out
            LocalDate date,
            String remark
    ) {
    }

    public static BigDecimal fetchClearBalance(String customerName) throws InvalidDataException, SQLException {
        String clearAccountBalanceQuery;
        {
            clearAccountBalanceQuery =
                    "SELECT COALESCE(c.openingaccount, 0) + " +
                            "COALESCE((SELECT SUM(bd.totalfinalcost) FROM billdetails bd " +
                            "JOIN bills b ON b.billid = bd.billid WHERE b.customer_name = c.customer_name " +
                            "AND COALESCE(b.drafts, 0) = 0), 0) - " +
                            "COALESCE((SELECT SUM(t.amount) FROM transactions t " +
                            "WHERE t.customer_name = c.customer_name), 0) + " +
                            "COALESCE((SELECT SUM(COALESCE(j.debit, 0) - COALESCE(j.credit, 0)) " +
                            "FROM journalentry j WHERE j.accountname = c.customer_name " +
                            "AND j.transaction_type = 'direct'), 0) AS outstanding " +
                            "FROM customers c WHERE c.customer_name = ?";
        }

        try (Connection con = MyClass.createConnection();
             PreparedStatement statement = con.prepareStatement(clearAccountBalanceQuery)) {
            statement.setString(1, utils.TextNormalization.trimNullable(customerName));
            BigDecimal balance;
            try (ResultSet rs = statement.executeQuery()) {
                if (!rs.next()) {
                    throw new InvalidDataException("");
                }
                balance = rs.getBigDecimal("outstanding").setScale(2, RoundingMode.HALF_UP);
            }
            return balance;
        }


    }

    public static DefaultComboBoxModel<String> fetchCustomerComboBoxModel() throws SQLException {
        DefaultComboBoxModel<String> comboBoxModel = new DefaultComboBoxModel<>();
        String Query = "Select customer_name from  customers;";
        comboBoxModel.addElement("Select Customer");

        try (Connection con = MyClass.createConnection(); Statement stmt = con.createStatement()) {
            try (ResultSet rs = stmt.executeQuery(Query);) {
                while (rs.next()) {
                    comboBoxModel.addElement(utils.TextNormalization.trimNullable(rs.getString(1)));
                }
            }
            return comboBoxModel;
        }


    }


    public static void pushTransaction(CashTransactionRequest request) throws UncertainStateException, SQLException {

        String transactionQuery = "INSERT INTO transactions (customer_name, amount, date,remark) VALUES (?, ?, ?,?)";
        String customerTableQuery = "update customers set balance=balance-? where customer_name=?";
        String journalEntryQuery = "INSERT INTO journalentry " +
                "(transaction_type, date, accountname, billid, transaction_id, credit, debit) " +
                "VALUES (?, ?, ?, ?, ?, ?, ?)";

        try (Connection con = MyClass.createConnection()) {
            boolean commitStarted = false;
            try (
                    PreparedStatement transactionStatement = con.prepareStatement(transactionQuery, Statement.RETURN_GENERATED_KEYS);
                    PreparedStatement customerStatement = con.prepareStatement(customerTableQuery);
                    PreparedStatement journalEntryStatement = con.prepareStatement(journalEntryQuery);
            ) {
                con.setAutoCommit(false);
                transactionStatement.setString(1, utils.TextNormalization.trimNullable(request.customerName()));
                transactionStatement.setBigDecimal(2, request.signedAmount());
                transactionStatement.setDate(3, Date.valueOf(request.date()));
                transactionStatement.setString(4, utils.TextNormalization.stripTrailingNullable(request.remark()));
                transactionStatement.executeUpdate();

                int transactionId;
                try (ResultSet generatedKeys = transactionStatement.getGeneratedKeys()) {
                    if (!generatedKeys.next()) {
                        throw new SQLException("Could not create the transaction record.");
                    }
                    transactionId = generatedKeys.getInt(1);
                }

                customerStatement.setBigDecimal(1, request.signedAmount());
                customerStatement.setString(2, utils.TextNormalization.trimNullable(request.customerName()));
                if (customerStatement.executeUpdate() != 1) {
                    throw new SQLException("Could not update the selected party's balance.");
                }

                BigDecimal journalAmount = request.signedAmount().abs();

                // The party account is credited for cash received and debited for cash paid.
                journalEntryStatement.setString(1, "payments");
                journalEntryStatement.setDate(2, Date.valueOf(request.date()));
                journalEntryStatement.setString(3, utils.TextNormalization.trimNullable(request.customerName()));
                journalEntryStatement.setNull(4, Types.INTEGER);
                journalEntryStatement.setInt(5, transactionId);
                journalEntryStatement.setBigDecimal(6, request.signedAmount().signum() > 0 ? journalAmount : BigDecimal.ZERO);
                journalEntryStatement.setBigDecimal(7, request.signedAmount().signum() < 0 ? journalAmount : BigDecimal.ZERO);
                journalEntryStatement.addBatch();

                // Cash is debited for money received and credited for money paid out.
                journalEntryStatement.setString(1, "payments");
                journalEntryStatement.setDate(2, Date.valueOf(request.date()));
                journalEntryStatement.setString(3, "Cash");
                journalEntryStatement.setNull(4, Types.INTEGER);
                journalEntryStatement.setInt(5, transactionId);
                journalEntryStatement.setBigDecimal(6, request.signedAmount().signum() < 0 ? journalAmount : BigDecimal.ZERO);
                journalEntryStatement.setBigDecimal(7, request.signedAmount().signum() > 0 ? journalAmount : BigDecimal.ZERO);
                journalEntryStatement.addBatch();

                journalEntryStatement.executeBatch();
                commitStarted = true;
                con.commit();
            } catch (SQLException | RuntimeException ex) {
                utils.LogUtils.logError(ex);

                boolean transactionUncertain = commitStarted;
                if (!commitStarted) {
                    try {
                        con.rollback();
                    } catch (SQLException rollbackError) {
                        utils.LogUtils.logError(rollbackError);
                        ex.addSuppressed(rollbackError);
                        transactionUncertain = true;
                    }
                }

                if (transactionUncertain) {
                    UncertainStateException uncertain = new UncertainStateException();
                    uncertain.initCause(ex);
                    throw uncertain;
                }

                throw ex;
            }
        } catch (SQLException ex) {
            utils.LogUtils.logError(ex);
            throw ex;

        }

    }
}

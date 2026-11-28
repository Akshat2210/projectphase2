package loginsignup.login.loggedin.accountingandledger.ledgerwindows;

import com.mysql.cj.callback.MysqlCallback;
import jdk.jshell.execution.Util;
import loginsignup.login.loggedin.accountingandledger.AALScreen;
import mainpack.MyClass;
import utils.DBStructure;
import utils.UtilityMethods;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;

import static utils.DBStructure.*;

public class LedgerWindow extends JFrame {

    public static final int CUSTOMER_MODE = 65 * 1;
    public static final int ITEM_MODE = 65 * 2;
    public static final int GENERAL_ACCOUNT_MODE = 65 * 3;
    public static final int CASHBOOK_MODE = 65 * 4;
    public static final int JOURNAL_MODE = 65 * 5;
    private JButton backButton;
    private JTable ledgerTable;
    private JPanel panel;
    private JLabel nameLabel;
    private JComboBox<String> journalDateFilter;
    private static final String ALL_DATES = "All dates";
    private final Timer journalDateDelay = new Timer(200, event -> loadJournalEntries());
    private final AALScreen parentWindow;

    public LedgerWindow(AALScreen aalScreen) {
        parentWindow=aalScreen;
    }

    public void init(String customerName, int mode) {
        setContentPane(panel);
        setTitle("Ledger " + customerName);
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        journalDateFilter.setVisible(mode == JOURNAL_MODE);
        journalDateDelay.setRepeats(false);
        backButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                journalDateDelay.stop();
                parentWindow.setVisible(true);
                dispose();

            }
        });
        String[] columnNames = null;
        if (mode == ITEM_MODE)
            columnNames = new String[]{"id", "date", "debit", "credit", "balance"};
        else if (mode == CUSTOMER_MODE) {
            columnNames = new String[]{"id", "date", "debit", "credit", "balance"};

        } else if (mode == GENERAL_ACCOUNT_MODE) {
            columnNames = new String[]{"id", "date", "debit", "credit", "balance"};
        } else if (mode == CASHBOOK_MODE) {
            columnNames = new String[]{"id", "date", "account", "debit", "credit", "balance"};
        } else if (mode == JOURNAL_MODE) {
            columnNames = new String[0];
        }
        DefaultTableModel defaultTableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        ledgerTable.setModel(defaultTableModel);
        if (mode == CUSTOMER_MODE) {
            DefaultTableModel model = GetData.fetchCustomerLedger(customerName,LedgerWindow.this);

            if (model != null) {
                ledgerTable.setModel(model);
            }
        } else if (mode == ITEM_MODE) {
            DefaultTableModel model = GetData.fetchItemLedger(customerName, this);

            if (model != null) {
                ledgerTable.setModel(model);
            }
        } else if (mode == GENERAL_ACCOUNT_MODE) {
            DefaultTableModel model = GetData.fetchGeneralAccountLedger(customerName, this);

            if (model != null) {
                ledgerTable.setModel(model);
            }
        } else if (mode == CASHBOOK_MODE) {
            DefaultTableModel model = GetData.fetchCashbook(this);

            if (model != null) {
                ledgerTable.setModel(model);
            }
        } else if (mode == JOURNAL_MODE) {
            setTitle("Journal Entry");
            nameLabel.setText("Journal Entry — filter by date:");
            journalDateFilter.setEditable(false);
            loadJournalDates();
            loadJournalEntries();
            journalDateFilter.addActionListener(event -> journalDateDelay.restart());
        }

//        fetchLedgerToModel(ledgerTable);


    }
    private void loadJournalDates() {
        journalDateFilter.removeAllItems();
        journalDateFilter.addItem(ALL_DATES);
        String query = "SELECT DISTINCT " + JOURNAL_ENTRY_DATE + " FROM " + JOURNAL_ENTRY_TABLE
                + " ORDER BY " + JOURNAL_ENTRY_DATE + " DESC";
        try (Connection connection = MyClass.createConnection();
             PreparedStatement statement = connection.prepareStatement(query);
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                java.sql.Date date = result.getDate(1);
                if (date != null) journalDateFilter.addItem(date.toLocalDate().toString());
            }
        } catch (SQLException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(this, "Could not load journal dates: " + exception.getMessage());
        }
    }

    private void loadJournalEntries() {
        String selected = (String) journalDateFilter.getSelectedItem();
        LocalDate date = selected == null || ALL_DATES.equals(selected) ? null : LocalDate.parse(selected);
        DefaultTableModel model = GetData.fetchJournalEntries(date, this);
        if (model != null) ledgerTable.setModel(model);
    }
}

class GetData {

    static DefaultTableModel fetchJournalEntries(LocalDate date, LedgerWindow window) {
        String query = "SELECT * FROM " + JOURNAL_ENTRY_TABLE
                + (date == null ? "" : " WHERE " + JOURNAL_ENTRY_DATE + " = ?")
                + " ORDER BY " + JOURNAL_ENTRY_DATE + ", " + JOURNAL_ENTRY_ID;
        try (Connection connection = MyClass.createConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            if (date != null) statement.setDate(1, java.sql.Date.valueOf(date));
            try (ResultSet result = statement.executeQuery()) {
                java.sql.ResultSetMetaData metadata = result.getMetaData();
                String[] columns = new String[metadata.getColumnCount()];
                for (int i = 0; i < columns.length; i++) columns[i] = metadata.getColumnLabel(i + 1);
                DefaultTableModel model = new DefaultTableModel(columns, 0) {
                    @Override public boolean isCellEditable(int row, int column) { return false; }
                };
                while (result.next()) {
                    Object[] row = new Object[columns.length];
                    for (int i = 0; i < columns.length; i++) {
                        Object value = result.getObject(i + 1);
                        if (value instanceof String) value = JOURNAL_ENTRY_REMARK.equalsIgnoreCase(columns[i])
                                ? utils.TextNormalization.stripTrailingNullable((String) value)
                                : utils.TextNormalization.trimNullable((String) value);
                        row[i] = value;
                    }
                    model.addRow(row);
                }
                return model;
            }
        } catch (SQLException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(window, "Could not load journal entries: " + exception.getMessage());
            return null;
        }
    }

    static final String ID_COLUMN = "id";
    static final int ID_COLUMN_INDEX = 0;
    static final String DATE_COLUMN = "date";
    static final int DATE_COLUMN_INDEX = 1;
    static final String DEBIT_COLUMN = "debit";
    static final int DEBIT_COLUMN_INDEX = 2;
    static final String CREDIT_COLUMN = "credit";
    static final int CREDIT_COLUMN_INDEX = 3;
    static final String BALANCE_COLUMN = "balance";
    static final int BALANCE_COLUMN_INDEX = 4;

    static DefaultTableModel fetchCustomerLedger(String customerName,LedgerWindow ledgerWindow) {

        String[] columnNames = new String[]{ID_COLUMN, DATE_COLUMN, DEBIT_COLUMN, CREDIT_COLUMN, BALANCE_COLUMN};
        DefaultTableModel tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        String query =
                "SELECT * FROM (" + "select 'customersTable' as type, 'opening balance' as id , '' as date, " + CUSTOMERS_OPENING_ACCOUNT + " as amount from " + CUSTOMERS_TABLE + " " +
                        "where " + CUSTOMERS_CUSTOMER_NAME + " = ? union " +
                        "select 'bill' as type, b." + BILLS_BILL_ID + " as id, b." + BILLS_DATE + " as date, sum(COALESCE(bd." + BILLDETAILS_TOTAL_FINAL_COST + ", 0)) as amount " +
                        "from " + BILLS_TABLE + " b " +
                        "join " + BILLDETAILS_TABLE + " bd on b." + BILLS_BILL_ID + " = bd." + BILLDETAILS_BILL_ID + " " +
                        "where b." + BILLS_CUSTOMER_NAME + " IS NOT NULL and b." + BILLS_CUSTOMER_NAME + " = ? and b." + BILLS_DRAFT + " = ? " +
                        "group by b." + BILLS_BILL_ID + ", b." + BILLS_DATE + " " +
                        "union " +
                        "select 'transaction' as type, " + TRANSACTIONS_TRANSACTION_ID + " as id, " +
                        TRANSACTIONS_DATE + " as date, COALESCE(" + TRANSACTIONS_AMOUNT + ", 0) as amount " +
                        "from " + TRANSACTIONS_TABLE + " " +
                        "where " + TRANSACTIONS_CUSTOMER_NAME + " IS NOT NULL and " + TRANSACTIONS_CUSTOMER_NAME + " = ? " +
                        ") as combined " +
                        "order by coalesce (date,'')";

        try (Connection con = UtilityMethods.createConnection(); PreparedStatement pstmt = con.prepareStatement(query)) {
            pstmt.setString(1, utils.TextNormalization.trimNullable(customerName));
            pstmt.setString(2, utils.TextNormalization.trimNullable(customerName));
            pstmt.setBoolean(3, false);
            pstmt.setString(4, utils.TextNormalization.trimNullable(customerName));
            try (ResultSet rs = pstmt.executeQuery()) {
                BigDecimal balance = BigDecimal.ZERO;
                while (rs.next()) {
                    String[] values = new String[columnNames.length];
                    String dateValue = rs.getString("date");
                    if (!dateValue.isEmpty()) {
                        try {
                            values[DATE_COLUMN_INDEX] = LocalDate.parse(dateValue, DateTimeFormatter.ofPattern("yyyy-MM-dd")).format(DateTimeFormatter.ofPattern("dd-MM-yy"));
                        } catch (java.time.format.DateTimeParseException e) {
                            utils.LogUtils.logError(e);
                            values[DATE_COLUMN_INDEX] = LocalDate.parse(dateValue, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).format(DateTimeFormatter.ofPattern("dd-MM-yy"));
                        }
                    } else values[DATE_COLUMN_INDEX] = "";
                    BigDecimal amount = rs.getBigDecimal("amount");
                    System.out.println(amount);
                    boolean debitCredit;//false->debit,true ->credit
                    String type = rs.getString("type");
                    String prefix = "";
                    if (type.contentEquals("bill")) {
                        prefix = "bill#";
                        if (amount.doubleValue() < 0) {
                            debitCredit = true;
                            amount = amount.multiply(new BigDecimal(-1));

                        } else debitCredit = false;

                    } else if (type.contentEquals("transaction")) {
                        prefix = "TRAN#";
                        if (amount.doubleValue() < 0) {
                            debitCredit = false;
                            amount = amount.multiply(new BigDecimal(-1));
                        } else {
                            debitCredit = true;
                        }
                    } else if (type.contentEquals("customersTable")) {
                        prefix = "";

                        if (amount.doubleValue() < 0) {
                            debitCredit = true;
                            amount = amount.multiply(new BigDecimal(-1));
                        } else {
                            debitCredit = false;
                        }
                    } else {
                        return null;
                    }
                    values[ID_COLUMN_INDEX] = prefix.concat(rs.getString("id"));

                    if (debitCredit) {
                        balance = balance.subtract(amount);
                        values[CREDIT_COLUMN_INDEX] = amount.toPlainString();
                        values[DEBIT_COLUMN_INDEX] = "";
                    } else {
                        balance = balance.add(amount);
                        values[DEBIT_COLUMN_INDEX] = amount.toPlainString();
                        values[CREDIT_COLUMN_INDEX] = "";
                    }
                    values[BALANCE_COLUMN_INDEX] = balance.toPlainString();
                    tableModel.addRow(values);
                }
                String[] values = new String[columnNames.length];
                values[ID_COLUMN_INDEX] = "Closing balance";
                values[DATE_COLUMN_INDEX] = LocalDate.now().format(DateTimeFormatter.ofPattern("dd-MM-yy"));
                values[DEBIT_COLUMN_INDEX] = "";
                values[CREDIT_COLUMN_INDEX] = "";
                values[BALANCE_COLUMN_INDEX] = balance.toPlainString();

                tableModel.addRow(values);
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            e.printStackTrace();
            JOptionPane.showMessageDialog(ledgerWindow, "error: " + e.getMessage());
            return null;
        }
        return tableModel;
    }

    static DefaultTableModel fetchGeneralAccountLedger(String accountName, LedgerWindow ledgerWindow) {
        String[] columnNames = new String[]{ID_COLUMN, DATE_COLUMN, DEBIT_COLUMN, CREDIT_COLUMN, BALANCE_COLUMN};
        DefaultTableModel tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        String query = "SELECT " + JOURNAL_ENTRY_ID + ", " + JOURNAL_ENTRY_TRANSACTION_TYPE + ", " +
                JOURNAL_ENTRY_BILL_ID + ", " + JOURNAL_ENTRY_TRANSACTION_ID + ", " + JOURNAL_ENTRY_DATE + ", " +
                "COALESCE(" + JOURNAL_ENTRY_DEBIT + ", 0) AS debit, " +
                "COALESCE(" + JOURNAL_ENTRY_CREDIT + ", 0) AS credit " +
                "FROM " + JOURNAL_ENTRY_TABLE + " WHERE " + JOURNAL_ENTRY_ACCOUNT_NAME + " = ? " +
                "ORDER BY " + JOURNAL_ENTRY_DATE + ", " + JOURNAL_ENTRY_ID;

        try (Connection con = MyClass.createConnection();
             PreparedStatement statement = con.prepareStatement(query)) {
            statement.setString(1, utils.TextNormalization.trimNullable(accountName));

            try (ResultSet rs = statement.executeQuery()) {
                BigDecimal balance = BigDecimal.ZERO;
                while (rs.next()) {
                    BigDecimal debit = rs.getBigDecimal("debit");
                    BigDecimal credit = rs.getBigDecimal("credit");
                    java.sql.Date date = rs.getDate(JOURNAL_ENTRY_DATE);
                    Object billId = rs.getObject(JOURNAL_ENTRY_BILL_ID);
                    Object transactionId = rs.getObject(JOURNAL_ENTRY_TRANSACTION_ID);
                    Object sourceId = billId == null ? transactionId : billId;
                    String entryLabel = "JE#" + rs.getInt(JOURNAL_ENTRY_ID) + "_" +
                            utils.TextNormalization.trimNullable(rs.getString(JOURNAL_ENTRY_TRANSACTION_TYPE)) + "_" +
                            (sourceId == null ? "N/A" : sourceId);

                    balance = balance.add(debit).subtract(credit);
                    tableModel.addRow(new String[]{
                            entryLabel,
                            date == null ? "" : UtilityMethods.parseDateString(date),
                            debit.signum() == 0 ? "" : debit.toPlainString(),
                            credit.signum() == 0 ? "" : credit.toPlainString(),
                            balance.toPlainString()
                    });
                }

                tableModel.addRow(new String[]{
                        "Closing balance",
                        LocalDate.now().format(DateTimeFormatter.ofPattern("dd-MM-yy")),
                        "",
                        "",
                        balance.toPlainString()
                });
            }
            return tableModel;
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            JOptionPane.showMessageDialog(ledgerWindow, "Could not fetch account ledger: " + e.getMessage());
            return null;
        }
    }

    static DefaultTableModel fetchCashbook(LedgerWindow ledgerWindow) {
        String[] columnNames = {ID_COLUMN, DATE_COLUMN, "account", DEBIT_COLUMN, CREDIT_COLUMN, BALANCE_COLUMN};
        DefaultTableModel tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        String query = "SELECT cash." + JOURNAL_ENTRY_ID + ", cash." + JOURNAL_ENTRY_TRANSACTION_TYPE + ", " +
                "cash." + JOURNAL_ENTRY_BILL_ID + ", cash." + JOURNAL_ENTRY_TRANSACTION_ID + ", " +
                "cash." + JOURNAL_ENTRY_DATE + ", " +
                "COALESCE(cash." + JOURNAL_ENTRY_DEBIT + ", 0) AS debit, " +
                "COALESCE(cash." + JOURNAL_ENTRY_CREDIT + ", 0) AS credit, " +
                // A scalar aggregate keeps one output row per cash line, even for a multi-line group.
                "COALESCE((SELECT GROUP_CONCAT(DISTINCT counterpart." + JOURNAL_ENTRY_ACCOUNT_NAME +
                " ORDER BY counterpart." + JOURNAL_ENTRY_ACCOUNT_NAME + " SEPARATOR ', ') FROM " +
                JOURNAL_ENTRY_TABLE + " counterpart WHERE counterpart." + JOURNAL_ENTRY_ID + " <> cash." + JOURNAL_ENTRY_ID +
                " AND counterpart." + JOURNAL_ENTRY_ACCOUNT_NAME + " <> 'Cash' AND ((cash." + JOURNAL_ENTRY_GROUP_ID +
                " IS NOT NULL AND counterpart." + JOURNAL_ENTRY_GROUP_ID + " = cash." + JOURNAL_ENTRY_GROUP_ID +
                ") OR (cash." + JOURNAL_ENTRY_GROUP_ID + " IS NULL AND cash." + JOURNAL_ENTRY_TRANSACTION_ID +
                " IS NOT NULL AND counterpart." + JOURNAL_ENTRY_TRANSACTION_ID + " = cash." + JOURNAL_ENTRY_TRANSACTION_ID +
                "))), '') AS corresponding_account " +
                "FROM " + JOURNAL_ENTRY_TABLE + " cash " +
                "WHERE cash." + JOURNAL_ENTRY_ACCOUNT_NAME + " = ? " +
                "ORDER BY cash." + JOURNAL_ENTRY_DATE + ", cash." + JOURNAL_ENTRY_ID;

        try (Connection con = MyClass.createConnection();
             PreparedStatement statement = con.prepareStatement(query)) {
            statement.setString(1, "Cash");

            try (ResultSet rs = statement.executeQuery()) {
                BigDecimal balance = BigDecimal.ZERO;
                while (rs.next()) {
                    BigDecimal debit = rs.getBigDecimal("debit");
                    BigDecimal credit = rs.getBigDecimal("credit");
                    java.sql.Date date = rs.getDate(JOURNAL_ENTRY_DATE);
                    Object billId = rs.getObject(JOURNAL_ENTRY_BILL_ID);
                    Object transactionId = rs.getObject(JOURNAL_ENTRY_TRANSACTION_ID);
                    Object sourceId = billId == null ? transactionId : billId;
                    String entryLabel = "JE#" + rs.getInt(JOURNAL_ENTRY_ID) + "_" +
                            utils.TextNormalization.trimNullable(rs.getString(JOURNAL_ENTRY_TRANSACTION_TYPE)) + "_" +
                            (sourceId == null ? "N/A" : sourceId);

                    balance = balance.add(debit).subtract(credit);
                    tableModel.addRow(new String[]{
                            entryLabel,
                            date == null ? "" : UtilityMethods.parseDateString(date),
                            utils.TextNormalization.trimNullable(rs.getString("corresponding_account")),
                            debit.signum() == 0 ? "" : debit.toPlainString(),
                            credit.signum() == 0 ? "" : credit.toPlainString(),
                            balance.toPlainString()
                    });
                }
            }

            tableModel.addRow(new String[]{
                    "Closing balance",
                    LocalDate.now().format(DateTimeFormatter.ofPattern("dd-MM-yy")),
                    "",
                    "",
                    "",
                    tableModel.getRowCount() == 0 ? "0" :
                            tableModel.getValueAt(tableModel.getRowCount() - 1, 5).toString()
            });
            return tableModel;
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            JOptionPane.showMessageDialog(ledgerWindow, "Could not fetch cashbook: " + e.getMessage());
            return null;
        }
    }

    static DefaultTableModel fetchItemLedger(String designID, LedgerWindow ledgerWindow) {
        String[] columnNames = {
                ID_COLUMN,
                DATE_COLUMN,
                DEBIT_COLUMN,
                CREDIT_COLUMN,
                BALANCE_COLUMN
        };

        DefaultTableModel tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        String openingStockQuery =
                "SELECT " + INVENTORY_OPENING_STOCK +
                        " FROM " + INVENTORY_TABLE +
                        " WHERE " + INVENTORY_DESIGN_ID + " = ?";

        String movementQuery =
                "SELECT bd." + BILLDETAILS_BILL_ID + " AS billId, " +
                        "b." + BILLS_BILL_NUMBER + " AS billNumber, " +
                        "b." + BILLS_DATE + " AS billDate, " +
                        "bd." + BILLDETAILS_QUANTITY + " AS quantity " +
                        "FROM " + BILLDETAILS_TABLE + " bd " +
                        "JOIN " + BILLS_TABLE + " b ON b." + BILLS_BILL_ID +
                        " = bd." + BILLDETAILS_BILL_ID + " " +
                        "WHERE bd." + BILLDETAILS_DESIGN_ID + " = ? " +
                        "AND b." + BILLS_DRAFT + " = ? " +
                        "ORDER BY b." + BILLS_DATE + ", bd." + BILLDETAILS_BILL_ID;

        try (Connection con = MyClass.createConnection()) {

            int balance = 0;

            // Opening stock row
            try (PreparedStatement openingStatement = con.prepareStatement(openingStockQuery)) {
                openingStatement.setString(1, utils.TextNormalization.trimNullable(designID));

                try (ResultSet rs = openingStatement.executeQuery()) {
                    if (rs.next()) {
                        balance = rs.getInt(INVENTORY_OPENING_STOCK);
                    }
                }
            }

            String[] openingRow = new String[columnNames.length];
            openingRow[ID_COLUMN_INDEX] = "Opening balance";
            openingRow[DATE_COLUMN_INDEX] = "";
            openingRow[DEBIT_COLUMN_INDEX] = balance >= 0 ? String.valueOf(balance) : "";
            openingRow[CREDIT_COLUMN_INDEX] = balance < 0 ? String.valueOf(Math.abs(balance)) : "";
            openingRow[BALANCE_COLUMN_INDEX] = String.valueOf(balance);
            tableModel.addRow(openingRow);

            // Bill and purchase movements
            try (PreparedStatement movementStatement = con.prepareStatement(movementQuery)) {
                movementStatement.setString(1, utils.TextNormalization.trimNullable(designID));
                movementStatement.setBoolean(2, false);

                try (ResultSet rs = movementStatement.executeQuery()) {
                    while (rs.next()) {
                        int quantity = rs.getInt("quantity");
                        java.sql.Date billDate = rs.getDate("billDate");

                        String[] row = new String[columnNames.length];
                        row[ID_COLUMN_INDEX] = "Bill#" + rs.getInt("billId") + "/" + rs.getInt("billNumber");
                        row[DATE_COLUMN_INDEX] = billDate == null
                                ? ""
                                : UtilityMethods.parseDateString(billDate);

                        if (quantity < 0) {
                            // Purchase: negative stored quantity means stock increases.
                            row[DEBIT_COLUMN_INDEX] = String.valueOf(Math.abs(quantity));
                            row[CREDIT_COLUMN_INDEX] = "";
                        } else {
                            // Sale: positive stored quantity means stock decreases.
                            row[DEBIT_COLUMN_INDEX] = "";
                            row[CREDIT_COLUMN_INDEX] = String.valueOf(quantity);
                        }

                        balance = balance - quantity;
                        row[BALANCE_COLUMN_INDEX] = String.valueOf(balance);

                        tableModel.addRow(row);
                    }
                }
            }

            return tableModel;

        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            JOptionPane.showMessageDialog(
                    ledgerWindow,
                    "Could not fetch item ledger: " + e.getMessage()
            );
            return null;
        }
    }
    private static String fetchDate(LedgerWindow ledgerWindow, int billId) {
        String dateQuery = "SELECT " + BILLS_DATE +
                " FROM " + BILLS_TABLE +
                " WHERE " + BILLS_BILL_ID + " = ?";

        try (Connection con = MyClass.createConnection();
             PreparedStatement dateStatement = con.prepareStatement(dateQuery)) {

            dateStatement.setInt(1, billId);

            try (ResultSet rs = dateStatement.executeQuery()) {
                if (rs.next()) {
                    java.sql.Date billDate = rs.getDate(BILLS_DATE);

                    if (billDate != null) {
                        return UtilityMethods.parseDateString(billDate);
                    }
                }
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            JOptionPane.showMessageDialog(
                    ledgerWindow,
                    "Could not fetch bill date: " + e.getMessage()
            );
        }

        return "";
    }
}

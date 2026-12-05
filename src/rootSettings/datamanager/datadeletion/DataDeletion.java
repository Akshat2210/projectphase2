package rootSettings.datamanager.datadeletion;

import mainpack.MyClass;
import org.jdesktop.swingx.JXMonthView;
import rootSettings.datamanager.DataManager;
import rootSettings.datamanager.ProtectedDeletionBackup;

import javax.swing.*;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.LinkedHashMap;
import java.util.Map;

public class DataDeletion extends JFrame {
    private JPanel panel;
    private JButton backButton;
    private JList<String> databaselist;
    private JButton deleteTillDateButton;
    private JButton deleteAllDataButton;
    private final DataManager parentWindow;
    private boolean initialized;

    public DataDeletion(DataManager parentWindow) {
        this.parentWindow = parentWindow;
    }

    public void init() {
        if (initialized) return;
        initialized = true;
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setContentPane(panel);
        setTitle(MyClass.TITLE + ": DATA DELETION");
        databaselist.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        loadDatabases();
        pack();
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        setLocationRelativeTo(parentWindow);

        backButton.addActionListener(e -> dispose());
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override
            public void windowClosed(java.awt.event.WindowEvent event) {
                if (parentWindow != null) parentWindow.setVisible(true);
            }
        });
        deleteAllDataButton.addActionListener(e -> confirmDeleteAll());
        deleteTillDateButton.addActionListener(e -> confirmDeleteTillDate());
    }

    private void loadDatabases() {
        DefaultListModel<String> model = new DefaultListModel<>();
        databaselist.setModel(model);
        String query = "SELECT SCHEMA_NAME FROM information_schema.SCHEMATA " +
                "WHERE SCHEMA_NAME NOT IN ('information_schema', 'mysql', 'performance_schema', 'sys') " +
                "ORDER BY SCHEMA_NAME";
        try (Connection connection = MyClass.createConnection();
             Statement statement = connection.createStatement();
             ResultSet result = statement.executeQuery(query)) {
            while (result.next()) {
                model.addElement(result.getString("SCHEMA_NAME"));
            }
        } catch (SQLException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(this, "Could not load databases: " + exception.getMessage(),
                    "Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private String selectedDatabase() {
        String database = databaselist.getSelectedValue();
        if (database == null) {
            JOptionPane.showMessageDialog(this, "Please select a database first.");
        }
        return database;
    }

    private void confirmDeleteAll() {
        String database = selectedDatabase();
        if (database == null) return;

        String expected = database.toUpperCase(Locale.ROOT);
        JTextField confirmation = new JTextField(24);
        Object[] fields = {
                "Delete all data in database '" + database + "'.",
                "Enter the database name in CAPITAL letters: " + expected,
                confirmation
        };
        while (JOptionPane.showConfirmDialog(this, fields, "Confirm delete all data",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION) {
            if (!expected.equals(confirmation.getText())) {
                JOptionPane.showMessageDialog(this, "Enter exactly: " + expected,
                        "Confirmation does not match", JOptionPane.ERROR_MESSAGE);
                continue;
            }
            // TODO: Implement deletion for the original selected database name.
            JOptionPane.showMessageDialog(this, "Confirmation accepted for '" + database +
                    "'. Deletion is not implemented yet. No data was deleted.");
            return;
        }
    }

    private void confirmDeleteTillDate() {
        String database = selectedDatabase();
        if (database == null) return;

        java.nio.file.Path backupDirectory = chooseBackupDirectory();
        if (backupDirectory == null) return;

        final char[] recoveryPassword;
        try {
            recoveryPassword = ProtectedDeletionBackup.recoveryPassword();
        } catch (java.io.IOException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(this, "Could not prepare the recovery password: " + exception.getMessage(),
                    "Deletion blocked", JOptionPane.ERROR_MESSAGE);
            return;
        }
        try {
            confirmDeleteTillDate(database, recoveryPassword, backupDirectory);
        } finally {
            java.util.Arrays.fill(recoveryPassword, '\0');
        }
    }

    private java.nio.file.Path chooseBackupDirectory() {
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("Choose encrypted backup folder");
        chooser.setFileSelectionMode(JFileChooser.DIRECTORIES_ONLY);
        chooser.setAcceptAllFileFilterUsed(false);
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) return null;
        java.nio.file.Path directory = chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
        if (!java.nio.file.Files.isDirectory(directory) || !java.nio.file.Files.isWritable(directory)) {
            JOptionPane.showMessageDialog(this, "Choose an existing writable folder.",
                    "Invalid backup folder", JOptionPane.ERROR_MESSAGE);
            return null;
        }
        return directory;
    }

    private void confirmDeleteTillDate(String database, char[] recoveryPassword, java.nio.file.Path backupDirectory) {
        boolean[] copied = {false};
        JTextField recoveryField = new JTextField(new String(recoveryPassword), 24);
        recoveryField.setEditable(false);
        JButton copyPasswordButton = new JButton("Copy recovery password to clipboard");
        copyPasswordButton.addActionListener(event -> {
            try {
                java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().setContents(
                        new java.awt.datatransfer.StringSelection(new String(recoveryPassword)), null);
                copied[0] = true;
                copyPasswordButton.setText("Password copied — save it somewhere safe");
            } catch (RuntimeException exception) {
                utils.LogUtils.logError(exception);
                copied[0] = false;
                JOptionPane.showMessageDialog(this, "Could not copy the password. Deletion remains blocked.");
            }
        });

        JXMonthView calendar = new JXMonthView();
        calendar.setTraversable(true);
        calendar.setSelectionDate(new Date());
        JTextField confirmation = new JTextField(24);
        Object[] fields = {
                "Delete data through the selected date in database '" + database + "'.",
                "Only fully billed order slips whose items are not linked to a current bill will be deleted.",
                "Any slip with an unbilled, partly billed, or current-bill-linked item remains unchanged.",
                "Processing links to deleted fully billed slips are removed.",
                "Select the cutoff date (inclusive):",
                calendar,
                "A complete encrypted SQL backup will be saved in:",
                backupDirectory.toString(),
                "Please copy the password for recovery and save it somewhere safe.",
                "This password will be replaced in passwordHolder.txt after the backup is verified.",
                recoveryField,
                copyPasswordButton,
                "Type CONFIRM in CAPITAL letters:",
                confirmation
        };
        while (JOptionPane.showConfirmDialog(this, fields, "Confirm delete till date",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.WARNING_MESSAGE) == JOptionPane.OK_OPTION) {
            Date selectedDate = calendar.getSelectionDate();
            if (selectedDate == null) {
                JOptionPane.showMessageDialog(this, "Please select a date.");
                continue;
            }
            if (!"CONFIRM".equals(confirmation.getText())) {
                JOptionPane.showMessageDialog(this, "Type exactly CONFIRM to continue.",
                        "Confirmation does not match", JOptionPane.ERROR_MESSAGE);
                continue;
            }
            if (!copied[0]) {
                JOptionPane.showMessageDialog(this, "Click Copy recovery password to clipboard before deleting.",
                        "Recovery password required", JOptionPane.WARNING_MESSAGE);
                continue;
            }
            LocalDate cutoff = selectedDate.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
            try {
                java.nio.file.Path backup = deleteTill(database, cutoff, recoveryPassword, backupDirectory);
                JOptionPane.showMessageDialog(this, "Data in '" + database + "' deleted through " +
                        new SimpleDateFormat("dd MMM yyyy").format(selectedDate) +
                        ". Account balances and stock have been carried forward.\nEncrypted backup: " + backup);
            } catch (Exception exception) {
                utils.LogUtils.logError(exception);
                JOptionPane.showMessageDialog(this, "Deletion failed: " + exception.getMessage(),
                        "Error", JOptionPane.ERROR_MESSAGE);
            }
            return;
        }
    }

    /**
     * Compacts history through cutoff (inclusive); called only after UI confirmation.
     */
    private java.nio.file.Path deleteTill(String database, LocalDate cutoff, char[] recoveryPassword,
                                          java.nio.file.Path backupDirectory) throws Exception {
        if (database == null || cutoff == null ||
                java.util.Arrays.asList("mysql", "sys", "information_schema", "performance_schema")
                        .contains(database.toLowerCase(Locale.ROOT))) {
            throw new SQLException("Select a non-system database and a valid cutoff date.");
        }
        java.sql.Date endExclusive = java.sql.Date.valueOf(cutoff.plusDays(1));
        try (Connection connection = MyClass.createConnection()) {
            // Root login may have no default database. Use the selected catalog, not login's catalog.
            connection.setCatalog(database);
            if (!database.equals(connection.getCatalog())) {
                throw new SQLException("Could not select the requested database.");
            }
            connection.setTransactionIsolation(Connection.TRANSACTION_SERIALIZABLE);
            connection.setAutoCommit(false);
            try {
                // Lock existing rows and ranges while snapshots and deletions are performed.
                String[] locks = {"SELECT customer_id FROM customers FOR UPDATE",
                        "SELECT DESIGNID FROM inventory FOR UPDATE", "SELECT BillID FROM bills FOR UPDATE",
                        "SELECT itemid_bill FROM billdetails FOR UPDATE",
                        "SELECT transaction_id FROM transactions FOR UPDATE", "SELECT id FROM journalentry FOR UPDATE",
                        "SELECT slip_id FROM order_slips_main FOR UPDATE", "SELECT item_id FROM order_slips FOR UPDATE"};
                for (String query : locks) {
                    try (Statement statement = connection.createStatement(); ResultSet rows = statement.executeQuery(query)) {
                        while (rows.next()) { /* Consume the locking read. */ }
                    }
                }
                // Fail closed: no accounting mutations happen until a full authenticated backup exists.
                java.nio.file.Path backup = ProtectedDeletionBackup.create(database, recoveryPassword, backupDirectory);

                // Preserve receipts attached to bills which survive this cutoff. Snapshot IDs once so
                // the customer opening, journal opening and deletions all use exactly the same set.
                try (Statement statement = connection.createStatement()) {
                    statement.execute("DROP TEMPORARY TABLE IF EXISTS deletion_retained_transactions");
                    statement.execute("CREATE TEMPORARY TABLE deletion_retained_transactions " +
                            "(transaction_id INT NOT NULL PRIMARY KEY) ENGINE=InnoDB");
                }
                executeCutoff(connection, "INSERT INTO deletion_retained_transactions (transaction_id) " +
                        "SELECT t.transaction_id FROM transactions t JOIN bills b ON b.BillID=t.billid " +
                        "WHERE b.date >= ? OR b.date IS NULL", endExclusive, 1);

                Map<String, BigDecimal> opening = new LinkedHashMap<>();
                try (PreparedStatement statement = connection.prepareStatement(
                        "SELECT j.accountname, SUM(j.debit - j.credit) AS net FROM journalentry j " +
                                "WHERE j.date < ? AND NOT EXISTS (SELECT 1 FROM deletion_retained_transactions r " +
                                "WHERE r.transaction_id=j.transaction_id) GROUP BY j.accountname")) {
                    statement.setDate(1, endExclusive);
                    try (ResultSet rows = statement.executeQuery()) {
                        while (rows.next()) opening.put(rows.getString("accountname"), rows.getBigDecimal("net"));
                    }
                }

                // Customer.balance already contains these movements: do not change it.
                // Use bills/receipts for legacy history, plus direct journals, exactly once.
                executeCutoff(connection, "UPDATE customers c LEFT JOIN (" +
                        "SELECT b.customer_name, SUM(bd.TotalFinalCost) AS net FROM bills b " +
                        "JOIN billdetails bd ON bd.BillID = b.BillID WHERE b.date < ? GROUP BY b.customer_name" +
                        ") b ON b.customer_name = c.customer_name LEFT JOIN (" +
                        "SELECT t.customer_name, SUM(t.amount) AS net FROM transactions t WHERE t.date < ? " +
                        "AND NOT EXISTS (SELECT 1 FROM deletion_retained_transactions r " +
                        "WHERE r.transaction_id=t.transaction_id) GROUP BY t.customer_name" +
                        ") t ON t.customer_name = c.customer_name LEFT JOIN (" +
                        "SELECT accountname, SUM(debit-credit) AS net FROM journalentry " +
                        "WHERE date < ? AND transaction_type = 'direct' GROUP BY accountname" +
                        ") j ON j.accountname = c.customer_name " +
                        "SET c.openingaccount = COALESCE(c.openingaccount,0) + COALESCE(b.net,0) " +
                        "- COALESCE(t.net,0) + COALESCE(j.net,0)", endExclusive, 3);

                // Carry deleted movements into the ledger opening; current TotalQuantity stays unchanged.
                executeCutoff(connection, "UPDATE inventory i JOIN (" +
                                "SELECT bd.DesignID, SUM(bd.quantity) AS quantity FROM billdetails bd " +
                                "JOIN bills b ON b.BillID = bd.BillID WHERE b.date < ? GROUP BY bd.DesignID" +
                                ") x ON x.DesignID = i.DESIGNID SET i.openingstock = COALESCE(i.openingstock,0) " +
                                "- COALESCE(x.quantity,0)",
                        endExclusive, 1);

                // Detach surviving children before ON DELETE CASCADE can remove them.
                executeCutoff(connection, "UPDATE journalentry j JOIN bills b ON b.BillID = j.billid " +
                        "SET j.billid = NULL WHERE b.date < ? AND (j.date >= ? OR EXISTS " +
                        "(SELECT 1 FROM deletion_retained_transactions r WHERE r.transaction_id=j.transaction_id))", endExclusive, 2);
                executeCutoff(connection, "UPDATE journalentry j JOIN transactions t ON t.transaction_id = j.transaction_id " +
                        "SET j.transaction_id = NULL WHERE t.date < ? AND j.date >= ? AND NOT EXISTS " +
                        "(SELECT 1 FROM deletion_retained_transactions r WHERE r.transaction_id=t.transaction_id)", endExclusive, 2);
                executeCutoff(connection, "UPDATE transactions t JOIN bills b ON b.BillID = t.billid " +
                        "SET t.billid = NULL WHERE b.date < ? AND (t.date >= ? OR t.date IS NULL)", endExclusive, 2);

                // Keep every journal leg of a retained receipt, including Cash/Bank legs with no billid.
                executeCutoff(connection, "DELETE j FROM journalentry j WHERE j.date < ? AND NOT EXISTS " +
                        "(SELECT 1 FROM deletion_retained_transactions r WHERE r.transaction_id=j.transaction_id)", endExclusive, 1);
                executeCutoff(connection, "DELETE t FROM transactions t WHERE t.date < ? AND NOT EXISTS " +
                        "(SELECT 1 FROM deletion_retained_transactions r WHERE r.transaction_id=t.transaction_id)", endExclusive, 1);
                executeCutoff(connection, "DELETE FROM bills WHERE date < ?", endExclusive, 1);
                // Do not delete a partly billed/unbilled slip, or a slip still referenced by a surviving bill.
                // Item rows cascade; send_items retains its records with the deleted slip links set to NULL.
                executeCutoff(connection, "DELETE FROM order_slips_main m WHERE m.created_at < ? AND NOT EXISTS (" +
                                "SELECT 1 FROM order_slips s WHERE s.slip_id = m.slip_id " +
                                "AND COALESCE(s.billed_quantity, 0) <> COALESCE(s.quantity, 0)) AND NOT EXISTS (" +
                                "SELECT 1 FROM order_slips s JOIN billdetails bd ON bd.OrderSlipNumber = s.item_id " +
                                "JOIN bills b ON b.BillID = bd.BillID WHERE s.slip_id = m.slip_id AND b.date >= ?)",
                        endExclusive, 2);

                try (PreparedStatement statement = connection.prepareStatement(
                        "INSERT INTO journalentry (transaction_type,date,accountname,remark,billid,transaction_id,debit,credit) " +
                                "VALUES ('opening_balance',?,?,?,NULL,NULL,?,?)")) {
                    for (Map.Entry<String, BigDecimal> entry : opening.entrySet()) {
                        BigDecimal net = entry.getValue();
                        if (net.signum() == 0) continue;
                        statement.setDate(1, java.sql.Date.valueOf(cutoff));
                        statement.setString(2, entry.getKey());
                        statement.setString(3, "Balance carried forward through " + cutoff);
                        statement.setBigDecimal(4, net.max(BigDecimal.ZERO));
                        statement.setBigDecimal(5, net.negate().max(BigDecimal.ZERO));
                        statement.addBatch();
                    }
                    statement.executeBatch();
                }
                connection.commit();
                return backup;
            } catch (Exception exception) {
                utils.LogUtils.logError(exception);
                try {
                    connection.rollback();
                } catch (SQLException rollbackFailure) {
                    utils.LogUtils.logError(rollbackFailure);
                    exception.addSuppressed(rollbackFailure);
                }
                throw exception;
            } finally {
                // Temporary tables belong to the physical pooled session, so explicitly remove this one.
                try (Statement statement = connection.createStatement()) {
                    statement.execute("DROP TEMPORARY TABLE IF EXISTS deletion_retained_transactions");
                } catch (SQLException cleanupError) {
                    utils.LogUtils.logError(cleanupError);
                }
            }
        }
    }

    private void executeCutoff(Connection connection, String sql, java.sql.Date boundary, int parameters)
            throws SQLException {
        try (PreparedStatement statement = connection.prepareStatement(sql)) {
            for (int index = 1; index <= parameters; index++) statement.setDate(index, boundary);
            statement.executeUpdate();
        }
    }
}

package loginsignup.login.loggedin.transactionsandaccounts.journalEntry;

import loginsignup.login.loggedin.transactionsandaccounts.TransactionsScreen;
import mainpack.MyClass;
import utils.CONSTANTS;
import utils.DBStructure;
import utils.UtilityMethods;

import javax.swing.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Types;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.Set;
import java.util.TreeSet;
import java.util.UUID;

public class JournalEntry extends JFrame {
    private JPanel panel;
    private JButton backButton;
    private JButton submitButton;
    private JComboBox<String> dateComboBox;
    private JComboBox<String> comboBox2;
    private JComboBox<String> comboBox3;
    private JTextField textField1;
    private JTextField textField2;
    private final TransactionsScreen parentWindow;
    private boolean submissionBlocked;

    private static final class UnknownSaveOutcomeException extends SQLException {
        private UnknownSaveOutcomeException(Throwable cause) {
            super("The journal save outcome is uncertain.", cause);
        }
    }

    public JournalEntry(TransactionsScreen parentWindow) {
        this.parentWindow = parentWindow;
        submitButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                submitDirectJournal();
            }
        });
    }

    public void init() {
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setTitle("Journal Entry");
        setContentPane(panel);
        pack();
        UtilityMethods.generateAndAddDates(dateComboBox,false);
        populateAccountComboBoxes();
        backButton.addActionListener(e -> {
            dispose();
            parentWindow.setVisible(true);
        });
    }

    private void populateAccountComboBoxes() {
        Set<String> accounts = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);
        accounts.addAll(CONSTANTS.BUILT_IN_LEDGER_ACCOUNTS);

        String customerQuery = "SELECT customer_name FROM customers " +
                "WHERE customer_name IS NOT NULL AND TRIM(customer_name) <> ''";
        try (Connection con = MyClass.createConnection();
             PreparedStatement statement = con.prepareStatement(customerQuery);
             ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                accounts.add(resultSet.getString("customer_name").trim());
            }
        } catch (SQLException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(this, "Could not load accounts: " + exception.getMessage());
            return;
        }

        addAccountsToComboBox(comboBox2, accounts);
        addAccountsToComboBox(comboBox3, accounts);
    }

    private void addAccountsToComboBox(JComboBox<String> comboBox, Set<String> accounts) {
        comboBox.removeAllItems();
        comboBox.addItem("Select Account");
        for (String account : accounts) {
            comboBox.addItem(account);
        }
    }

    private String selectedAccount(JComboBox<String> comboBox) {
        Object account = comboBox.isEditable() ? comboBox.getEditor().getItem() : comboBox.getSelectedItem();
        return account == null ? "" : account.toString().trim();
    }

    private void submitDirectJournal() {
        if (submissionBlocked) return;
        String creditAccount = selectedAccount(comboBox2);
        String debitAccount = selectedAccount(comboBox3);
        String amountText = textField1.getText().trim();
        String remark = textField2.getText().trim();

        if (creditAccount.isBlank() || creditAccount.equalsIgnoreCase("Select Account") ||
                debitAccount.isBlank() || debitAccount.equalsIgnoreCase("Select Account")) {
            JOptionPane.showMessageDialog(this, "Select both debit and credit accounts.");
            return;
        }
        if (creditAccount.equalsIgnoreCase(debitAccount)) {
            JOptionPane.showMessageDialog(this, "Debit and credit accounts must be different.");
            return;
        }

        BigDecimal amount;
        try {
            amount = new BigDecimal(amountText);
            if (amount.signum() <= 0 || amount.scale() > 2) {
                throw new NumberFormatException();
            }
        } catch (NumberFormatException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(this, "Enter a positive amount with no more than two decimal places.");
            return;
        }

        java.sql.Date entryDate;
        try {
            String selectedDate = (String) dateComboBox.getSelectedItem();
            entryDate = java.sql.Date.valueOf(LocalDate.parse(selectedDate, DateTimeFormatter.ofPattern("dd-MM-yy")));
        } catch (DateTimeParseException | NullPointerException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(this, "Select a valid date.");
            return;
        }

        String journalQuery = "INSERT INTO " + DBStructure.JOURNAL_ENTRY_TABLE + " (" +
                DBStructure.JOURNAL_ENTRY_TRANSACTION_TYPE + ", " +
                DBStructure.JOURNAL_ENTRY_DATE + ", " +
                DBStructure.JOURNAL_ENTRY_ACCOUNT_NAME + ", " +
                DBStructure.JOURNAL_ENTRY_REMARK + ", " +
                DBStructure.JOURNAL_ENTRY_BILL_ID + ", " +
                DBStructure.JOURNAL_ENTRY_TRANSACTION_ID + ", " +
                DBStructure.JOURNAL_ENTRY_CREDIT + ", " +
                DBStructure.JOURNAL_ENTRY_DEBIT + ", " +
                DBStructure.JOURNAL_ENTRY_GROUP_ID + ") VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?)";
        String customerBalanceQuery = "UPDATE " + DBStructure.CUSTOMERS_TABLE + " SET " +
                DBStructure.CUSTOMERS_BALANCE + " = " + DBStructure.CUSTOMERS_BALANCE + " + ? WHERE " +
                DBStructure.CUSTOMERS_CUSTOMER_NAME + " = ?";
        String journalGroupId = UUID.randomUUID().toString();
        String reconciliationKey = "Journal group: " + journalGroupId + "\nDate: " + entryDate
                + "\nCredit: " + creditAccount + "\nDebit: " + debitAccount;

        try (Connection connection = MyClass.createConnection();
             PreparedStatement journalStatement = connection.prepareStatement(journalQuery);
             PreparedStatement customerBalanceStatement = connection.prepareStatement(customerBalanceQuery)) {
            boolean originalAutoCommit = connection.getAutoCommit();
            boolean restoreAutoCommit = false;
            boolean outcomeUncertain = false;
            boolean commitStarted = false;
            try {
                connection.setAutoCommit(false);
                restoreAutoCommit = true;

                addJournalLine(journalStatement, entryDate, creditAccount, remark, amount, BigDecimal.ZERO, journalGroupId);
                addJournalLine(journalStatement, entryDate, debitAccount, remark, BigDecimal.ZERO, amount, journalGroupId);
                journalStatement.executeBatch();

                updateCustomerBalance(customerBalanceStatement, creditAccount, amount.negate());
                updateCustomerBalance(customerBalanceStatement, debitAccount, amount);

                commitStarted = true;
                connection.commit();
            } catch (SQLException | RuntimeException failure) {
                utils.LogUtils.logError(failure);
                if (commitStarted) {
                    outcomeUncertain = true;
                    closeUncertainConnection(connection, failure);
                    throw new UnknownSaveOutcomeException(failure);
                }
                if (!restoreAutoCommit) {
                    // The transaction mode was never entered, so no save could have started.
                    if (failure instanceof SQLException sqlFailure) throw sqlFailure;
                    throw new SQLException("Could not start the direct-journal transaction.", failure);
                }
                try {
                    connection.rollback();
                } catch (SQLException | RuntimeException rollbackFailure) {
                    utils.LogUtils.logError(rollbackFailure);
                    failure.addSuppressed(rollbackFailure);
                    outcomeUncertain = true;
                    closeUncertainConnection(connection, failure);
                    throw new UnknownSaveOutcomeException(failure);
                }
                if (failure instanceof SQLException sqlFailure) throw sqlFailure;
                throw new SQLException("Direct journal was not saved; rollback was confirmed.", failure);
            } finally {
                if (restoreAutoCommit && !outcomeUncertain) {
                    try {
                        connection.setAutoCommit(originalAutoCommit);
                    } catch (SQLException | RuntimeException restoreFailure) {
                        // Commit or rollback is already confirmed; do not misreport it as an unknown save.
                        utils.LogUtils.logError(restoreFailure);
                        closeConnection(connection, restoreFailure);
                    }
                }
            }

            textField1.setText("");
            textField2.setText("");
            comboBox2.setSelectedIndex(0);
            comboBox3.setSelectedIndex(0);
            JOptionPane.showMessageDialog(this, "Direct journal entry saved.");
        } catch (UnknownSaveOutcomeException failure) {
            blockUncertainSubmission(reconciliationKey, failure);
        } catch (SQLException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(this, "Could not save journal entry: " + exception.getMessage());
        }
    }

    private void blockUncertainSubmission(String reconciliationKey, SQLException failure) {
        submissionBlocked = true;
        submitButton.setEnabled(false);
        utils.LogUtils.logError(failure);
        JOptionPane.showMessageDialog(this,
                "The database did not confirm whether this direct journal was saved.\n"
                        + "Do not submit it again. Reopen the journal/ledger and reconcile using:\n\n"
                        + reconciliationKey,
                "Journal save outcome uncertain", JOptionPane.ERROR_MESSAGE);
    }

    private static void closeUncertainConnection(Connection connection, Exception failure) {
        try {
            connection.abort(Runnable::run);
        } catch (SQLException | RuntimeException abortFailure) {
            utils.LogUtils.logError(abortFailure);
            failure.addSuppressed(abortFailure);
        } finally {
            closeConnection(connection, failure);
        }
    }

    private static void closeConnection(Connection connection, Exception failure) {
        try {
            connection.close();
        } catch (SQLException | RuntimeException closeFailure) {
            utils.LogUtils.logError(closeFailure);
            failure.addSuppressed(closeFailure);
        }
    }

    private void addJournalLine(PreparedStatement statement, java.sql.Date entryDate, String accountName,
                                String remark, BigDecimal credit, BigDecimal debit, String journalGroupId) throws SQLException {
        statement.setString(1, CONSTANTS.DIRECT_JOURNAL_ENUM);
        statement.setDate(2, entryDate);
        statement.setString(3, accountName);
        if (remark.isEmpty()) {
            statement.setNull(4, Types.VARCHAR);
        } else {
            statement.setString(4, remark);
        }
        statement.setNull(5, Types.INTEGER);
        statement.setNull(6, Types.INTEGER);
        statement.setBigDecimal(7, credit);
        statement.setBigDecimal(8, debit);
        statement.setString(9, journalGroupId);
        statement.addBatch();
    }

    private void updateCustomerBalance(PreparedStatement statement, String accountName, BigDecimal change)
            throws SQLException {
        statement.setBigDecimal(1, change);
        statement.setString(2, accountName);
        statement.executeUpdate();
    }
}

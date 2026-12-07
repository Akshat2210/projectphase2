package loginsignup.login.loggedin.transactionsandaccounts.CashEntry;

import customexceptions.InvalidDataException;
import customexceptions.UncertainStateException;
import loginsignup.login.loggedin.transactionsandaccounts.TransactionsScreen;
import utils.LogUtils;
import utils.UtilityMethods;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Random;
import java.util.Vector;

public class cashTransaction extends JFrame {
    // Automatic journals duplicate bills/payments; opening journals duplicate openingaccount.
    // Only direct adjustments are additional to the existing source-record calculation.
    static final Vector<String> columnNames = new Vector<>(Arrays.asList("ID", "Date", "Party", "In", "Out"));

    private LocalDate date;
    private final TransactionsScreen parentWindow;
    AddedTransactions addedTransactions;


    public void setDate(Object date) {
        if (date == null) {
            this.date = null;
            return;
        } else if (date.toString().isEmpty()) {
            this.date = null;
            return;
        }
        this.date = LocalDate.parse(date.toString(), DateTimeFormatter.ofPattern("dd-MM-yy"));
    }

    public LocalDate getDate() {
        return date;
    }

    public cashTransaction(TransactionsScreen parentWindow) {

        this.parentWindow = parentWindow;
    }

    public void generateTransactions(int x, int date) {
        Random random = new Random();
        String[] remarks = {
                "Payment received", "Advance given", "Final settlement", "Partial payment", "Refund",
                "Adjustment", "Bonus", "Penalty", "Service charge", "Extra work"
        };

        for (int i = 0; i < x; i++) {
            // 1. Set a random date (index from 1 to 50)
            int dateCount = dateComboBox.getItemCount();
            if (date == -1) {
                if (dateCount > 1) {
                    dateComboBox.setSelectedIndex(1 + random.nextInt(Math.min(50, dateCount - 1)));
                }
            } else {
                dateComboBox.setSelectedIndex(date);
            }
            // 2. Set a random party name
            int partyCount = partyNameComboBox.getItemCount();
            if (partyCount > 0) {
                partyNameComboBox.setSelectedIndex(1 + random.nextInt(partyCount - 1));
            }

            // 3. Set a random amount between 400000 and 500000
            int amount = 400000 + random.nextInt(100000); // (100000 - 5000 + 1)
            amountTextField.setText(String.valueOf(amount));

            // 4. Randomly select in or out radio button

            inRadioButton.setSelected(true);


            // 5. Set random remark
            remarkTextField.setText(remarks[random.nextInt(remarks.length)]);

            // 6. Click submit
            submitButton.doClick();
        }
    }

    private void initUIElements() {
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setContentPane(panel);
        pack();
        ButtonGroup buttonGroup = new ButtonGroup();
        buttonGroup.add(inRadioButton);
        buttonGroup.add(outRadioButton);
        backButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                goback();
            }
        });
        submitButton.addActionListener(e -> {
            BigDecimal amount;
            String remark = remarkTextField.getText();
            try {
                amount = new BigDecimal(amountTextField.getText().trim())
                        .setScale(2, RoundingMode.HALF_UP);
                if (amount.signum() <= 0) {
                    JOptionPane.showMessageDialog(cashTransaction.this,
                            "Enter an amount greater than zero. Use In or Out to choose the direction.");
                    return;
                }
            } catch (NumberFormatException exception) {
                utils.LogUtils.logError(exception);
                JOptionPane.showMessageDialog(cashTransaction.this, "invalid amount entered");
                return;
            }

            String customerName = utils.TextNormalization.trimToEmpty(partyNameComboBox.getSelectedItem() == null ? "" : partyNameComboBox.getSelectedItem().toString());
            if (customerName.isEmpty() || partyNameComboBox.getSelectedIndex() == 0) {
                JOptionPane.showMessageDialog(cashTransaction.this, "select valid party name");
                return;

            }

            SimpleDateFormat sdf = new SimpleDateFormat("dd-MM-yy");
            Date parsed = null;
            try {
                parsed = sdf.parse(dateComboBox.getSelectedItem() == null ? "" : dateComboBox.getSelectedItem().toString());
            } catch (ParseException ex) {
                utils.LogUtils.logError(ex);
                JOptionPane.showMessageDialog(cashTransaction.this, "Select a valid transaction date.",
                        "Invalid date", JOptionPane.WARNING_MESSAGE);
                return;
            }
            if (outRadioButton.isSelected()) amount = amount.negate();
            java.sql.Date sqlDate = new java.sql.Date(parsed.getTime());
            TransactionActions.CashTransactionRequest request = new TransactionActions.CashTransactionRequest(customerName, amount, sqlDate.toLocalDate(), remark);
            try {
                TransactionActions.pushTransaction(request);
            } catch (UncertainStateException ex) {
                Throwable cause = ex.getCause();
                JOptionPane.showMessageDialog(cashTransaction.this,
                        "The database did not confirm whether this cash entry was saved. "
                                + "Do not submit it again; check the transaction list first.\n"
                                + (cause == null ? "" : cause.getMessage()),
                        "Transaction outcome uncertain", JOptionPane.ERROR_MESSAGE);
                return;
            } catch (SQLException ex) {
                utils.LogUtils.logError(ex);
                JOptionPane.showMessageDialog(cashTransaction.this,
                        "Cash entry was not saved. All changes were rolled back.\n" + ex.getMessage(),
                        "Transaction failed", JOptionPane.ERROR_MESSAGE);
                return;
            } catch (RuntimeException ex) {
                utils.LogUtils.logError(ex);
                JOptionPane.showMessageDialog(cashTransaction.this,
                        "Cash entry was not saved. All changes were rolled back.\n" + ex.getMessage(),
                        "Transaction failed", JOptionPane.ERROR_MESSAGE);
                return;
            }
            refreshAddedTransactions();

        });
        javax.swing.Timer dateSelectionDelay = new javax.swing.Timer(200, e -> refreshAddedTransactions());
        dateSelectionDelay.setRepeats(false);
        dateComboBox.addActionListener(e -> {
            setDate(dateComboBox.getSelectedItem());
            dateSelectionDelay.restart();
        });
        remarkTextField.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
            }
        });
        clearAccountButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                String customerName = utils.TextNormalization.trimToEmpty(partyNameComboBox.getSelectedItem() != null ? partyNameComboBox.getSelectedItem().toString() : "");
                if (partyNameComboBox.getSelectedIndex() <= 0 || customerName.trim().isEmpty()) {
                    JOptionPane.showMessageDialog(cashTransaction.this, "Select a valid party first.");
                    return;
                }
                BigDecimal balance;
                try {
                    balance = TransactionActions.fetchClearBalance(customerName);
                    if (balance.signum() < 0) {
                        outRadioButton.setSelected(true);
                    } else if (balance.signum() == 0) {
                        JOptionPane.showMessageDialog(cashTransaction.this, "no advances or due found for " + customerName);
                    } else {
                        inRadioButton.setSelected(true);
                    }
                    amountTextField.setText(balance.signum() == 0 ? "" : balance.abs().toPlainString());
                } catch (InvalidDataException ex) {
                    JOptionPane.showMessageDialog(cashTransaction.this, "please select a valid party");
                } catch (SQLException ex) {
                    utils.LogUtils.logError(ex);
                    JOptionPane.showMessageDialog(cashTransaction.this,
                            "Could not calculate outstanding balance: " + ex.getMessage(),
                            "Error", JOptionPane.ERROR_MESSAGE);
                }
            }
        });
        try {
            DefaultComboBoxModel<String> customerModel = new DefaultComboBoxModel<>();
            customerModel.addElement("Select Customer");
            for (String customerName : TransactionActions.fetchCustomerNames()) {
                customerModel.addElement(customerName);
            }
            partyNameComboBox.setModel(customerModel);
        } catch (SQLException e) {
            LogUtils.logError(e);
            JOptionPane.showMessageDialog(cashTransaction.this, "coulnd't fetch customer list");
            goback();
        }
        UtilityMethods.generateAndAddDates(dateComboBox, false);
        inRadioButton.setSelected(true);

    }

    private void initAddedTransactionWindow() {
        addedTransactions = new AddedTransactions();
        addedTransactions.init();
        addedTransactions.setVisible(true);
        refreshAddedTransactions();
    }

    private void refreshAddedTransactions() {
        if (addedTransactions == null) return;
        if (getDate() == null) {
            addedTransactions.setTableModel(new DefaultTableModel(columnNames, 0));
            return;
        }
        try {
            List<TransactionActions.TransactionRow> rows = TransactionActions.fetchTransactions(getDate());
            addedTransactions.setTableModel(createTransactionTableModel(rows));
        } catch (SQLException e) {
            LogUtils.logError(e);
            JOptionPane.showMessageDialog(cashTransaction.this, e.getMessage());
        }
    }

    private DefaultTableModel createTransactionTableModel(List<TransactionActions.TransactionRow> rows) {
        Vector<Vector<Object>> data = new Vector<>();
        for (TransactionActions.TransactionRow row : rows) {
            BigDecimal amount = row.signedAmount();
            data.add(new Vector<>(Arrays.asList(
                    row.id(),
                    row.date(),
                    row.party(),
                    amount.signum() >= 0 ? amount : null,
                    amount.signum() < 0 ? amount.negate() : null
            )));
        }
        return new DefaultTableModel(data, columnNames);
    }

    public void init() {
        initUIElements();
        initAddedTransactionWindow();
        UtilityMethods.splitFrame(cashTransaction.this, addedTransactions, UtilityMethods.VERTI_SPLIT);
    }

    private void goback() {
        if (addedTransactions != null) addedTransactions.dispose();
        parentWindow.setVisible(true);
        dispose();
    }

    private JButton backButton;
    private JComboBox dateComboBox;
    private JPanel panel;
    private JComboBox<String> partyNameComboBox;
    private JTextField amountTextField;
    private JRadioButton inRadioButton;
    private JRadioButton outRadioButton;
    private JButton submitButton;
    private JTextField remarkTextField;
    private JButton clearAccountButton;


}

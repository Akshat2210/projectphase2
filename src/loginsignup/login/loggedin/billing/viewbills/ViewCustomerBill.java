package loginsignup.login.loggedin.billing.viewbills;

import loginsignup.login.loggedin.billing.newBill.SaleBillPdf;
import loginsignup.login.loggedin.billing.newBill.ChalanPdf;
import loginsignup.login.loggedin.billing.viewbills.editBill.EditDialog;
import loginsignup.login.loggedin.processingmanagement.send.BrowserPdfPrint;
import mainpack.MyClass;
import utils.CONSTANTS;
import utils.DBStructure;
import utils.UtilityMethods;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableColumnModel;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.text.ParseException;
import java.text.SimpleDateFormat;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.Vector;

public class ViewCustomerBill extends JFrame {
    private int billID;

    public int getBillID() {
        return billID;
    }

    public void setBillID(int billID) {
        this.billID = billID;
    }

    private JButton backButton;
    private JTable billTable;
    private JPanel panel;
    private JLabel idLabel;
    private JButton previousButton;
    private JButton nextButton;
    private JComboBox<String> customerNameComboBox;
    private JTextField billIDTextField;
    private JLabel dateLabel;
    private JButton printButton;
    private JLabel customerNameLabel;
    private JLabel totalLabel;
    private JButton editButton;
    private JComboBox<String> billListComboBox;
    private JButton printChalanButton;
    private boolean updatingBillList;

    public ViewCustomerBill() {
        editButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                int editingBillId = getBillID();
                EditDialog dialog = new EditDialog(editingBillId, () -> {
                    try {
                        loadBillData(billTable, editingBillId);
                    } catch (RuntimeException refreshFailure) {
                        utils.LogUtils.logError(refreshFailure);
                        JOptionPane.showMessageDialog(ViewCustomerBill.this,
                                "Bill was saved, but the view could not refresh. Reopen this bill.\n"
                                        + refreshFailure.getMessage(),
                                "Refresh failed", JOptionPane.WARNING_MESSAGE);
                    }
                });
                java.awt.GraphicsConfiguration screen = ViewCustomerBill.this.getGraphicsConfiguration();
                java.awt.Rectangle bounds = new java.awt.Rectangle(screen.getBounds());
                java.awt.Insets insets = java.awt.Toolkit.getDefaultToolkit().getScreenInsets(screen);
                bounds.x += insets.left;
                bounds.y += insets.top;
                bounds.width -= insets.left + insets.right;
                bounds.height -= insets.top + insets.bottom;
                dialog.setBounds(bounds);
                dialog.setVisible(true);
            }
        });
    }

    public String getCustomerName() {
        return customerName;
    }

    private String customerName;

    public void setCustomerName(String customerName) {
        customerNameLabel.setText(customerName);
        this.customerName = customerName;
    }

    public Date getDate() {
        return date;
    }

    public void setDate(Date date) {
        this.date = date;
    }

    private Date date;
//    public void init(){
//
//    }

    private DefaultTableModel snapshotBillModel() {
        DefaultTableModel source = (DefaultTableModel) billTable.getModel();
        Vector<String> columnNames = new Vector<>();
        for (int column = 0; column < source.getColumnCount(); column++) {
            columnNames.add(source.getColumnName(column));
        }

        DefaultTableModel snapshot = new DefaultTableModel(columnNames, 0);
        for (int row = 0; row < source.getRowCount(); row++) {
            Object[] values = new Object[source.getColumnCount()];
            for (int column = 0; column < source.getColumnCount(); column++) {
                values[column] = source.getValueAt(row, column);
            }
            snapshot.addRow(values);
        }
        return snapshot;
    }

    private void printCurrentBillAsPdf() {
        int billId = getBillID();
        Date billDate = getDate() == null ? null : new Date(getDate().getTime());
        String billCustomer = getCustomerName();
        DefaultTableModel billSnapshot = snapshotBillModel();

        if (billId <= 0 || billDate == null) {
            JOptionPane.showMessageDialog(this, "Load a bill before printing.", "No bill selected", JOptionPane.WARNING_MESSAGE);
            return;
        }

        printButton.setEnabled(false);
        new SwingWorker<Void, Void>() {
            private java.nio.file.Path savedPdf;

            @Override
            protected Void doInBackground() throws Exception {
                savedPdf = SaleBillPdf.save(billSnapshot, billId, billDate, billCustomer,
                        MyClass.login.getDatabase(), java.nio.file.Paths.get("data"));
                BrowserPdfPrint.openPrintDialog(savedPdf);
                return null;
            }

            @Override
            protected void done() {
                printButton.setEnabled(true);
                try {
                    get();
                } catch (Exception printError) {
                    utils.LogUtils.logError(printError);
                    Throwable cause = printError.getCause() == null ? printError : printError.getCause();
                    String message = savedPdf == null
                            ? "The bill PDF could not be created.\n" + cause.getMessage()
                            : "The bill PDF is saved.\n" + cause.getMessage() + "\nPDF: " + savedPdf;
                    JOptionPane.showMessageDialog(ViewCustomerBill.this, message,
                            "Open PDF for printing", JOptionPane.WARNING_MESSAGE);
                }
            }
        }.execute();
    }

    private void printCurrentChalan() {
        int selectedBillId = getBillID();
        if (selectedBillId <= 0) {
            JOptionPane.showMessageDialog(this, "Load a bill before printing its chalan.",
                    "No bill selected", JOptionPane.WARNING_MESSAGE);
            return;
        }

        printChalanButton.setEnabled(false);
        new SwingWorker<Void, Void>() {
            private java.nio.file.Path savedPdf;

            @Override
            protected Void doInBackground() throws Exception {
                savedPdf = ChalanPdf.saveForBill(selectedBillId, MyClass.login.getDatabase(), java.nio.file.Paths.get("data"));
                BrowserPdfPrint.openPrintDialog(savedPdf);
                return null;
            }

            @Override
            protected void done() {
                printChalanButton.setEnabled(true);
                try {
                    get();
                } catch (Exception printError) {
                    utils.LogUtils.logError(printError);
                    Throwable cause = printError.getCause() == null ? printError : printError.getCause();
                    String message = savedPdf == null ? "The chalan PDF could not be created.\n" + cause.getMessage()
                            : "The chalan PDF is saved.\n" + cause.getMessage() + "\nPDF: " + savedPdf;
                    JOptionPane.showMessageDialog(ViewCustomerBill.this, message,
                            "Open chalan for printing", JOptionPane.WARNING_MESSAGE);
                }
            }
        }.execute();
    }

    public void init() {
        setContentPane(panel);
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        backButton.addActionListener(e -> {
            dispose();
            MyClass.billingScreen.setVisible(true);
        });
        printButton.addActionListener(e -> printCurrentBillAsPdf());
        printChalanButton.addActionListener(e -> printCurrentChalan());

        setListOfCustomer();// sets the list of customers in jcombobox
        setListOfBills();
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        String[] model = new String[]{"S.No", "item","Quantity", "Gold (g)", "Plus G", "TGC", "Total"};
        DefaultTableModel tableModel = new DefaultTableModel(model, 1) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        billTable.setModel(tableModel);
        int firstBillId = getMinBillID();
        if (firstBillId > 0) loadBillData(billTable, firstBillId);

        javax.swing.Timer customerSelectionDelay = new javax.swing.Timer(200, e -> {
            setListOfBills();
            Integer billId = selectedBillId();
            if (billId != null) loadBillData(billTable, billId);
        });
        customerSelectionDelay.setRepeats(false);
        customerNameComboBox.addActionListener(e -> customerSelectionDelay.restart());

        billListComboBox.addActionListener(e -> {
            if (updatingBillList) return;
            Integer selected = selectedBillId();
            if (selected != null && selected != getBillID()) loadBillData(billTable, selected);
        });

        nextButton.addActionListener(e -> moveBillSelection(1));
        previousButton.addActionListener(e -> moveBillSelection(-1));
        billIDTextField.addActionListener(e -> {
            try (Connection con = MyClass.createConnection(); Statement stmt = con.createStatement()) {
                if (billIDTextField.getText().trim().isEmpty()) return;
                int inputBillID = Integer.parseInt(billIDTextField.getText().trim()); // Get and parse BillID
                String query = "SELECT BillID FROM bills WHERE BillID = " + inputBillID;
                try (ResultSet rs = stmt.executeQuery(query)) {
                    if (rs.next()) {
                        makeBillVisibleInList(inputBillID);
                        loadBillData(billTable, inputBillID);

                        billIDTextField.setText("");

                        // Load bill data if found
                    } else {
                        billIDTextField.setText("");
                        JOptionPane.showMessageDialog(null, "Bill ID not found!", "Error", JOptionPane.ERROR_MESSAGE);
                    }
                }

            } catch (NumberFormatException ex) {
                utils.LogUtils.logError(ex);
                JOptionPane.showMessageDialog(null, "Invalid Bill ID!", "Error", JOptionPane.ERROR_MESSAGE);
                billIDTextField.setText("");

            } catch (SQLException ex) {
                utils.LogUtils.logError(ex);
                throw new RuntimeException(ex);
            }
        });


    }

    private int getMinBillID() {
        String query, customerName;

        if (customerNameComboBox.getSelectedIndex() != 0) {
            query = "select min(billid) from bills where customer_name =?;";
        } else query = "select min(billid) from bills;";
        try (Connection con = MyClass.createConnection(); PreparedStatement stmt = con.prepareStatement(query)) {
            if (customerNameComboBox.getSelectedIndex() != 0) {
                customerName = customerNameComboBox.getSelectedItem() == null ? "" : customerNameComboBox.getSelectedItem().toString();
                stmt.setString(1, utils.TextNormalization.trimNullable(customerName));
            }
            try (ResultSet rs = stmt.executeQuery();
            ) {
                if (rs.next()) return rs.getInt(1);
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            throw new RuntimeException(e);
        }
        return -2;
    }

    public void setListOfCustomer() {
        String query = "select customer_name from customers;";
        customerNameComboBox.removeAllItems();

        try (Connection con = MyClass.createConnection(); Statement stmt = con.createStatement()) {
            ResultSet rs = stmt.executeQuery(query);
            customerNameComboBox.addItem("Select Customer");
            while (rs.next()) customerNameComboBox.addItem(utils.TextNormalization.trimNullable(rs.getString(1)));
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            throw new RuntimeException(e);
        }
    }

    /** Populates the selector with a readable bill label for the active customer filter. */
    public void setListOfBills() {
        String customer = selectedCustomerFilter();
        String query = "SELECT BillNumber, BillID, customer_name, date FROM bills"
                + (customer == null ? "" : " WHERE customer_name = ?") + " ORDER BY BillID";
        Integer preferredBillId = getBillID() > 0 ? getBillID() : null;
        updatingBillList = true;
        try (Connection con = MyClass.createConnection(); PreparedStatement statement = con.prepareStatement(query)) {
            if (customer != null) statement.setString(1, customer);
            DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    model.addElement(formatBillListEntry(rows.getObject("BillNumber"), rows.getInt("BillID"),
                            utils.TextNormalization.trimNullable(rows.getString("customer_name")), rows.getTimestamp("date")));
                }
            }
            billListComboBox.setModel(model);
            if (preferredBillId != null) selectBillInList(preferredBillId);
            if (billListComboBox.getSelectedIndex() < 0 && model.getSize() > 0) billListComboBox.setSelectedIndex(0);
        } catch (SQLException exception) {
            utils.LogUtils.logError(exception);
            throw new RuntimeException(exception);
        } finally {
            updatingBillList = false;
        }
    }

    private String selectedCustomerFilter() {
        if (customerNameComboBox.getSelectedIndex() <= 0) return null;
        return utils.TextNormalization.trimToEmpty(customerNameComboBox.getSelectedItem());
    }

    private Integer selectedBillId() {
        Object selected = billListComboBox.getSelectedItem();
        return selected instanceof String value ? billIdFromListEntry(value) : null;
    }

    private Integer billIdFromListEntry(String value) {
        int start = value.lastIndexOf("[ID ");
        int end = value.lastIndexOf(']');
        if (start < 0 || end <= start + 4) return null;
        try {
            return Integer.parseInt(value.substring(start + 4, end));
        } catch (NumberFormatException invalid) {
            utils.LogUtils.logError(invalid);
            return null;
        }
    }

    private void moveBillSelection(int direction) {
        int currentBillId = getBillID();
        setListOfBills();
        int index = indexOfBillInList(currentBillId);
        if (index < 0) {
            Integer firstAvailable = selectedBillId();
            if (firstAvailable != null) loadBillData(billTable, firstAvailable);
            return;
        }
        int target = index + direction;
        if (target >= 0 && target < billListComboBox.getItemCount()) billListComboBox.setSelectedIndex(target);
    }

    private void selectBillInList(int billId) {
        int index = indexOfBillInList(billId);
        if (index >= 0) billListComboBox.setSelectedIndex(index);
    }

    private int indexOfBillInList(int billId) {
        for (int index = 0; index < billListComboBox.getItemCount(); index++) {
            if (Integer.valueOf(billId).equals(billIdFromListEntry(billListComboBox.getItemAt(index)))) return index;
        }
        return -1;
    }

    private void makeBillVisibleInList(int billId) throws SQLException {
        for (int index = 0; index < billListComboBox.getItemCount(); index++) {
            String entry = billListComboBox.getItemAt(index);
            if (Integer.valueOf(billId).equals(billIdFromListEntry(entry))) return;
        }
        try (Connection con = MyClass.createConnection(); PreparedStatement statement = con.prepareStatement(
                "SELECT customer_name FROM bills WHERE BillID = ?")) {
            statement.setInt(1, billId);
            try (ResultSet rows = statement.executeQuery()) {
                if (!rows.next()) return;
                customerNameComboBox.setSelectedItem(utils.TextNormalization.trimNullable(rows.getString("customer_name")));
                setListOfBills();
            }
        }
    }

    private static String formatBillListEntry(Object billNumber, int billId, String customerName, Timestamp date) {
        String number = billNumber == null ? "" : billNumber.toString().trim();
        String billLabel = number.isEmpty() ? "Bill" : "Bill No. " + number;
        String customer = customerName == null || customerName.isBlank() ? "No customer" : customerName;
        String billDate = date == null ? "No date" : date.toLocalDateTime().toLocalDate()
                .format(DateTimeFormatter.ofPattern("dd MMM yyyy"));
        return billLabel + "  ·  " + customer + "  ·  " + billDate + "  [ID " + billId + "]";
    }

    public void loadBillData(JTable table, int billID) {

        String billDetailsQuery = "SELECT SNo,Quantity, ItemName, TotalBaseCosting, GoldPlatingWeight, TotalGoldCost, TotalFinalCost  " + "FROM billdetails WHERE BillID = ?";
        String transactionsQuery = "select billid,amount, date, remark from transactions where billid=?";
        String directJournalQuery = "SELECT " + DBStructure.JOURNAL_ENTRY_DATE + ", " +
                DBStructure.JOURNAL_ENTRY_REMARK + ", (" + DBStructure.JOURNAL_ENTRY_DEBIT + " - " +
                DBStructure.JOURNAL_ENTRY_CREDIT + ") AS balance_adjustment FROM " +
                DBStructure.JOURNAL_ENTRY_TABLE + " WHERE " + DBStructure.JOURNAL_ENTRY_BILL_ID + " = ? AND " +
                DBStructure.JOURNAL_ENTRY_TRANSACTION_TYPE + " = ? AND " +
                DBStructure.JOURNAL_ENTRY_ACCOUNT_NAME + " = ? ORDER BY " +
                DBStructure.JOURNAL_ENTRY_DATE + ", " + DBStructure.JOURNAL_ENTRY_ID;
        String billQuery = "select *from bills where billid=?;";
        int billNumber=-1;
        try (Connection con = MyClass.createConnection(); PreparedStatement billDetailsStatement = con.prepareStatement(billDetailsQuery);
             PreparedStatement billsStatement = con.prepareStatement(billQuery);
             PreparedStatement transactionStatement = con.prepareStatement(transactionsQuery);
             PreparedStatement directJournalStatement = con.prepareStatement(directJournalQuery))
        {
            billDetailsStatement.setInt(1, billID);
            DefaultTableModel model = (DefaultTableModel) table.getModel();
            model.setRowCount(0);
            BigDecimal grandtotal = BigDecimal.ZERO;
            BigDecimal[] balance;
            balance = UtilityMethods.balance(billID);
            try (ResultSet rs = billDetailsStatement.executeQuery()) {
                while (rs.next()) {

                    Vector<Object> row = new Vector<>();
                    while (row.size() < model.getColumnCount()) {
                        row.add(null);
                    }
                    TableColumnModel columnModel = table.getColumnModel();

                    row.set(columnModel.getColumnIndex("S.No"), rs.getString("SNo"));
                    row.set(columnModel.getColumnIndex("item"), utils.TextNormalization.trimNullable(rs.getString("ItemName")));
                    row.set(columnModel.getColumnIndex("Quantity"), rs.getString("Quantity"));
                    row.set(columnModel.getColumnIndex("Gold (g)"), rs.getString("GoldPlatingWeight"));
                    row.set(columnModel.getColumnIndex("Plus G"), rs.getString("TotalBaseCosting"));
                    row.set(columnModel.getColumnIndex("TGC"), rs.getString("TotalGoldCost"));
                    row.set(columnModel.getColumnIndex("Total"), rs.getString("TotalFinalCost"));


                    BigDecimal rowTotal = rs.getBigDecimal("TotalFinalCost");
                    if (rowTotal != null) {
                        grandtotal = grandtotal.add(rowTotal).setScale(2, RoundingMode.HALF_UP);
                    }
                    model.addRow(row);
                }
                model.setRowCount(model.getRowCount() + 1);
                model.setValueAt("Grand Total", model.getRowCount() - 1, model.getColumnCount() - 2);
                model.setValueAt(grandtotal.setScale(2, RoundingMode.HALF_UP), model.getRowCount() - 1, model.getColumnCount() - 1);

                totalLabel.setText(grandtotal + "");
                table.setModel(model);
            }//updating the table model with bill details
            {
                model.setRowCount(model.getRowCount() + 1);
                model.setValueAt("prev:", model.getRowCount() - 1, model.getColumnCount() - 2);
                model.setValueAt(balance[0].setScale(2, RoundingMode.HALF_UP), model.getRowCount() - 1, model.getColumnCount() - 1);
                model.setRowCount(model.getRowCount() + 1);
                model.setValueAt("total", model.getRowCount() - 1, model.getColumnCount() - 2);
                model.setValueAt(balance[1].setScale(2, RoundingMode.HALF_UP), model.getRowCount() - 1, model.getColumnCount() - 1);

            }//showing the balances

            {
                billsStatement.setInt(1, billID);
                try (ResultSet rs = billsStatement.executeQuery()) {
                    if (rs.next()) {
                        setDateTime(rs.getTimestamp("date"));
                        setCustomerName(utils.TextNormalization.trimNullable(rs.getString("customer_name")));
                        billNumber=rs.getInt(DBStructure.BILLS_BILL_NUMBER);
                    }
                }
                idLabel.setText("billID: " + billID+"/  Bill number: " + billNumber);

            }// showing the date,customername
            BigDecimal totalRecieved = BigDecimal.ZERO;
            {

                transactionStatement.setInt(1, billID);
                try (ResultSet rs = transactionStatement.executeQuery();) {
                    while (rs.next()) {
                        model.setRowCount(model.getRowCount() + 1);
                        java.util.Date date = new SimpleDateFormat("yyyy-MM-dd").parse(rs.getString("date"));
                        String dateformatted = new SimpleDateFormat("dd-MM-yy").format(date);
                        String label = rs.getString("billid") + "/" + dateformatted;
                        String remark = utils.TextNormalization.stripTrailingNullable(rs.getString("remark"));
                        if (remark != null && !remark.trim().isEmpty()) label += ": " + remark;
                        model.setValueAt(label, model.getRowCount() - 1, model.getColumnCount() - 2);
                        BigDecimal amount = rs.getBigDecimal("amount");
                        if (amount == null) amount = BigDecimal.ZERO;
                        model.setValueAt(amount.setScale(2, RoundingMode.HALF_UP), model.getRowCount() - 1, model.getColumnCount() - 1);
                        totalRecieved = totalRecieved.add(amount);

                    }
                }
                model.setRowCount(model.getRowCount() + 1);
                model.setValueAt("totalRecieved", model.getRowCount() - 1, model.getColumnCount() - 2);
                model.setValueAt(totalRecieved.setScale(2, RoundingMode.HALF_UP), model.getRowCount() - 1, model.getColumnCount() - 1);
            }// showing the transactions linked

            BigDecimal directJournalAdjustment = BigDecimal.ZERO;
            {
                directJournalStatement.setInt(1, billID);
                directJournalStatement.setString(2, CONSTANTS.DIRECT_JOURNAL_ENUM);
                directJournalStatement.setString(3, utils.TextNormalization.trimNullable(getCustomerName()));
                try (ResultSet rs = directJournalStatement.executeQuery()) {
                    while (rs.next()) {
                        BigDecimal adjustment = rs.getBigDecimal("balance_adjustment");
                        if (adjustment == null) adjustment = BigDecimal.ZERO;
                        String remark = utils.TextNormalization.stripTrailingNullable(rs.getString(DBStructure.JOURNAL_ENTRY_REMARK));
                        java.util.Date journalDate = new SimpleDateFormat("yyyy-MM-dd").parse(
                                rs.getString(DBStructure.JOURNAL_ENTRY_DATE));
                        String dateFormatted = new SimpleDateFormat("dd-MM-yy").format(journalDate);

                        model.setRowCount(model.getRowCount() + 1);
                        String label = "Direct journal/" + dateFormatted;
                        if (remark != null && !remark.trim().isEmpty()) {
                            label += ": " + remark;
                        }
                        model.setValueAt(label, model.getRowCount() - 1, model.getColumnCount() - 2);
                        model.setValueAt(adjustment.setScale(2, RoundingMode.HALF_UP), model.getRowCount() - 1, model.getColumnCount() - 1);
                        directJournalAdjustment = directJournalAdjustment.add(adjustment);
                    }
                }
                model.setRowCount(model.getRowCount() + 1);
                model.setValueAt("Direct journal total", model.getRowCount() - 1, model.getColumnCount() - 2);
                model.setValueAt(directJournalAdjustment.setScale(2, RoundingMode.HALF_UP), model.getRowCount() - 1, model.getColumnCount() - 1);
            }// showing direct journal entries linked to this bill

            {
                model.setRowCount(model.getRowCount() + 1);
                model.setValueAt("baki", model.getRowCount() - 1, model.getColumnCount() - 2);
                BigDecimal remainingBalance = balance[1].subtract(totalRecieved).add(directJournalAdjustment);
                model.setValueAt(remainingBalance.setScale(2, RoundingMode.HALF_UP), model.getRowCount() - 1, model.getColumnCount() - 1);
            }//showing the balances
            setBillID(billID);
            selectBillInList(billID);


        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            throw new RuntimeException();
        } catch (ParseException e) {
            utils.LogUtils.logError(e);
            throw new RuntimeException(e);
        }

    }

    private void setDateTime(Timestamp date) {
        LocalDateTime datetime = date.toLocalDateTime();
        DateTimeFormatter formatter = DateTimeFormatter.ofPattern("dd-MM-yy hh:mm a");
        dateLabel.setText(datetime.format(formatter));
        setDate(Date.valueOf(datetime.toLocalDate()));
    }

    public JTable getBillTable() {
        return billTable;
    }
}

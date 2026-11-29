package loginsignup.login.loggedin.ordermanagement.generateorder;

import mainpack.MyClass;
import utils.DBStructure;
import utils.CONSTANTS;
import utils.LogUtils;

import javax.swing.*;
import javax.swing.event.TableModelEvent;
import javax.swing.event.TableModelListener;
import javax.swing.table.DefaultTableModel;
import java.awt.event.*;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

import static utils.DBStructure.*;
import static utils.UtilityMethods.*;

public class OrderGenerateForm extends JFrame {

    HashMap<Integer, String> snoToDetailsMap;
    private JPanel panel;
    private JButton backButton;
    TableModelListener modelListener;
    private JComboBox<String> customerNameComboBox;
    private JComboBox<String> orderSlipTypeComboBox;
    private JTable orderSlipTable;
    private JButton submitButton;
    private JButton resetFormButton;
    private JComboBox<String> dateComboBox;
    private JLabel slipIDLabel;
    private JButton inventorySelectButton;
    //THE BELOW CODE IS FOR COLUMN NAMES CONSTANTS
    public static final int DESIGN_ID_INDEX = 0;
    public static final int ITEM_NAME_INDEX = 1;
    public static final int QUANTITY_INDEX = 2;
    public static final int PLATING_INDEX = 3;
    public static final int RAW_MATERIAL_COST_INDEX = 4;
    public static final int OTHER_DETAILS_INDEX = 5;

    Connection orderSlipConnectionObject;
    Savepoint savepoint;

    Vector<Integer[]> listOfDisabledCells;
    private Vector<Integer> listOfDisabledColumn;
    private boolean trySubmitPossible = true;
    private boolean saveCommitted;
    private Long assignedSlipNumber;

    public void fireTableRowChange() {
        DefaultTableModel model1 = (DefaultTableModel) orderSlipTable.getModel();
        model1.fireTableRowsInserted(0, orderSlipTable.getRowCount() - 1);
    }

    public OrderGenerateForm() {

    }

    public int getCustomerNameComboBoxSize() {
        return customerNameComboBox.getItemCount();
    }

    int oldQuantity;
    String oldDesignID = "";

    public void init() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        orderSlipTable.addPropertyChangeListener(evt -> {
            int row = orderSlipTable.getSelectedRow();
            DefaultTableModel defaultTableModel = (DefaultTableModel) orderSlipTable.getModel();
            if (row == -1) return;
            try {
                oldQuantity = parseInt(defaultTableModel.getValueAt(row, QUANTITY_INDEX));
            } catch (NumberFormatException e) {
                utils.LogUtils.logError(e);
                oldQuantity = 0;
            }
            oldDesignID = utils.TextNormalization.trimToEmpty(model.getValueAt(row, DESIGN_ID_INDEX));
        });
        setContentPane(panel);
        backButton.addActionListener(e -> {
            try {
                if (orderSlipConnectionObject != null
                        && !orderSlipConnectionObject.isClosed()) {
                    orderSlipConnectionObject.rollback();
                }
            } catch (SQLException ex) {
                utils.LogUtils.logError(ex);
                JOptionPane.showMessageDialog(OrderGenerateForm.this, ex.getMessage(), "error", JOptionPane.ERROR_MESSAGE);
                ex.printStackTrace();
            } finally {
                closeDraftConnection();
            }
            dispose();
            MyClass.inventorySelect.dispose();
            MyClass.orderScreen.setVisible(true);
        });
        orderSlipTable.addKeyListener(new KeyAdapter() {
            @Override
            public void keyTyped(KeyEvent e) {
                super.keyTyped(e);
            }
        });
        resetFormButton.addActionListener(e -> {
            if (!trySubmitPossible || saveCommitted) return;
            int answer = JOptionPane.showConfirmDialog(OrderGenerateForm.this, "are you sure you want to reset the form, data will be lost?");
            if (answer != JOptionPane.YES_OPTION) return;
            try {
                if (orderSlipConnectionObject != null && !orderSlipConnectionObject.isClosed()) {
                    orderSlipConnectionObject.rollback();
                }
            } catch (SQLException ex) {
                utils.LogUtils.logError(ex);
                JOptionPane.showMessageDialog(OrderGenerateForm.this,
                        "Could not discard the current draft: " + ex.getMessage(),
                        "Reset failed", JOptionPane.ERROR_MESSAGE);
                blockUncertainSubmission(ex);
                return;
            } finally {
                closeDraftConnection();
            }
            dispose();
            MyClass.inventorySelect.dispose();
            MyClass.orderGenerateForm = new OrderGenerateForm();
            MyClass.orderGenerateForm.init();
            MyClass.orderGenerateForm.setVisible(true);
        });
        submitButton.addActionListener(e -> {
            if (!trySubmitPossible || saveCommitted) return;
            if (orderSlipTable.isEditing() && !orderSlipTable.getCellEditor().stopCellEditing()) {
                JOptionPane.showMessageDialog(this, "Finish editing the current item first.");
                return;
            }
            java.nio.file.Path savedPdf = null;
            String currentDatabase = MyClass.login.getDatabase();
            if (customerNameComboBox.getSelectedIndex() == 0) {
                JOptionPane.showMessageDialog(MyClass.orderGenerateForm, "please select a customer name", "incomplete information", JOptionPane.ERROR_MESSAGE);
                return;
            }
            try {
                insertData();
            } catch (RollBackFailedException ex) {
                utils.LogUtils.logError(ex);
                blockUncertainSubmission(ex);
                return;
            } catch (CommitFailedException ex) {
                utils.LogUtils.logError(ex);
                blockUncertainSubmission(ex);
                return;
            } catch (SQLException ex) {
                LogUtils.logError(ex);
                JOptionPane.showMessageDialog(this,
                        "The order was not saved. Changes were rolled back.\nYou may correct the problem and try again.\n" + ex.getMessage(),
                        "Order not saved", JOptionPane.ERROR_MESSAGE);
                return;
            } catch (IllegalArgumentException ex) {
                utils.LogUtils.logError(ex);
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Invalid slip data", JOptionPane.ERROR_MESSAGE);
                return;
            }

            // Saving is already confirmed. PDF/cleanup errors must never allow another submit.
            submitButton.setEnabled(false);
            try {
                savedPdf = OrderSlipPdf.save(orderSlipConnectionObject, getSlipID(),
                        currentDatabase, java.nio.file.Paths.get("data"));
            } catch (Exception pdfError) {
                LogUtils.logError(pdfError);
                JOptionPane.showMessageDialog(this,
                        "Order slip " + getSlipID() + " is saved, but its PDF could not be created.\n"
                                + pdfError.getMessage() + "\nDo not submit the order again.",
                        "Order saved - PDF not saved", JOptionPane.WARNING_MESSAGE);
            }
            closeDraftConnection();
            JOptionPane.showMessageDialog(this, "Order slip " + orderSlipTypeComboBox.getSelectedItem() + " / " + assignedSlipNumber + " saved successfully. (ID " + getSlipID() + ")");
            dispose();
            if (MyClass.inventorySelect != null) MyClass.inventorySelect.dispose();
            MyClass.orderGenerateForm = new OrderGenerateForm();
            MyClass.orderGenerateForm.init();
            MyClass.orderGenerateForm.setVisible(true);
            if (savedPdf != null) {
                try {
                    loginsignup.login.loggedin.processingmanagement.send.BrowserPdfPrint.openPrintDialog(savedPdf);
                } catch (InterruptedException interrupted) {
                    utils.LogUtils.logError(interrupted);
                    Thread.currentThread().interrupt();
                    JOptionPane.showMessageDialog(MyClass.orderGenerateForm,
                            "Order and PDF saved. Open this PDF to print:\n" + savedPdf,
                            "Printing interrupted", JOptionPane.WARNING_MESSAGE);
                } catch (java.io.IOException printError) {
                    LogUtils.logError(printError);
                    JOptionPane.showMessageDialog(MyClass.orderGenerateForm,
                            "Order and PDF saved.\n" + printError.getMessage() + "\nPDF: " + savedPdf,
                            "Printing unavailable", JOptionPane.WARNING_MESSAGE);
                }
            }
        });
        inventorySelectButton.addActionListener(e -> {
            if (!trySubmitPossible || saveCommitted) return;
            if (MyClass.inventorySelect.isVisible()) return;
            MyClass.inventorySelect = new InventorySelect();
            MyClass.inventorySelect.init(OrderGenerateForm.this);
            MyClass.inventorySelect.setVisible(true);
            splitFrame(OrderGenerateForm.this, MyClass.inventorySelect, VERTI_SPLIT);
        });
        MyClass.inventorySelect = new InventorySelect();
        MyClass.inventorySelect.init(this);
        splitFrame(this, MyClass.inventorySelect, VERTI_SPLIT);
        MyClass.inventorySelect.setVisible(true);
        columnNames = new Vector<>(Arrays.asList(new String[]{"design id", "Item Name", "Quantity", "Plating", "Raw Material Cost", "Other Details"}));
        listOfDisabledColumn = new Vector<>();
        listOfDisabledCells = new Vector<>();
        generateAndAddDates(dateComboBox, false);
        generateAndAddNames(customerNameComboBox);
        orderSlipTable.getTableHeader().setReorderingAllowed(false);

        model = new DefaultTableModel(columnNames, 1) {
            @Override
            public boolean isCellEditable(int row, int column) {
                for (Integer[] cell : listOfDisabledCells) {
                    if (cell[0] == row && cell[1] == column) {
                        return false;
                    }
                }
                for (Integer col : listOfDisabledColumn) {
                    if (col == column) return false;

                }
                return true;
            }
        };
        modelListener = e -> {

            if (e.getType() == TableModelEvent.UPDATE) {

                TableModelListener[] listeners = removeModelListener(model);
                int row = e.getFirstRow();
                int column = e.getColumn();
                Integer quantity;
                try {
                    quantity = parseInt(model.getValueAt(row, QUANTITY_INDEX));
                } catch (NumberFormatException ex) {
                    utils.LogUtils.logError(ex);
                    quantity = 0;
                }
                String cellContent;
                try {
                    cellContent = utils.TextNormalization.trimToEmpty(model.getValueAt(row, column));
                } catch (ArrayIndexOutOfBoundsException ex) {
                    utils.LogUtils.logError(ex);
                    ex.printStackTrace();
                    addModelListeners(listeners, model);
                    return;
                }

                if (column == DESIGN_ID_INDEX) {
                    String designID = cellContent;
                    String itemName = DBStructure.getInventoryItemName(designID);
                    if (!itemName.contentEquals(String.valueOf(DBStructure.NOT_FOUND))) {
                        model.setValueAt(itemName, row, ITEM_NAME_INDEX);
                        model.setValueAt(DBStructure.getSellPrice(designID), row, RAW_MATERIAL_COST_INDEX);
                        listOfDisabledCells.add(new Integer[]{row, ITEM_NAME_INDEX});
                    } else {
                        model.setValueAt("", row, DESIGN_ID_INDEX);
                        model.setValueAt("", row, ITEM_NAME_INDEX);
                        model.setValueAt("", row, RAW_MATERIAL_COST_INDEX);
                        model.setValueAt("", row, QUANTITY_INDEX);
                        quantity = 0;
                        listOfDisabledCells.removeIf(cell -> (cell[0] == row && cell[1] == ITEM_NAME_INDEX));
                    }
                }
                if (column == QUANTITY_INDEX) {
                    if (quantity == null) quantity = 0;
                    if (quantity == 0) {
                        model.setValueAt("", row, QUANTITY_INDEX);
                    }
                }

                if (column == RAW_MATERIAL_COST_INDEX) {
                    double rawPrice;
                    try {
                        rawPrice = parseDouble((model.getValueAt(row, RAW_MATERIAL_COST_INDEX)));
                    } catch (NumberFormatException ex) {
                        utils.LogUtils.logError(ex);
                        rawPrice = 0;
                    }
                    model.setValueAt(rawPrice == 0 ? "" : rawPrice, row, RAW_MATERIAL_COST_INDEX);
                }
                if (column == PLATING_INDEX) {
                    BigDecimal plating;
                    try {
                        plating = new BigDecimal(utils.TextNormalization.trimToEmpty(model.getValueAt(row, PLATING_INDEX)))
                                .setScale(3, RoundingMode.HALF_UP);
                    } catch (NumberFormatException ex) {
                        utils.LogUtils.logError(ex);
                        plating = BigDecimal.ZERO;
                    }
                    model.setValueAt(plating.signum() == 0 ? "" : plating, row, PLATING_INDEX);
                }
                if (row == model.getRowCount() - 1 && !cellContent.isEmpty()) {
                    model.setRowCount(model.getRowCount() + 1);
                }
                if ((row != model.getRowCount() - 1) && isRowEmpty(row)) {
                    model.removeRow(row);
                    refreshListOfDisabledCells();
                }
                orderSlipTable.repaint();
                String designID = utils.TextNormalization.trimToEmpty(model.getValueAt(row, DESIGN_ID_INDEX));
                System.out.println();
                if (oldDesignID.toUpperCase().contentEquals(designID.toUpperCase())) {
                    System.out.println("design id is not changed");
                    quantity = (quantity - oldQuantity);
                    MyClass.inventorySelect.updateTable(quantity, designID);
                } else {
                    System.out.println("design id is changed");
                    MyClass.inventorySelect.updateTable((-oldQuantity), oldDesignID);
                    MyClass.inventorySelect.updateTable((quantity), designID);
                }
                addModelListeners(listeners, model);

            }
        };
        model.addTableModelListener(modelListener);
        Vector<String> orderSlipType = new Vector<>();
        try (Connection con = MyClass.createConnection(); Statement statement = con.createStatement()) {
            try (ResultSet rs = statement.executeQuery("select " + ORDERTYPE_TYPE_NAME + " from " + ORDERTYPE_TABLE + ";")) {
                while (rs.next()) orderSlipType.add(utils.TextNormalization.trimNullable(rs.getString("type_name")));
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            throw new RuntimeException(e);
        }


        //---------------------------------------------order_slip_mmain table data below--------------------------------------------------
        String insertMainQuery = "INSERT INTO " + ORDER_SLIPS_MAIN_TABLE + " (" + ORDER_SLIPS_MAIN_STATUS + ") VALUES (?)";
        orderSlipConnectionObject = null;
        try {
            orderSlipConnectionObject = MyClass.createConnection();
            orderSlipConnectionObject.setAutoCommit(false);
            try (PreparedStatement stmt = orderSlipConnectionObject.prepareStatement(insertMainQuery, Statement.RETURN_GENERATED_KEYS);) {
                stmt.setInt(1, CONSTANTS.DRAFT_STATUS_CODE);
                stmt.executeUpdate();
                try {
                    savepoint = orderSlipConnectionObject.setSavepoint("draft_created");
                } catch (SQLException savepointFailedException) {
                    utils.LogUtils.logError(savepointFailedException);
                    savepointFailedException.printStackTrace();
                    JOptionPane.showMessageDialog(OrderGenerateForm.this, savepointFailedException.getMessage(), "ERROR", JOptionPane.ERROR_MESSAGE);
                    try {
                        orderSlipConnectionObject.rollback();
                    } catch (SQLException rollbackFailedException) {
                        utils.LogUtils.logError(rollbackFailedException);
                        JOptionPane.showMessageDialog(OrderGenerateForm.this, rollbackFailedException.getMessage(), "ERROR", JOptionPane.ERROR_MESSAGE);
                    }
                    try {
                        orderSlipConnectionObject.close();
                    } catch (SQLException closeConnectionFailException) {
                        utils.LogUtils.logError(closeConnectionFailException);
                        JOptionPane.showMessageDialog(OrderGenerateForm.this, closeConnectionFailException.getMessage(), "ERROR", JOptionPane.ERROR_MESSAGE);
                    }
                    dispose();
                   int confirm= JOptionPane.showConfirmDialog(OrderGenerateForm.this,"try again to create an orderslip");
                   if(confirm==JOptionPane.YES_OPTION) {
                       MyClass.orderGenerateForm = new OrderGenerateForm();
                       MyClass.orderGenerateForm.init();
                       MyClass.orderGenerateForm.setVisible(true);
                   }else backButton.doClick();

                }

                try (ResultSet rs = stmt.getGeneratedKeys()) {
                    if (rs.next()) {
                        setSlipID(rs.getInt(1));
                    } else setSlipID(-1);
                }
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            dispose();
            MyClass.orderScreen.setVisible(true);
            try {
                orderSlipConnectionObject.close();
            } catch (SQLException ex) {
                utils.LogUtils.logError(ex);
                JOptionPane.showMessageDialog(this, ex.getMessage(), "Error", JOptionPane.ERROR_MESSAGE);
                throw new RuntimeException(ex);
            }
            throw new RuntimeException(e);
        }
        DefaultComboBoxModel<String> panaTypeModel = new DefaultComboBoxModel<>(orderSlipType);
        orderSlipTypeComboBox.setModel(panaTypeModel);
        orderSlipTable.setModel(model);
    }


    public void insertData() throws SQLException {
        if (!trySubmitPossible || saveCommitted) throw new IllegalArgumentException("This draft cannot be submitted again.");
        if (!isSlipValid() || orderSlipTable.getRowCount() <= 1) {
            throw new IllegalArgumentException("Enter valid slip items before saving.");
        }
        if (dateComboBox.getSelectedItem() == null || orderSlipTypeComboBox.getSelectedItem() == null
                || customerNameComboBox.getSelectedIndex() <= 0) {
            throw new IllegalArgumentException("Select a customer, order type and date.");
        }
        // Parse before starting writes so invalid dates leave the draft untouched.
        java.sql.Timestamp timestamp;
        try {
            timestamp = java.sql.Timestamp.valueOf(LocalDateTime.parse(
                    utils.TextNormalization.trimToEmpty(dateComboBox.getSelectedItem()) + " 00:00:00",
                    DateTimeFormatter.ofPattern("dd-MM-yy HH:mm:ss")));
        } catch (java.time.DateTimeException invalidDate) {
            utils.LogUtils.logError(invalidDate);
            throw new IllegalArgumentException("Select a valid slip date.", invalidDate);
        }
        boolean commitStarted = false;
        DefaultTableModel model = (DefaultTableModel) orderSlipTable.getModel();
        int rowCount = model.getRowCount();
        String updateOrderSlipsMainTableQuery = "update " + ORDER_SLIPS_MAIN_TABLE + " set " + ORDER_SLIPS_CREATED_AT + "=?, " + ORDER_SLIPS_MAIN_SLIP_TYPE + "=?," + ORDER_SLIPS_MAIN_CUSTOMER_NAME + "=?," + ORDER_SLIPS_MAIN_SLIP_NUMBER + "=? where " + ORDER_SLIPS_MAIN_SLIP_ID + "=?";
        String slipDataInsertQuery = "INSERT INTO " + ORDER_SLIPS_TABLE + " (" + ORDER_SLIPS_SLIP_TYPE + ", " + ORDER_SLIPS_CUSTOMER_NAME + ", " + ORDER_SLIPS_SLIP_ID + ", " + ORDER_SLIPS_DESIGN_ID + ", " + ORDER_SLIPS_ITEM_NAME + ", " + ORDER_SLIPS_QUANTITY + ", " + ORDER_SLIPS_PLATING_GRAMS + ", "
                + ORDER_SLIPS_RAW_MATERIAL_PRICE + ", " + ORDER_SLIPS_OTHER_DETAILS + ", " + ORDER_SLIPS_SNO + "," + ORDER_SLIPS_CREATED_AT + ") " + "VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)";
        String updateSlipStatusQuery = "update " + ORDER_SLIPS_MAIN_TABLE + " SET " + ORDER_SLIPS_MAIN_STATUS + " = ? WHERE " + ORDER_SLIPS_MAIN_SLIP_ID + " = ?";
        String updateInventoryQuery = "update " + INVENTORY_TABLE + " SET " + INVENTORY_TOTAL_QUANTITY + " =" + INVENTORY_TOTAL_QUANTITY + "- ? WHERE " + INVENTORY_DESIGN_ID + " = ?";

        try (PreparedStatement updateOrderSlipsMainTableStatement = orderSlipConnectionObject.prepareStatement(updateOrderSlipsMainTableQuery);
             PreparedStatement slipDataStatement = orderSlipConnectionObject.prepareStatement(slipDataInsertQuery);
             PreparedStatement updateSlipStatusStatement = orderSlipConnectionObject.prepareStatement(updateSlipStatusQuery);
             PreparedStatement updateInventoryStatement = orderSlipConnectionObject.prepareStatement(updateInventoryQuery)
        ) {

            assignedSlipNumber = DBStructure.allocateOrderSlipNumber(orderSlipConnectionObject,
                    utils.TextNormalization.trimToEmpty(orderSlipTypeComboBox.getSelectedItem()));
            updateOrderSlipsMainTableStatement.setTimestamp(1, timestamp);
            updateOrderSlipsMainTableStatement.setString(2, utils.TextNormalization.trimToEmpty(orderSlipTypeComboBox.getSelectedItem()));
            updateOrderSlipsMainTableStatement.setString(3, utils.TextNormalization.trimToEmpty(customerNameComboBox.getSelectedItem()));
            updateOrderSlipsMainTableStatement.setLong(4, assignedSlipNumber);
            updateOrderSlipsMainTableStatement.setInt(5, getSlipID());
            updateOrderSlipsMainTableStatement.executeUpdate();

            for (int i = 0; i < rowCount - 1; i++) {
                if (utils.TextNormalization.trimToEmpty(model.getValueAt(i, ITEM_NAME_INDEX)).trim().contentEquals(""))
                    break;
                String designId = utils.TextNormalization.trimToEmpty(model.getValueAt(i, DESIGN_ID_INDEX));
                String itemName = (String) model.getValueAt(i, ITEM_NAME_INDEX);
                int quantity = parseInt((model.getValueAt(i, QUANTITY_INDEX)));
                double platingGrams = parseDouble(model.getValueAt(i, PLATING_INDEX));
                double rawMaterialCost = parseDouble((model.getValueAt(i, RAW_MATERIAL_COST_INDEX)));
                String otherDetails;
                try {
                    otherDetails = utils.TextNormalization.stripTrailingToEmpty(model.getValueAt(i, OTHER_DETAILS_INDEX));
                } catch (NullPointerException ex) {
                    utils.LogUtils.logError(ex);
                    otherDetails = "";
                }
                String customerName = utils.TextNormalization.trimToEmpty(customerNameComboBox.getSelectedItem());
                String orderSlipType = utils.TextNormalization.trimToEmpty(orderSlipTypeComboBox.getSelectedItem());
                int sno = i + 1;
                // Insert Query
                slipDataStatement.setString(1, utils.TextNormalization.trimNullable(orderSlipType));
                slipDataStatement.setString(2, utils.TextNormalization.trimNullable(customerName));
                slipDataStatement.setInt(3, getSlipID());
                slipDataStatement.setString(4, utils.TextNormalization.trimNullable(designId));
                slipDataStatement.setString(5, utils.TextNormalization.trimNullable(itemName));
                slipDataStatement.setInt(6, quantity);
                slipDataStatement.setDouble(7, platingGrams);
                slipDataStatement.setDouble(8, rawMaterialCost);
                slipDataStatement.setString(9, utils.TextNormalization.stripTrailingNullable(otherDetails));
                slipDataStatement.setInt(10, sno);
                slipDataStatement.setTimestamp(11, timestamp);
                slipDataStatement.addBatch();
            }
            slipDataStatement.executeBatch();
            updateSlipStatusStatement.setInt(1, CONSTANTS.COMMITED_STATUS_CODE);
            updateSlipStatusStatement.setInt(2, getSlipID());
            updateSlipStatusStatement.executeUpdate();
            for (int i = 0; i < orderSlipTable.getRowCount() - 1; i++) {
                updateInventoryStatement.setInt(1, parseInt(orderSlipTable.getValueAt(i, QUANTITY_INDEX)));
                updateInventoryStatement.setString(2, utils.TextNormalization.trimToEmpty(orderSlipTable.getValueAt(i, DESIGN_ID_INDEX)));
                updateInventoryStatement.addBatch();
            }
            updateInventoryStatement.executeBatch();
            commitStarted = true;
            orderSlipConnectionObject.commit();
            saveCommitted = true;
            slipIDLabel.setText("Slip " + assignedSlipNumber + " | ID " + getSlipID());
            trySubmitPossible = false;
        } catch (SQLException | RuntimeException failedInsertException) {
            if (saveCommitted) {
                // A statement close failed after commit returned successfully.
                LogUtils.logError(failedInsertException);
                return;
            }
            if (commitStarted) {
                trySubmitPossible = false;
                throw new CommitFailedException(failedInsertException);
            }
            try {
                orderSlipConnectionObject.rollback(savepoint);
            } catch (SQLException rollbackFailedException) {
                utils.LogUtils.logError(rollbackFailedException);
                failedInsertException.addSuppressed(rollbackFailedException);
                trySubmitPossible = false;
                throw new RollBackFailedException(failedInsertException);
            }
            assignedSlipNumber = null;
            if (failedInsertException instanceof SQLException sqlFailure) throw sqlFailure;
            throw new SQLException("Could not save order data; draft rollback succeeded.", failedInsertException);
        }
    }

    private void closeDraftConnection() {
        if (orderSlipConnectionObject == null) return;
        try {
            orderSlipConnectionObject.close();
        } catch (SQLException closeFailure) {
            LogUtils.logError(closeFailure);
        }
    }

    private void blockUncertainSubmission(SQLException failure) {
        trySubmitPossible = false;
        submitButton.setEnabled(false);
        resetFormButton.setEnabled(false);
        inventorySelectButton.setEnabled(false);
        customerNameComboBox.setEnabled(false);
        orderSlipTypeComboBox.setEnabled(false);
        dateComboBox.setEnabled(false);
        orderSlipTable.setEnabled(false);
        if (MyClass.inventorySelect != null) MyClass.inventorySelect.dispose();
        if (orderSlipConnectionObject != null) {
            try {
                orderSlipConnectionObject.abort(Runnable::run);
            } catch (SQLException | RuntimeException abortFailure) {
                utils.LogUtils.logError(abortFailure);
                failure.addSuppressed(abortFailure);
            } finally {
                closeDraftConnection();
            }
        }
        LogUtils.logError(failure);
        JOptionPane.showMessageDialog(this,
                "The database did not confirm whether order slip ID " + getSlipID() + " (number " + assignedSlipNumber + ") was saved.\n"
                        + "Do not enter it again until you check the slip and inventory quantities.",
                "Order outcome uncertain", JOptionPane.ERROR_MESSAGE);
    }
    private boolean isSlipValid() {
        int numberOfRows = orderSlipTable.getRowCount();
        for (int i = 0; i < numberOfRows - 1; i++) {
            String itemName = utils.TextNormalization.trimToEmpty(model.getValueAt(i, ITEM_NAME_INDEX)).trim();
            String quantityText = utils.TextNormalization.trimToEmpty(model.getValueAt(i, QUANTITY_INDEX)).trim();

            if (itemName.contentEquals(""))
                return false;

            // An empty quantity is intentionally stored as zero by UtilityMethods.parseInt.
            if (!quantityText.isEmpty() && parseInt(quantityText) < 0) {
                JOptionPane.showMessageDialog(this, "Quantity cannot be negative.", "Invalid Slip Data", JOptionPane.ERROR_MESSAGE);
                return false;
            }
        }
        return true;
    }

    int prevRow = 0;
    DefaultTableModel model;
    Vector<String> columnNames;

    private void refreshListOfDisabledCells() {
        listOfDisabledCells.clear();
        for (int i = 0; i < model.getRowCount(); i++) {
            String value = utils.TextNormalization.trimToEmpty(model.getValueAt(i, DESIGN_ID_INDEX));
            if (!value.isEmpty()) {
                listOfDisabledCells.add(new Integer[]{i, ITEM_NAME_INDEX});
            }
        }
        for (Integer[] value : listOfDisabledCells) {
            System.out.println(value[0] + " " + value[1]);
        }
    }

    private void setSlipID(int slipID) {
        this.slipID = slipID;
        slipIDLabel.setText(slipID + "");
    }

    private int slipID;

    public int getSlipID() {
        return slipID;
    }


    private boolean isRowEmpty(int row) {
        for (int i = 0; i < model.getColumnCount(); i++) {
            String value = utils.TextNormalization.trimToEmpty(model.getValueAt(row, i));
            if (!value.isEmpty()) return false;
        }
        return true;
    }

    public void setDate(String date) {
        dateComboBox.setSelectedItem(date);
    }

    public void setCustomer(int i) {
        customerNameComboBox.setSelectedIndex(i);
    }

    public int getNumberOfOrderTypes() {
        return orderSlipTypeComboBox.getItemCount();
    }

    public void setOrderType(int i) {
        orderSlipTypeComboBox.setSelectedIndex(i);
    }

    public void insertData(String designID, String name, Integer quantity, double plating, String jewelleryTasks, Integer row) {
        if (!trySubmitPossible || saveCommitted) return;
        if (row == null) row = orderSlipTable.getRowCount() - 1;
        DefaultTableModel model = (DefaultTableModel) orderSlipTable.getModel();
        if (designID != null) model.setValueAt(designID, row, DESIGN_ID_INDEX);
        if (name != null) model.setValueAt(name, row, ITEM_NAME_INDEX);
        if (quantity != null) model.setValueAt(quantity, row, QUANTITY_INDEX);
        model.setValueAt(plating, row, PLATING_INDEX);
        if (jewelleryTasks != null) model.setValueAt(jewelleryTasks, row, OTHER_DETAILS_INDEX);
    }

    public Integer getNumberOfTableRows() {
        return orderSlipTable.getRowCount();
    }

    public void clickSubmitButton() {
        submitButton.doClick();
    }
    private static class RollBackFailedException extends SQLException {
        RollBackFailedException(Throwable exception) {
            super(exception);
        }
    }
    private static class CommitFailedException extends SQLException {
        CommitFailedException(Throwable exception) {
            super("Order commit outcome is uncertain.", exception);
        }
    }
}

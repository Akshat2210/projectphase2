package loginsignup.login.loggedin.billing.newBill;

import mainpack.MyClass;
import utils.DBStructure;
import utils.LogUtils;
import utils.UtilityMethods;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.event.*;
import java.sql.*;
import java.util.HashMap;
import java.util.List;
import java.util.Vector;

public class SearchResultWindow extends JFrame {
    private static final int DESIGN_ID_INDEX = 0;
    private JPanel panel1;
    private String mode="inventory";
    private final NewBill parent;


    public void setSearchFlag(boolean searchFlag) {
        this.searchFlag = searchFlag;
    }

    public boolean isSearchFlag() {
        return searchFlag;
    }

    private boolean searchFlag = false;

    private JButton backButton;
    private JButton button2;
    private JTable dataTable;
    //    private JLabel slipID;
    private JLabel cutomerName;
    private JLabel panaTypeLabel;
    private JComboBox<String> selectionComboBox;
    private JComboBox<String> categoryComboBox;
    int orderSlipID;

    public DefaultTableModel getTableModel() {
        return (DefaultTableModel) dataTable.getModel();
    }

    public String getCutomerName() {
        String name;
        try (Connection con = MyClass.createConnection(); Statement stmt = con.createStatement()) {
            try (ResultSet rs = stmt.executeQuery("select " + DBStructure.ORDER_SLIPS_CUSTOMER_NAME + " from " + DBStructure.ORDER_SLIPS_TABLE + " where " + DBStructure.ORDER_SLIPS_SLIP_ID + "=" + orderSlipID + ";");) {
                if (rs.next()) {
                    name = utils.TextNormalization.trimNullable(rs.getString(1));
                    return name;
                } else {
                    JOptionPane.showMessageDialog(null, "There is no such order slip id in table");
                    return null;
                }
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            e.printStackTrace();
            throw new RuntimeException();
        }


    }


    public void init() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setTitle("CREATE BILL");
        setContentPane(panel1);
        javax.swing.Timer selectionDelay = new javax.swing.Timer(200, e -> {
            String selection = UtilityMethods.parseString((selectionComboBox.getSelectedItem()));
            if (selection.equals("Inventory")) {
                mode="inventory";
                categoryComboBox.setVisible(true);
                loadInventoryCategories();
                fetchInventory((DefaultTableModel) dataTable.getModel());
            } else {
                mode="orderslip";
                categoryComboBox.setVisible(false);
                SearchResultWindow.this.orderSlipID = UtilityMethods.parseInt(selectionComboBox.getSelectedItem());
                fetchOrderSlip((DefaultTableModel) dataTable.getModel());
            }
            panel1.revalidate();
            panel1.repaint();
        });
        selectionDelay.setRepeats(false);
        selectionComboBox.addActionListener(e -> selectionDelay.restart());
        categoryComboBox.addActionListener(e -> {
            if ("inventory".equals(mode) && categoryComboBox.isVisible()) {
                fetchInventory((DefaultTableModel) dataTable.getModel());
            }
        });
        backButton.addActionListener(e -> {
            parent.setExtendedState(JFrame.MAXIMIZED_BOTH);
            parent.getBackButton().setEnabled(true);
            parent.getSubmitButton().setEnabled(true);

            dispose();
        });
        dataTable.addKeyListener(new KeyAdapter() {
            @Override
            public void keyPressed(KeyEvent e) {
                if (e.getKeyCode() == KeyEvent.VK_ENTER) {
                    activateSelection();
                }
            }
        });

    }

    private void fetchInventory(DefaultTableModel model) {
        model.setRowCount(0);

        String category = selectedCategory();
        String query = "SELECT "
                + "i." + DBStructure.INVENTORY_DESIGN_ID + ", "
                + "i." + DBStructure.INVENTORY_ITEM_NAME + ", "
                + "i." + DBStructure.INVENTORY_TOTAL_QUANTITY + ", "
                + "i." + DBStructure.INVENTORY_SELL_PRICE + ", "
                + "i." + DBStructure.INVENTORY_BUY_PRICE
                + " FROM " + DBStructure.INVENTORY_TABLE + " i"
                + (category == null ? "" : " INNER JOIN " + DBStructure.INVENTORY_CATEGORY_TABLE
                + " ic ON ic." + DBStructure.INVENTORY_CATEGORY_DESIGN_ID + "=i."
                + DBStructure.INVENTORY_DESIGN_ID + " WHERE ic." + DBStructure.INVENTORY_CATEGORY_NAME + "=?")
                + " ORDER BY i." + DBStructure.INVENTORY_DESIGN_ID;

        // Design ID -> quantity already selected directly from inventory in this bill.
        HashMap<String, Integer> alreadyAddedToBill = new HashMap<>();

        JTable billTable = parent.getBillTable();
        DefaultTableModel billModel = (DefaultTableModel) billTable.getModel();

        for (int row = 0; row < billModel.getRowCount(); row++) {
            Object orderSlipValue = billModel.getValueAt(
                    row,
                    NewBill.ORDER_SLIP_QUANTITY_INDEX
            );

            // Do not subtract order-slip items from inventory availability.
            if (orderSlipValue != null && !orderSlipValue.toString().trim().isEmpty()) {
                continue;
            }

            Object designIdValue = billModel.getValueAt(row, NewBill.DESIGN_ID_INDEX);
            Object quantityValue = billModel.getValueAt(row, NewBill.QUANTITY_INDEX);

            if (designIdValue == null || designIdValue.toString().trim().isEmpty()
                    || quantityValue == null || quantityValue.toString().trim().isEmpty()) {
                continue;
            }

            try {
                String designId = designIdValue.toString().trim();
                int quantity = Integer.parseInt(quantityValue.toString().trim());

                alreadyAddedToBill.merge(designId, quantity, Integer::sum);
            } catch (NumberFormatException ignored) {
                utils.LogUtils.logError(ignored);
                // Skip incomplete or invalid rows.
            }
        }

        try (
                Connection con = MyClass.createConnection();
                PreparedStatement statement = con.prepareStatement(query)
        ) {
            if (category != null) statement.setString(1, category);
            try (ResultSet resultSet = statement.executeQuery()) {
            while (resultSet.next()) {
                String designId = utils.TextNormalization.trimNullable(resultSet.getString(DBStructure.INVENTORY_DESIGN_ID));
                designId = designId == null ? "" : designId.trim();

                int databaseQuantity = resultSet.getInt(
                        DBStructure.INVENTORY_TOTAL_QUANTITY
                );

                int alreadyUsedInBill = alreadyAddedToBill.getOrDefault(designId, 0);

                int remainingQuantity = databaseQuantity - alreadyUsedInBill;
                int row = model.getRowCount();
                model.setRowCount(row + 1);

                model.setValueAt("", row, 0);
                model.setValueAt(designId, row, 1);
                model.setValueAt(
                        utils.TextNormalization.trimNullable(resultSet.getString(DBStructure.INVENTORY_ITEM_NAME)),
                        row,
                        2
                );
                model.setValueAt(remainingQuantity, row, 3);
                model.setValueAt("", row, 4); // Plating is not applicable to inventory.
                model.setValueAt(
                        resultSet.getBigDecimal(DBStructure.INVENTORY_SELL_PRICE),
                        row,
                        5
                );
                model.setValueAt("", row, 6);
            }
            }
        } catch (SQLException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(
                    SearchResultWindow.this,
                    "Could not load inventory: " + exception.getMessage(),
                    "Inventory Error",
                    JOptionPane.ERROR_MESSAGE
            );
        }
    }

    private void loadInventoryCategories() {
        Object previous = categoryComboBox.getSelectedItem();
        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        model.addElement("All Categories");
        String query = "SELECT DISTINCT " + DBStructure.INVENTORY_CATEGORY_NAME + " FROM "
                + DBStructure.INVENTORY_CATEGORY_TABLE + " ORDER BY " + DBStructure.INVENTORY_CATEGORY_NAME;
        try (Connection connection = MyClass.createConnection();
             PreparedStatement statement = connection.prepareStatement(query);
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                String category = utils.TextNormalization.trimToEmpty(rows.getString(1));
                if (!category.isEmpty()) model.addElement(category);
            }
            categoryComboBox.setModel(model);
            if (previous != null) categoryComboBox.setSelectedItem(previous);
        } catch (SQLException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(this, "Could not load inventory categories: " + exception.getMessage(),
                    "Category Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private String selectedCategory() {
        String category = utils.TextNormalization.trimToEmpty(categoryComboBox.getSelectedItem() == null
                ? "" : categoryComboBox.getSelectedItem().toString());
        return category.isEmpty() || "All Categories".equals(category) ? null : category;
    }

    public void refreshResults() {
        DefaultTableModel model = (DefaultTableModel) dataTable.getModel();
        if ("inventory".equals(mode)) {
            fetchInventory(model);
        } else if ("orderslip".equals(mode)) {
            fetchOrderSlip(model);
        }
    }

    private Vector<Integer> sqlOrderSlipUpdate(int BID) throws SQLException
    {
        Vector<Integer> detailsToPush = new Vector<>();

        DefaultTableModel model = (DefaultTableModel) dataTable.getModel();
        int selectedRow = dataTable.getSelectedRow();
        if (selectedRow < 0) throw new SQLException("Select an order-slip item first.");
        selectedRow = dataTable.convertRowIndexToModel(selectedRow);
        String itemName = model.getValueAt(selectedRow, model.findColumn("Item Name")).toString();
        int maxQuantity = Integer.parseInt(model.getValueAt(selectedRow, model.findColumn("Quantity")).toString());

        int selectedQuantity = showOrderSlipPrompt(maxQuantity, itemName);

        if (selectedQuantity < 0) return null;
        if (!"orderslip".equals(mode) || orderSlipID != BID) {
            throw new SQLException("The source changed. Select the item again.");
        }
        String query = "UPDATE " + DBStructure.ORDER_SLIPS_TABLE + " SET " + DBStructure.ORDER_SLIPS_BILLED_QUANTITY
                + " = COALESCE(" + DBStructure.ORDER_SLIPS_BILLED_QUANTITY + ",0) + ? WHERE "
                + DBStructure.ORDER_SLIPS_SLIP_ID + " = ? AND " + DBStructure.ORDER_SLIPS_ITEM_ID + " = ? AND COALESCE("
                + DBStructure.ORDER_SLIPS_QUANTITY + ",0) - COALESCE(" + DBStructure.ORDER_SLIPS_BILLED_QUANTITY + ",0) >= ?";
        try (PreparedStatement statement = parent.getTransacTemp().prepareStatement(query)) {
            int itemid = snoToItemIdMap.get(Integer.parseInt(model.getValueAt(selectedRow, model.findColumn("sno")).toString()));
            statement.setInt(1, selectedQuantity);
            statement.setInt(2, BID);
            statement.setInt(3, itemid);
            statement.setInt(4, selectedQuantity);
            if (statement.executeUpdate() != 1) {
                throw new SQLException("The item no longer exists or its remaining quantity changed. Reload the order slip.");
            }
            detailsToPush.add(itemid);
            detailsToPush.add(selectedQuantity);
            fetchOrderSlip((DefaultTableModel) dataTable.getModel());

        }
        return detailsToPush;
    }

    int showOrderSlipPrompt(int maxQuantity, String itemName) {
        String quantity = JOptionPane.showInputDialog(null, "How many " + itemName + "s would you like to include?", "Quantity Selection", JOptionPane.QUESTION_MESSAGE);

        try {
            int selectedQuantity = Integer.parseInt(quantity);
            if (selectedQuantity > 0 && selectedQuantity <= maxQuantity) {
                JOptionPane.showMessageDialog(null, selectedQuantity + " " + itemName + "(s) added to the bill.");
                return selectedQuantity;
            } else {
                JOptionPane.showMessageDialog(null, "Invalid quantity! Please enter a value between 1 and " + maxQuantity, "Error", JOptionPane.ERROR_MESSAGE);
                return -2;
            }
        } catch (NumberFormatException ex) {
            utils.LogUtils.logError(ex);
            JOptionPane.showMessageDialog(null, "Please enter a valid number.", "Error", JOptionPane.ERROR_MESSAGE);
            return -1;
        }
    }
    int showInventoryPrompt(int availableQuantity, String itemName) {
        String quantityText = JOptionPane.showInputDialog(
                this,
                "How many " + itemName + "(s) would you like to include?\n"
                        + "Available quantity: " + availableQuantity,
                "Quantity Selection",
                JOptionPane.QUESTION_MESSAGE
        );

        if (quantityText == null) {
            return -1; // User cancelled.
        }

        try {
            int selectedQuantity = Integer.parseInt(quantityText.trim());

            if (selectedQuantity <= 0) {
                JOptionPane.showMessageDialog(
                        this,
                        "Please enter a quantity greater than 0.",
                        "Invalid quantity",
                        JOptionPane.ERROR_MESSAGE
                );
                return -1;
            }

            if (selectedQuantity > availableQuantity) {
                int remainingStock = availableQuantity - selectedQuantity;

                JOptionPane.showMessageDialog(
                        this,
                        "Warning: This sale will make stock negative.\n"
                                + "Stock after adding this item: " + remainingStock,
                        "Negative Stock Warning",
                        JOptionPane.WARNING_MESSAGE
                );
            }

            return selectedQuantity;

        } catch (NumberFormatException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(
                    this,
                    "Please enter a valid whole number.",
                    "Invalid quantity",
                    JOptionPane.ERROR_MESSAGE
            );
            return -1;
        }
    }
    public String getPanaType() {
        try (Connection con = MyClass.createConnection(); Statement statement = con.createStatement()) {
            try (ResultSet rs = statement.executeQuery("select " + DBStructure.ORDER_SLIPS_SLIP_TYPE + " from " + DBStructure.ORDER_SLIPS_TABLE + " where " + DBStructure.ORDER_SLIPS_SLIP_ID + "=" + orderSlipID);) {
                if (rs.next()) {
                    return utils.TextNormalization.trimNullable(rs.getString(1));
                } else {
                    JOptionPane.showMessageDialog(this, "error occured panatype not found");
                    return null;
                }
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            JOptionPane.showMessageDialog(this, "SQL EXCEPTION OCCURED");
            throw new RuntimeException();

        }

    }

    public SearchResultWindow(int modeID,NewBill parent) {// -INVENTORY_MODE FOR  getting started with inventory
        this.parent=parent;
        init();

        String customerName = "";
        selectionComboBox.setModel(generateSlipListModel(customerName));
        if(modeID!=NewBill.INVENTORY_MODE){
            this.orderSlipID = modeID;
//        slipIDComboBox.setText("order slip id: " + ID);
            cutomerName.setText(getCutomerName());
            panaTypeLabel.setText(getPanaType());
        }

        String[] columnNames = {"sno", "design id", "Item Name", "Quantity", "Plating", "Raw Material Cost", "Other Details"};//jtable content
        DefaultTableModel model = new DefaultTableModel(columnNames, 1) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        dataTable.setModel(model);
        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(model);
        sorter.setSortKeys(List.of(new RowSorter.SortKey(DESIGN_ID_INDEX + 1, SortOrder.ASCENDING)));
        dataTable.setRowSorter(sorter);
        dataTable.addMouseListener(new MouseAdapter() {
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && dataTable.getSelectedRow() != -1) {
                    activateSelection();
                }
            }
        });
        loadInventoryCategories();
        categoryComboBox.setVisible(true);
        fetchInventory(model);

        pack();

    }

    private void activateSelection() {

       if(mode.contentEquals("orderslip")) {
           if (!parent.canAddOrderSlipSelection()) return;
           Connection connection = parent.getTransacTemp();
           Savepoint beforeSelection = null;
           NewBill.BillSelectionState previousState = parent.captureSelectionState();
           boolean previousSearchFlag = searchFlag;
           try {
               // A failed savepoint must stop the selection before any reservation is written.
               beforeSelection = connection.setSavepoint();
               parent.notThroughOrderSlip = false;
               Vector<Integer> details = sqlOrderSlipUpdate(orderSlipID);
               if (details != null) orderSlipItem(details);
           } catch (Exception failure) {
               boolean recovered = true;
               if (beforeSelection != null) {
                   try { connection.rollback(beforeSelection); }
                   catch (SQLException rollbackFailure) {
                       utils.LogUtils.logError(rollbackFailure);
                       failure.addSuppressed(rollbackFailure);
                       recovered = false;
                   }
               }
               try { parent.restoreSelectionState(previousState); }
               catch (RuntimeException restoreFailure) {
                   utils.LogUtils.logError(restoreFailure);
                   failure.addSuppressed(restoreFailure);
                   recovered = false;
               }
               LogUtils.logError(failure);
               if (!recovered) {
                   parent.blockAfterSelectionRecoveryFailure();
                   setEnabled(false);
               } else {
                   try { fetchOrderSlip((DefaultTableModel) dataTable.getModel()); }
                   catch (RuntimeException refreshFailure) {
                       LogUtils.logError(refreshFailure);
                       // A failed refresh must not leave stale source rows actionable.
                       ((DefaultTableModel) dataTable.getModel()).setRowCount(0);
                   }
               }
               JOptionPane.showMessageDialog(this, recovered
                       ? "The item was not added. Earlier bill items have been kept.\n" + failure.getMessage()
                       : "Could not safely recover this selection. Do not submit this bill; go Back and reopen it.\n" + failure.getMessage(),
                       "Order-slip selection failed", JOptionPane.ERROR_MESSAGE);
           } finally {
               parent.notThroughOrderSlip = previousState.notThroughOrderSlip;
               setSearchFlag(previousSearchFlag);
               if (beforeSelection != null) {
                   try { connection.releaseSavepoint(beforeSelection); }
                   catch (SQLException releaseFailure) { LogUtils.logError(releaseFailure); }
               }
           }
       }else if(mode.contentEquals("inventory")) {
           pushInventoryData();
       }
    }

    private void pushInventoryData() {
        int selectedRow = dataTable.getSelectedRow();

        if (selectedRow == -1) {
            JOptionPane.showMessageDialog(
                    this,
                    "Please select an inventory item first.",
                    "No item selected",
                    JOptionPane.WARNING_MESSAGE
            );
            return;
        }

        DefaultTableModel inventoryModel = (DefaultTableModel) dataTable.getModel();
        selectedRow = dataTable.convertRowIndexToModel(selectedRow);
        Object designIdValue = inventoryModel.getValueAt(selectedRow, 1);
        String designId = designIdValue == null ? "" : designIdValue.toString().trim();
        String itemName = String.valueOf(inventoryModel.getValueAt(selectedRow, 2));

        int availableQuantity = Integer.parseInt(
                String.valueOf(inventoryModel.getValueAt(selectedRow, 3))
        );

        Object rawCost = inventoryModel.getValueAt(selectedRow, 5);
        int selectedQuantity = showInventoryPrompt(availableQuantity, itemName);
        if (selectedQuantity <= 0) {
            return; // User cancelled or entered an invalid quantity.
        }

        JTable billTable = parent.getBillTable();
        DefaultTableModel billModel = (DefaultTableModel) billTable.getModel();

        // NewBill keeps its final row blank for entering the next item.
        int billRow = billModel.getRowCount() - 1;

        setSearchFlag(true);
        try {
            billModel.setValueAt(designId, billRow, NewBill.DESIGN_ID_INDEX);
            billModel.setValueAt(itemName, billRow, NewBill.ITEM_NAME_INDEX);
            billModel.setValueAt(rawCost, billRow, NewBill.RAW_INDEX);
            billModel.setValueAt(selectedQuantity, billRow, NewBill.QUANTITY_INDEX);

            billModel.fireTableDataChanged();
        } finally {
            setSearchFlag(false);
            fetchInventory(inventoryModel);
        }
    }

    public DefaultComboBoxModel<String> generateSlipListModel(String customerName) {
        DefaultComboBoxModel<String> comboBoxModel = new DefaultComboBoxModel<>();
        String query = "select " + DBStructure.ORDER_SLIPS_MAIN_SLIP_ID + " from " + DBStructure.ORDER_SLIPS_MAIN_TABLE + " where " + DBStructure.ORDER_SLIPS_MAIN_CUSTOMER_NAME + "=?";
        comboBoxModel.addElement("Inventory");
        try (Connection con = MyClass.createConnection(); PreparedStatement pstmt = con.prepareStatement(query)) {
            pstmt.setString(1, utils.TextNormalization.trimNullable(customerName));
            try (ResultSet rs = pstmt.executeQuery()) {
                while (rs.next()) {
                    System.out.println("data added " + rs.getString(DBStructure.ORDER_SLIPS_MAIN_SLIP_ID));
                    comboBoxModel.addElement(rs.getString(DBStructure.ORDER_SLIPS_MAIN_SLIP_ID));
                }
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            throw new RuntimeException(e);
        }
        return comboBoxModel;
    }

    private void orderSlipItem(Vector<Integer> detailsToPush) throws SQLException {
        if (detailsToPush == null) return;
        if (detailsToPush.size() < 2) {
            throw new SQLException("Invalid order-slip selection details.");
        }

        Connection con = parent.getTransacTemp();
        int itemId = detailsToPush.get(0);
        int quantity = detailsToPush.get(1);

        JTable billTable = parent.getBillTable();
        DefaultTableModel model = (DefaultTableModel) billTable.getModel();

        String query = "SELECT "
                + DBStructure.ORDER_SLIPS_QUANTITY + ", "
                + DBStructure.ORDER_SLIPS_BILLED_QUANTITY + ", "
                + DBStructure.ORDER_SLIPS_SLIP_ID + ", "
                + DBStructure.ORDER_SLIPS_ITEM_NAME + ", "
                + DBStructure.ORDER_SLIPS_DESIGN_ID + ", "
                + DBStructure.ORDER_SLIPS_RAW_MATERIAL_PRICE
                + " FROM " + DBStructure.ORDER_SLIPS_TABLE
                + " WHERE " + DBStructure.ORDER_SLIPS_ITEM_ID + " = ?";
        try (PreparedStatement pstmt = con.prepareStatement(query)) {
            pstmt.setInt(1, itemId);
            ResultSet rs = pstmt.executeQuery();
            int lastrow = billTable.getRowCount() - 1;


            if (rs.next()) {
                setUpdateThroughSlip(true);
                parent.setItemID(itemId);
                setSearchFlag(true);
                model.setValueAt(rs.getString("slip_id") + "." + itemId + "/" + (rs.getInt("quantity") - rs.getInt("billed_quantity")), lastrow, NewBill.ORDER_SLIP_QUANTITY_INDEX);
                model.setValueAt(String.valueOf(quantity), lastrow, NewBill.QUANTITY_INDEX);
                model.setValueAt(utils.TextNormalization.trimNullable(rs.getString("item_name")), lastrow, NewBill.ITEM_NAME_INDEX);
                model.setValueAt(rs.getString("raw_material_price"), lastrow, NewBill.RAW_INDEX);
                model.setValueAt(utils.TextNormalization.trimNullable(rs.getString("design_id")), lastrow, NewBill.DESIGN_ID_INDEX);
                if (UtilityMethods.parseInt(model.getValueAt(lastrow, NewBill.QUANTITY_INDEX)) != quantity) {
                    throw new SQLException("The selected quantity could not be added to the bill.");
                }
                model.fireTableDataChanged();
                setSearchFlag(false);
            } else {
                throw new SQLException("Item not found in order_slips.");
            }
        } finally {
            setSearchFlag(false);
        }

    }

    private void setUpdateThroughSlip(boolean b) {
        parent.updateThroughSlip = b;
    }


    HashMap<Integer, Integer> snoToItemIdMap;

    public void fetchOrderSlip(DefaultTableModel model) {
        model.setRowCount(0);
        String query = "SELECT "
                + DBStructure.ORDER_SLIPS_CUSTOMER_NAME + ", "
                + DBStructure.ORDER_SLIPS_SLIP_ID + ", "
                + DBStructure.ORDER_SLIPS_ITEM_ID + ", "
                + DBStructure.ORDER_SLIPS_SNO + ", "
                + DBStructure.ORDER_SLIPS_DESIGN_ID + ", "
                + DBStructure.ORDER_SLIPS_ITEM_NAME + ", "
                + DBStructure.ORDER_SLIPS_QUANTITY + ", "
                + DBStructure.ORDER_SLIPS_PLATING_GRAMS + ", "
                + DBStructure.ORDER_SLIPS_RAW_MATERIAL_PRICE + ", "
                + DBStructure.ORDER_SLIPS_OTHER_DETAILS + ", "
                + DBStructure.ORDER_SLIPS_BILLED_QUANTITY
                + " FROM " + DBStructure.ORDER_SLIPS_TABLE
                + " WHERE " + DBStructure.ORDER_SLIPS_SLIP_ID + " = ? "
                + " ORDER BY " + DBStructure.ORDER_SLIPS_ITEM_ID;
        try (PreparedStatement pstmt = parent.getTransacTemp().prepareStatement(query)) {
            pstmt.setInt(1, orderSlipID);
            try (ResultSet rs = pstmt.executeQuery()) {
                snoToItemIdMap = new HashMap<>();
                while (rs.next()) {
                    int sno = rs.getInt("sno");
                    int itemId = rs.getInt("item_id");
                    snoToItemIdMap.put(sno, itemId);
                    model.addRow(new Object[]{
                            rs.getString("sno"), utils.TextNormalization.trimNullable(rs.getString("design_id")), utils.TextNormalization.trimNullable(rs.getString("item_name")), (rs.getInt("quantity") - rs.getInt("billed_quantity")), rs.getBigDecimal("plating_grams"), rs.getBigDecimal("raw_material_price"), utils.TextNormalization.stripTrailingNullable(rs.getString("other_details"))});
                }
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            throw new IllegalStateException("Could not refresh the order-slip items.", e);

        }

    }

    public void setComboBoxModel(DefaultComboBoxModel<String> comboBoxModel) {
        selectionComboBox.setModel(comboBoxModel);
    }

    public void setInventorySelected() {
        selectionComboBox.setSelectedIndex(0);
    }
}

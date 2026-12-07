package loginsignup.login.loggedin.ordermanagement.vieworders;

import mainpack.MyClass;
import loginsignup.login.loggedin.ordermanagement.generateorder.OrderSlipPdf;
import loginsignup.login.loggedin.ordermanagement.pushpacket.PushPacket;
import loginsignup.login.loggedin.processingmanagement.send.BrowserPdfPrint;
import org.jdesktop.swingx.prompt.PromptSupport;
import utils.CONSTANTS;
import utils.UtilityMethods;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.*;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.sql.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import static utils.UtilityMethods.*;

public class ViewOrders extends JFrame {
    private static final int DESIGN_ID_INDEX = 0;
    private static final int QUANTITY_INDEX = 2;
    private static final boolean PREVIOUSPRESS = true;
    private static final boolean NEXTPRESS = false;


    public ViewOrders() {
    }

    // direction: 0 = first match, 1 = next, -1 = previous.
    private void loadFilteredSlip(int direction) {
        loadFilteredSlip(direction, getCurrentBillID());
    }

    private void loadFilteredSlip(int direction, int referenceId) {
        boolean customerSelected = customerComboBox.getSelectedIndex() > 0;
        boolean typeSelected = panaTypeComboBox.getSelectedIndex() > 0;
        String query = "SELECT slip_id FROM order_slips WHERE slip_id IS NOT NULL";
        if (direction != 0) query += direction > 0 ? " AND slip_id > ?" : " AND slip_id < ?";
        if (customerSelected) query += " AND customer_name = ?";
        if (typeSelected) query += " AND slip_type = ?";
        query += direction < 0 ? " ORDER BY slip_id DESC LIMIT 1" : " ORDER BY slip_id ASC LIMIT 1";
        Integer selectedId = null;
        try (Connection con = MyClass.createConnection(); PreparedStatement stmt = con.prepareStatement(query)) {
            int parameter = 1;
            if (direction != 0) stmt.setInt(parameter++, referenceId);
            if (customerSelected) stmt.setString(parameter++, utils.TextNormalization.trimToEmpty(customerComboBox.getSelectedItem()));
            if (typeSelected) stmt.setString(parameter, utils.TextNormalization.trimToEmpty(panaTypeComboBox.getSelectedItem()));
            try (ResultSet rs = stmt.executeQuery()) {
                if (rs.next()) selectedId = rs.getInt(1);
            }
        } catch (SQLException ex) {
            utils.LogUtils.logError(ex);
            JOptionPane.showMessageDialog(this, "Could not load order slip: " + ex.getMessage());
            return;
        }
        if (selectedId != null) setCurrentBill(selectedId);
        else if (direction == 0) setCurrentBill(-1);
    }

    int id;

    public int getCurrentBillID() {
        return id;
    }

    private void setCurrentBill(int id) {
        if (id == -1) {
            DefaultTableModel model = (DefaultTableModel) orderSlipTable.getModel();
            dateLabel.setText("");
            billIDLabel.setText("");
            nameLabel.setText("");
            totalPlatingField.setText("");

            this.id = id;
            model.setRowCount(0);
            return;
        }

        ActionListener[] panas = panaTypeComboBox.getActionListeners();
        ActionListener[] customers = customerComboBox.getActionListeners();

        try (Connection con = MyClass.createConnection(); Statement stmt1 = con.createStatement(); Statement stmt2 = con.createStatement()) {
            for (ActionListener pana : panas) {
                panaTypeComboBox.removeActionListener(pana);
            }
            for (ActionListener customer : customers) {
                customerComboBox.removeActionListener(customer);
            }
            // Query to fetch data based on slip_id
            String query = "SELECT design_id, item_name, quantity, plating_grams, raw_material_price, other_details, customer_name, slip_id,slip_type,billed_quantity FROM order_slips WHERE slip_id = " + id;
            DefaultTableModel model = new DefaultTableModel() {
                @Override
                public boolean isCellEditable(int row, int column) {
                    return false;
                }
            };
            model.setColumnIdentifiers(new String[]{"Design ID", "Item Name", "Quantity", "Plating", "Raw Material Cost", "Other Details"});

            int slipId = 1;
            BigDecimal totalPlating = BigDecimal.ZERO;
            int count = 0;
            try (ResultSet rs = stmt1.executeQuery(query)) {
                while (rs.next()) {
                    count++;
                    customerName = utils.TextNormalization.trimNullable(rs.getString("customer_name"));
                    slipId = rs.getInt("slip_id");
                    panaType = utils.TextNormalization.trimNullable(rs.getString("slip_type"));
                    totalPlating = totalPlating.add(BigDecimal.valueOf(Double.parseDouble(rs.getString("plating_grams"))));
                    totalPlatingField.setText("total plating: " + totalPlating.setScale(3, RoundingMode.HALF_UP));
                    model.addRow(new Object[]{utils.TextNormalization.trimNullable(rs.getString("design_id")), utils.TextNormalization.trimNullable(rs.getString("item_name")), rs.getInt("billed_quantity") + "/" + rs.getInt("quantity"), rs.getBigDecimal("plating_grams"), rs.getBigDecimal("raw_material_price"), utils.TextNormalization.stripTrailingNullable(rs.getString("other_details"))});
                }
            }
            if (count == 0) {
                JOptionPane.showMessageDialog(ViewOrders.this, "slip not found error", "error", JOptionPane.ERROR_MESSAGE);
                setCurrentBill(-1);
                throw new RuntimeException();
            }
            orderSlipTable.setModel(model);
            nameLabel.setText(customerName + "-> " + panaType);

            billIDLabel.setText(String.valueOf(slipId));
            this.id = slipId;
            query = "SELECT DATE_FORMAT(created_at, '%d-%m-%y') AS formatted_date, slip_number FROM order_slips_main WHERE slip_id = " + id + ";";
            try (ResultSet rs = stmt2.executeQuery(query);) {
                if (rs.next()) {
                    dateLabel.setText("date: " + rs.getString(1));
                    long number = rs.getLong("slip_number");
                    billIDLabel.setText(rs.wasNull() ? "ID " + slipId : "Slip " + number + " | ID " + slipId);
                }
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            e.printStackTrace();
            JOptionPane.showMessageDialog(this, "Error fetching bill details: " + e.getMessage());
        }
        for (ActionListener pana : panas) {
            panaTypeComboBox.addActionListener(pana);
        }
        for (ActionListener customer : customers) {
            customerComboBox.addActionListener(customer);
        }

    }

    String customerName = "", panaType = "";

    public void init() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        setContentPane(panel);
        pack();
        javax.swing.Timer filterSelectionDelay = new javax.swing.Timer(200, e -> {
            loadFilteredSlip(0);
        });
        filterSelectionDelay.setRepeats(false);
        customerComboBox.addActionListener(e -> filterSelectionDelay.restart());
        panaTypeComboBox.addActionListener(e -> filterSelectionDelay.restart());
        backButton.addActionListener(e -> {
            panaTypeComboBox.getActionListeners();
            setVisible(false);
            MyClass.orderScreen.setVisible(true);
        });

        nextButton.addActionListener(e -> loadFilteredSlip(1));
        prevButton.addActionListener(e -> loadFilteredSlip(-1));
        searchField.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {

                int id;
                try {
                    id = searchField.getText().contentEquals("") ? -1 : Integer.parseInt(searchField.getText().trim());

                } catch (NumberFormatException ex) {
                    utils.LogUtils.logError(ex);
                    JOptionPane.showMessageDialog(ViewOrders.this, "invalid number entered", "error", JOptionPane.ERROR_MESSAGE);
                    searchField.setText("");
                    return;
                }
                if (!IDExists(id)) {
                    JOptionPane.showMessageDialog(ViewOrders.this, "id not found from field", "error", JOptionPane.ERROR_MESSAGE);
                    searchField.setText("");

                    return;
                }
                setCurrentBill(id);
            }

            private boolean IDExists(int id) {
                try (Connection con = MyClass.createConnection(); Statement stmt = con.createStatement()) {
                    String query = "select slip_id from order_slips where slip_id=" + id + ";";
                    try (ResultSet rs = stmt.executeQuery(query);) {
                        if (rs.next())
                            return true;
                        else return false;
                    }
                } catch (SQLException e) {
                    utils.LogUtils.logError(e);
                    throw new RuntimeException(e);
                }
            }
        });
        printButton.addActionListener(event -> {
            if (getCurrentBillID() <= 0 || orderSlipTable.getRowCount() == 0) {
                JOptionPane.showMessageDialog(this, "Select an order slip with items before printing.");
                return;
            }
            java.nio.file.Path pdf;
            printButton.setEnabled(false);
            try {
                // Keep this flow sequential: save the PDF, close the read connection, then open the browser.
                try (Connection connection = MyClass.createConnection()) {
                    pdf = OrderSlipPdf.saveView(connection, getCurrentBillID(), MyClass.login.getDatabase(),
                            java.nio.file.Paths.get("data"), orderSlipTable.getModel());
                }
            } catch (Exception exportError) {
                utils.LogUtils.logError(exportError);
                printButton.setEnabled(true);
                JOptionPane.showMessageDialog(this, "Could not save the order-slip PDF:\n" + exportError.getMessage(),
                        "PDF not saved", JOptionPane.ERROR_MESSAGE);
                return;
            }
            try {
                BrowserPdfPrint.openPrintDialog(pdf);
            } catch (InterruptedException interrupted) {
                utils.LogUtils.logError(interrupted);
                Thread.currentThread().interrupt();
                JOptionPane.showMessageDialog(this, "PDF saved. Open it and press Ctrl+P.\n" + pdf,
                        "Printing interrupted", JOptionPane.WARNING_MESSAGE);
            } catch (java.io.IOException printError) {
                utils.LogUtils.logError(printError);
                JOptionPane.showMessageDialog(this, "PDF saved.\n" + printError.getMessage() + "\nPDF: " + pdf,
                        "Open PDF for printing", JOptionPane.WARNING_MESSAGE);
            } finally {
                printButton.setEnabled(true);
            }
        });
        sendToProcessButton.addActionListener(event -> openSendToProcessDialog());
        deleteButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                if (getCurrentBillID() <= 0 || orderSlipTable.getRowCount() == 0) return;
                int deleteAction = JOptionPane.showConfirmDialog(ViewOrders.this, "Are you sure you want to delete order slip " + id, "confirm delete action", JOptionPane.OK_CANCEL_OPTION);
                if (deleteAction == JOptionPane.CANCEL_OPTION) {
                    return;
                }
                if (deleteAction == JOptionPane.OK_OPTION) {
                    Connection con = null;
                    PreparedStatement prevNextStatement = null;
                    PreparedStatement orderSlipMainDeleteStatement = null;
                    PreparedStatement inventoryUpdateStatement = null;

                    boolean nextOrPrev;
                    try {
                        con = MyClass.createConnection();
                        con.setAutoCommit(false);
                        boolean customerSelected = customerComboBox.getSelectedIndex() != 0;
                        boolean typeSelected = panaTypeComboBox.getSelectedIndex() != 0;
                        String prevNextQuery = "select min(slip_id) from order_slips"
                                + (customerSelected ? " where customer_name = ?" : "")
                                + (typeSelected ? (customerSelected ? " and" : " where") + " slip_type = ?" : "");
                        prevNextStatement = con.prepareStatement(prevNextQuery);
                        int parameter = 1;
                        if (customerSelected) {
                            prevNextStatement.setString(parameter++, utils.TextNormalization.trimToEmpty(customerComboBox.getSelectedItem()));
                        }
                        if (typeSelected) {
                            prevNextStatement.setString(parameter, utils.TextNormalization.trimToEmpty(panaTypeComboBox.getSelectedItem()));
                        }
                        ResultSet rs = prevNextStatement.executeQuery();
                        int idd = ViewOrders.this.id;
//                        if (rs.next()) {
//                            if (rs.getString(1).contentEquals("" + idd)) {
//                                System.out.println(rs.getString(1) + "       " + idd);
//                                nextButton.doClick();
//                                nextOrPrev = PREVIOUSPRESS;// if error occurs, previous will be pressed to get back to current billid
//                            } else {
//                                prevButton.doClick();
//                                nextOrPrev = NEXTPRESS;// if error occurs, next will be pressed to get back to current billid
//                                System.out.println(rs.getString(1) + "       " + idd);
//                            }
//                        }
                        String orderSlipMainDeleteString = "delete from order_slips_main where slip_id = ?";
                        orderSlipMainDeleteStatement = con.prepareStatement(orderSlipMainDeleteString);
                        orderSlipMainDeleteStatement.setInt(1, idd);
                        if (orderSlipMainDeleteStatement.executeUpdate() != 1) {
                            con.rollback();
                            setCurrentBill(-1);
                            JOptionPane.showMessageDialog(ViewOrders.this, "This order slip no longer exists. No stock was restored.");
                            return;
                        }
                        DefaultTableModel model = (DefaultTableModel) orderSlipTable.getModel();
                        String inventoryUpdateQuery = "update inventory set totalquantity=totalquantity+? where designid = ? ";
                        inventoryUpdateStatement = con.prepareStatement(inventoryUpdateQuery);
                        for (int i = 0; i < orderSlipTable.getRowCount(); i++) {
                            Object designID = model.getValueAt(i, DESIGN_ID_INDEX);
                            if (designID != null && !designID.toString().isEmpty()) {

                                String designIDValue = designID.toString();
                                Object quantityObject = model.getValueAt(i, QUANTITY_INDEX);
                                String quantityString = quantityObject != null ? quantityObject.toString() : "0/0";
                                int separator = quantityString.indexOf('/');
                                int quantity = Integer.parseInt(quantityString.substring(separator + 1))
                                        - Integer.parseInt(quantityString.substring(0, separator));
                                inventoryUpdateStatement.setInt(1, quantity);
                                inventoryUpdateStatement.setString(2, utils.TextNormalization.trimNullable(designIDValue));
                                inventoryUpdateStatement.addBatch();
                                System.out.println(designIDValue + " quantity is updated by increasing by " + quantity);
                            }
                        }
                        inventoryUpdateStatement.executeBatch();
                        con.commit();
                        System.out.println("id ->" + idd + "deleted");
                    } catch (SQLException ex) {
                        utils.LogUtils.logError(ex);
                        try {
                            if (con != null) con.rollback();
                            System.out.println("rollbacked");
                            ex.printStackTrace();
                            return;
                        } catch (SQLException exc) {
                            utils.LogUtils.logError(exc);
                            JOptionPane.showMessageDialog(ViewOrders.this, "rollback error occured");
                            exc.printStackTrace();
                            return;
                        }
                    } finally {

                        try {
                            if (prevNextStatement != null) prevNextStatement.close();
                            if (orderSlipMainDeleteStatement != null) orderSlipMainDeleteStatement.close();
                            if (inventoryUpdateStatement != null) inventoryUpdateStatement.close();
                            if (con != null) con.close();

                        } catch (SQLException ex) {
                            utils.LogUtils.logError(ex);
                            JOptionPane.showMessageDialog(ViewOrders.this, "logs are saved in logs file contact the technical support");
                            ex.printStackTrace();
                            UtilityMethods.storeLogs(ex);
                        }
                    }
                    int deletedId = getCurrentBillID();
                    setCurrentBill(-1);
                    loadFilteredSlip(1, deletedId);
                }
            }


        });

        String[] columnNames = {"design id", "Item Name", "Quantity", "Plating", "Raw Material Cost", "Other Details"};//jtable content
        ActionListener[] panas = panaTypeComboBox.getActionListeners();
        ActionListener[] customers = customerComboBox.getActionListeners();
        for (ActionListener pana : panas) panaTypeComboBox.removeActionListener(pana);
        for (ActionListener customer : customers) customerComboBox.removeActionListener(customer);
        panaTypeComboBox.removeAllItems();
        customerComboBox.removeAllItems();
        PromptSupport.setPrompt("Go to id", searchField);
        customerComboBox.addItem("Select Customer");
        panaTypeComboBox.addItem("All Slips");
        System.out.println();
        try (Connection con = MyClass.createConnection();
             Statement stmt1 = con.createStatement();
             Statement stmt2 = con.createStatement()) {

            try (ResultSet rs1 = stmt1.executeQuery("select type_name from ordertype;");) {
                while (rs1.next()) {
                    panaTypeComboBox.addItem(utils.TextNormalization.trimNullable(rs1.getString("type_name")));
                }
            }
            try (ResultSet rs2 = stmt2.executeQuery("select customer_name from customers;");) {
                while (rs2.next()) {
                    customerComboBox.addItem(utils.TextNormalization.trimNullable(rs2.getString("customer_name")));
                }
            }


        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            e.printStackTrace();
        }
        for (ActionListener pana : panas) panaTypeComboBox.addActionListener(pana);
        for (ActionListener customer : customers) customerComboBox.addActionListener(customer);


        DefaultTableModel model = new DefaultTableModel(columnNames, 1);
        orderSlipTable.setModel(model);
        billIDLabel.setText("Bill ID: ");
        String query = "SELECT MIN(slip_id) FROM order_slips ";
        if (!(customerComboBox.getSelectedIndex() == 0)) {
            query += "WHERE customer_name = \"" + customerComboBox.getSelectedItem().toString() + "\" ";
            if (!(panaTypeComboBox.getSelectedIndex() == 0)) {
                query += "AND slip_type = \"" + Objects.requireNonNull(panaTypeComboBox.getSelectedItem()) + "\";";
            } else {
                query += ";";
            }
        } else if (!(panaTypeComboBox.getSelectedIndex() == 0)) {
            query += "WHERE slip_type =\"" + Objects.requireNonNull(panaTypeComboBox.getSelectedItem()) + "\";";
        } else query += ";";
        try (Connection con = MyClass.createConnection(); Statement stmt = con.createStatement()) {
            try (ResultSet rs = stmt.executeQuery(query);) {
                if (rs.next()) {
                    if (rs.getObject(1) != null)
                        id = rs.getInt(1);
                    else setCurrentBill(-1);
                } else {
                    throw new RuntimeException();
                }
            }

        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            e.printStackTrace();
        }

        setCurrentBill(id);
        totalPlatingField.setEditable(false);
        pack();
    }

    /**
     * Lets the operator choose quantities and remarks for the currently viewed order slip.
     * The chosen rows are appended to the local Send state only; no database row is written here.
     */
    private void openSendToProcessDialog() {
        if (getCurrentBillID() <= 0 || orderSlipTable.getRowCount() == 0) {
            JOptionPane.showMessageDialog(this, "Select an order slip with items first.",
                    "Order slip required", JOptionPane.WARNING_MESSAGE);
            return;
        }

        JDialog dialog = new JDialog(this, "Send to Process", true);
        DefaultTableModel model = new DefaultTableModel(
                new String[]{"SNo", "Item name", "Available quantity", "Send quantity", "Remark"}, 0
        ) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        JTable table = new JTable(model);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoCreateRowSorter(true);
        JComboBox<String> packetRemarkComboBox = new JComboBox<>();
        packetRemarkComboBox.setEditable(true);
        packetRemarkComboBox.addItem("");
        JLabel status = new JLabel("Loading order-slip items and saved remarks...");
        JButton close = new JButton("Close");
        close.addActionListener(event -> dialog.dispose());
        JButton addToSend = new JButton("Add to Send");

        JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT));
        bottom.add(status);
        bottom.add(addToSend);
        bottom.add(close);
        JPanel packetRemarkPanel = new JPanel(new BorderLayout(8, 0));
        packetRemarkPanel.add(new JLabel("Packet remark:"), BorderLayout.WEST);
        packetRemarkPanel.add(packetRemarkComboBox, BorderLayout.CENTER);
        dialog.setLayout(new BorderLayout(8, 8));
        dialog.add(packetRemarkPanel, BorderLayout.NORTH);
        dialog.add(new JScrollPane(table), BorderLayout.CENTER);
        dialog.add(bottom, BorderLayout.SOUTH);
        dialog.setSize(760, 380);
        dialog.setLocationRelativeTo(this);

        List<ProcessItem> items = new ArrayList<>();
        List<String> remarks = new ArrayList<>();
        addToSend.addActionListener(event -> {
            try {
                List<PushPacket.Item> selectedItems = new ArrayList<>();
                for (int row = 0; row < model.getRowCount(); row++) {
                    int quantity = integerValue(model.getValueAt(row, 3), 0);
                    if (quantity == 0) continue;
                    ProcessItem item = items.get(row);
                    if (quantity < 0 || quantity > item.availableQuantity()) {
                        throw new IllegalArgumentException(item.itemName() + " must be between 1 and "
                                + item.availableQuantity() + ".");
                    }
                    selectedItems.add(new PushPacket.Item(item.orderSlipItemId(), item.designId(), item.itemName(),
                            quantity, utils.TextNormalization.stripTrailingToEmpty(model.getValueAt(row, 4))));
                }
                if (selectedItems.isEmpty()) {
                    JOptionPane.showMessageDialog(dialog, "Double-click at least one item and choose its send quantity.",
                            "No items selected", JOptionPane.WARNING_MESSAGE);
                    return;
                }
                if (MyClass.login == null) throw new IllegalArgumentException("Log in before adding a packet to Send.");
                PushPacket packet = PushPacket.create(getCurrentBillID(), customerName,
                        utils.TextNormalization.stripTrailingToEmpty(packetRemarkComboBox.getEditor().getItem()), selectedItems);
                java.nio.file.Path saved = PushPacket.appendToSendState(MyClass.login.getDatabase(), packet);
                JOptionPane.showMessageDialog(dialog, "Packet added to the local Send state.\n" + saved,
                        "Added to Send", JOptionPane.INFORMATION_MESSAGE);
                dialog.dispose();
            } catch (Exception exception) {
                utils.LogUtils.logError(exception);
                JOptionPane.showMessageDialog(dialog, "Could not add this packet to Send:\n" + exception.getMessage(),
                        "Send state not updated", JOptionPane.ERROR_MESSAGE);
            }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() != 2 || !SwingUtilities.isLeftMouseButton(event)) return;
                int viewRow = table.rowAtPoint(event.getPoint());
                if (viewRow < 0) return;
                int modelRow = table.convertRowIndexToModel(viewRow);
                if (modelRow >= items.size()) return;
                editProcessSelection(dialog, model, modelRow, items.get(modelRow), remarks);
            }
        });

        new SwingWorker<ProcessDialogData, Void>() {
            @Override
            protected ProcessDialogData doInBackground() throws SQLException {
                List<ProcessItem> loadedItems = new ArrayList<>();
                List<String> loadedRemarks = new ArrayList<>();
                String itemsSql = "SELECT item_id, design_id, item_name, "
                        + "GREATEST(quantity - billed_quantity, 0) AS available_quantity "
                        + "FROM order_slips WHERE slip_id = ? ORDER BY item_id";
                String remarksSql = "SELECT " + utils.DBStructure.QUICKREMARKS_REMARK
                        + " FROM " + utils.DBStructure.QUICKREMARKS_TABLE
                        + " ORDER BY " + utils.DBStructure.QUICKREMARKS_REMARK_ID;
                try (Connection connection = MyClass.createConnection()) {
                    if (connection == null) throw new SQLException("Could not connect to the database.");
                    try (PreparedStatement statement = connection.prepareStatement(itemsSql)) {
                        statement.setInt(1, getCurrentBillID());
                        try (ResultSet result = statement.executeQuery()) {
                            while (result.next()) {
                                loadedItems.add(new ProcessItem(
                                        result.getLong("item_id"),
                                        utils.TextNormalization.trimNullable(result.getString("design_id")),
                                        utils.TextNormalization.trimNullable(result.getString("item_name")),
                                        result.getInt("available_quantity")
                                ));
                            }
                        }
                    }
                    try (PreparedStatement statement = connection.prepareStatement(remarksSql);
                         ResultSet result = statement.executeQuery()) {
                        while (result.next()) {
                            String remark = utils.TextNormalization.stripTrailingNullable(result.getString(1));
                            if (remark != null && !loadedRemarks.contains(remark)) loadedRemarks.add(remark);
                        }
                    }
                }
                return new ProcessDialogData(loadedItems, loadedRemarks);
            }

            @Override
            protected void done() {
                try {
                    ProcessDialogData data = get();
                    items.addAll(data.items());
                    remarks.addAll(data.remarks());
                    Object selectedPacketRemark = packetRemarkComboBox.getEditor().getItem();
                    for (String remark : remarks) packetRemarkComboBox.addItem(remark);
                    packetRemarkComboBox.setSelectedItem(selectedPacketRemark);
                    for (int index = 0; index < items.size(); index++) {
                        ProcessItem item = items.get(index);
                        model.addRow(new Object[]{index + 1, item.itemName(), item.availableQuantity(), "", ""});
                    }
                    status.setText("Double-click an item to choose quantity and remark.");
                } catch (Exception exception) {
                    utils.LogUtils.logError(exception);
                    Throwable cause = exception.getCause() == null ? exception : exception.getCause();
                    status.setText("Could not load order-slip items.");
                    JOptionPane.showMessageDialog(dialog, "Could not load order-slip items: " + cause.getMessage(),
                            "Send to Process", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
        dialog.setVisible(true);
    }

    private void editProcessSelection(JDialog parent, DefaultTableModel model, int row,
                                      ProcessItem item, List<String> presetRemarks) {
        if (item.availableQuantity() <= 0) {
            JOptionPane.showMessageDialog(parent, item.itemName() + " has no quantity remaining to send.",
                    "No quantity available", JOptionPane.WARNING_MESSAGE);
            return;
        }

        int selectedQuantity = integerValue(model.getValueAt(row, 3), item.availableQuantity());
        JComboBox<String> remarkComboBox = new JComboBox<>();
        remarkComboBox.setEditable(true);
        remarkComboBox.addItem("");
        for (String remark : presetRemarks) remarkComboBox.addItem(remark);
        remarkComboBox.setSelectedItem(model.getValueAt(row, 4));

        JSpinner quantity = new JSpinner(new SpinnerNumberModel(
                Math.min(Math.max(selectedQuantity, 1), item.availableQuantity()),
                1, item.availableQuantity(), 1
        ));
        JPanel input = new JPanel(new GridLayout(0, 2, 8, 8));
        input.add(new JLabel("Item:"));
        input.add(new JLabel(item.itemName()));
        input.add(new JLabel("Quantity to send:"));
        input.add(quantity);
        input.add(new JLabel("Remark:"));
        input.add(remarkComboBox);

        if (JOptionPane.showConfirmDialog(parent, input, "Send item to process",
                JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE) != JOptionPane.OK_OPTION) return;

        String remark = utils.TextNormalization.stripTrailingToEmpty(remarkComboBox.getEditor().getItem());
        if (remark.codePointCount(0, remark.length()) > 1000) {
            JOptionPane.showMessageDialog(parent, "Remark must be at most 1000 characters.",
                    "Invalid remark", JOptionPane.WARNING_MESSAGE);
            return;
        }
        model.setValueAt(quantity.getValue(), row, 3);
        model.setValueAt(remark, row, 4);
    }

    private static int integerValue(Object value, int fallback) {
        if (value instanceof Number number) return number.intValue();
        try {
            String text = value == null ? "" : value.toString().trim();
            return text.isEmpty() ? fallback : Integer.parseInt(text);
        } catch (NumberFormatException ignored) {
            return fallback;
        }
    }

    private record ProcessItem(long orderSlipItemId, String designId, String itemName, int availableQuantity) { }

    private record ProcessDialogData(List<ProcessItem> items, List<String> remarks) { }

    private JButton backButton;
    private JTable orderSlipTable;
    private JButton nextButton;
    private JButton prevButton;
    private JComboBox customerComboBox;
    private JComboBox panaTypeComboBox;
    private JPanel panel;
    private JLabel billIDLabel;
    private JLabel nameLabel;
    private JTextField searchField;
    private JTextField totalPlatingField;
    private JButton printButton;
    private JButton deleteButton;
    private JButton sendToProcessButton;
    private JLabel dateLabel;
}

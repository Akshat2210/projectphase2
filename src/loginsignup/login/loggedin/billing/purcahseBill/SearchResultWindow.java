package loginsignup.login.loggedin.billing.purcahseBill;

import mainpack.MyClass;
import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.event.*;
import java.sql.*;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import static utils.DBStructure.*;

public class SearchResultWindow extends JFrame {
    private JPanel panel1;
    private JButton backButton;
    private JButton button2;
    private JTable dataTable;
    private JLabel cutomerName;
    private JLabel panaTypeLabel;
    private JComboBox<String> selectionComboBox;
    private JComboBox<String> categoryComboBox;
    private final PurchaseBill purchaseBill;
    private Map<String, Integer> pendingPurchases = Collections.emptyMap();

    public SearchResultWindow(PurchaseBill purchaseBill) {

        this.purchaseBill = purchaseBill;
    }

    public void init() {
        setContentPane(panel1);
        setTitle(MyClass.TITLE + ": PURCHASE INVENTORY");
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        selectionComboBox.setModel(new DefaultComboBoxModel<>(new String[]{"Inventory"}));
        panaTypeLabel.setText("Purchase items");
        button2.setText("Add item");
        DefaultTableModel model = new DefaultTableModel(
                new String[]{"design id", "Item Name", "Quantity", "Purchase Price", "Sell Price"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) { return false; }
        };
        dataTable.setModel(model);
        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(model);
        sorter.setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.ASCENDING)));
        dataTable.setRowSorter(sorter);
        dataTable.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        backButton.addActionListener(e -> closeSearch());
        button2.addActionListener(e -> activateSelection());
        javax.swing.Timer selectionDelay = new javax.swing.Timer(200, e -> refreshResults());
        selectionDelay.setRepeats(false);
        selectionComboBox.addActionListener(e -> selectionDelay.restart());
        categoryComboBox.addActionListener(e -> refreshResults());
        loadInventoryCategories();
        dataTable.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(e)) activateSelection();
            }
        });
        dataTable.getInputMap(JComponent.WHEN_ANCESTOR_OF_FOCUSED_COMPONENT)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "addInventoryItem");
        dataTable.getActionMap().put("addInventoryItem", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) { activateSelection(); }
        });
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowClosing(WindowEvent e) { closeSearch(); }
        });
        refreshResults();
        pack();
    }

    public void setCustomerName(String name) { cutomerName.setText(name); }

    public void refreshResults() {
        updateDisplayedInventory(pendingPurchases);
    }

    /**
     * Shows the current database stock plus quantities entered on the unsaved
     * purchase bill, so the search window remains consistent while editing.
     */
    public void updateDisplayedInventory(Map<String, Integer> pendingPurchases) {
        this.pendingPurchases = new java.util.HashMap<>(pendingPurchases);
        DefaultTableModel model = (DefaultTableModel) dataTable.getModel();
        model.setRowCount(0);
        String category = selectedCategory();
        String query = "SELECT i." + INVENTORY_DESIGN_ID + ", i." + INVENTORY_ITEM_NAME + ", i."
                + INVENTORY_TOTAL_QUANTITY + ", i." + INVENTORY_BUY_PRICE + ", i." + INVENTORY_SELL_PRICE
                + " FROM " + INVENTORY_TABLE + " i"
                + (category == null ? "" : " INNER JOIN " + INVENTORY_CATEGORY_TABLE
                + " ic ON ic." + INVENTORY_CATEGORY_DESIGN_ID + "=i." + INVENTORY_DESIGN_ID
                + " WHERE ic." + INVENTORY_CATEGORY_NAME + "=?")
                + " ORDER BY i." + INVENTORY_DESIGN_ID;
        try (Connection connection = MyClass.createConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            if (category != null) statement.setString(1, category);
            try (ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                String designId = utils.TextNormalization.trimNullable(rows.getString(INVENTORY_DESIGN_ID));
                designId = designId == null ? "" : designId.trim();
                int displayedQuantity = rows.getInt(INVENTORY_TOTAL_QUANTITY)
                        + this.pendingPurchases.getOrDefault(designId, 0);
                model.addRow(new Object[]{designId, utils.TextNormalization.trimNullable(rows.getString(INVENTORY_ITEM_NAME)),
                        displayedQuantity, rows.getBigDecimal(INVENTORY_BUY_PRICE),
                        rows.getBigDecimal(INVENTORY_SELL_PRICE)});
            }
            }
            dataTable.revalidate();
            dataTable.repaint();
        } catch (SQLException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(this, "Could not load inventory: " + exception.getMessage(),
                    "Inventory Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void loadInventoryCategories() {
        Object previous = categoryComboBox.getSelectedItem();
        DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
        model.addElement("All Categories");
        String query = "SELECT DISTINCT " + INVENTORY_CATEGORY_NAME + " FROM "
                + INVENTORY_CATEGORY_TABLE + " ORDER BY " + INVENTORY_CATEGORY_NAME;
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

    private void activateSelection() {
        int row = dataTable.getSelectedRow();
        if (row < 0) {
            JOptionPane.showMessageDialog(this, "Please select an inventory item first.");
            return;
        }
        row = dataTable.convertRowIndexToModel(row);
        DefaultTableModel model = (DefaultTableModel) dataTable.getModel();
        String text = JOptionPane.showInputDialog(this,
                "How many " + model.getValueAt(row, 1) + "(s) would you like to purchase?",
                "Quantity Selection", JOptionPane.QUESTION_MESSAGE);
        if (text == null) return;
        try {
            int quantity = Integer.parseInt(text.trim());
            if (quantity <= 0) throw new NumberFormatException();
            purchaseBill.addInventoryItem(model.getValueAt(row, 0), model.getValueAt(row, 1),
                    model.getValueAt(row, 3), quantity);
        } catch (NumberFormatException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(this, "Enter a whole quantity greater than zero.");
        }
    }

    private void closeSearch() {
        dispose();
        purchaseBill.setExtendedState(JFrame.MAXIMIZED_BOTH);
        purchaseBill.toFront();
    }
}

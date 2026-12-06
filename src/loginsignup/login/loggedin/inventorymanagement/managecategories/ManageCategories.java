package loginsignup.login.loggedin.inventorymanagement.managecategories;

import loginsignup.login.loggedin.inventorymanagement.InventoryScreen;
import mainpack.MyClass;
import utils.DBStructure;
import utils.LogUtils;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;

/** Assigns inventory designs to categories without changing inventory quantities or pricing. */
public final class ManageCategories extends JFrame {
    private static final String SELECT_CATEGORY = "Select category";

    private final InventoryScreen parent;
    private JPanel panel;
    private JButton backButton;
    private JComboBox<String> categoryComboBox;
    private JTextField newCategoryField;
    private JButton useNewCategoryButton;
    private JButton saveButton;
    private JButton deleteCategoryButton;
    private JTable inventoryTable;
    private JLabel statusLabel;
    private JButton toggleDisplayedCategoryButton;
    private DefaultTableModel tableModel;
    private TableRowSorter<DefaultTableModel> tableSorter;
    private boolean loadingCategories;
    private DisplayMode displayMode = DisplayMode.ALL;

    private enum DisplayMode { ALL, INCLUDED, NOT_INCLUDED }

    public ManageCategories(InventoryScreen parent) {
        this.parent = parent;
    }

    public void init() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setTitle("Manage Inventory Categories");
        setContentPane(panel);
        tableModel = new DefaultTableModel(new String[]{"Included", "Design ID", "Item Name", "Available Quantity"}, 0) {
            @Override public boolean isCellEditable(int row, int column) { return column == 0; }
            @Override public Class<?> getColumnClass(int column) { return column == 0 ? Boolean.class : String.class; }
        };
        inventoryTable.setModel(tableModel);
        tableSorter = new TableRowSorter<>(tableModel);
        inventoryTable.setRowSorter(tableSorter);
        categoryComboBox.addActionListener(e -> {
            if (!loadingCategories) loadSelectedCategory();
        });
        useNewCategoryButton.addActionListener(e -> selectNewCategory());
        saveButton.addActionListener(e -> saveCategoryMembership());
        deleteCategoryButton.addActionListener(e -> deleteSelectedCategory());
        toggleDisplayedCategoryButton.addActionListener(e -> toggle());
        backButton.addActionListener(e -> {
            parent.setVisible(true);
            dispose();
        });
        loadCategories(null);
        pack();
        setExtendedState(JFrame.MAXIMIZED_BOTH);
    }

    private void loadCategories(String preferredCategory) {
        loadingCategories = true;
        try {
            DefaultComboBoxModel<String> model = new DefaultComboBoxModel<>();
            model.addElement(SELECT_CATEGORY);
            String query = "SELECT DISTINCT " + DBStructure.INVENTORY_CATEGORY_NAME + " FROM "
                    + DBStructure.INVENTORY_CATEGORY_TABLE + " ORDER BY " + DBStructure.INVENTORY_CATEGORY_NAME;
            try (Connection connection = MyClass.createConnection();
                 PreparedStatement statement = connection.prepareStatement(query);
                 ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    String category = utils.TextNormalization.trimToEmpty(rows.getString(1));
                    if (!category.isEmpty()) model.addElement(category);
                }
            }
            categoryComboBox.setModel(model);
            categoryComboBox.setSelectedItem(preferredCategory == null ? SELECT_CATEGORY : preferredCategory);
        } catch (SQLException error) {
            LogUtils.logError(error);
            statusLabel.setText("Could not load categories.");
            JOptionPane.showMessageDialog(this, "Could not load inventory categories: " + error.getMessage(),
                    "Category Error", JOptionPane.ERROR_MESSAGE);
        } finally {
            loadingCategories = false;
        }
        loadSelectedCategory();
    }

    private void selectNewCategory() {
        String category = utils.TextNormalization.trimToEmpty(newCategoryField.getText());
        if (category.isEmpty()) {
            JOptionPane.showMessageDialog(this, "Enter a category name first.", "Category", JOptionPane.WARNING_MESSAGE);
            return;
        }
        loadingCategories = true;
        try {
            DefaultComboBoxModel<String> model = (DefaultComboBoxModel<String>) categoryComboBox.getModel();
            for (int index = 0; index < model.getSize(); index++) {
                if (category.equalsIgnoreCase(model.getElementAt(index))) {
                    category = model.getElementAt(index);
                    break;
                }
            }
            boolean exists = false;
            for (int index = 0; index < model.getSize(); index++) {
                if (category.equals(model.getElementAt(index))) { exists = true; break; }
            }
            if (!exists) model.addElement(category);
            categoryComboBox.setSelectedItem(category);
            newCategoryField.setText("");
        } finally {
            loadingCategories = false;
        }
        loadSelectedCategory();
    }

    private String selectedCategory() {
        Object value = categoryComboBox.getSelectedItem();
        String category = utils.TextNormalization.trimToEmpty(value == null ? "" : value.toString());
        return category.isEmpty() || SELECT_CATEGORY.equals(category) ? null : category;
    }

    private void loadSelectedCategory() {
        String category = selectedCategory();
        tableModel.setRowCount(0);
        saveButton.setEnabled(category != null);
        deleteCategoryButton.setEnabled(category != null);
        toggleDisplayedCategoryButton.setEnabled(category != null);
        displayMode = DisplayMode.ALL;
        applyDisplayMode();
        if (category == null) {
            statusLabel.setText("Select a category, or enter a new category name.");
            return;
        }
        String query = "SELECT i." + DBStructure.INVENTORY_DESIGN_ID + ", i." + DBStructure.INVENTORY_ITEM_NAME
                + ", i." + DBStructure.INVENTORY_TOTAL_QUANTITY + ", ic." + DBStructure.INVENTORY_CATEGORY_DESIGN_ID
                + " FROM " + DBStructure.INVENTORY_TABLE + " i LEFT JOIN " + DBStructure.INVENTORY_CATEGORY_TABLE
                + " ic ON ic." + DBStructure.INVENTORY_CATEGORY_DESIGN_ID + "=i." + DBStructure.INVENTORY_DESIGN_ID
                + " AND ic." + DBStructure.INVENTORY_CATEGORY_NAME + "=? ORDER BY i." + DBStructure.INVENTORY_DESIGN_ID;
        try (Connection connection = MyClass.createConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, category);
            try (ResultSet rows = statement.executeQuery()) {
                while (rows.next()) {
                    tableModel.addRow(new Object[]{rows.getString(4) != null,
                            utils.TextNormalization.trimNullable(rows.getString(1)),
                            utils.TextNormalization.trimNullable(rows.getString(2)), rows.getInt(3)});
                }
            }
            statusLabel.setText("Tick designs to include them in \"" + category + "\", then save.");
        } catch (SQLException error) {
            LogUtils.logError(error);
            statusLabel.setText("Could not load inventory for this category.");
            JOptionPane.showMessageDialog(this, "Could not load category designs: " + error.getMessage(),
                    "Category Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Cycles the displayed designs: all, designs in the category, then designs outside it. */
    private void toggle() {
        if (selectedCategory() == null) return;
        displayMode = switch (displayMode) {
            case ALL -> DisplayMode.INCLUDED;
            case INCLUDED -> DisplayMode.NOT_INCLUDED;
            case NOT_INCLUDED -> DisplayMode.ALL;
        };
        applyDisplayMode();
    }

    private void applyDisplayMode() {
        if (tableSorter == null) return;
        switch (displayMode) {
            case ALL -> {
                tableSorter.setRowFilter(null);
                toggleDisplayedCategoryButton.setText("Showing: all designs");
            }
            case INCLUDED -> {
                tableSorter.setRowFilter(new RowFilter<DefaultTableModel, Integer>() {
                    @Override public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
                        return Boolean.TRUE.equals(entry.getValue(0));
                    }
                });
                toggleDisplayedCategoryButton.setText("Showing: in category");
            }
            case NOT_INCLUDED -> {
                tableSorter.setRowFilter(new RowFilter<DefaultTableModel, Integer>() {
                    @Override public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
                        return !Boolean.TRUE.equals(entry.getValue(0));
                    }
                });
                toggleDisplayedCategoryButton.setText("Showing: not in category");
            }
        }
    }

    private void saveCategoryMembership() {
        String category = selectedCategory();
        if (category == null) return;
        String insert = "INSERT INTO " + DBStructure.INVENTORY_CATEGORY_TABLE + " ("
                + DBStructure.INVENTORY_CATEGORY_DESIGN_ID + "," + DBStructure.INVENTORY_CATEGORY_NAME
                + ") VALUES (?,?) ON DUPLICATE KEY UPDATE " + DBStructure.INVENTORY_CATEGORY_NAME
                + "=VALUES(" + DBStructure.INVENTORY_CATEGORY_NAME + ")";
        String delete = "DELETE FROM " + DBStructure.INVENTORY_CATEGORY_TABLE + " WHERE "
                + DBStructure.INVENTORY_CATEGORY_DESIGN_ID + "=? AND " + DBStructure.INVENTORY_CATEGORY_NAME + "=?";
        try (Connection connection = MyClass.createConnection();
             PreparedStatement insertStatement = connection.prepareStatement(insert);
             PreparedStatement deleteStatement = connection.prepareStatement(delete)) {
            connection.setAutoCommit(false);
            try {
                for (int row = 0; row < tableModel.getRowCount(); row++) {
                    String designId = utils.TextNormalization.trimToEmpty(String.valueOf(tableModel.getValueAt(row, 1)));
                    if (Boolean.TRUE.equals(tableModel.getValueAt(row, 0))) {
                        insertStatement.setString(1, designId);
                        insertStatement.setString(2, category);
                        insertStatement.addBatch();
                    } else {
                        deleteStatement.setString(1, designId);
                        deleteStatement.setString(2, category);
                        deleteStatement.addBatch();
                    }
                }
                insertStatement.executeBatch();
                deleteStatement.executeBatch();
                connection.commit();
            } catch (SQLException failure) {
                try { connection.rollback(); }
                catch (SQLException rollbackFailure) { failure.addSuppressed(rollbackFailure); }
                throw failure;
            }
            loadCategories(category);
            statusLabel.setText("Saved category \"" + category + "\".");
        } catch (SQLException error) {
            LogUtils.logError(error);
            JOptionPane.showMessageDialog(this, "Could not save category membership: " + error.getMessage(),
                    "Category Error", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Deletes the category mapping only; inventory designs, quantities, and prices are untouched. */
    private void deleteSelectedCategory() {
        String category = selectedCategory();
        if (category == null) return;

        int choice = JOptionPane.showConfirmDialog(this,
                "Delete category \"" + category + "\"?\n\n"
                        + "This removes its design assignments only. Inventory items and stock are not deleted.",
                "Delete category", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
        if (choice != JOptionPane.YES_OPTION) return;

        String query = "DELETE FROM " + DBStructure.INVENTORY_CATEGORY_TABLE + " WHERE "
                + DBStructure.INVENTORY_CATEGORY_NAME + "=?";
        try (Connection connection = MyClass.createConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            statement.setString(1, category);
            int deletedAssignments = statement.executeUpdate();
            loadCategories(null);
            statusLabel.setText("Deleted category \"" + category + "\" (" + deletedAssignments
                    + " design assignment(s) removed).");
        } catch (SQLException error) {
            LogUtils.logError(error);
            JOptionPane.showMessageDialog(this, "Could not delete category: " + error.getMessage(),
                    "Category Error", JOptionPane.ERROR_MESSAGE);
        }
    }
}

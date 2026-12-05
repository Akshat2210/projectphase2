package loginsignup.login.loggedin.ordermanagement.generateorder;

import mainpack.MyClass;
import utils.UtilityMethods;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.event.*;
import java.sql.*;
import java.util.*;

import static utils.CONSTANTS.*;
import static utils.DBStructure.*;

public class InventorySelect extends JFrame {
    private static final int COL_DESIGN_ID_INDEX = 0;
    private static final int COL_ITEM_NAME_INDEX = 1;
    private static final int COL_TOTAL_QTY_INDEX = 2;
    private JPanel panel;
    private JButton backButton;
    private JComboBox<String> categoryComboBox;
    private JTable inventoryTable;

    static void main() {
        InventorySelect inventorySelect = new InventorySelect();
        inventorySelect.init(null);
        inventorySelect.setVisible(true);
    }

    public InventorySelect() {

    }

    OrderGenerateForm orderGenerateForm = null;

    public void init(OrderGenerateForm orderGenerateForm) {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        rowDesignIdMap=new HashMap<>();
        this.orderGenerateForm = orderGenerateForm;
        setContentPane(panel);
        inventoryTable.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "selectOrderItem");
        inventoryTable.getActionMap().put("selectOrderItem", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent e) {
                processSelection();
            }
        });
        backButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                dispose();
            }
        });
        Vector<String> data = new Vector<>(List.of(new String[]{"design id", "item name", "total quantity available"}));

        DefaultTableModel model = new DefaultTableModel(data, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        inventoryTable.setModel(model);
        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(model);
        sorter.setSortKeys(List.of(new RowSorter.SortKey(COL_DESIGN_ID_INDEX, SortOrder.ASCENDING)));
        inventoryTable.setRowSorter(sorter);
        categoryComboBox.addActionListener(event -> fetchData(model));
        loadInventoryCategories();
        fetchData(model);
        inventoryTable.addMouseListener(new MouseListener() {
            @Override
            public void mouseClicked(MouseEvent e) {
                if (e.getClickCount() == 2) {
                    processSelection();
                }
            }

            @Override
            public void mousePressed(MouseEvent e) {

            }

            @Override
            public void mouseReleased(MouseEvent e) {

            }

            @Override
            public void mouseEntered(MouseEvent e) {

            }

            @Override
            public void mouseExited(MouseEvent e) {

            }
        });
        pack();
    }

    private void processSelection() {
        int viewRow = inventoryTable.getSelectedRow();
        if (viewRow < 0) {
            JOptionPane.showMessageDialog(InventorySelect.this,
                    "Please select an inventory item first.",
                    "No item selected", JOptionPane.WARNING_MESSAGE);
            return;
        }
        int quantity;
        try {
            quantity = Integer.parseInt(JOptionPane.showInputDialog("enter quantity"));
            if (quantity <= 0) {
                JOptionPane.showMessageDialog(InventorySelect.this, "please enter valid quantity");
                return;
            }
        } catch (NumberFormatException ex) {
            utils.LogUtils.logError(ex);
            JOptionPane.showMessageDialog(InventorySelect.this, "please enter valid quantity");
            return;
        }
        int selectedRow = inventoryTable.convertRowIndexToModel(viewRow);
        String designID = Objects.toString(inventoryTable.getModel().getValueAt(selectedRow, COL_DESIGN_ID_INDEX), "");
        pushDataToGenerator(designID, quantity, orderGenerateForm,true);

    }
    private void processSelection(int quantity){
        int randomRow= UtilityMethods.RANDOM.nextInt(inventoryTable.getRowCount());
        String designID =Objects.toString( inventoryTable.getModel().getValueAt(randomRow, COL_DESIGN_ID_INDEX),"");
        pushDataToGenerator(designID, quantity, orderGenerateForm,false);
    }
    public int getSqlDataToMemory() {

        return WRITE_CODE_HERE;
    }

    public int fetchMemoryToTable() {

        return WRITE_CODE_HERE;
    }

    public int updateTable(int inputQuantity, String designID) {
        System.out.println("input q is  " + inputQuantity);
        DefaultTableModel model = (DefaultTableModel) inventoryTable.getModel();
        Integer rowIndex=rowDesignIdMap.get(designID.toUpperCase());
        if(rowIndex==null)return NOT_FOUND;//TABLE SUCCESFULLY UPDATED(AS NO UPDATION WAS NEEDED... THIS IS A SUCCESS
        String quantityString= Objects.toString(model.getValueAt(rowIndex, COL_TOTAL_QTY_INDEX),"0");
        int quantity = Integer.parseInt(quantityString.trim().isEmpty()?"0":quantityString);
        int updatedQuantity = quantity - inputQuantity;

        model.setValueAt(updatedQuantity, rowIndex, COL_TOTAL_QTY_INDEX);
        return SUCCESS_CODE;
    }

//    public int updateSql(int quantity, String designID) {
//        String inventoryUpdateQuery = "update " + INVENTORY_TABLE + " set " + INVENTORY_TOTAL_QUANTITY + " = " + INVENTORY_TOTAL_QUANTITY + "-? where " + INVENTORY_DESIGN_ID + " = ?";
//        try (PreparedStatement preparedStatement = orderGenerateForm.getOrderSlipConnectionObject().prepareStatement(inventoryUpdateQuery)) {
//            preparedStatement.setInt(1, quantity);
//            preparedStatement.setString(2, utils.TextNormalization.trimNullable(designID));
//            return SUCCESS_CODE;
//
//        } catch (SQLException e) {
//            e.printStackTrace();
//            return SQL_ERROR;
//        } catch (Exception e) {
//            return FAIL_CODE;
//        }
//
//
//    }

    private int pushDataToGenerator(String designID, int quantity, OrderGenerateForm orderGenerateForm,boolean showConfirmDialog) {
        if(showConfirmDialog && isOutOfStock(quantity,designID)){
            int confirm = JOptionPane.showConfirmDialog(InventorySelect.this, "out of stock press yes to continue anyways", "out of stock:", JOptionPane.YES_NO_OPTION);
            if (confirm != JOptionPane.YES_OPTION) {
                return OUT_OF_STOCK_ERROR;
            }
        }
        int lastRow = orderGenerateForm.model.getRowCount() - 1;
        orderGenerateForm.model.setValueAt(quantity, lastRow, OrderGenerateForm.QUANTITY_INDEX);
        orderGenerateForm.model.setValueAt(designID, lastRow, OrderGenerateForm.DESIGN_ID_INDEX);
        orderGenerateForm.fireTableRowChange();
        return SUCCESS_CODE;
    }

    private boolean isOutOfStock(int quantity, String designID) {
        int row=rowDesignIdMap.get(designID.toUpperCase());
        String oldQuantityObject = Objects.toString(inventoryTable.getModel().getValueAt(row, COL_TOTAL_QTY_INDEX), "");
        int oldQuantity= Integer.parseInt(oldQuantityObject.trim().equals("")? "0":oldQuantityObject);
        if(oldQuantity-quantity<0){
            return true;
        }
        return false;
    }


    Map<String, Integer> rowDesignIdMap;
    private void loadInventoryCategories() {
        Object previous = categoryComboBox.getSelectedItem();
        DefaultComboBoxModel<String> categories = new DefaultComboBoxModel<>();
        categories.addElement("All Categories");
        String query = "SELECT DISTINCT " + INVENTORY_CATEGORY_NAME + " FROM "
                + INVENTORY_CATEGORY_TABLE + " ORDER BY " + INVENTORY_CATEGORY_NAME;
        try (Connection connection = MyClass.createConnection();
             PreparedStatement statement = connection.prepareStatement(query);
             ResultSet rows = statement.executeQuery()) {
            while (rows.next()) {
                String category = utils.TextNormalization.trimToEmpty(rows.getString(1));
                if (!category.isEmpty()) categories.addElement(category);
            }
            categoryComboBox.setModel(categories);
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

    public void fetchData(DefaultTableModel model) {
        model.setRowCount(0);
        String category = selectedCategory();
        String query = "SELECT i." + INVENTORY_DESIGN_ID + ", i." + INVENTORY_ITEM_NAME + ", i."
                + INVENTORY_TOTAL_QUANTITY + " FROM " + INVENTORY_TABLE + " i"
                + (category == null ? "" : " INNER JOIN " + INVENTORY_CATEGORY_TABLE
                + " ic ON ic." + INVENTORY_CATEGORY_DESIGN_ID + "=i." + INVENTORY_DESIGN_ID
                + " WHERE ic." + INVENTORY_CATEGORY_NAME + "=?")
                + " ORDER BY i." + INVENTORY_DESIGN_ID;
        try (Connection con = MyClass.createConnection(); PreparedStatement preparedStatement = con.prepareStatement(query)) {
            if (category != null) preparedStatement.setString(1, category);
            try (ResultSet rs = preparedStatement.executeQuery()) {
                rowDesignIdMap.clear();
               int row=0;
                while (rs.next()) {
                    model.addRow(new String[]{utils.TextNormalization.trimNullable(rs.getString(INVENTORY_DESIGN_ID)), utils.TextNormalization.trimNullable(rs.getString(INVENTORY_ITEM_NAME)), rs.getString(INVENTORY_TOTAL_QUANTITY)});
                    rowDesignIdMap.put(utils.TextNormalization.trimNullable(rs.getString(INVENTORY_DESIGN_ID)).toUpperCase(), row++);
                }
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            e.printStackTrace();
//            throw new RuntimeException(e);
        }
    }

    public void pushAnRandomItem() {
        processSelection(new Random().nextInt(1,16));

    }
}

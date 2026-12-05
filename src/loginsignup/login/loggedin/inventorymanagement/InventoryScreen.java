package loginsignup.login.loggedin.inventorymanagement;

import loginsignup.login.loggedin.inventorymanagement.addinventory.AddInventory;
import loginsignup.login.loggedin.inventorymanagement.managecategories.ManageCategories;
import mainpack.MyClass;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import javax.swing.table.TableRowSorter;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;

public class InventoryScreen extends JFrame {
    private JPanel panel;
    private JButton backButton;
    private JTable inventoryTable;
    private JButton addInventoryButton;
    private JButton manageCategoriesButton;
    private final Map<String, Set<String>> inventoryColumnFilters = new HashMap<>();

    public InventoryScreen() {

    }

    public void init() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);

        setContentPane(panel);


        backButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                MyClass.mainScreen.setInventoryManagementButtonEnabled(true);
                MyClass.mainScreen.setVisible(true);
                dispose();

            }
        });
        addInventoryButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                setVisible(false);
                MyClass.addInventory = new AddInventory();
                MyClass.addInventory.init();
                MyClass.addInventory.setVisible(true);
            }
        });
        manageCategoriesButton.addActionListener(e -> {
            ManageCategories manager = new ManageCategories(InventoryScreen.this);
            setVisible(false);
            manager.init();
            manager.setVisible(true);
        });
        DefaultTableModel m = new DefaultTableModel(
                new Object[][]{},
                new String[]{
                        "Design ID",
                        "Total Quantity",
                        "Item Name",
                        "Price",
                        "Opening Stock",
                        "Sell Price",
                        "Supplier Name"
                }
        ) {
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        inventoryTable.setModel(m);
        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(m);
        sorter.setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.ASCENDING)));
        inventoryTable.setRowSorter(sorter);

        try (Connection con = MyClass.createConnection();
             Statement stmt = con.createStatement()) {

            String query = "SELECT DESIGNID, TotalQuantity, itemname, price, openingstock, sellPrice, SupplierName FROM inventory";

            try (ResultSet rs = stmt.executeQuery(query)) {
                while (rs.next()) {

                    String designId = utils.TextNormalization.trimNullable(rs.getString("DESIGNID"));
                    int totalQuantity = rs.getInt("TotalQuantity");
                    String itemName = utils.TextNormalization.trimNullable(rs.getString("itemname"));
                    BigDecimal price = rs.getBigDecimal("price");
                    int openingStock = rs.getInt("openingstock");
                    BigDecimal sellPrice = rs.getBigDecimal("sellPrice");
                    String supplierName = utils.TextNormalization.trimNullable(rs.getString("SupplierName"));

                    m.addRow(new Object[]{
                            designId,
                            totalQuantity,
                            itemName,
                            price,
                            openingStock,
                            sellPrice,
                            supplierName
                    });
                }
            }

        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            e.printStackTrace();
        }

        sorter.sort();
        installInventoryColumnFilters();
        setExtendedState(JFrame.MAXIMIZED_BOTH);
    }

    private void installInventoryColumnFilters() {
        inventoryTable.getTableHeader().setToolTipText("Click a column heading to filter its values.");
        inventoryTable.getTableHeader().addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || event.getClickCount() != 1) return;
                int viewColumn = inventoryTable.getTableHeader().columnAtPoint(event.getPoint());
                if (viewColumn >= 0) showInventoryColumnFilter(inventoryTable.convertColumnIndexToModel(viewColumn));
            }
        });
        applyInventoryColumnFilters();
    }

    private void applyInventoryColumnFilters() {
        DefaultTableModel model = (DefaultTableModel) inventoryTable.getModel();
        inventoryColumnFilters.keySet().removeIf(name -> model.findColumn(name) < 0);
        TableRowSorter<DefaultTableModel> sorter = new TableRowSorter<>(model);
        sorter.setSortKeys(List.of(new RowSorter.SortKey(0, SortOrder.ASCENDING)));
        for (int column = 0; column < model.getColumnCount(); column++) sorter.setSortable(column, false);
        sorter.setRowFilter(new RowFilter<DefaultTableModel, Integer>() {
            @Override public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
                for (Map.Entry<String, Set<String>> filter : inventoryColumnFilters.entrySet()) {
                    int column = model.findColumn(filter.getKey());
                    Object value = entry.getValue(column);
                    if (!filter.getValue().contains(value == null ? null : value.toString())) return false;
                }
                return true;
            }
        });
        inventoryTable.clearSelection();
        inventoryTable.setRowSorter(sorter);
        javax.swing.table.TableCellRenderer delegate = inventoryTable.getTableHeader().getDefaultRenderer();
        for (int viewColumn = 0; viewColumn < inventoryTable.getColumnCount(); viewColumn++) {
            javax.swing.table.TableColumn column = inventoryTable.getColumnModel().getColumn(viewColumn);
            String name = model.getColumnName(column.getModelIndex());
            column.setHeaderRenderer((table, value, selected, focus, row, col) -> {
                String title = name + (inventoryColumnFilters.containsKey(name) ? " [filtered]" : " ▾");
                return delegate.getTableCellRendererComponent(table, title, selected, focus, row, col);
            });
        }
        inventoryTable.getTableHeader().repaint();
    }

    private void showInventoryColumnFilter(int column) {
        DefaultTableModel model = (DefaultTableModel) inventoryTable.getModel();
        String name = model.getColumnName(column);
        Set<String> distinct = new TreeSet<>(java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder()));
        for (int row = 0; row < model.getRowCount(); row++) {
            Object value = model.getValueAt(row, column);
            distinct.add(value == null ? null : value.toString());
        }
        Set<String> checked = new HashSet<>(inventoryColumnFilters.getOrDefault(name, distinct));
        JTextField search = new JTextField(28);
        DefaultListModel<String> choices = new DefaultListModel<>();
        JList<String> list = new JList<>(choices);
        list.setCellRenderer((view, value, index, selected, focus) -> {
            JCheckBox checkbox = new JCheckBox(value == null ? "(NULL)" : value.isEmpty() ? "(empty)" : value,
                    checked.contains(value));
            checkbox.setOpaque(true);
            checkbox.setBackground(selected ? view.getSelectionBackground() : view.getBackground());
            checkbox.setForeground(selected ? view.getSelectionForeground() : view.getForeground());
            checkbox.setFont(view.getFont());
            return checkbox;
        });
        Runnable rebuild = () -> {
            choices.clear();
            String query = search.getText().toLowerCase(java.util.Locale.ROOT);
            for (String value : distinct) {
                String label = value == null ? "(NULL)" : value.isEmpty() ? "(empty)" : value;
                if (label.toLowerCase(java.util.Locale.ROOT).contains(query)) choices.addElement(value);
            }
        };
        Runnable toggle = () -> {
            int index = list.getSelectedIndex();
            if (index < 0) return;
            String value = choices.get(index);
            if (!checked.remove(value)) checked.add(value);
            list.repaint();
        };
        list.addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent event) {
                int index = list.locationToIndex(event.getPoint());
                if (SwingUtilities.isLeftMouseButton(event) && index >= 0
                        && list.getCellBounds(index, index).contains(event.getPoint())) {
                    list.setSelectedIndex(index);
                    toggle.run();
                }
            }
        });
        list.getInputMap().put(KeyStroke.getKeyStroke("SPACE"), "toggleFilterValue");
        list.getActionMap().put("toggleFilterValue", new AbstractAction() {
            @Override public void actionPerformed(ActionEvent event) { toggle.run(); }
        });
        search.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override public void insertUpdate(javax.swing.event.DocumentEvent event) { rebuild.run(); }
            @Override public void removeUpdate(javax.swing.event.DocumentEvent event) { rebuild.run(); }
            @Override public void changedUpdate(javax.swing.event.DocumentEvent event) { rebuild.run(); }
        });
        JButton all = new JButton("Select all");
        all.addActionListener(event -> { checked.addAll(distinct); list.repaint(); });
        JButton none = new JButton("Select none");
        none.addActionListener(event -> { checked.clear(); list.repaint(); });
        JPanel controls = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT));
        controls.add(all);
        controls.add(none);
        JPanel fields = new JPanel(new java.awt.BorderLayout(6, 6));
        JPanel top = new JPanel(new java.awt.BorderLayout(4, 4));
        top.add(new JLabel("Search values; tick the ones to show:"), java.awt.BorderLayout.NORTH);
        top.add(search, java.awt.BorderLayout.CENTER);
        fields.add(top, java.awt.BorderLayout.NORTH);
        JScrollPane scroll = new JScrollPane(list);
        scroll.setPreferredSize(new java.awt.Dimension(390, 300));
        fields.add(scroll, java.awt.BorderLayout.CENTER);
        fields.add(controls, java.awt.BorderLayout.SOUTH);
        rebuild.run();
        Object[] actions = {"Apply", "Clear this filter", "Clear all filters", "Cancel"};
        int answer = JOptionPane.showOptionDialog(this, fields, "Filter: " + name,
                JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, actions, actions[0]);
        if (inventoryTable.getModel() != model) return;
        if (answer == 0) {
            if (checked.containsAll(distinct)) inventoryColumnFilters.remove(name);
            else inventoryColumnFilters.put(name, new HashSet<>(checked));
        } else if (answer == 1) {
            inventoryColumnFilters.remove(name);
        } else if (answer == 2) {
            inventoryColumnFilters.clear();
        } else return;
        applyInventoryColumnFilters();
    }
}

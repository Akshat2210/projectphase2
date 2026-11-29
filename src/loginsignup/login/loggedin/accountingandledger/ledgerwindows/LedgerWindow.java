package loginsignup.login.loggedin.accountingandledger.ledgerwindows;

import loginsignup.login.loggedin.accountingandledger.AALScreen;
import mainpack.MyClass;
import utils.UtilityMethods;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

import static utils.DBStructure.*;

public class LedgerWindow extends JFrame {

    public static final int CUSTOMER_MODE = 65 * 1;
    public static final int ITEM_MODE = 65 * 2;
    public static final int GENERAL_ACCOUNT_MODE = 65 * 3;
    public static final int CASHBOOK_MODE = 65 * 4;
    public static final int JOURNAL_MODE = 65 * 5;
    public static final int TRIAL_BALANCE_MODE = 65 * 6;
    private JButton backButton;
    private JTable ledgerTable;
    private JPanel panel;
    private JLabel nameLabel;
    private JComboBox<String> journalDateFilter;
    private JButton deleteEntryButton;
    private JButton editEntryButton;
    private int ledgerMode;
    private String ledgerAccount;
    private boolean deletionBlocked;
    private final java.util.Map<String, java.util.Set<String>> journalColumnFilters = new java.util.LinkedHashMap<>();
    private static final String ALL_DATES = "All dates";
    private final Timer journalDateDelay = new Timer(200, event -> loadJournalEntries());
    private final AALScreen parentWindow;

    public LedgerWindow(AALScreen aalScreen) {
        parentWindow=aalScreen;
    }

    public void init(String customerName, int mode) {
        ledgerMode = mode;
        ledgerAccount = customerName;
        deleteEntryButton.setEnabled(mode != ITEM_MODE && mode != TRIAL_BALANCE_MODE);
        deleteEntryButton.setVisible(mode != TRIAL_BALANCE_MODE);
        deleteEntryButton.addActionListener(event -> deleteSelectedEntry());
        editEntryButton.setEnabled(mode != ITEM_MODE && mode != TRIAL_BALANCE_MODE);
        editEntryButton.setVisible(mode != TRIAL_BALANCE_MODE);
        editEntryButton.addActionListener(event -> editSelectedEntry());
        setContentPane(panel);
        setTitle("Ledger " + customerName);
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        journalDateFilter.setVisible(mode == JOURNAL_MODE);
        journalDateDelay.setRepeats(false);
        backButton.addActionListener(new ActionListener() {
            @Override
            public void actionPerformed(ActionEvent e) {
                journalDateDelay.stop();
                parentWindow.setVisible(true);
                dispose();

            }
        });
        String[] columnNames = null;
        if (mode == ITEM_MODE)
            columnNames = new String[]{"id", "date", "debit", "credit", "balance"};
        else if (mode == CUSTOMER_MODE) {
            columnNames = new String[]{"id", "date", "debit", "credit", "balance"};

        } else if (mode == GENERAL_ACCOUNT_MODE) {
            columnNames = new String[]{"id", "date", "debit", "credit", "balance"};
        } else if (mode == CASHBOOK_MODE) {
            columnNames = new String[]{"id", "date", "account", "debit", "credit", "balance"};
        } else if (mode == TRIAL_BALANCE_MODE) {
            columnNames = new String[]{"Account", "Debit balance", "Credit balance", "Net (Dr - Cr)"};
        } else if (mode == JOURNAL_MODE) {
            columnNames = new String[0];
        }
        DefaultTableModel defaultTableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        ledgerTable.setModel(defaultTableModel);
        if (mode == CUSTOMER_MODE) {
            DefaultTableModel model = GetData.fetchCustomerLedger(customerName,LedgerWindow.this);

            if (model != null) {
                ledgerTable.setModel(model);
            }
        } else if (mode == ITEM_MODE) {
            DefaultTableModel model = GetData.fetchItemLedger(customerName, this);

            if (model != null) {
                ledgerTable.setModel(model);
            }
        } else if (mode == GENERAL_ACCOUNT_MODE) {
            DefaultTableModel model = GetData.fetchGeneralAccountLedger(customerName, this);

            if (model != null) {
                ledgerTable.setModel(model);
            }
        } else if (mode == CASHBOOK_MODE) {
            DefaultTableModel model = GetData.fetchCashbook(this);

            if (model != null) {
                ledgerTable.setModel(model);
            }
        } else if (mode == TRIAL_BALANCE_MODE) {
            setTitle("Trial Balance — Journal Entries");
            nameLabel.setText("Loading trial balance from journal entries...");
            DefaultTableModel model = GetData.fetchTrialBalance(this);
            if (model != null) ledgerTable.setModel(model);
        } else if (mode == JOURNAL_MODE) {
            setTitle("Journal Entry");
            nameLabel.setText("Journal Entry — filter by date:");
            journalDateFilter.setEditable(false);
            loadJournalDates();
            loadJournalEntries();
            journalDateFilter.addActionListener(event -> journalDateDelay.restart());
            installJournalColumnFilters();
        }

//        fetchLedgerToModel(ledgerTable);


    }
    private void installJournalColumnFilters() {
        ledgerTable.getTableHeader().setToolTipText("Click a column heading to filter its values.");
        ledgerTable.getTableHeader().addMouseListener(new java.awt.event.MouseAdapter() {
            @Override public void mouseClicked(java.awt.event.MouseEvent event) {
                if (!SwingUtilities.isLeftMouseButton(event) || event.getClickCount() != 1) return;
                int viewColumn = ledgerTable.getTableHeader().columnAtPoint(event.getPoint());
                if (viewColumn >= 0) showJournalColumnFilter(ledgerTable.convertColumnIndexToModel(viewColumn));
            }
        });
        ledgerTable.addPropertyChangeListener("model", event -> applyJournalColumnFilters());
        applyJournalColumnFilters();
    }

    private void applyJournalColumnFilters() {
        if (ledgerMode != JOURNAL_MODE) return;
        DefaultTableModel model = (DefaultTableModel) ledgerTable.getModel();
        journalColumnFilters.keySet().removeIf(name -> model.findColumn(name) < 0);
        javax.swing.table.TableRowSorter<DefaultTableModel> sorter = new javax.swing.table.TableRowSorter<>(model);
        // Header clicks open filters rather than changing the chronological row order.
        for (int column = 0; column < model.getColumnCount(); column++) sorter.setSortable(column, false);
        sorter.setRowFilter(new RowFilter<DefaultTableModel, Integer>() {
            @Override public boolean include(Entry<? extends DefaultTableModel, ? extends Integer> entry) {
                for (java.util.Map.Entry<String, java.util.Set<String>> filter : journalColumnFilters.entrySet()) {
                    int column = model.findColumn(filter.getKey());
                    Object value = entry.getValue(column);
                    if (!filter.getValue().contains(value == null ? null : value.toString())) return false;
                }
                return true;
            }
        });
        ledgerTable.clearSelection();
        ledgerTable.setRowSorter(sorter);
        javax.swing.table.TableCellRenderer delegate = ledgerTable.getTableHeader().getDefaultRenderer();
        for (int viewColumn = 0; viewColumn < ledgerTable.getColumnCount(); viewColumn++) {
            javax.swing.table.TableColumn column = ledgerTable.getColumnModel().getColumn(viewColumn);
            String name = model.getColumnName(column.getModelIndex());
            column.setHeaderRenderer((table, value, selected, focus, row, col) -> {
                String title = name + (journalColumnFilters.containsKey(name) ? " [filtered]" : " ▾");
                return delegate.getTableCellRendererComponent(table, title, selected, focus, row, col);
            });
        }
        ledgerTable.getTableHeader().repaint();
        nameLabel.setText("Journal Entry — filter by date or click a heading | " + ledgerTable.getRowCount()
                + " of " + model.getRowCount() + " rows | " + journalColumnFilters.size() + " column filters");
    }

    private void showJournalColumnFilter(int column) {
        DefaultTableModel model = (DefaultTableModel) ledgerTable.getModel();
        String name = model.getColumnName(column);
        java.util.Set<String> distinct = new java.util.TreeSet<>(java.util.Comparator.nullsFirst(java.util.Comparator.naturalOrder()));
        for (int row = 0; row < model.getRowCount(); row++) {
            Object value = model.getValueAt(row, column);
            distinct.add(value == null ? null : value.toString());
        }
        java.util.Set<String> checked = new java.util.HashSet<>(journalColumnFilters.getOrDefault(name, distinct));
        JTextField search = new JTextField(28);
        DefaultListModel<String> choices = new DefaultListModel<>();
        JList<String> list = new JList<>(choices);
        list.setCellRenderer((view, value, index, selected, focus) -> {
            JCheckBox checkbox = new JCheckBox(value == null ? "(NULL)" : value.isEmpty() ? "(empty)" : value, checked.contains(value));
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
        controls.add(all); controls.add(none);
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
        // A date refresh may replace the table while the modal dialog processes UI events.
        if (ledgerTable.getModel() != model) return;
        if (answer == 0) {
            if (checked.containsAll(distinct)) journalColumnFilters.remove(name);
            else journalColumnFilters.put(name, new java.util.HashSet<>(checked));
        } else if (answer == 1) {
            journalColumnFilters.remove(name);
        } else if (answer == 2) {
            journalColumnFilters.clear();
        } else return;
        applyJournalColumnFilters();
    }
    void showTrialBalanceStatus(BigDecimal difference, int accounts) {
        boolean balanced = difference.signum() == 0;
        nameLabel.setText("All journal entries | " + accounts + " accounts | Debit - Credit = "
                + difference.toPlainString() + (balanced ? " — Balanced" : " — NOT BALANCED: investigate entries"));
        nameLabel.setForeground(balanced ? new java.awt.Color(25, 115, 65) : java.awt.Color.RED);
    }

    void showTrialBalanceFailure() {
        nameLabel.setText("Trial balance could not be loaded — balance not verified.");
        nameLabel.setForeground(java.awt.Color.RED);
    }
    private void editSelectedEntry() {
        if (deletionBlocked || ledgerMode == ITEM_MODE || ledgerMode == TRIAL_BALANCE_MODE) return;
        int selected = ledgerTable.getSelectedRow();
        if (selected < 0) {
            JOptionPane.showMessageDialog(this, "Select the entry you want to edit.");
            return;
        }
        journalDateDelay.stop();
        deleteEntryButton.setEnabled(false);
        editEntryButton.setEnabled(false);
        String reconciliationKey = "selected entry";
        try {
            DefaultTableModel model = (DefaultTableModel) ledgerTable.getModel();
            int row = ledgerTable.convertRowIndexToModel(selected);
            int column = model.findColumn("id");
            if (column < 0) throw new IllegalArgumentException("This view has no editable entry ID.");
            String id = String.valueOf(model.getValueAt(row, column));
            utils.AccountingEntryDeletion.Plan preview;
            if (ledgerMode == JOURNAL_MODE) {
                preview = utils.AccountingEntryDeletion.previewJournal(Long.parseLong(id));
            } else if (id.startsWith("JE#")) {
                int end = id.indexOf('_');
                preview = utils.AccountingEntryDeletion.previewJournal(Long.parseLong(id.substring(3, end)));
            } else if (id.startsWith("TRAN#")) {
                preview = utils.AccountingEntryDeletion.previewTransaction(Long.parseLong(id.substring(5)));
            } else {
                throw new IllegalArgumentException("Select a cash transaction or direct journal. Edit bills and opening balances through their own screens.");
            }
            reconciliationKey = preview.kind() + " " + preview.key();
            BigDecimal original = utils.AccountingEntryDeletion.editableAmount(preview);
            StringBuilder summary = new StringBuilder("Entry: " + reconciliationKey + "\n");
            if (!preview.transaction().isEmpty()) {
                summary.append("Payment direction: ").append(new BigDecimal(preview.transaction().get("amount")).signum() < 0 ? "Out" : "In").append("\n");
            }
            for (java.util.Map<String, String> line : preview.journals()) {
                summary.append(line.get("date")).append(" | ").append(line.get("accountname"))
                        .append(" | Dr ").append(line.get("debit")).append(" | Cr ").append(line.get("credit"))
                        .append(" | Bill ").append(line.get("billid"))
                        .append("\n").append(java.util.Objects.toString(line.get("remark"), "")).append("\n");
            }
            summary.append("\nOnly the amount changes. Direction, accounts, date, remarks and bill links stay unchanged.");
            JTextArea details = new JTextArea(summary.toString(), 10, 66);
            details.setEditable(false);
            details.setLineWrap(true);
            details.setWrapStyleWord(true);
            details.setCaretPosition(0);
            JTextField amountField = new JTextField(original.toPlainString(), 18);
            JPanel fields = new JPanel(new java.awt.BorderLayout(8, 8));
            fields.add(new JScrollPane(details), java.awt.BorderLayout.CENTER);
            JPanel amountPanel = new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEFT));
            amountPanel.add(new JLabel("Revised amount:"));
            amountPanel.add(amountField);
            fields.add(amountPanel, java.awt.BorderLayout.SOUTH);
            BigDecimal revised;
            Object[] choices = {"Save Changes", "Cancel"};
            while (true) {
                if (JOptionPane.showOptionDialog(this, fields, "Edit linked accounting entry",
                        JOptionPane.DEFAULT_OPTION, JOptionPane.PLAIN_MESSAGE, null, choices, choices[0]) != 0) return;
                try {
                    revised = new BigDecimal(amountField.getText().trim()).setScale(2, java.math.RoundingMode.UNNECESSARY);
                    if (revised.signum() <= 0 || revised.precision() > 15) throw new NumberFormatException();
                    break;
                } catch (NumberFormatException | ArithmeticException invalid) {
                    JOptionPane.showMessageDialog(this, "Enter a positive amount with at most 13 whole digits and 2 decimal places.");
                }
            }
            if (revised.compareTo(original) == 0) {
                JOptionPane.showMessageDialog(this, "The amount is unchanged.");
                return;
            }
            java.nio.file.Path audit = utils.AccountingEntryDeletion.editAmount(preview, revised);
            try {
                refreshAfterDeletion();
            } catch (RuntimeException refreshFailure) {
                utils.LogUtils.logError(refreshFailure);
                deletionBlocked = true;
                JOptionPane.showMessageDialog(this, "Entry changes were saved, but the ledger could not refresh. Reopen this window.",
                        "Saved - refresh failed", JOptionPane.WARNING_MESSAGE);
                return;
            }
            JOptionPane.showMessageDialog(this, "Linked entry amounts and party balances updated.\nAudit: " + audit);
        } catch (utils.AccountingEntryDeletion.UnknownEditOutcomeException failure) {
            utils.LogUtils.logError(failure);
            deletionBlocked = true;
            JOptionPane.showMessageDialog(this,
                    "Save outcome is uncertain for " + reconciliationKey + ". Do not retry until you reopen and check both the transaction/journals and balances.",
                    "Entry edit outcome uncertain", JOptionPane.ERROR_MESSAGE);
        } catch (SQLException | IllegalArgumentException failure) {
            if (failure instanceof SQLException) utils.LogUtils.logError(failure);
            JOptionPane.showMessageDialog(this, "Entry changes were not saved.\n" + failure.getMessage(), "Cannot edit entry", JOptionPane.ERROR_MESSAGE);
        } finally {
            boolean enabled = !deletionBlocked && ledgerMode != ITEM_MODE && ledgerMode != TRIAL_BALANCE_MODE;
            deleteEntryButton.setEnabled(enabled);
            editEntryButton.setEnabled(enabled);
        }
    }
    private void deleteSelectedEntry() {
        if (deletionBlocked || ledgerMode == ITEM_MODE || ledgerMode == TRIAL_BALANCE_MODE) return;
        int selected = ledgerTable.getSelectedRow();
        if (selected < 0) {
            JOptionPane.showMessageDialog(this, "Select the entry you want to delete.");
            return;
        }
        journalDateDelay.stop();
        deleteEntryButton.setEnabled(false);
        editEntryButton.setEnabled(false);
        String reconciliationKey = "selected entry";
        try {
            DefaultTableModel model = (DefaultTableModel) ledgerTable.getModel();
            int row = ledgerTable.convertRowIndexToModel(selected);
            int idColumn = model.findColumn("id");
            if (idColumn < 0) throw new IllegalArgumentException("This view has no deletable entry ID.");
            String id = String.valueOf(model.getValueAt(row, idColumn));
            utils.AccountingEntryDeletion.Plan preview;
            if (ledgerMode == JOURNAL_MODE) {
                preview = utils.AccountingEntryDeletion.previewJournal(Long.parseLong(id));
            } else if (id.startsWith("JE#")) {
                int end = id.indexOf('_');
                preview = utils.AccountingEntryDeletion.previewJournal(Long.parseLong(id.substring(3, end)));
            } else if (id.startsWith("TRAN#")) {
                preview = utils.AccountingEntryDeletion.previewTransaction(Long.parseLong(id.substring(5)));
            } else {
                throw new IllegalArgumentException("Select a cash transaction or direct journal entry. Bills, opening balances and closing balances cannot be deleted here.");
            }
            reconciliationKey = preview.kind() + " " + preview.key();
            JTextArea details = new JTextArea(preview.description(), 18, 78);
            details.setEditable(false);
            details.setLineWrap(true);
            details.setWrapStyleWord(true);
            details.setCaretPosition(0);
            if (JOptionPane.showConfirmDialog(this, new JScrollPane(details), "Confirm entry deletion",
                    JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE) != JOptionPane.YES_OPTION) return;
            java.nio.file.Path audit = utils.AccountingEntryDeletion.delete(preview);
            // The delete helper returns only after confirmed commit. Refresh errors are separate.
            try {
                refreshAfterDeletion();
            } catch (RuntimeException refreshFailure) {
                utils.LogUtils.logError(refreshFailure);
                JOptionPane.showMessageDialog(this,
                        "Entry deleted, but this view could not refresh. Reopen the ledger.\n" + refreshFailure.getMessage(),
                        "Deleted - refresh failed", JOptionPane.WARNING_MESSAGE);
                return;
            }
            JOptionPane.showMessageDialog(this, "Entry and linked journal/transaction rows deleted.\nAudit: " + audit);
        } catch (utils.AccountingEntryDeletion.UnknownOutcomeException failure) {
            utils.LogUtils.logError(failure);
            deletionBlocked = true;
            JOptionPane.showMessageDialog(this,
                    "Deletion outcome is uncertain for " + reconciliationKey + ". Do not retry until you reopen and check the entry, linked rows and balances.",
                    "Deletion outcome uncertain", JOptionPane.ERROR_MESSAGE);
        } catch (SQLException | IllegalArgumentException failure) {
            if (failure instanceof SQLException) utils.LogUtils.logError(failure);
            JOptionPane.showMessageDialog(this, "Entry was not deleted.\n" + failure.getMessage(), "Cannot delete entry", JOptionPane.ERROR_MESSAGE);
        } finally {
            deleteEntryButton.setEnabled(!deletionBlocked && ledgerMode != ITEM_MODE && ledgerMode != TRIAL_BALANCE_MODE);
            editEntryButton.setEnabled(!deletionBlocked && ledgerMode != ITEM_MODE && ledgerMode != TRIAL_BALANCE_MODE);
        }
    }

    private void refreshAfterDeletion() {
        DefaultTableModel model;
        if (ledgerMode == JOURNAL_MODE) {
            Object selectedDate = journalDateFilter.getSelectedItem();
            loadJournalDates();
            if (selectedDate != null) {
                for (int i = 0; i < journalDateFilter.getItemCount(); i++) {
                    if (selectedDate.equals(journalDateFilter.getItemAt(i))) journalDateFilter.setSelectedIndex(i);
                }
            }
            journalDateDelay.stop();
            String selected = (String) journalDateFilter.getSelectedItem();
            model = GetData.fetchJournalEntries(selected == null || ALL_DATES.equals(selected) ? null : LocalDate.parse(selected), this);
        } else if (ledgerMode == CASHBOOK_MODE) {
            model = GetData.fetchCashbook(this);
        } else if (ledgerMode == CUSTOMER_MODE) {
            model = GetData.fetchCustomerLedger(ledgerAccount, this);
        } else {
            model = GetData.fetchGeneralAccountLedger(ledgerAccount, this);
        }
        if (model == null) {
            ((DefaultTableModel) ledgerTable.getModel()).setRowCount(0);
            throw new IllegalStateException("Could not reload ledger data.");
        }
        ledgerTable.setModel(model);
    }
    private void loadJournalDates() {
        journalDateFilter.removeAllItems();
        journalDateFilter.addItem(ALL_DATES);
        String query = "SELECT DISTINCT " + JOURNAL_ENTRY_DATE + " FROM " + JOURNAL_ENTRY_TABLE
                + " ORDER BY " + JOURNAL_ENTRY_DATE + " DESC";
        try (Connection connection = MyClass.createConnection();
             PreparedStatement statement = connection.prepareStatement(query);
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                java.sql.Date date = result.getDate(1);
                if (date != null) journalDateFilter.addItem(date.toLocalDate().toString());
            }
        } catch (SQLException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(this, "Could not load journal dates: " + exception.getMessage());
        }
    }

    private void loadJournalEntries() {
        String selected = (String) journalDateFilter.getSelectedItem();
        LocalDate date = selected == null || ALL_DATES.equals(selected) ? null : LocalDate.parse(selected);
        DefaultTableModel model = GetData.fetchJournalEntries(date, this);
        if (model != null) ledgerTable.setModel(model);
    }
}

class GetData {

    static DefaultTableModel fetchTrialBalance(LedgerWindow window) {
        DefaultTableModel model = new DefaultTableModel(
                new String[]{"Account", "Debit balance", "Credit balance", "Net (Dr - Cr)"}, 0) {
            @Override public boolean isCellEditable(int row, int column) { return false; }
        };
        // One grouped SELECT gives a consistent snapshot of all recorded journal lines.
        String query = "SELECT accountname, COALESCE(SUM(debit), 0) - COALESCE(SUM(credit), 0) AS net "
                + "FROM journalentry GROUP BY accountname ORDER BY accountname";
        BigDecimal totalDebit = BigDecimal.ZERO.setScale(2);
        BigDecimal totalCredit = BigDecimal.ZERO.setScale(2);
        int accounts = 0;
        try (Connection connection = MyClass.createConnection();
             PreparedStatement statement = connection.prepareStatement(query);
             ResultSet result = statement.executeQuery()) {
            while (result.next()) {
                BigDecimal net = result.getBigDecimal("net").setScale(2);
                BigDecimal debit = net.signum() > 0 ? net : BigDecimal.ZERO.setScale(2);
                BigDecimal credit = net.signum() < 0 ? net.negate() : BigDecimal.ZERO.setScale(2);
                model.addRow(new Object[]{result.getString("accountname"), debit, credit, net});
                totalDebit = totalDebit.add(debit);
                totalCredit = totalCredit.add(credit);
                accounts++;
            }
            BigDecimal difference = totalDebit.subtract(totalCredit).setScale(2);
            model.addRow(new Object[]{"TOTAL", totalDebit, totalCredit, difference});
            model.addRow(new Object[]{"FINAL DIFFERENCE (expected 0.00)", "", "", difference});
            window.showTrialBalanceStatus(difference, accounts);
            return model;
        } catch (SQLException failure) {
            utils.LogUtils.logError(failure);
            window.showTrialBalanceFailure();
            JOptionPane.showMessageDialog(window, "Could not load trial balance.\n" + failure.getMessage(),
                    "Trial balance unavailable", JOptionPane.ERROR_MESSAGE);
            return null;
        }
    }
    static DefaultTableModel fetchJournalEntries(LocalDate date, LedgerWindow window) {
        String query = "SELECT * FROM " + JOURNAL_ENTRY_TABLE
                + (date == null ? "" : " WHERE " + JOURNAL_ENTRY_DATE + " = ?")
                + " ORDER BY " + JOURNAL_ENTRY_DATE + ", " + JOURNAL_ENTRY_ID;
        try (Connection connection = MyClass.createConnection();
             PreparedStatement statement = connection.prepareStatement(query)) {
            if (date != null) statement.setDate(1, java.sql.Date.valueOf(date));
            try (ResultSet result = statement.executeQuery()) {
                java.sql.ResultSetMetaData metadata = result.getMetaData();
                String[] columns = new String[metadata.getColumnCount()];
                for (int i = 0; i < columns.length; i++) columns[i] = metadata.getColumnLabel(i + 1);
                DefaultTableModel model = new DefaultTableModel(columns, 0) {
                    @Override public boolean isCellEditable(int row, int column) { return false; }
                };
                while (result.next()) {
                    Object[] row = new Object[columns.length];
                    for (int i = 0; i < columns.length; i++) {
                        Object value = result.getObject(i + 1);
                        if (value instanceof String) value = JOURNAL_ENTRY_REMARK.equalsIgnoreCase(columns[i])
                                ? utils.TextNormalization.stripTrailingNullable((String) value)
                                : utils.TextNormalization.trimNullable((String) value);
                        row[i] = value;
                    }
                    model.addRow(row);
                }
                return model;
            }
        } catch (SQLException exception) {
            utils.LogUtils.logError(exception);
            JOptionPane.showMessageDialog(window, "Could not load journal entries: " + exception.getMessage());
            return null;
        }
    }

    static final String ID_COLUMN = "id";
    static final int ID_COLUMN_INDEX = 0;
    static final String DATE_COLUMN = "date";
    static final int DATE_COLUMN_INDEX = 1;
    static final String DEBIT_COLUMN = "debit";
    static final int DEBIT_COLUMN_INDEX = 2;
    static final String CREDIT_COLUMN = "credit";
    static final int CREDIT_COLUMN_INDEX = 3;
    static final String BALANCE_COLUMN = "balance";
    static final int BALANCE_COLUMN_INDEX = 4;

    static DefaultTableModel fetchCustomerLedger(String customerName,LedgerWindow ledgerWindow) {

        String[] columnNames = new String[]{ID_COLUMN, DATE_COLUMN, DEBIT_COLUMN, CREDIT_COLUMN, BALANCE_COLUMN};
        DefaultTableModel tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        String query =
                "SELECT * FROM (" + "select 'customersTable' as type, 'opening balance' as id , '' as date, " + CUSTOMERS_OPENING_ACCOUNT + " as amount from " + CUSTOMERS_TABLE + " " +
                        "where " + CUSTOMERS_CUSTOMER_NAME + " = ? union " +
                        "select 'bill' as type, b." + BILLS_BILL_ID + " as id, b." + BILLS_DATE + " as date, sum(COALESCE(bd." + BILLDETAILS_TOTAL_FINAL_COST + ", 0)) as amount " +
                        "from " + BILLS_TABLE + " b " +
                        "join " + BILLDETAILS_TABLE + " bd on b." + BILLS_BILL_ID + " = bd." + BILLDETAILS_BILL_ID + " " +
                        "where b." + BILLS_CUSTOMER_NAME + " IS NOT NULL and b." + BILLS_CUSTOMER_NAME + " = ? and b." + BILLS_DRAFT + " = ? " +
                        "group by b." + BILLS_BILL_ID + ", b." + BILLS_DATE + " " +
                        "union " +
                        "select 'transaction' as type, " + TRANSACTIONS_TRANSACTION_ID + " as id, " +
                        TRANSACTIONS_DATE + " as date, COALESCE(" + TRANSACTIONS_AMOUNT + ", 0) as amount " +
                        "from " + TRANSACTIONS_TABLE + " " +
                        "where " + TRANSACTIONS_CUSTOMER_NAME + " IS NOT NULL and " + TRANSACTIONS_CUSTOMER_NAME + " = ? " +
                        ") as combined " +
                        "order by coalesce (date,'')";

        try (Connection con = UtilityMethods.createConnection(); PreparedStatement pstmt = con.prepareStatement(query)) {
            pstmt.setString(1, utils.TextNormalization.trimNullable(customerName));
            pstmt.setString(2, utils.TextNormalization.trimNullable(customerName));
            pstmt.setBoolean(3, false);
            pstmt.setString(4, utils.TextNormalization.trimNullable(customerName));
            try (ResultSet rs = pstmt.executeQuery()) {
                BigDecimal balance = BigDecimal.ZERO;
                while (rs.next()) {
                    String[] values = new String[columnNames.length];
                    String dateValue = rs.getString("date");
                    if (!dateValue.isEmpty()) {
                        try {
                            values[DATE_COLUMN_INDEX] = LocalDate.parse(dateValue, DateTimeFormatter.ofPattern("yyyy-MM-dd")).format(DateTimeFormatter.ofPattern("dd-MM-yy"));
                        } catch (java.time.format.DateTimeParseException e) {
                            values[DATE_COLUMN_INDEX] = LocalDate.parse(dateValue, DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss")).format(DateTimeFormatter.ofPattern("dd-MM-yy"));
                        }
                    } else values[DATE_COLUMN_INDEX] = "";
                    BigDecimal amount = rs.getBigDecimal("amount");
                    System.out.println(amount);
                    boolean debitCredit;//false->debit,true ->credit
                    String type = rs.getString("type");
                    String prefix = "";
                    if (type.contentEquals("bill")) {
                        prefix = "bill#";
                        if (amount.doubleValue() < 0) {
                            debitCredit = true;
                            amount = amount.multiply(new BigDecimal(-1));

                        } else debitCredit = false;

                    } else if (type.contentEquals("transaction")) {
                        prefix = "TRAN#";
                        if (amount.doubleValue() < 0) {
                            debitCredit = false;
                            amount = amount.multiply(new BigDecimal(-1));
                        } else {
                            debitCredit = true;
                        }
                    } else if (type.contentEquals("customersTable")) {
                        prefix = "";

                        if (amount.doubleValue() < 0) {
                            debitCredit = true;
                            amount = amount.multiply(new BigDecimal(-1));
                        } else {
                            debitCredit = false;
                        }
                    } else {
                        return null;
                    }
                    values[ID_COLUMN_INDEX] = prefix.concat(rs.getString("id"));

                    if (debitCredit) {
                        balance = balance.subtract(amount);
                        values[CREDIT_COLUMN_INDEX] = amount.toPlainString();
                        values[DEBIT_COLUMN_INDEX] = "";
                    } else {
                        balance = balance.add(amount);
                        values[DEBIT_COLUMN_INDEX] = amount.toPlainString();
                        values[CREDIT_COLUMN_INDEX] = "";
                    }
                    values[BALANCE_COLUMN_INDEX] = balance.toPlainString();
                    tableModel.addRow(values);
                }
                String[] values = new String[columnNames.length];
                values[ID_COLUMN_INDEX] = "Closing balance";
                values[DATE_COLUMN_INDEX] = LocalDate.now().format(DateTimeFormatter.ofPattern("dd-MM-yy"));
                values[DEBIT_COLUMN_INDEX] = "";
                values[CREDIT_COLUMN_INDEX] = "";
                values[BALANCE_COLUMN_INDEX] = balance.toPlainString();

                tableModel.addRow(values);
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            e.printStackTrace();
            JOptionPane.showMessageDialog(ledgerWindow, "error: " + e.getMessage());
            return null;
        }
        return tableModel;
    }

    static DefaultTableModel fetchGeneralAccountLedger(String accountName, LedgerWindow ledgerWindow) {
        String[] columnNames = new String[]{ID_COLUMN, DATE_COLUMN, DEBIT_COLUMN, CREDIT_COLUMN, BALANCE_COLUMN};
        DefaultTableModel tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        String query = "SELECT " + JOURNAL_ENTRY_ID + ", " + JOURNAL_ENTRY_TRANSACTION_TYPE + ", " +
                JOURNAL_ENTRY_BILL_ID + ", " + JOURNAL_ENTRY_TRANSACTION_ID + ", " + JOURNAL_ENTRY_DATE + ", " +
                "COALESCE(" + JOURNAL_ENTRY_DEBIT + ", 0) AS debit, " +
                "COALESCE(" + JOURNAL_ENTRY_CREDIT + ", 0) AS credit " +
                "FROM " + JOURNAL_ENTRY_TABLE + " WHERE " + JOURNAL_ENTRY_ACCOUNT_NAME + " = ? " +
                "ORDER BY " + JOURNAL_ENTRY_DATE + ", " + JOURNAL_ENTRY_ID;

        try (Connection con = MyClass.createConnection();
             PreparedStatement statement = con.prepareStatement(query)) {
            statement.setString(1, utils.TextNormalization.trimNullable(accountName));

            try (ResultSet rs = statement.executeQuery()) {
                BigDecimal balance = BigDecimal.ZERO;
                while (rs.next()) {
                    BigDecimal debit = rs.getBigDecimal("debit");
                    BigDecimal credit = rs.getBigDecimal("credit");
                    java.sql.Date date = rs.getDate(JOURNAL_ENTRY_DATE);
                    Object billId = rs.getObject(JOURNAL_ENTRY_BILL_ID);
                    Object transactionId = rs.getObject(JOURNAL_ENTRY_TRANSACTION_ID);
                    Object sourceId = billId == null ? transactionId : billId;
                    String entryLabel = "JE#" + rs.getInt(JOURNAL_ENTRY_ID) + "_" +
                            utils.TextNormalization.trimNullable(rs.getString(JOURNAL_ENTRY_TRANSACTION_TYPE)) + "_" +
                            (sourceId == null ? "N/A" : sourceId);

                    balance = balance.add(debit).subtract(credit);
                    tableModel.addRow(new String[]{
                            entryLabel,
                            date == null ? "" : UtilityMethods.parseDateString(date),
                            debit.signum() == 0 ? "" : debit.toPlainString(),
                            credit.signum() == 0 ? "" : credit.toPlainString(),
                            balance.toPlainString()
                    });
                }

                tableModel.addRow(new String[]{
                        "Closing balance",
                        LocalDate.now().format(DateTimeFormatter.ofPattern("dd-MM-yy")),
                        "",
                        "",
                        balance.toPlainString()
                });
            }
            return tableModel;
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            JOptionPane.showMessageDialog(ledgerWindow, "Could not fetch account ledger: " + e.getMessage());
            return null;
        }
    }

    static DefaultTableModel fetchCashbook(LedgerWindow ledgerWindow) {
        String[] columnNames = {ID_COLUMN, DATE_COLUMN, "account", DEBIT_COLUMN, CREDIT_COLUMN, BALANCE_COLUMN};
        DefaultTableModel tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        String query = "SELECT cash." + JOURNAL_ENTRY_ID + ", cash." + JOURNAL_ENTRY_TRANSACTION_TYPE + ", " +
                "cash." + JOURNAL_ENTRY_BILL_ID + ", cash." + JOURNAL_ENTRY_TRANSACTION_ID + ", " +
                "cash." + JOURNAL_ENTRY_DATE + ", " +
                "COALESCE(cash." + JOURNAL_ENTRY_DEBIT + ", 0) AS debit, " +
                "COALESCE(cash." + JOURNAL_ENTRY_CREDIT + ", 0) AS credit, " +
                // A scalar aggregate keeps one output row per cash line, even for a multi-line group.
                "COALESCE((SELECT GROUP_CONCAT(DISTINCT counterpart." + JOURNAL_ENTRY_ACCOUNT_NAME +
                " ORDER BY counterpart." + JOURNAL_ENTRY_ACCOUNT_NAME + " SEPARATOR ', ') FROM " +
                JOURNAL_ENTRY_TABLE + " counterpart WHERE counterpart." + JOURNAL_ENTRY_ID + " <> cash." + JOURNAL_ENTRY_ID +
                " AND counterpart." + JOURNAL_ENTRY_ACCOUNT_NAME + " <> 'Cash' AND ((cash." + JOURNAL_ENTRY_GROUP_ID +
                " IS NOT NULL AND counterpart." + JOURNAL_ENTRY_GROUP_ID + " = cash." + JOURNAL_ENTRY_GROUP_ID +
                ") OR (cash." + JOURNAL_ENTRY_GROUP_ID + " IS NULL AND cash." + JOURNAL_ENTRY_TRANSACTION_ID +
                " IS NOT NULL AND counterpart." + JOURNAL_ENTRY_TRANSACTION_ID + " = cash." + JOURNAL_ENTRY_TRANSACTION_ID +
                "))), '') AS corresponding_account " +
                "FROM " + JOURNAL_ENTRY_TABLE + " cash " +
                "WHERE cash." + JOURNAL_ENTRY_ACCOUNT_NAME + " = ? " +
                "ORDER BY cash." + JOURNAL_ENTRY_DATE + ", cash." + JOURNAL_ENTRY_ID;

        try (Connection con = MyClass.createConnection();
             PreparedStatement statement = con.prepareStatement(query)) {
            statement.setString(1, "Cash");

            try (ResultSet rs = statement.executeQuery()) {
                BigDecimal balance = BigDecimal.ZERO;
                while (rs.next()) {
                    BigDecimal debit = rs.getBigDecimal("debit");
                    BigDecimal credit = rs.getBigDecimal("credit");
                    java.sql.Date date = rs.getDate(JOURNAL_ENTRY_DATE);
                    Object billId = rs.getObject(JOURNAL_ENTRY_BILL_ID);
                    Object transactionId = rs.getObject(JOURNAL_ENTRY_TRANSACTION_ID);
                    Object sourceId = billId == null ? transactionId : billId;
                    String entryLabel = "JE#" + rs.getInt(JOURNAL_ENTRY_ID) + "_" +
                            utils.TextNormalization.trimNullable(rs.getString(JOURNAL_ENTRY_TRANSACTION_TYPE)) + "_" +
                            (sourceId == null ? "N/A" : sourceId);

                    balance = balance.add(debit).subtract(credit);
                    tableModel.addRow(new String[]{
                            entryLabel,
                            date == null ? "" : UtilityMethods.parseDateString(date),
                            utils.TextNormalization.trimNullable(rs.getString("corresponding_account")),
                            debit.signum() == 0 ? "" : debit.toPlainString(),
                            credit.signum() == 0 ? "" : credit.toPlainString(),
                            balance.toPlainString()
                    });
                }
            }

            tableModel.addRow(new String[]{
                    "Closing balance",
                    LocalDate.now().format(DateTimeFormatter.ofPattern("dd-MM-yy")),
                    "",
                    "",
                    "",
                    tableModel.getRowCount() == 0 ? "0" :
                            tableModel.getValueAt(tableModel.getRowCount() - 1, 5).toString()
            });
            return tableModel;
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            JOptionPane.showMessageDialog(ledgerWindow, "Could not fetch cashbook: " + e.getMessage());
            return null;
        }
    }

    static DefaultTableModel fetchItemLedger(String designID, LedgerWindow ledgerWindow) {
        String[] columnNames = {
                ID_COLUMN,
                DATE_COLUMN,
                DEBIT_COLUMN,
                CREDIT_COLUMN,
                BALANCE_COLUMN
        };

        DefaultTableModel tableModel = new DefaultTableModel(columnNames, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        String openingStockQuery =
                "SELECT " + INVENTORY_OPENING_STOCK +
                        " FROM " + INVENTORY_TABLE +
                        " WHERE " + INVENTORY_DESIGN_ID + " = ?";

        String movementQuery =
                "SELECT bd." + BILLDETAILS_BILL_ID + " AS billId, " +
                        "b." + BILLS_BILL_NUMBER + " AS billNumber, " +
                        "b." + BILLS_DATE + " AS billDate, " +
                        "bd." + BILLDETAILS_QUANTITY + " AS quantity " +
                        "FROM " + BILLDETAILS_TABLE + " bd " +
                        "JOIN " + BILLS_TABLE + " b ON b." + BILLS_BILL_ID +
                        " = bd." + BILLDETAILS_BILL_ID + " " +
                        "WHERE bd." + BILLDETAILS_DESIGN_ID + " = ? " +
                        "AND b." + BILLS_DRAFT + " = ? " +
                        "ORDER BY b." + BILLS_DATE + ", bd." + BILLDETAILS_BILL_ID;

        try (Connection con = MyClass.createConnection()) {

            int balance = 0;

            // Opening stock row
            try (PreparedStatement openingStatement = con.prepareStatement(openingStockQuery)) {
                openingStatement.setString(1, utils.TextNormalization.trimNullable(designID));

                try (ResultSet rs = openingStatement.executeQuery()) {
                    if (rs.next()) {
                        balance = rs.getInt(INVENTORY_OPENING_STOCK);
                    }
                }
            }

            String[] openingRow = new String[columnNames.length];
            openingRow[ID_COLUMN_INDEX] = "Opening balance";
            openingRow[DATE_COLUMN_INDEX] = "";
            openingRow[DEBIT_COLUMN_INDEX] = balance >= 0 ? String.valueOf(balance) : "";
            openingRow[CREDIT_COLUMN_INDEX] = balance < 0 ? String.valueOf(Math.abs(balance)) : "";
            openingRow[BALANCE_COLUMN_INDEX] = String.valueOf(balance);
            tableModel.addRow(openingRow);

            // Bill and purchase movements
            try (PreparedStatement movementStatement = con.prepareStatement(movementQuery)) {
                movementStatement.setString(1, utils.TextNormalization.trimNullable(designID));
                movementStatement.setBoolean(2, false);

                try (ResultSet rs = movementStatement.executeQuery()) {
                    while (rs.next()) {
                        int quantity = rs.getInt("quantity");
                        java.sql.Date billDate = rs.getDate("billDate");

                        String[] row = new String[columnNames.length];
                        row[ID_COLUMN_INDEX] = "Bill#" + rs.getInt("billId") + "/" + rs.getInt("billNumber");
                        row[DATE_COLUMN_INDEX] = billDate == null
                                ? ""
                                : UtilityMethods.parseDateString(billDate);

                        if (quantity < 0) {
                            // Purchase: negative stored quantity means stock increases.
                            row[DEBIT_COLUMN_INDEX] = String.valueOf(Math.abs(quantity));
                            row[CREDIT_COLUMN_INDEX] = "";
                        } else {
                            // Sale: positive stored quantity means stock decreases.
                            row[DEBIT_COLUMN_INDEX] = "";
                            row[CREDIT_COLUMN_INDEX] = String.valueOf(quantity);
                        }

                        balance = balance - quantity;
                        row[BALANCE_COLUMN_INDEX] = String.valueOf(balance);

                        tableModel.addRow(row);
                    }
                }
            }

            return tableModel;

        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            JOptionPane.showMessageDialog(
                    ledgerWindow,
                    "Could not fetch item ledger: " + e.getMessage()
            );
            return null;
        }
    }
    private static String fetchDate(LedgerWindow ledgerWindow, int billId) {
        String dateQuery = "SELECT " + BILLS_DATE +
                " FROM " + BILLS_TABLE +
                " WHERE " + BILLS_BILL_ID + " = ?";

        try (Connection con = MyClass.createConnection();
             PreparedStatement dateStatement = con.prepareStatement(dateQuery)) {

            dateStatement.setInt(1, billId);

            try (ResultSet rs = dateStatement.executeQuery()) {
                if (rs.next()) {
                    java.sql.Date billDate = rs.getDate(BILLS_DATE);

                    if (billDate != null) {
                        return UtilityMethods.parseDateString(billDate);
                    }
                }
            }
        } catch (SQLException e) {
            utils.LogUtils.logError(e);
            JOptionPane.showMessageDialog(
                    ledgerWindow,
                    "Could not fetch bill date: " + e.getMessage()
            );
        }

        return "";
    }
}

package loginsignup.login.loggedin.billing.drafts.saleDraft;

import loginsignup.login.loggedin.billing.drafts.DraftScreen;
import loginsignup.login.loggedin.billing.newBill.LocalSaleChalan;
import loginsignup.login.loggedin.billing.newBill.NewBill;
import loginsignup.login.loggedin.billing.newBill.SaleChalanRegistry;
import loginsignup.login.loggedin.billing.newBill.SaleChalanSubmission;
import mainpack.MyClass;
import utils.UtilityMethods;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;
import java.nio.file.Path;
import java.sql.Connection;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;

public class SaleDraft extends JFrame {
    private JPanel panel;
    private JButton backButton;
    private JButton pushBillAndPrintButton;
    private JTable chalanTable;
    private JLabel dateLabel;
    private JComboBox<String> billDateComboBox;
    private JComboBox<String> customerComboBox;
    private JComboBox<ChalanEntry> chalanListComboBox;
    private JButton syncButton;
    private final DraftScreen parentWindow;
    private List<LocalSaleChalan.Draft> drafts = new ArrayList<>();
    private boolean updatingFilters;
    private String database;

    public SaleDraft(DraftScreen parentWindow) {
        this.parentWindow = parentWindow;
    }

    public void init() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setTitle("Sale Drafts");
        setContentPane(panel);
        pack();
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        database = MyClass.login.getDatabase();
        dateLabel.setText("Bill date");
        pushBillAndPrintButton.setEnabled(false);
        chalanTable.setModel(new DefaultTableModel());
        try {
            UtilityMethods.generateAndAddNames(customerComboBox);
        } catch (Exception error) {
            utils.LogUtils.logError(error);
            JOptionPane.showMessageDialog(this,
                    "Could not fetch customers. Local drafts will still be loaded.",
                    "Could not fetch customers", JOptionPane.WARNING_MESSAGE);
        }
        try {
            refreshDrafts();
        } catch (Exception error) {
            utils.LogUtils.logError(error);
            JOptionPane.showMessageDialog(this, error.getMessage(), "Could not load sale drafts", JOptionPane.ERROR_MESSAGE);
        }
        customerComboBox.addActionListener(e -> { if (!updatingFilters) filterDrafts(); });
        billDateComboBox.addActionListener(e -> { if (!updatingFilters) filterDrafts(); });
        chalanListComboBox.addActionListener(e -> { if (!updatingFilters) showSelectedDraft(); });
        pushBillAndPrintButton.addActionListener(e -> openSelectedDraft());
        syncButton.addActionListener(e -> syncLocalChalans());

        backButton.addActionListener(e -> {
            dispose();
            parentWindow.setVisible(true);
        });
    }

    public void refreshDrafts() throws java.io.IOException {
        Object previousDate = billDateComboBox.getSelectedItem();
        drafts = LocalSaleChalan.list(database, Path.of("drafts"));
        updatingFilters = true;
        try {
            billDateComboBox.removeAllItems();
            billDateComboBox.addItem("Select date");
            java.util.SortedSet<String> dates = new java.util.TreeSet<>(java.util.Comparator.reverseOrder());
            for (LocalSaleChalan.Draft draft : drafts) {
                LocalDate date = draftDate(draft);
                if (date != null) dates.add(date.toString());
            }
            for (String date : dates) billDateComboBox.addItem(LocalDate.parse(date).format(DateTimeFormatter.ofPattern("dd MMM yyyy")));
            if (previousDate != null) billDateComboBox.setSelectedItem(previousDate);
        } finally { updatingFilters = false; }
        filterDrafts();
    }

    private void filterDrafts() {
        ChalanEntry previous = (ChalanEntry) chalanListComboBox.getSelectedItem();
        updatingFilters = true;
        try {
            DefaultComboBoxModel<ChalanEntry> model = new DefaultComboBoxModel<>();
            String customer = customerComboBox.getSelectedIndex() <= 0 ? null : String.valueOf(customerComboBox.getSelectedItem());
            String date = billDateComboBox.getSelectedIndex() <= 0 ? null : String.valueOf(billDateComboBox.getSelectedItem());
            for (LocalSaleChalan.Draft draft : drafts) {
                String name = draftCustomer(draft);
                LocalDate billDate = draftDate(draft);
                String dateText = billDate == null ? "No date" : billDate.format(DateTimeFormatter.ofPattern("dd MMM yyyy"));
                if (customer != null && !customer.equals(name)) continue;
                if (date != null && !date.equals(dateText)) continue;
                model.addElement(new ChalanEntry(draft, "Chalan No. " + draft.number() + "  ·  "
                        + (name.isBlank() ? "No customer" : name) + "  ·  " + dateText + "  ["
                        + draft.status() + " / " + draft.registryStatus() + "]"));
            }
            chalanListComboBox.setModel(model);
            if (previous != null) for (int index = 0; index < model.getSize(); index++)
                if (model.getElementAt(index).draft().number() == previous.draft().number()) chalanListComboBox.setSelectedIndex(index);
        } catch (Exception error) {
            utils.LogUtils.logError(error);
            chalanListComboBox.setModel(new DefaultComboBoxModel<>());
            JOptionPane.showMessageDialog(this, error.getMessage(), "Could not filter chalans", JOptionPane.ERROR_MESSAGE);
        } finally { updatingFilters = false; }
        showSelectedDraft();
    }

    private void showSelectedDraft() {
        ChalanEntry entry = (ChalanEntry) chalanListComboBox.getSelectedItem();
        pushBillAndPrintButton.setEnabled(false);
        chalanTable.setModel(new DefaultTableModel());
        if (entry == null) return;
        try {
            chalanTable.setModel(LocalSaleChalan.tableModel(entry.draft()));
            pushBillAndPrintButton.setEnabled("PENDING_SUBMISSION".equals(entry.draft().status()));
        } catch (Exception error) {
            utils.LogUtils.logError(error);
            JOptionPane.showMessageDialog(this, error.getMessage(), "Could not display chalan", JOptionPane.ERROR_MESSAGE);
        }
    }

    private void openSelectedDraft() {
        ChalanEntry entry = (ChalanEntry) chalanListComboBox.getSelectedItem();
        if (entry == null || !"PENDING_SUBMISSION".equals(entry.draft().status())) return;
        NewBill window = null;
        try {
            window = new NewBill(Math.toIntExact(entry.draft().number()));
            window.init();
            if (!window.isChalanLoaded()) throw new IllegalStateException("The bill window could not finish loading this chalan.");
            window.setVisible(true);
            dispose();
        } catch (Exception error) {
            if (window != null) { window.closeFailedChalanLoad(); window.dispose(); }
            utils.LogUtils.logError(error);
            JOptionPane.showMessageDialog(this, error.getMessage(), "Could not open chalan", JOptionPane.ERROR_MESSAGE);
        }
    }

    /** Uploads local pending chalans only; it never creates bills or changes accounting data. */
    private void syncLocalChalans() {
        syncButton.setEnabled(false);
        new SwingWorker<SyncResult, Void>() {
            @Override
            protected SyncResult doInBackground() throws Exception {
                int synced = 0;
                int reconciledSubmitted = 0;
                int pending = 0;
                int skipped = 0;
                List<String> failures = new ArrayList<>();
                List<LocalSaleChalan.Draft> candidates = new ArrayList<>();

                for (LocalSaleChalan.Draft draft : LocalSaleChalan.list(database, Path.of("drafts"))) {
                    if (!"PENDING_SUBMISSION".equals(draft.status())
                            && !"VERIFICATION_REQUIRED".equals(draft.status())) {
                        skipped++;
                        continue;
                    }
                    candidates.add(draft);
                }

                if (!candidates.isEmpty()) {
                    try (Connection connection = MyClass.createConnectionSilently()) {
                        connection.setCatalog(database);
                        if (!database.equals(connection.getCatalog())) throw new java.sql.SQLException("Could not select the chalan database.");
                        for (LocalSaleChalan.Draft candidate : candidates) {
                            try {
                                // Do not change any local file until the central database can be read.
                                LocalSaleChalan.Draft draft = LocalSaleChalan.prepareForRegistry(
                                        database, candidate.number(), Path.of("drafts"));
                                SaleChalanSubmission.RegistryChalan registry = SaleChalanSubmission.findRegistry(connection, draft);
                                if (registry == null) {
                                    SaleChalanRegistry.RegisteredChalan registered = SaleChalanRegistry.registerPending(connection, draft);
                                    LocalSaleChalan.markRegistered(database, draft.number(), Path.of("drafts"),
                                            registered.chalanId(), registered.status());
                                    if ("VERIFICATION_REQUIRED".equals(draft.status()))
                                        LocalSaleChalan.markPendingAfterVerification(database, draft.number(), Path.of("drafts"));
                                    synced++;
                                } else if ("SUBMITTED".equals(registry.status()) && registry.billId() != null) {
                                    int billNumber = SaleChalanRegistry.findSaleBillNumber(connection, registry.billId());
                                    LocalSaleChalan.markRegistered(database, draft.number(), Path.of("drafts"),
                                            registry.chalanId(), registry.status());
                                    LocalSaleChalan.markSubmitted(database, draft.number(), Path.of("drafts"),
                                            registry.chalanId(), registry.billId(), billNumber, draft.snapshot());
                                    reconciledSubmitted++;
                                } else if ("PENDING_BILL".equals(registry.status()) && registry.billId() == null) {
                                    LocalSaleChalan.markRegistered(database, draft.number(), Path.of("drafts"),
                                            registry.chalanId(), registry.status());
                                    if ("VERIFICATION_REQUIRED".equals(draft.status()))
                                        LocalSaleChalan.markPendingAfterVerification(database, draft.number(), Path.of("drafts"));
                                    pending++;
                                } else {
                                    failures.add("Chalan " + draft.number() + ": registry status " + registry.status()
                                            + " has bill ID " + registry.billId() + "; it was left unchanged.");
                                }
                            } catch (Exception error) {
                                failures.add("Chalan " + candidate.number() + ": " + error.getMessage());
                            }
                        }
                    } catch (Exception error) {
                        for (LocalSaleChalan.Draft draft : candidates)
                            failures.add("Chalan " + draft.number() + ": " + error.getMessage());
                    }
                }
                return new SyncResult(synced, reconciledSubmitted, pending, skipped, failures);
            }

            @Override
            protected void done() {
                syncButton.setEnabled(true);
                try {
                    SyncResult result = get();
                    refreshDrafts();
                    String message = "Registered locally saved chalans: " + result.synced
                            + "\nReconciled as submitted: " + result.reconciledSubmitted
                            + "\nStill pending submission: " + result.pending
                            + "\nSkipped final chalans: " + result.skipped;
                    if (!result.failures.isEmpty()) message += "\nFailed: " + result.failures.size() + "\n"
                            + String.join("\n", result.failures);
                    JOptionPane.showMessageDialog(SaleDraft.this, message, "Local chalan sync",
                            result.failures.isEmpty() ? JOptionPane.INFORMATION_MESSAGE : JOptionPane.WARNING_MESSAGE);
                } catch (Exception error) {
                    utils.LogUtils.logError(error);
                    Throwable cause = error.getCause() == null ? error : error.getCause();
                    JOptionPane.showMessageDialog(SaleDraft.this, cause.getMessage(), "Could not sync local chalans", JOptionPane.ERROR_MESSAGE);
                }
            }
        }.execute();
    }

    private static String draftCustomer(LocalSaleChalan.Draft draft) throws java.io.IOException {
        Object selected = draft.snapshot().get("selectedCustomer");
        return selected == null || "Select Customer".equals(selected) ? "" : selected.toString().trim();
    }

    private static LocalDate draftDate(LocalSaleChalan.Draft draft) throws java.io.IOException {
        Object value = draft.snapshot().get("billDateTime");
        try { return value == null ? null : LocalDateTime.parse(value.toString()).toLocalDate(); }
        catch (java.time.format.DateTimeParseException error) { throw new java.io.IOException("Invalid date in chalan " + draft.number(), error); }
    }

    private record ChalanEntry(LocalSaleChalan.Draft draft, String label) {
        @Override public String toString() { return label; }
    }

    private record SyncResult(int synced, int reconciledSubmitted, int pending, int skipped,
                              List<String> failures) { }
}

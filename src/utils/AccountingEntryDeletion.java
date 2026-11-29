package utils;

import mainpack.MyClass;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.sql.*;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

/** Edits or deletes a complete linked accounting operation with matching balance adjustments. */
public final class AccountingEntryDeletion {
    private AccountingEntryDeletion() { }

    public record Plan(String kind, String key, Map<String, String> transaction,
                       List<Map<String, String>> journals) {
        public String description() {
            StringBuilder text = new StringBuilder("Delete complete " + kind + " " + key + "?\n\n");
            if (!transaction.isEmpty()) text.append("Transaction: ").append(transaction).append("\n\n");
            for (Map<String, String> row : journals) {
                text.append("Journal #").append(row.get("id")).append(" | ").append(row.get("date"))
                        .append(" | ").append(row.get("accountname"))
                        .append(" | Dr ").append(row.get("debit")).append(" | Cr ").append(row.get("credit"))
                        .append(" | Bill ").append(row.get("billid"))
                        .append("\n").append(Objects.toString(row.get("remark"), "")).append("\n\n");
            }
            text.append("Party balance reversals:\n");
            balanceReversals(this).forEach((account, amount) -> text.append(account).append(": ")
                    .append(amount.toPlainString()).append("\n"));
            return text.append("\nAll linked rows are deleted together. Bills are retained. An audit snapshot is saved in logs/entryDeletions.").toString();
        }
    }

    public static final class UnknownOutcomeException extends SQLException {
        public UnknownOutcomeException(Throwable cause) { super("Deletion outcome is uncertain. Check the entry before retrying.", cause); }
    }

    public static Plan previewJournal(long journalId) throws SQLException {
        try (Connection con = MyClass.createConnection()) {
            List<Map<String, String>> selected = rows(con, "SELECT * FROM journalentry WHERE id = ?", journalId);
            if (selected.size() != 1) throw new SQLException("This journal entry no longer exists. Refresh the ledger.");
            Map<String, String> row = selected.get(0);
            String type = row.get("transaction_type");
            if ("payments".equals(type) && row.get("transaction_id") != null) {
                return load(con, "transaction", row.get("transaction_id"), false);
            }
            if ("direct".equals(type)) {
                if (row.get("transaction_id") != null) throw new SQLException("This direct journal has an unexpected transaction link; reconcile it before deletion.");
                String group = row.get("journal_group_id");
                if (group == null || group.isBlank()) throw new SQLException("This journal has no group reference. Pair it before deleting; individual lines cannot be safely deleted.");
                return load(con, "direct journal group", group, false);
            }
            throw new IllegalArgumentException("Sale, purchase and opening-balance journals cannot be deleted here. Use the corresponding bill or party correction flow.");
        }
    }

    public static Plan previewTransaction(long transactionId) throws SQLException {
        try (Connection con = MyClass.createConnection()) {
            return load(con, "transaction", Long.toString(transactionId), false);
        }
    }

    private static List<Map<String, String>> rows(Connection con, String sql, Object key) throws SQLException {
        List<Map<String, String>> result = new ArrayList<>();
        try (PreparedStatement statement = con.prepareStatement(sql)) {
            statement.setObject(1, key);
            try (ResultSet rs = statement.executeQuery()) {
                ResultSetMetaData metadata = rs.getMetaData();
                while (rs.next()) {
                    Map<String, String> row = new LinkedHashMap<>();
                    for (int i = 1; i <= metadata.getColumnCount(); i++) row.put(metadata.getColumnLabel(i), rs.getString(i));
                    result.add(Collections.unmodifiableMap(row));
                }
            }
        }
        return List.copyOf(result);
    }

    private static Plan load(Connection con, String kind, String key, boolean lock) throws SQLException {
        String suffix = lock ? " FOR UPDATE" : "";
        Map<String, String> transaction = Map.of();
        List<Map<String, String>> journals;
        if ("transaction".equals(kind)) {
            List<Map<String, String>> payments = rows(con, "SELECT * FROM transactions WHERE transaction_id = ?" + suffix, key);
            if (payments.size() != 1) throw new SQLException("This transaction no longer exists. Refresh the ledger.");
            transaction = payments.get(0);
            journals = rows(con, "SELECT * FROM journalentry WHERE transaction_id = ? ORDER BY id" + suffix, key);
        } else {
            journals = rows(con, "SELECT * FROM journalentry WHERE journal_group_id = ? ORDER BY id" + suffix, key);
        }
        Plan plan = new Plan(kind, key, transaction, journals);
        validate(plan);
        return plan;
    }

    private static BigDecimal amount(Map<String, String> row, String column) {
        return new BigDecimal(Objects.toString(row.get(column), "0"));
    }

    private static void validate(Plan plan) throws SQLException {
        if (plan.journals.size() < 2) throw new SQLException("The full journal pair/group is missing. Reconcile it before deleting.");
        BigDecimal debit = BigDecimal.ZERO, credit = BigDecimal.ZERO;
        String date = plan.journals.get(0).get("date");
        for (Map<String, String> row : plan.journals) {
            if (!Objects.equals(date, row.get("date"))) throw new SQLException("Journal group dates disagree; reconcile before deletion.");
            BigDecimal dr = amount(row, "debit"), cr = amount(row, "credit");
            if (dr.signum() < 0 || cr.signum() < 0 || (dr.signum() > 0 && cr.signum() > 0)) throw new SQLException("Invalid journal amounts; reconcile before deletion.");
            debit = debit.add(dr); credit = credit.add(cr);
            String expected = plan.transaction.isEmpty() ? "direct" : "payments";
            if (!expected.equals(row.get("transaction_type"))) throw new SQLException("This operation contains incompatible journal types.");
            if (plan.transaction.isEmpty() && row.get("transaction_id") != null) throw new SQLException("Direct journal has an unexpected transaction link.");
        }
        if (debit.compareTo(credit) != 0) throw new SQLException("Journal group is not balanced; reconcile before deletion.");
        if (!plan.transaction.isEmpty()) {
            BigDecimal signed = amount(plan.transaction, "amount");
            String party = plan.transaction.get("customer_name");
            if (plan.journals.size() != 2 || party == null) throw new SQLException("Unexpected payment journal structure; reconcile before deletion.");
            if ("Cash".equals(party)) {
                if (plan.journals.stream().anyMatch(row -> !"Cash".equals(row.get("accountname")))
                        || debit.compareTo(signed.abs()) != 0 || !Objects.equals(date, plan.transaction.get("date"))) {
                    throw new SQLException("Cash-party transaction journal values disagree.");
                }
                return;
            }
            BigDecimal partyNet = BigDecimal.ZERO, cashNet = BigDecimal.ZERO;
            for (Map<String, String> row : plan.journals) {
                BigDecimal net = amount(row, "debit").subtract(amount(row, "credit"));
                if (party.equals(row.get("accountname"))) partyNet = partyNet.add(net);
                else if ("Cash".equals(row.get("accountname"))) cashNet = cashNet.add(net);
                else throw new SQLException("Payment journal account does not match its transaction.");
            }
            if (partyNet.compareTo(signed.negate()) != 0 || cashNet.compareTo(signed) != 0
                    || !Objects.equals(date, plan.transaction.get("date"))) throw new SQLException("Payment and journal values disagree; reconcile before deletion.");
        }
    }

    private static Map<String, BigDecimal> balanceReversals(Plan plan) {
        Map<String, BigDecimal> changes = new TreeMap<>();
        if (!plan.transaction.isEmpty()) {
            changes.put(plan.transaction.get("customer_name"), amount(plan.transaction, "amount"));
        } else {
            for (Map<String, String> row : plan.journals) changes.merge(row.get("accountname"),
                    amount(row, "credit").subtract(amount(row, "debit")), BigDecimal::add);
        }
        return changes;
    }

    public static final class UnknownEditOutcomeException extends SQLException {
        public UnknownEditOutcomeException(Throwable cause) { super("Entry edit outcome is uncertain. Check the entry before retrying.", cause); }
    }

    /** One editable figure represents a complete debit/credit pair, never a single journal line. */
    public static BigDecimal editableAmount(Plan plan) throws SQLException {
        validate(plan);
        if (plan.journals.size() != 2) throw new SQLException("Amount editing currently supports a two-line journal pair only.");
        long debits = plan.journals.stream().filter(row -> amount(row, "debit").signum() > 0).count();
        long credits = plan.journals.stream().filter(row -> amount(row, "credit").signum() > 0).count();
        if (debits != 1 || credits != 1) throw new SQLException("The entry has no unambiguous debit/credit direction. Reconcile it before editing.");
        return plan.journals.stream().map(row -> amount(row, "debit")).reduce(BigDecimal.ZERO, BigDecimal::add);
    }

    public static Path editAmount(Plan preview, BigDecimal requested) throws SQLException {
        if (requested == null) throw new IllegalArgumentException("Enter an amount.");
        BigDecimal revised;
        try { revised = requested.setScale(2, java.math.RoundingMode.UNNECESSARY); }
        catch (ArithmeticException invalid) { LogUtils.logError(invalid); throw new IllegalArgumentException("Use no more than two decimal places.", invalid); }
        if (revised.signum() <= 0 || revised.precision() > 15) throw new IllegalArgumentException("Enter an amount greater than zero within 13 whole digits and 2 decimal places.");
        editableAmount(preview);
        boolean commitStarted = false, committed = false;
        Path audit = null;
        try (Connection con = MyClass.createConnection()) {
            try {
                con.setAutoCommit(false);
                Plan locked = load(con, preview.kind, preview.key, true);
                if (!locked.equals(preview)) throw new SQLException("The entry changed while the dialog was open. Refresh and reopen it.");
                editableAmount(locked);
                Path folder = Path.of("logs", "entryEdits");
                Files.createDirectories(folder);
                audit = folder.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + "_" + UUID.randomUUID() + ".log");
                String user = MyClass.login == null ? "unknown" : MyClass.login.getLoginID();
                Files.writeString(audit, "Status: PENDING\nUser: " + user + "\nOriginal: " + locked
                        + "\nRevised amount: " + revised.toPlainString() + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
                Map<String, BigDecimal> changes = new TreeMap<>();
                if (!locked.transaction.isEmpty()) {
                    BigDecimal old = amount(locked.transaction, "amount");
                    BigDecimal signed = old.signum() < 0 ? revised.negate() : revised;
                    changes.put(locked.transaction.get("customer_name"), old.subtract(signed));
                    try (PreparedStatement update = con.prepareStatement("UPDATE transactions SET amount = ? WHERE transaction_id = ?")) {
                        update.setBigDecimal(1, signed); update.setString(2, locked.key);
                        if (update.executeUpdate() != 1) throw new SQLException("Transaction changed while saving.");
                    }
                }
                try (PreparedStatement update = con.prepareStatement("UPDATE journalentry SET debit = ?, credit = ? WHERE id = ?")) {
                    for (Map<String, String> row : locked.journals) {
                        BigDecimal debit = amount(row, "debit").signum() > 0 ? revised : BigDecimal.ZERO;
                        BigDecimal credit = amount(row, "credit").signum() > 0 ? revised : BigDecimal.ZERO;
                        if (locked.transaction.isEmpty()) {
                            BigDecimal difference = debit.subtract(credit)
                                    .subtract(amount(row, "debit").subtract(amount(row, "credit")));
                            changes.merge(row.get("accountname"), difference, BigDecimal::add);
                        }
                        update.setBigDecimal(1, debit); update.setBigDecimal(2, credit); update.setString(3, row.get("id"));
                        if (update.executeUpdate() != 1) throw new SQLException("Journal changed while saving.");
                    }
                }
                for (Map.Entry<String, BigDecimal> change : changes.entrySet()) {
                    try (PreparedStatement update = con.prepareStatement("UPDATE customers SET balance = COALESCE(balance, 0) + ? WHERE customer_name = ?")) {
                        update.setBigDecimal(1, change.getValue()); update.setString(2, change.getKey());
                        int count = update.executeUpdate();
                        if (count != 1 && (count != 0 || !CONSTANTS.BUILT_IN_LEDGER_ACCOUNTS.contains(change.getKey()))) throw new SQLException("Party '" + change.getKey() + "' no longer exists.");
                    }
                }
                commitStarted = true;
                con.commit();
                committed = true;
                auditStatus(audit, "COMMITTED");
            } catch (SQLException | IOException | RuntimeException failure) {
                LogUtils.logError(failure);
                if (commitStarted) {
                    auditStatus(audit, "UNKNOWN - check database before retrying");
                    abort(con, failure);
                    throw new UnknownEditOutcomeException(failure);
                }
                try { con.rollback(); }
                catch (SQLException | RuntimeException rollbackFailure) {
                    LogUtils.logError(rollbackFailure);
                    failure.addSuppressed(rollbackFailure);
                    auditStatus(audit, "UNKNOWN - rollback failed");
                    abort(con, failure);
                    throw new UnknownEditOutcomeException(failure);
                }
                auditStatus(audit, "ROLLED BACK");
                if (failure instanceof SQLException sql) throw sql;
                throw new SQLException("Entry changes were not saved. " + failure.getMessage(), failure);
            }
        } catch (SQLException | RuntimeException failure) {
            if (!committed) throw failure;
            LogUtils.logError(failure);
        }
        return audit;
    }
    public static Path delete(Plan preview) throws SQLException {
        boolean commitStarted = false, committed = false;
        Path audit = null;
        try (Connection con = MyClass.createConnection()) {
            try {
                con.setAutoCommit(false);
                Plan locked = load(con, preview.kind, preview.key, true);
                if (!locked.equals(preview)) throw new SQLException("The entry changed since confirmation. Refresh and review it again.");
                Path folder = Path.of("logs", "entryDeletions");
                Files.createDirectories(folder);
                audit = folder.resolve(LocalDateTime.now().format(DateTimeFormatter.ofPattern("yyyy-MM-dd_HH-mm-ss")) + "_" + UUID.randomUUID() + ".log");
                String user = MyClass.login == null ? "unknown" : MyClass.login.getLoginID();
                Files.writeString(audit, "Status: PENDING\nUser: " + user + "\nSnapshot: " + locked + "\n", StandardCharsets.UTF_8, StandardOpenOption.CREATE_NEW);
                for (Map.Entry<String, BigDecimal> change : balanceReversals(locked).entrySet()) {
                    try (PreparedStatement update = con.prepareStatement("UPDATE customers SET balance = COALESCE(balance, 0) + ? WHERE customer_name = ?")) {
                        update.setBigDecimal(1, change.getValue()); update.setString(2, change.getKey());
                        int count = update.executeUpdate();
                        if (count != 1 && (count != 0 || !CONSTANTS.BUILT_IN_LEDGER_ACCOUNTS.contains(change.getKey()))) throw new SQLException("Party '" + change.getKey() + "' no longer exists.");
                    }
                }
                try (PreparedStatement remove = con.prepareStatement("DELETE FROM journalentry WHERE " + (locked.transaction.isEmpty() ? "journal_group_id" : "transaction_id") + " = ?")) {
                    remove.setString(1, locked.key);
                    if (remove.executeUpdate() != locked.journals.size()) throw new SQLException("Journal rows changed during deletion.");
                }
                if (!locked.transaction.isEmpty()) {
                    try (PreparedStatement remove = con.prepareStatement("DELETE FROM transactions WHERE transaction_id = ?")) {
                        remove.setString(1, locked.key);
                        if (remove.executeUpdate() != 1) throw new SQLException("Transaction changed during deletion.");
                    }
                }
                commitStarted = true;
                con.commit();
                committed = true;
                auditStatus(audit, "COMMITTED");
            } catch (SQLException | IOException | RuntimeException failure) {
                LogUtils.logError(failure);
                if (commitStarted) {
                    auditStatus(audit, "UNKNOWN - check database before retrying");
                    abort(con, failure);
                    throw new UnknownOutcomeException(failure);
                }
                try { con.rollback(); }
                catch (SQLException | RuntimeException rollbackFailure) {
                    LogUtils.logError(rollbackFailure);
                    failure.addSuppressed(rollbackFailure);
                    auditStatus(audit, "UNKNOWN - rollback failed");
                    abort(con, failure);
                    throw new UnknownOutcomeException(failure);
                }
                auditStatus(audit, "ROLLED BACK");
                if (failure instanceof SQLException sql) throw sql;
                throw new SQLException("Deletion was not saved. " + failure.getMessage(), failure);
            }
        } catch (SQLException | RuntimeException failure) {
            if (!committed) throw failure;
            LogUtils.logError(failure); // Confirmed deletion survives connection cleanup failure.
        }
        return audit;
    }

    private static void abort(Connection con, Exception failure) {
        try { con.abort(Runnable::run); }
        catch (SQLException | RuntimeException abortFailure) { LogUtils.logError(abortFailure); failure.addSuppressed(abortFailure); }
        finally {
            try { con.close(); }
            catch (SQLException | RuntimeException closeFailure) { LogUtils.logError(closeFailure); failure.addSuppressed(closeFailure); }
        }
    }

    private static void auditStatus(Path audit, String status) {
        if (audit == null) return;
        try { Files.writeString(audit, "Status: " + status + "\n", StandardCharsets.UTF_8, StandardOpenOption.APPEND); }
        catch (IOException | RuntimeException failure) { LogUtils.logError(failure); }
    }
}

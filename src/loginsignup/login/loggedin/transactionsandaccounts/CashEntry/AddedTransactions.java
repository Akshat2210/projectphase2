package loginsignup.login.loggedin.transactionsandaccounts.CashEntry;

import javax.swing.*;
import javax.swing.table.DefaultTableModel;

public class AddedTransactions extends JFrame {
    private JPanel panel;
    private JTable transactionTable;

    public AddedTransactions() {
    }

    public void init() {
        setContentPane(panel);
        setExtendedState(JFrame.MAXIMIZED_BOTH);
        setDefaultCloseOperation(EXIT_ON_CLOSE);

    }

    public void setTableModel(DefaultTableModel model) {
        transactionTable.setModel(model);
    }
}

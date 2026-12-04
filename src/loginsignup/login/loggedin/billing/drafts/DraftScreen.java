package loginsignup.login.loggedin.billing.drafts;

import loginsignup.login.loggedin.billing.BillingScreen;
import loginsignup.login.loggedin.billing.drafts.saleDraft.SaleDraft;

import javax.swing.*;

public class DraftScreen extends JFrame {
    private JPanel panel;
    private JButton backButton;
    private JButton saleDraftButton;
    private JButton purchaseDraftButton;
    private final BillingScreen parentWindow;

    public DraftScreen(BillingScreen parentWindow) {
        this.parentWindow = parentWindow;
    }

    public void init() {
        setDefaultCloseOperation(JFrame.EXIT_ON_CLOSE);
        setTitle("Drafts");
        setContentPane(panel);
        pack();
        setExtendedState(JFrame.MAXIMIZED_BOTH);

        backButton.addActionListener(e -> {
            dispose();
            parentWindow.setVisible(true);
        });
        saleDraftButton.addActionListener(e -> {
            SaleDraft saleDraft = new SaleDraft(DraftScreen.this);
            saleDraft.init();
            saleDraft.setVisible(true);
            setVisible(false);
        });
    }
}


import java.awt.Color;
import java.awt.Desktop;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Frame;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.io.IOException;
import java.net.URI;
import java.util.LinkedHashMap;
import java.util.Map;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.KeyStroke;
import javax.swing.SwingConstants;
import javax.swing.SwingWorker;
import javax.swing.UIManager;
import javax.swing.WindowConstants;

final class SetupDialog {

    private static final Color ERROR = new Color(0xb3261e);
    private static final String WIDTH = "<html><body style='width:380px'>";

    private final JDialog dialog;
    private final JPasswordField groqField = new JPasswordField(28);
    private final JPasswordField urlscanField = new JPasswordField(28);
    private final JLabel status = new JLabel(" ");
    private final JButton save = new JButton("Save");
    private final String savedGroq = AppSettings.get("GROQ_API_KEY");
    private boolean saved;

    private SetupDialog(Frame owner, boolean firstRun) {
        dialog = new JDialog(owner, "URLSense: API keys", true);
        dialog.setDefaultCloseOperation(WindowConstants.DISPOSE_ON_CLOSE);

        String intro = (firstRun
                ? "URLSense needs a free Groq API key to judge links.<br><br>"
                : "Paste a new key to replace a saved one. Leave a box empty to keep what is saved.<br><br>")
                + "Keys are stored only on this computer, in " + escape(AppSettings.configFile().toString())
                + ", and are sent only to Groq and urlscan.io.";

        JLabel groqLabel = new JLabel(savedGroq == null ? "Groq API key (required)" : "Groq API key");
        groqLabel.setLabelFor(groqField);
        JLabel urlscanLabel = new JLabel("urlscan.io API key (optional)");
        urlscanLabel.setLabelFor(urlscanField);

        boolean hasUrlscan = AppSettings.get("URLSCAN_API_KEY") != null;
        JLabel groqHint = hint(savedGroq != null ? "A key is saved. Leave empty to keep it." : " ");
        JLabel urlscanHint = hint(hasUrlscan
                ? "A key is saved. Leave empty to keep it."
                : "Only used for the last, optional scan when a link is still unsure.");

        char defaultEcho = groqField.getEchoChar();
        JCheckBox show = new JCheckBox("Show keys");
        show.addActionListener(e -> {
            char c = show.isSelected() ? (char) 0 : defaultEcho;
            groqField.setEchoChar(c);
            urlscanField.setEchoChar(c);
        });

        status.setVerticalAlignment(SwingConstants.TOP);
        status.setPreferredSize(new Dimension(400, 46));

        JButton cancel = new JButton(firstRun ? "Skip for now" : "Cancel");
        cancel.addActionListener(e -> dialog.dispose());
        save.addActionListener(e -> onSave());

        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.add(cancel);
        buttons.add(save);

        JPanel form = new JPanel(new GridBagLayout());
        form.setBorder(BorderFactory.createEmptyBorder(16, 16, 16, 16));
        GridBagConstraints c = new GridBagConstraints();
        c.gridx = 0;
        c.fill = GridBagConstraints.HORIZONTAL;
        c.weightx = 1;
        c.anchor = GridBagConstraints.WEST;

        String steps = "<b>How to get a free Groq key</b><br>"
                + "1. Go to console.groq.com/keys and sign up or log in. It's free.<br>"
                + "2. Click <b>Create API Key</b> and give it any name, like URLSense.<br>"
                + "3. Copy the key. It starts with gsk_ and Groq only shows it once.<br>"
                + "4. Paste it in the box below.";

        JButton openGroq = null;
        if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) {
            openGroq = new JButton("Open the Groq keys page");
            openGroq.addActionListener(e -> {
                try {
                    Desktop.getDesktop().browse(URI.create("https://console.groq.com/keys"));
                } catch (Exception ex) {
                    showError("Couldn't open your browser. Go to console.groq.com/keys yourself.");
                }
            });
        }

        int row = 0;
        c.gridy = row++;
        c.insets = new Insets(0, 0, 12, 0);
        form.add(new JLabel(WIDTH + intro), c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 8, 0);
        form.add(new JLabel(WIDTH + steps), c);
        if (openGroq != null) {
            c.gridy = row++;
            c.insets = new Insets(0, 0, 14, 0);
            c.fill = GridBagConstraints.NONE;
            form.add(openGroq, c);
            c.fill = GridBagConstraints.HORIZONTAL;
        }
        c.gridy = row++;
        c.insets = new Insets(0, 0, 3, 0);
        form.add(groqLabel, c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 2, 0);
        form.add(groqField, c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 12, 0);
        form.add(groqHint, c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 3, 0);
        form.add(urlscanLabel, c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 2, 0);
        form.add(urlscanField, c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 8, 0);
        form.add(urlscanHint, c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 4, 0);
        form.add(show, c);
        c.gridy = row++;
        c.insets = new Insets(0, 0, 8, 0);
        form.add(status, c);
        c.gridy = row;
        c.insets = new Insets(0, 0, 0, 0);
        form.add(buttons, c);

        dialog.setContentPane(form);
        dialog.getRootPane().setDefaultButton(save);
        dialog.getRootPane().registerKeyboardAction(e -> dialog.dispose(),
                KeyStroke.getKeyStroke("ESCAPE"), JComponent.WHEN_IN_FOCUSED_WINDOW);
        dialog.pack();
        dialog.setResizable(false);
    }

    static boolean show(Frame owner, boolean firstRun) {
        SetupDialog d = new SetupDialog(owner, firstRun);
        d.dialog.setLocationRelativeTo(owner);
        d.dialog.setVisible(true);
        return d.saved;
    }

    private void onSave() {
        String groq = new String(groqField.getPassword()).trim();
        String urlscan = new String(urlscanField.getPassword()).trim();

        String problem = null;
        if (groq.isEmpty() && savedGroq == null) {
            problem = "Enter your Groq API key.";
        } else if (!groq.isEmpty()) {
            problem = AppSettings.keyFormatProblem(groq);
        }
        if (problem == null && !urlscan.isEmpty()) {
            problem = AppSettings.keyFormatProblem(urlscan);
        }
        if (problem != null) {
            showError(problem);
            return;
        }
        if (groq.isEmpty()) {
            persist(groq, urlscan);
            return;
        }

        setBusy(true);
        status.setForeground(UIManager.getColor("Label.foreground"));
        status.setText(WIDTH + "Checking the key with Groq...");
        new SwingWorker<AppSettings.KeyCheck, Void>() {
            @Override
            protected AppSettings.KeyCheck doInBackground() {
                return AppSettings.testGroqKey(groq);
            }

            @Override
            protected void done() {
                setBusy(false);
                AppSettings.KeyCheck check;
                try {
                    check = get();
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    return;
                } catch (Exception e) {
                    check = new AppSettings.KeyCheck(AppSettings.Status.UNREACHABLE, "The check failed unexpectedly.");
                }
                switch (check.status()) {
                    case OK ->
                        persist(groq, urlscan);
                    case REJECTED ->
                        showError(check.message());
                    case UNREACHABLE -> {
                        status.setText(" ");
                        int pick = JOptionPane.showConfirmDialog(dialog,
                                check.message() + "\n\nThe key couldn't be checked. Save it anyway?",
                                "Couldn't check the key", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE);
                        if (pick == JOptionPane.YES_OPTION) {
                            persist(groq, urlscan);
                        }
                    }
                }
            }
        }.execute();
    }

    private void persist(String groq, String urlscan) {
        Map<String, String> updates = new LinkedHashMap<>();
        if (!groq.isEmpty()) {
            updates.put("GROQ_API_KEY", groq);
        }
        if (!urlscan.isEmpty()) {
            updates.put("URLSCAN_API_KEY", urlscan);
        }
        try {
            if (!updates.isEmpty()) {
                AppSettings.save(updates);
            }
            saved = !updates.isEmpty();
            groqField.setText("");
            urlscanField.setText("");
            dialog.dispose();
        } catch (IOException e) {
            showError("Couldn't save the keys: " + e.getMessage());
        }
    }

    private void setBusy(boolean busy) {
        save.setEnabled(!busy);
        groqField.setEnabled(!busy);
        urlscanField.setEnabled(!busy);
    }

    private void showError(String message) {
        status.setForeground(ERROR);
        status.setText(WIDTH + escape(message));
    }

    private static JLabel hint(String text) {
        JLabel l = new JLabel(text);
        l.setFont(l.getFont().deriveFont(Font.PLAIN, l.getFont().getSize2D() - 1f));
        Color muted = UIManager.getColor("Label.disabledForeground");
        if (muted != null) {
            l.setForeground(muted);
        }
        return l;
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;");
    }
}

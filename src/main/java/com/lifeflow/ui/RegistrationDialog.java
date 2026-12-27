package com.lifeflow.ui;

import com.lifeflow.account.AccountSession;
import com.lifeflow.account.LocalAccountService;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.UserRole;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.util.Arrays;
import java.util.Objects;
import java.util.Optional;

/**
 * 创建保存在本机 SQLite 数据库中的普通成员账号。
 */
public final class RegistrationDialog extends JDialog {
    private final LocalAccountService accountService;
    private final JTextField usernameField = new JTextField(24);
    private final JTextField displayNameField = new JTextField(24);
    private final JPasswordField passwordField = new JPasswordField(24);
    private final JPasswordField confirmPasswordField = new JPasswordField(24);
    private final JLabel errorLabel = new JLabel(" ");
    private final AppButton registerButton =
            new AppButton("注册并登录", AppButton.Style.PRIMARY);
    private final AppButton cancelButton =
            new AppButton("取消", AppButton.Style.GHOST);
    private AccountSession registeredSession;

    private RegistrationDialog(Window owner, LocalAccountService accountService) {
        super(owner, "注册本地账号", ModalityType.APPLICATION_MODAL);
        this.accountService = Objects.requireNonNull(accountService, "accountService");
        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setContentPane(createContent());
        pack();
        setMinimumSize(new Dimension(500, 470));
        setResizable(false);
        setLocationRelativeTo(owner);

        getRootPane().setDefaultButton(registerButton);
        getRootPane().registerKeyboardAction(event -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        registerButton.addActionListener(event -> register());
        cancelButton.addActionListener(event -> dispose());
    }

    public static Optional<AccountSession> show(
            Window owner, LocalAccountService accountService) {
        RegistrationDialog dialog = new RegistrationDialog(owner, accountService);
        dialog.setVisible(true);
        return Optional.ofNullable(dialog.registeredSession);
    }

    private JPanel createContent() {
        JPanel root = new JPanel(new BorderLayout(0, 18));
        root.setBackground(UiTheme.SURFACE);
        root.setBorder(UiTheme.padding(24, 30, 20, 30));

        JPanel heading = new JPanel();
        heading.setOpaque(false);
        heading.setLayout(new BoxLayout(heading, BoxLayout.Y_AXIS));
        JLabel title = UiTheme.label("注册本地账号", Font.BOLD, 22, UiTheme.TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel subtitle = UiTheme.label(
                "账号只保存在当前电脑的 SQLite 数据库中，新账号为普通成员。",
                Font.PLAIN, 13, UiTheme.TEXT_MUTED);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.add(title);
        heading.add(Box.createVerticalStrut(6));
        heading.add(subtitle);
        root.add(heading, BorderLayout.NORTH);

        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        addField(form, "用户名", "3-32 位字母、数字、点、横线或下划线", usernameField);
        addField(form, "显示名称", "用于负责人和统计中显示", displayNameField);
        addField(form, "密码", "至少 6 个字符", passwordField);
        addField(form, "确认密码", "再次输入密码", confirmPasswordField);
        root.add(form, BorderLayout.CENTER);

        errorLabel.setFont(UiTheme.font(Font.PLAIN, 12));
        errorLabel.setForeground(UiTheme.DANGER);
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setOpaque(false);
        footer.add(errorLabel, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);
        actions.add(cancelButton);
        actions.add(registerButton);
        footer.add(actions, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);
        return root;
    }

    private void addField(JPanel form, String label, String hint, JTextField field) {
        JLabel title = UiTheme.label(label, Font.BOLD, 12, UiTheme.TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(title);
        form.add(Box.createVerticalStrut(5));
        styleInput(field);
        form.add(field);
        JLabel description = UiTheme.label(hint, Font.PLAIN, 11, UiTheme.TEXT_MUTED);
        description.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(Box.createVerticalStrut(4));
        form.add(description);
        form.add(Box.createVerticalStrut(12));
    }

    private void styleInput(JTextField field) {
        field.setFont(UiTheme.font(Font.PLAIN, 14));
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        field.setMaximumSize(new Dimension(Integer.MAX_VALUE, 36));
        field.setPreferredSize(new Dimension(420, 36));
        field.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createLineBorder(UiTheme.BORDER),
                UiTheme.padding(5, 8, 5, 8)));
    }

    private void register() {
        errorLabel.setText(" ");
        char[] password = passwordField.getPassword();
        char[] confirmation = confirmPasswordField.getPassword();
        try {
            if (!Arrays.equals(password, confirmation)) {
                errorLabel.setText("两次输入的密码不一致");
                confirmPasswordField.selectAll();
                confirmPasswordField.requestFocusInWindow();
                return;
            }
            ServiceResult<AccountSession> result = accountService.register(
                    usernameField.getText(),
                    new String(password),
                    displayNameField.getText(),
                    UserRole.MEMBER);
            if (!result.isOk()) {
                errorLabel.setText(result.getMessage());
                usernameField.requestFocusInWindow();
                return;
            }
            registeredSession = result.getValue();
            dispose();
        } catch (RuntimeException exception) {
            errorLabel.setText("注册失败：" + exception.getMessage());
        } finally {
            Arrays.fill(password, '\0');
            Arrays.fill(confirmation, '\0');
        }
    }
}

package com.lifeflow.ui;

import com.lifeflow.ApplicationRuntime;
import com.lifeflow.account.AccountSession;
import com.lifeflow.account.AccountSummary;
import com.lifeflow.account.LocalAccountService;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.User;
import com.lifeflow.model.UserRole;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPasswordField;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.SwingUtilities;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.GridBagLayout;
import java.awt.GridLayout;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.io.IOException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * 登录窗口：校验通过后打开主界面。
 */
public final class LoginFrame extends JFrame {
    private final LocalAccountService accountService;
    private final int notificationPort;
    private final JTextField usernameField = new JTextField(20);
    private final JPasswordField passwordField = new JPasswordField(20);
    private final JLabel errorLabel = new JLabel(" ");
    private final AppButton loginButton = new AppButton("登录", AppButton.Style.PRIMARY);
    private final AppButton passwordlessButton =
            new AppButton("免密登录", AppButton.Style.SECONDARY);
    private final AppButton registerButton =
            new AppButton("注册账号", AppButton.Style.GHOST);

    public LoginFrame(LocalAccountService accountService, int notificationPort) {
        this.accountService = accountService;
        this.notificationPort = notificationPort;
        setTitle("LifeFlow DDL - 登录");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(780, 540));
        setSize(880, 620);
        setLocationRelativeTo(null);
        setContentPane(createContent());
        getRootPane().setDefaultButton(loginButton);
        loginButton.addActionListener(event -> login());
        passwordlessButton.addActionListener(event -> passwordlessLogin());
        registerButton.addActionListener(event -> registerAccount());
        addDocumentListener(usernameField);
        addDocumentListener(passwordField);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                usernameField.requestFocusInWindow();
            }
        });
    }

    private JPanel createContent() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(UiTheme.SURFACE);
        root.add(createBrandPanel(), BorderLayout.WEST);
        root.add(createFormPanel(), BorderLayout.CENTER);
        return root;
    }

    private JPanel createBrandPanel() {
        JPanel brand = new JPanel(new GridBagLayout());
        brand.setBackground(UiTheme.PRIMARY_DARK);
        brand.setPreferredSize(new Dimension(350, 0));

        JPanel text = new JPanel();
        text.setOpaque(false);
        text.setLayout(new BoxLayout(text, BoxLayout.Y_AXIS));

        JLabel title = UiTheme.label("LifeFlow DDL", Font.BOLD, 34, Color.WHITE);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel subtitle = UiTheme.label("课程截止日期与协作任务管理", Font.PLAIN, 15,
                new Color(0xBFDBFE));
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);

        text.add(title);
        text.add(Box.createVerticalStrut(8));
        text.add(subtitle);
        text.add(Box.createVerticalStrut(34));
        text.add(feature("按截止时间查看课程任务", Component.LEFT_ALIGNMENT));
        text.add(Box.createVerticalStrut(10));
        text.add(feature("快速新建、完成、恢复和筛选任务", Component.LEFT_ALIGNMENT));
        text.add(Box.createVerticalStrut(10));
        text.add(feature("数据保存在本地 SQLite 数据库中", Component.LEFT_ALIGNMENT));
        text.add(Box.createVerticalStrut(42));
        text.add(feature("Java 17 · Swing · SQLite", Component.LEFT_ALIGNMENT));

        brand.add(text);
        return brand;
    }

    private JLabel feature(String text, float alignment) {
        JLabel label = UiTheme.label("·  " + text, Font.PLAIN, 13,
                new Color(0xDBEAFE));
        label.setAlignmentX(alignment);
        return label;
    }

    private JPanel createFormPanel() {
        JPanel outer = new JPanel(new GridBagLayout());
        outer.setBackground(UiTheme.SURFACE);

        JPanel form = new JPanel();
        form.setOpaque(false);
        form.setLayout(new BoxLayout(form, BoxLayout.Y_AXIS));
        form.setPreferredSize(new Dimension(330, 500));

        JLabel welcome = UiTheme.label("欢迎回来", Font.BOLD, 26, UiTheme.TEXT);
        welcome.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel intro = UiTheme.label("登录后管理你的课程任务与截止日期", Font.PLAIN, 13,
                UiTheme.TEXT_MUTED);
        intro.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(welcome);
        form.add(Box.createVerticalStrut(8));
        form.add(intro);
        form.add(Box.createVerticalStrut(26));

        form.add(fieldLabel("用户名"));
        configureInput(usernameField);
        form.add(usernameField);
        form.add(Box.createVerticalStrut(14));

        form.add(fieldLabel("密码"));
        configureInput(passwordField);
        form.add(passwordField);
        form.add(Box.createVerticalStrut(6));

        errorLabel.setFont(UiTheme.font(Font.PLAIN, 12));
        errorLabel.setForeground(UiTheme.DANGER);
        errorLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        form.add(errorLabel);
        form.add(Box.createVerticalStrut(10));

        loginButton.setAlignmentX(Component.LEFT_ALIGNMENT);
        loginButton.setPreferredSize(new Dimension(330, 42));
        loginButton.setMaximumSize(new Dimension(330, 42));
        form.add(loginButton);
        form.add(Box.createVerticalStrut(10));

        JPanel additionalActions = new JPanel(new GridLayout(1, 2, 8, 0));
        additionalActions.setOpaque(false);
        additionalActions.setAlignmentX(Component.LEFT_ALIGNMENT);
        additionalActions.setPreferredSize(new Dimension(330, 38));
        additionalActions.setMaximumSize(new Dimension(330, 38));
        additionalActions.add(passwordlessButton);
        additionalActions.add(registerButton);
        form.add(additionalActions);
        form.add(Box.createVerticalStrut(16));

        CardPanel demo = new CardPanel(null, UiTheme.SURFACE_ALT, UiTheme.BORDER, 12);
        demo.setLayout(new BoxLayout(demo, BoxLayout.Y_AXIS));
        demo.setBorder(UiTheme.padding(12, 14, 12, 14));
        demo.setAlignmentX(Component.LEFT_ALIGNMENT);
        demo.setMaximumSize(new Dimension(330, 92));
        JLabel demoTitle = UiTheme.label("演示账号", Font.BOLD, 12, UiTheme.TEXT_MUTED);
        demoTitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        JTextArea admin = selectableCredential("管理员   demo-admin / Admin123");
        JTextArea member = selectableCredential("成员      demo-member / Member123");
        demo.add(demoTitle);
        demo.add(Box.createVerticalStrut(4));
        demo.add(admin);
        demo.add(Box.createVerticalStrut(2));
        demo.add(member);
        form.add(demo);

        outer.add(form);
        return outer;
    }

    private JTextArea selectableCredential(String text) {
        JTextArea area = new JTextArea(text);
        area.setEditable(false);
        area.setEnabled(true);
        area.setFocusable(true);
        area.setLineWrap(false);
        area.setWrapStyleWord(false);
        area.setOpaque(false);
        area.setBorder(null);
        area.setFont(UiTheme.font(Font.PLAIN, 12));
        area.setForeground(UiTheme.TEXT);
        area.setSelectionColor(UiTheme.PRIMARY_DARK);
        area.setSelectedTextColor(Color.WHITE);
        area.setAlignmentX(Component.LEFT_ALIGNMENT);
        area.setPreferredSize(new Dimension(290, 22));
        area.setMaximumSize(new Dimension(290, 22));
        area.setToolTipText("可左键拖动选择，然后按 Ctrl+C 复制");
        return area;
    }

    private JLabel fieldLabel(String text) {
        JLabel label = UiTheme.label(text, Font.BOLD, 12, UiTheme.TEXT);
        label.setAlignmentX(Component.LEFT_ALIGNMENT);
        label.setBorder(UiTheme.padding(0, 0, 6, 0));
        return label;
    }

    private void configureInput(JTextField field) {
        field.setFont(UiTheme.font(Font.PLAIN, 14));
        field.setMaximumSize(new Dimension(330, 36));
        field.setPreferredSize(new Dimension(330, 36));
        field.setAlignmentX(Component.LEFT_ALIGNMENT);
        if (field.getBorder() == null) {
            field.setBorder(UiTheme.padding(4, 8, 4, 8));
        } else {
            field.setBorder(BorderFactory.createCompoundBorder(field.getBorder(),
                    UiTheme.padding(4, 8, 4, 8)));
        }
    }

    private void addDocumentListener(JTextField field) {
        field.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                clearError();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                clearError();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                clearError();
            }
        });
    }

    private void clearError() {
        if (!" ".equals(errorLabel.getText())) {
            errorLabel.setText(" ");
        }
    }

    private void login() {
        char[] password = passwordField.getPassword();
        try {
            ServiceResult<AccountSession> result = accountService.login(
                    usernameField.getText(), new String(password));
            if (!result.isOk()) {
                errorLabel.setText(result.getMessage());
                passwordField.selectAll();
                passwordField.requestFocusInWindow();
                return;
            }
            enterMain(result.getValue());
        } catch (RuntimeException exception) {
            errorLabel.setText("登录失败：" + exception.getMessage());
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private void passwordlessLogin() {
        try {
            List<AccountSummary> accounts = new ArrayList<AccountSummary>();
            for (AccountSummary summary : accountService.listAccounts()) {
                if (summary.user().isActive()) {
                    accounts.add(summary);
                }
            }
            if (accounts.isEmpty()) {
                errorLabel.setText("当前没有可用的本地账号，请先注册");
                return;
            }

            String[] choices = new String[accounts.size()];
            int initialIndex = 0;
            String typedUsername = usernameField.getText() == null
                    ? ""
                    : usernameField.getText().trim();
            for (int index = 0; index < accounts.size(); index++) {
                User user = accounts.get(index).user();
                String role = user.getRole() == UserRole.ADMIN
                        ? "管理员"
                        : "成员";
                choices[index] = user.getDisplayName() + "（" + user.getUsername()
                        + "） · " + role;
                if (!typedUsername.isEmpty()
                        && typedUsername.equalsIgnoreCase(user.getUsername())) {
                    initialIndex = index;
                }
            }
            String selected = (String) JOptionPane.showInputDialog(
                    this,
                    "选择要免密登录的本机账号：",
                    "本机免密登录",
                    JOptionPane.QUESTION_MESSAGE,
                    null,
                    choices,
                    choices[initialIndex]);
            if (selected == null) {
                return;
            }
            int selectedIndex = Arrays.asList(choices).indexOf(selected);
            if (selectedIndex < 0) {
                return;
            }
            ServiceResult<AccountSession> result = accountService
                    .loginWithoutPassword(accounts.get(selectedIndex).profileName());
            if (!result.isOk()) {
                errorLabel.setText(result.getMessage());
                return;
            }
            enterMain(result.getValue());
        } catch (RuntimeException exception) {
            errorLabel.setText("免密登录失败：" + exception.getMessage());
        }
    }

    private void registerAccount() {
        RegistrationDialog.show(this, accountService).ifPresent(this::enterMain);
    }

    private void enterMain(AccountSession session) {
        ApplicationRuntime runtime;
        try {
            runtime = ApplicationRuntime.start(
                    session.dataLayer(),
                    new SwingReminderNotifier(),
                    notificationPort);
        } catch (IOException | RuntimeException exception) {
            errorLabel.setText("账号数据服务启动失败：" + exception.getMessage());
            return;
        }
        Runtime.getRuntime().addShutdownHook(new Thread(
                runtime::close,
                "lifeflow-session-" + session.profileName() + "-shutdown"));
        System.out.println("LifeFlow 账号：" + session.user().getUsername()
                + "，本机通知接口："
                + runtime.notificationHttpServer().getEndpoint());
        MainFrame mainFrame = new MainFrame(
                session.dataLayer(),
                session.user(),
                accountService,
                runtime,
                notificationPort);
        dispose();
        mainFrame.setVisible(true);
    }

    public static void open(LocalAccountService accountService, int notificationPort) {
        SwingUtilities.invokeLater(
                () -> new LoginFrame(accountService, notificationPort).setVisible(true));
    }
}

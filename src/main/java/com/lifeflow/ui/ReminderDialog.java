package com.lifeflow.ui;

import com.lifeflow.DataLayer;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.Reminder;
import com.lifeflow.model.Task;
import com.lifeflow.model.TaskStatus;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListModel;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 查看、添加和取消单个任务的提醒。
 */
public final class ReminderDialog extends JDialog {
    private final DataLayer layer;
    private final Task task;
    private final DefaultListModel<String> listModel = new DefaultListModel<String>();
    private final JList<String> reminderList = new JList<String>(listModel);
    private final List<Reminder> reminders = new ArrayList<Reminder>();
    private final JLabel reminderCountLabel = new JLabel("已有提醒（0）");
    private final JTextField remindAtField =
            new HintTextField("例如 明天16:00、2026-12-30 16:00", 18);
    private final JLabel errorLabel = new JLabel(" ");
    private final AppButton chooseTimeButton =
            new AppButton("日历选择", AppButton.Style.SECONDARY);
    private final AppButton addButton = new AppButton("添加提醒", AppButton.Style.PRIMARY);
    private final AppButton cancelButton = new AppButton("取消选中提醒", AppButton.Style.DANGER);
    private final AppButton closeButton = new AppButton("关闭", AppButton.Style.GHOST);

    private ReminderDialog(Window owner, DataLayer layer, Task task) {
        super(owner, "任务提醒", ModalityType.APPLICATION_MODAL);
        this.layer = Objects.requireNonNull(layer, "layer");
        this.task = Objects.requireNonNull(task, "task");

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setContentPane(createContent());
        pack();
        setMinimumSize(new Dimension(560, 500));
        setResizable(false);
        setLocationRelativeTo(owner);

        getRootPane().setDefaultButton(addButton);
        getRootPane().registerKeyboardAction(event -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        chooseTimeButton.addActionListener(event -> chooseReminderTime());
        addButton.addActionListener(event -> addReminder());
        cancelButton.addActionListener(event -> cancelSelectedReminder());
        closeButton.addActionListener(event -> dispose());
        reminderList.addListSelectionListener(event -> updateButtons());

        remindAtField.setText(defaultReminderText());
        boolean canAdd = task.getStatus() == TaskStatus.PENDING;
        remindAtField.setEnabled(canAdd);
        chooseTimeButton.setEnabled(canAdd);
        addButton.setEnabled(canAdd);
        refreshReminders();
        remindAtField.requestFocusInWindow();
    }

    public static void show(Window owner, DataLayer layer, Task task) {
        ReminderDialog dialog = new ReminderDialog(owner, layer, task);
        dialog.setVisible(true);
    }

    private JPanel createContent() {
        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(UiTheme.SURFACE);
        root.setBorder(UiTheme.padding(22, 26, 18, 26));

        JPanel heading = new JPanel();
        heading.setOpaque(false);
        heading.setLayout(new BoxLayout(heading, BoxLayout.Y_AXIS));
        JLabel title = UiTheme.label("任务提醒", Font.BOLD, 22, UiTheme.TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.add(title);
        heading.add(Box.createVerticalStrut(8));

        JLabel taskLabel = UiTheme.label("任务：" + task.getTitle(),
                Font.BOLD, 13, UiTheme.TEXT);
        taskLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        taskLabel.setToolTipText(task.getTitle());
        heading.add(taskLabel);

        JLabel dueLabel = UiTheme.label(
                "截止时间：" + (task.getDueAt() == null
                        ? "未设置"
                        : UiSupport.formatDateTime(task.getDueAt())),
                Font.PLAIN, 12, UiTheme.TEXT_MUTED);
        dueLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.add(Box.createVerticalStrut(4));
        heading.add(dueLabel);

        if (task.getStatus() == TaskStatus.COMPLETED) {
            JLabel completedLabel = UiTheme.label(
                    "任务已完成，不能新增提醒；可以取消尚未发送的提醒。",
                    Font.PLAIN, 12, UiTheme.WARNING);
            completedLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
            heading.add(Box.createVerticalStrut(6));
            heading.add(completedLabel);
        }
        root.add(heading, BorderLayout.NORTH);

        JPanel inputPanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        inputPanel.setOpaque(false);
        inputPanel.add(UiTheme.label("提醒时间", Font.BOLD, 12, UiTheme.TEXT));
        remindAtField.setFont(UiTheme.font(Font.PLAIN, 13));
        styleInput(remindAtField);
        inputPanel.add(remindAtField);
        inputPanel.add(chooseTimeButton);
        inputPanel.add(addButton);

        JPanel listPanel = new JPanel(new BorderLayout(0, 8));
        listPanel.setOpaque(false);
        reminderCountLabel.setFont(UiTheme.font(Font.BOLD, 12));
        reminderCountLabel.setForeground(UiTheme.TEXT_MUTED);
        JPanel listHeader = new JPanel(new BorderLayout());
        listHeader.setOpaque(false);
        listHeader.add(reminderCountLabel, BorderLayout.WEST);

        cancelButton.setEnabled(false);
        listHeader.add(cancelButton, BorderLayout.EAST);
        listPanel.add(listHeader, BorderLayout.NORTH);

        styleReminderList();
        JScrollPane scroll = new JScrollPane(reminderList);
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER));
        scroll.getViewport().setBackground(UiTheme.SURFACE);
        scroll.setPreferredSize(new Dimension(500, 220));
        listPanel.add(scroll, BorderLayout.CENTER);

        JPanel body = new JPanel(new BorderLayout(0, 14));
        body.setOpaque(false);
        body.add(inputPanel, BorderLayout.NORTH);
        body.add(listPanel, BorderLayout.CENTER);
        root.add(body, BorderLayout.CENTER);

        errorLabel.setFont(UiTheme.font(Font.PLAIN, 12));
        errorLabel.setForeground(UiTheme.DANGER);
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setOpaque(false);
        footer.add(errorLabel, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(closeButton);
        footer.add(buttons, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);
        return root;
    }

    private void styleReminderList() {
        reminderList.setFont(UiTheme.font(Font.PLAIN, 13));
        reminderList.setForeground(UiTheme.TEXT);
        reminderList.setBackground(UiTheme.SURFACE);
        reminderList.setSelectionBackground(UiTheme.PRIMARY_SOFT);
        reminderList.setSelectionForeground(UiTheme.TEXT);
        reminderList.setFixedCellHeight(30);
        reminderList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
    }

    private void styleInput(JTextField field) {
        if (field.getBorder() == null) {
            field.setBorder(UiTheme.padding(6, 8, 6, 8));
        } else {
            field.setBorder(BorderFactory.createCompoundBorder(field.getBorder(),
                    UiTheme.padding(5, 7, 5, 7)));
        }
        field.setPreferredSize(new Dimension(230, 34));
    }

    private String defaultReminderText() {
        LocalDateTime now = LocalDateTime.now().withSecond(0).withNano(0);
        LocalDateTime dueAt = task.getDueAt();
        if (dueAt != null) {
            LocalDateTime oneHourBefore = dueAt.minusHours(1);
            if (!oneHourBefore.isBefore(now)) {
                return UiSupport.formatDateTime(oneHourBefore);
            }
            if (!dueAt.isBefore(now)) {
                return UiSupport.formatDateTime(dueAt);
            }
        }
        return UiSupport.formatDateTime(now.plusHours(1));
    }

    private void addReminder() {
        errorLabel.setText(" ");
        LocalDateTime remindAt;
        try {
            remindAt = UiSupport.parseDeadline(remindAtField.getText());
        } catch (IllegalArgumentException exception) {
            showError(exception.getMessage());
            remindAtField.requestFocusInWindow();
            return;
        }
        if (remindAt == null) {
            showError("请填写提醒时间");
            remindAtField.requestFocusInWindow();
            return;
        }
        try {
            ServiceResult<Reminder> result =
                    layer.reminderService().createReminder(task.getId(), remindAt);
            if (!result.isOk()) {
                showError(result.getMessage());
                return;
            }
            refreshReminders();
        } catch (RuntimeException exception) {
            showError("添加提醒失败：" + exception.getMessage());
        }
    }

    private void chooseReminderTime() {
        LocalDateTime initial = null;
        try {
            initial = UiSupport.parseDeadline(remindAtField.getText());
        } catch (IllegalArgumentException ignored) {
            // 当前输入无效时改用默认提醒时间打开日历。
        }
        if (initial == null) {
            try {
                initial = UiSupport.parseDeadline(defaultReminderText());
            } catch (IllegalArgumentException ignored) {
                initial = LocalDateTime.now().withSecond(0).withNano(0).plusHours(1);
            }
        }
        DateTimePickerDialog.show(this, initial).ifPresent(selected -> {
            remindAtField.setText(UiSupport.formatDateTime(selected));
            errorLabel.setText(" ");
            remindAtField.requestFocusInWindow();
        });
    }

    private void cancelSelectedReminder() {
        errorLabel.setText(" ");
        int index = reminderList.getSelectedIndex();
        if (index < 0 || index >= reminders.size()) {
            showError("请先选择要取消的提醒");
            return;
        }
        try {
            ServiceResult<Void> result = layer.reminderService()
                    .cancelReminder(reminders.get(index).getId());
            if (!result.isOk()) {
                showError(result.getMessage());
                return;
            }
            refreshReminders();
        } catch (RuntimeException exception) {
            showError("取消提醒失败：" + exception.getMessage());
        }
    }

    private void refreshReminders() {
        try {
            List<Reminder> loaded = layer.reminderService().listReminders(task.getId());
            reminders.clear();
            reminders.addAll(loaded);
            listModel.clear();
            for (Reminder reminder : reminders) {
                listModel.addElement(UiSupport.reminderStatusLabel(reminder.getStatus())
                        + " · " + UiSupport.formatDateTime(reminder.getRemindAt()));
            }
            reminderCountLabel.setText("已有提醒（" + reminders.size() + "）");
            updateButtons();
        } catch (RuntimeException exception) {
            showError("无法读取提醒：" + exception.getMessage());
        }
    }

    private void updateButtons() {
        cancelButton.setEnabled(reminderList.getSelectedIndex() >= 0);
    }

    private void showError(String message) {
        errorLabel.setText(message == null || message.isBlank() ? "操作失败" : message);
    }
}

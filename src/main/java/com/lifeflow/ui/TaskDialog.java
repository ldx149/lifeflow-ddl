package com.lifeflow.ui;

import com.lifeflow.DataLayer;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.Course;
import com.lifeflow.model.Task;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.User;
import com.lifeflow.parser.TaskDraft;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.border.Border;
import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.ActionEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 新建或编辑任务的对话框，所有保存操作都通过 TaskService 完成。
 */
public final class TaskDialog extends JDialog {
    private final DataLayer layer;
    private final User currentUser;
    private final Task existing;
    private final JTextField titleField = new JTextField();
    private final JTextArea descriptionArea = new JTextArea(4, 30);
    private final JComboBox<UiChoice<Long>> courseCombo = new JComboBox<UiChoice<Long>>();
    private final JComboBox<UiChoice<TaskPriority>> priorityCombo =
            new JComboBox<UiChoice<TaskPriority>>();
    private final JComboBox<UiChoice<Long>> assigneeCombo = new JComboBox<UiChoice<Long>>();
    private final HintTextField dueField =
            new HintTextField("直接写 DDL，例如 明天下午5点、周五18:00，可留空");
    private final JTextArea smartPasteArea = new JTextArea(3, 30);
    private final JLabel smartStatusLabel = new JLabel(" ");
    private final AppButton pasteAndRecognizeButton =
            new AppButton("粘贴并识别", AppButton.Style.SECONDARY);
    private final AppButton recognizeButton =
            new AppButton("识别这段文字", AppButton.Style.GHOST);
    private final JLabel errorLabel = new JLabel(" ");
    private final AppButton saveButton = new AppButton("保存", AppButton.Style.PRIMARY);
    private Long savedTaskId;

    private TaskDialog(Window owner, DataLayer layer, User currentUser, Task existing) {
        super(owner, existing == null ? "新建任务" : "编辑任务",
                ModalityType.APPLICATION_MODAL);
        this.layer = layer;
        this.currentUser = currentUser;
        this.existing = existing;

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        loadOptions();
        fillForm();

        setContentPane(createContent());
        pack();
        setMinimumSize(new Dimension(700, existing == null ? 680 : 520));
        setLocationRelativeTo(owner);
        setResizable(false);
        getRootPane().setDefaultButton(saveButton);
        getRootPane().registerKeyboardAction(event -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        saveButton.addActionListener(this::save);
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                titleField.requestFocusInWindow();
            }
        });
    }

    public static Long show(Window owner, DataLayer layer, User currentUser, Task existing) {
        TaskDialog dialog = new TaskDialog(owner, layer, currentUser, existing);
        dialog.setVisible(true);
        return dialog.savedTaskId;
    }

    private void loadOptions() {
        courseCombo.addItem(new UiChoice<Long>(null, "无关联课程"));
        List<Course> courses = layer.courseService().listCourses(existing != null);
        for (Course course : courses) {
            String label = course.getCode() + "  " + course.getName()
                    + (course.isActive() ? "" : "（已停用）");
            courseCombo.addItem(new UiChoice<Long>(course.getId(), label));
        }

        priorityCombo.addItem(new UiChoice<TaskPriority>(TaskPriority.HIGH, "高"));
        priorityCombo.addItem(new UiChoice<TaskPriority>(TaskPriority.MEDIUM, "中"));
        priorityCombo.addItem(new UiChoice<TaskPriority>(TaskPriority.LOW, "低"));

        assigneeCombo.addItem(new UiChoice<Long>(null, "未分配"));
        for (User user : layer.authService().listUsers()) {
            if (existing == null && !user.isActive()) {
                continue;
            }
            String label = user.getDisplayName() + "（" + user.getUsername() + "）"
                    + (user.isActive() ? "" : "（已停用）");
            assigneeCombo.addItem(new UiChoice<Long>(user.getId(), label));
        }
    }

    private void fillForm() {
        if (existing == null) {
            titleField.setText("");
            descriptionArea.setText("");
            selectCourse(null);
            selectPriority(TaskPriority.MEDIUM);
            selectAssignee(currentUser == null ? null : currentUser.getId());
            dueField.setText("");
        } else {
            titleField.setText(existing.getTitle());
            descriptionArea.setText(existing.getDescription());
            selectCourse(existing.getCourseId());
            selectPriority(existing.getPriority());
            selectAssignee(existing.getAssigneeId());
            dueField.setText(existing.getDueAt() == null
                    ? ""
                    : UiSupport.formatDateTime(existing.getDueAt()));
        }
        descriptionArea.setWrapStyleWord(true);
        descriptionArea.setLineWrap(true);
        descriptionArea.setFont(UiTheme.font(Font.PLAIN, 13));
        descriptionArea.setForeground(UiTheme.TEXT);
        descriptionArea.setBackground(UiTheme.SURFACE);
        descriptionArea.setBorder(UiTheme.padding(6, 6, 6, 6));
        titleField.setFont(UiTheme.font(Font.PLAIN, 14));
        dueField.setFont(UiTheme.font(Font.PLAIN, 14));
        styleTextInput(titleField);
        styleTextInput(dueField);
        smartPasteArea.setLineWrap(true);
        smartPasteArea.setWrapStyleWord(true);
        smartPasteArea.setFont(UiTheme.font(Font.PLAIN, 13));
        smartPasteArea.setForeground(UiTheme.TEXT);
        smartPasteArea.setBackground(UiTheme.SURFACE);
        smartPasteArea.setBorder(UiTheme.padding(6, 6, 6, 6));
        styleCombo(courseCombo);
        styleCombo(priorityCombo);
        styleCombo(assigneeCombo);
    }

    private void styleTextInput(JTextField field) {
        Border original = field.getBorder();
        if (original == null) {
            field.setBorder(UiTheme.padding(6, 8, 6, 8));
        } else {
            field.setBorder(BorderFactory.createCompoundBorder(original,
                    UiTheme.padding(5, 7, 5, 7)));
        }
        field.setPreferredSize(new Dimension(420, 34));
    }

    private void styleCombo(JComboBox<?> combo) {
        combo.setFont(UiTheme.font(Font.PLAIN, 13));
        combo.setBackground(UiTheme.SURFACE);
        combo.setPreferredSize(new Dimension(420, 34));
        combo.setMaximumRowCount(12);
    }

    private JPanel createContent() {
        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(UiTheme.SURFACE);
        root.setBorder(UiTheme.padding(22, 26, 18, 26));

        JPanel heading = new JPanel();
        heading.setOpaque(false);
        heading.setLayout(new BoxLayout(heading, BoxLayout.Y_AXIS));
        JLabel title = UiTheme.label(existing == null ? "新建任务" : "编辑任务",
                Font.BOLD, 22, UiTheme.TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel subtitle = UiTheme.label(
                existing == null
                        ? "DDL 不限制固定格式；可粘贴整段通知，能识别的日期会自动填入"
                        : "修改任务信息后保存，完成状态请在列表中切换",
                Font.PLAIN, 13, UiTheme.TEXT_MUTED);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.add(title);
        heading.add(Box.createVerticalStrut(6));
        heading.add(subtitle);

        JPanel top = new JPanel();
        top.setOpaque(false);
        top.setLayout(new BoxLayout(top, BoxLayout.Y_AXIS));
        heading.setAlignmentX(Component.LEFT_ALIGNMENT);
        top.add(heading);
        if (existing == null) {
            top.add(Box.createVerticalStrut(14));
            JPanel smartPanel = createSmartPastePanel();
            smartPanel.setAlignmentX(Component.LEFT_ALIGNMENT);
            top.add(smartPanel);
        }
        root.add(top, BorderLayout.NORTH);

        JPanel form = new JPanel(new GridBagLayout());
        form.setOpaque(false);
        int row = 0;

        addField(form, row++, "标题", titleField);
        addField(form, row++, "描述", descriptionScroll());
        addField(form, row++, "DDL / 截止时间", dueRow());
        addField(form, row++, "课程", courseCombo);
        addField(form, row++, "优先级", priorityCombo);
        addField(form, row++, "负责人", assigneeCombo);
        root.add(form, BorderLayout.CENTER);

        errorLabel.setFont(UiTheme.font(Font.PLAIN, 12));
        errorLabel.setForeground(UiTheme.DANGER);
        errorLabel.setAlignmentX(Component.LEFT_ALIGNMENT);
        AppButton cancelButton = new AppButton("取消", AppButton.Style.SECONDARY);
        cancelButton.addActionListener(event -> dispose());

        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setOpaque(false);
        footer.add(errorLabel, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(cancelButton);
        buttons.add(saveButton);
        footer.add(buttons, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);
        return root;
    }

    private JPanel createSmartPastePanel() {
        CardPanel panel = new CardPanel(
                new BorderLayout(0, 8), UiTheme.SURFACE_ALT, UiTheme.BORDER, 14);
        panel.setBorder(UiTheme.padding(12, 14, 10, 14));
        panel.add(UiTheme.label("粘贴整段通知，自动识别任务", Font.BOLD, 13, UiTheme.TEXT),
                BorderLayout.NORTH);

        smartPasteArea.setToolTipText(
                "可粘贴课程通知、聊天消息或一句话，自动提取标题和截止时间");
        JScrollPane scroll = new JScrollPane(smartPasteArea);
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER));
        scroll.getViewport().setBackground(UiTheme.SURFACE);
        scroll.setPreferredSize(new Dimension(620, 72));
        panel.add(scroll, BorderLayout.CENTER);

        smartStatusLabel.setFont(UiTheme.font(Font.PLAIN, 11));
        smartStatusLabel.setForeground(UiTheme.TEXT_MUTED);
        smartStatusLabel.setText("例如：请于明天下午5点前提交实验报告");
        pasteAndRecognizeButton.setToolTipText("读取剪贴板整段文字并自动填入下方表单");
        recognizeButton.setToolTipText("识别上方已经粘贴的文字");
        pasteAndRecognizeButton.addActionListener(event -> pasteAndRecognize());
        recognizeButton.addActionListener(event -> recognizeSmartText());

        JPanel footer = new JPanel(new BorderLayout(8, 0));
        footer.setOpaque(false);
        footer.add(smartStatusLabel, BorderLayout.CENTER);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.setOpaque(false);
        actions.add(recognizeButton);
        actions.add(pasteAndRecognizeButton);
        footer.add(actions, BorderLayout.EAST);
        panel.add(footer, BorderLayout.SOUTH);
        return panel;
    }

    private JScrollPane descriptionScroll() {
        JScrollPane scroll = new JScrollPane(descriptionArea);
        scroll.setPreferredSize(new Dimension(420, 96));
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER));
        return scroll;
    }

    private JPanel dueRow() {
        JPanel row = new JPanel(new BorderLayout(8, 0));
        row.setOpaque(false);
        AppButton quickButton = new AppButton("明天 17:00", AppButton.Style.SECONDARY);
        quickButton.addActionListener(event -> {
            dueField.setText("明天 17:00");
        });
        row.add(dueField, BorderLayout.CENTER);
        row.add(quickButton, BorderLayout.EAST);
        return row;
    }

    private void pasteAndRecognize() {
        try {
            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (!clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                setSmartStatus("剪贴板中没有可识别的文本。", UiTheme.WARNING);
                return;
            }
            Object data = clipboard.getData(DataFlavor.stringFlavor);
            String text = data == null ? "" : data.toString();
            if (text.isBlank()) {
                setSmartStatus("剪贴板中没有可识别的文本。", UiTheme.WARNING);
                return;
            }
            smartPasteArea.setText(text);
            smartPasteArea.setCaretPosition(0);
            recognizeSmartText();
        } catch (RuntimeException exception) {
            setSmartStatus("读取剪贴板失败：" + exception.getMessage(), UiTheme.DANGER);
        } catch (Exception exception) {
            setSmartStatus("读取剪贴板失败：" + exception.getMessage(), UiTheme.DANGER);
        }
    }

    private void recognizeSmartText() {
        String raw = smartPasteArea.getText();
        if (raw == null || raw.isBlank()) {
            setSmartStatus("请先粘贴或输入一段通知文字。", UiTheme.WARNING);
            smartPasteArea.requestFocusInWindow();
            return;
        }
        try {
            List<TaskDraft> drafts = layer.messageParser().parseMessage(raw);
            TaskDraft selected = drafts.isEmpty()
                    ? layer.messageParser().parseTask(raw)
                    : drafts.get(0);
            String recognizedTitle = selected.getTitle();
            if (recognizedTitle != null && !recognizedTitle.isBlank()) {
                titleField.setText(recognizedTitle);
            }
            LocalDateTime dueAt = selected.getDueAt();
            dueField.setText(dueAt == null ? "" : UiSupport.formatDateTime(dueAt));
            descriptionArea.setText(raw.strip());
            descriptionArea.setCaretPosition(0);
            Course inferredCourse = autoSelectCourse(raw);
            String courseNote = inferredCourse == null
                    ? ""
                    : "，已关联课程：" + inferredCourse.getName();

            if (selected.needsReview()) {
                setSmartStatus("已填入基础信息" + courseNote
                                + "，但还需要核对：" + selected.getWarning(),
                        UiTheme.WARNING);
                dueField.requestFocusInWindow();
            } else if (drafts.size() > 1) {
                setSmartStatus("识别到 " + drafts.size()
                        + " 项任务，已填入第一项" + courseNote
                        + "；批量导入请使用“导入通知”。",
                        UiTheme.WARNING);
                saveButton.requestFocusInWindow();
            } else if (dueAt != null) {
                setSmartStatus("已提取标题和截止时间" + courseNote
                        + "，可直接保存。", UiTheme.SUCCESS);
                saveButton.requestFocusInWindow();
            } else {
                setSmartStatus("已提取标题" + courseNote
                        + "，但没有识别到截止时间。", UiTheme.WARNING);
                dueField.requestFocusInWindow();
            }
        } catch (RuntimeException exception) {
            setSmartStatus("无法识别：" + exception.getMessage(), UiTheme.DANGER);
            titleField.requestFocusInWindow();
        }
    }

    private void setSmartStatus(String message, java.awt.Color color) {
        smartStatusLabel.setText(message == null || message.isBlank() ? " " : message);
        smartStatusLabel.setForeground(color);
    }

    private Course autoSelectCourse(String raw) {
        if (selectedCourseId() != null) {
            return null;
        }
        Course matched = UiSupport.inferCourse(
                raw, layer.courseService().listCourses(false));
        if (matched != null) {
            selectCourse(matched.getId());
        }
        return matched;
    }

    @SuppressWarnings("unchecked")
    private Long selectedCourseId() {
        Object selected = courseCombo.getSelectedItem();
        return selected == null ? null : ((UiChoice<Long>) selected).value();
    }

    private void addField(JPanel form, int row, String labelText, JComponent field) {
        GridBagConstraints labelConstraints = new GridBagConstraints();
        labelConstraints.gridx = 0;
        labelConstraints.gridy = row;
        labelConstraints.anchor = GridBagConstraints.NORTHWEST;
        labelConstraints.insets = new Insets(7, 0, 12, 14);
        JLabel label = UiTheme.label(labelText, Font.BOLD, 12, UiTheme.TEXT);
        form.add(label, labelConstraints);

        GridBagConstraints fieldConstraints = new GridBagConstraints();
        fieldConstraints.gridx = 1;
        fieldConstraints.gridy = row;
        fieldConstraints.weightx = 1;
        fieldConstraints.fill = GridBagConstraints.HORIZONTAL;
        fieldConstraints.insets = new Insets(0, 0, 12, 0);
        form.add(field, fieldConstraints);
    }

    private void selectCourse(Long courseId) {
        selectLong(courseCombo, courseId);
    }

    private void selectAssignee(Long assigneeId) {
        selectLong(assigneeCombo, assigneeId);
    }

    private static void selectLong(JComboBox<UiChoice<Long>> combo, Long id) {
        for (int index = 0; index < combo.getItemCount(); index++) {
            if (java.util.Objects.equals(combo.getItemAt(index).value(), id)) {
                combo.setSelectedIndex(index);
                return;
            }
        }
        combo.setSelectedIndex(0);
    }

    private void selectPriority(TaskPriority priority) {
        for (int index = 0; index < priorityCombo.getItemCount(); index++) {
            if (priorityCombo.getItemAt(index).value() == priority) {
                priorityCombo.setSelectedIndex(index);
                return;
            }
        }
        priorityCombo.setSelectedIndex(1);
    }

    @SuppressWarnings("unchecked")
    private void save(ActionEvent event) {
        errorLabel.setText(" ");
        String enteredTitle = titleField.getText() == null
                ? ""
                : titleField.getText().trim();
        if (enteredTitle.isEmpty()) {
            showError("任务标题不能为空");
            titleField.requestFocusInWindow();
            return;
        }

        String title = enteredTitle;
        LocalDateTime dueAt = null;
        String description = descriptionArea.getText() == null
                ? ""
                : descriptionArea.getText().strip();
        String rawDeadline = dueField.getText() == null
                ? ""
                : dueField.getText().strip();
        try {
            if (!rawDeadline.isBlank()) {
                try {
                    dueAt = UiSupport.parseDeadline(
                            rawDeadline, layer.messageParser());
                } catch (IllegalArgumentException exception) {
                    int choice = JOptionPane.showConfirmDialog(this,
                            "暂时无法把这个 DDL 识别成具体日期：\n"
                                    + rawDeadline
                                    + "\n\n仍要保存吗？\n"
                                    + "选择“是”后，原文会保存在描述中，"
                                    + "但不会参与提醒和日期统计。",
                            "DDL 暂未识别",
                            JOptionPane.YES_NO_OPTION,
                            JOptionPane.WARNING_MESSAGE);
                    if (choice != JOptionPane.YES_OPTION) {
                        dueField.requestFocusInWindow();
                        return;
                    }
                    description = appendUnparsedDeadline(description, rawDeadline);
                }
            } else if (existing == null) {
                try {
                    TaskDraft parsed = layer.messageParser().parseTask(enteredTitle);
                    if (!parsed.needsReview()
                            && parsed.getTitle() != null
                            && !parsed.getTitle().isBlank()) {
                        title = parsed.getTitle();
                        dueAt = parsed.getDueAt();
                    }
                } catch (RuntimeException ignored) {
                    // A normal title without a recognizable date remains unchanged.
                }
            }
        } catch (RuntimeException exception) {
            showError("截止时间解析失败：" + exception.getMessage());
            return;
        }

        UiChoice<Long> courseChoice = (UiChoice<Long>) courseCombo.getSelectedItem();
        UiChoice<Long> assigneeChoice = (UiChoice<Long>) assigneeCombo.getSelectedItem();
        UiChoice<TaskPriority> priorityChoice =
                (UiChoice<TaskPriority>) priorityCombo.getSelectedItem();
        TaskPriority priority = priorityChoice == null
                ? TaskPriority.MEDIUM
                : priorityChoice.value();

        try {
            Task draft = existing == null ? new Task() : copy(existing);
            draft.setTitle(title);
            draft.setDescription(description);
            draft.setCourseId(courseChoice == null ? null : courseChoice.value());
            draft.setDueAt(dueAt);
            draft.setPriority(priority);
            draft.setAssigneeId(assigneeChoice == null ? null : assigneeChoice.value());
            if (existing == null) {
                draft.setStatus(com.lifeflow.model.TaskStatus.PENDING);
                draft.setSourceType("manual");
                draft.setCreatedAt(LocalDateTime.now());
                draft.setUpdatedAt(LocalDateTime.now());
            }

            ServiceResult<Task> result = existing == null
                    ? layer.taskService().createTask(draft)
                    : layer.taskService().updateTask(draft);
            if (!result.isOk()) {
                showError(result.getMessage());
                return;
            }
            savedTaskId = result.getValue().getId();
            dispose();
        } catch (RuntimeException exception) {
            showError("保存失败：" + exception.getMessage());
        }
    }

    private void showError(String message) {
        errorLabel.setText(message == null || message.isBlank() ? "操作失败" : message);
    }

    private static String appendUnparsedDeadline(String description, String rawDeadline) {
        String note = "DDL原文：" + rawDeadline;
        if (description == null || description.isBlank()) {
            return note;
        }
        if (description.contains(note)) {
            return description;
        }
        return description + "\n" + note;
    }

    private static Task copy(Task source) {
        Task target = new Task();
        target.setId(source.getId());
        target.setTitle(source.getTitle());
        target.setDescription(source.getDescription());
        target.setCourseId(source.getCourseId());
        target.setDueAt(source.getDueAt());
        target.setPriority(source.getPriority());
        target.setStatus(source.getStatus());
        target.setAssigneeId(source.getAssigneeId());
        target.setSourceType(source.getSourceType());
        target.setCreatedAt(source.getCreatedAt());
        target.setUpdatedAt(source.getUpdatedAt());
        target.setCompletedAt(source.getCompletedAt());
        return target;
    }
}

package com.lifeflow.ui;

import com.lifeflow.DataLayer;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.Course;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.User;
import com.lifeflow.notification.ImportOptions;
import com.lifeflow.notification.ImportResult;
import com.lifeflow.parser.TaskDraft;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Toolkit;
import java.awt.Window;
import java.awt.datatransfer.Clipboard;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.event.WindowAdapter;
import java.awt.event.WindowEvent;
import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

/**
 * 通知导入窗口：粘贴通知、解析任务草稿、核对歧义并批量导入。
 */
public final class NotificationImportDialog extends JDialog {
    private static final String DRAFT_HINT =
            "双击单元格可修改标题、日期和时刻；修改后点击“标记已核对”清除提示。"
                    + "日期格式 yyyy-MM-dd，时刻格式 HH:mm。";

    private final DataLayer layer;
    private final User currentUser;

    private final JTextArea noticeArea = new JTextArea(5, 50);
    private final JComboBox<UiChoice<Long>> courseCombo =
            new JComboBox<UiChoice<Long>>();
    private final JComboBox<UiChoice<Long>> assigneeCombo =
            new JComboBox<UiChoice<Long>>();
    private final JComboBox<UiChoice<TaskPriority>> priorityCombo =
            new JComboBox<UiChoice<TaskPriority>>();
    private final DraftTableModel draftModel = new DraftTableModel();
    private final JTable draftTable = new JTable(draftModel) {
        @Override
        public String getToolTipText(MouseEvent event) {
            int row = rowAtPoint(event.getPoint());
            int column = columnAtPoint(event.getPoint());
            if (row < 0 || column < 0) {
                return null;
            }
            DraftEntry entry = draftModel.entryAt(convertRowIndexToModel(row));
            if (column == DraftTableModel.COLUMN_WARNING && entry.hasWarning()) {
                return entry.getWarning();
            }
            if (column == DraftTableModel.COLUMN_STATUS) {
                return entry.status();
            }
            return null;
        }
    };
    private final JLabel draftCountLabel = new JLabel("任务草稿（0 条）");
    private final JLabel draftHintLabel = new JLabel(DRAFT_HINT);
    private final JTextArea resultArea = new JTextArea(3, 20);
    private final JLabel messageLabel = new JLabel(" ");
    private final AppButton parseButton = new AppButton("解析预览", AppButton.Style.PRIMARY);
    private final AppButton pasteButton =
            new AppButton("粘贴并解析", AppButton.Style.SECONDARY);
    private final AppButton clearButton = new AppButton("清空", AppButton.Style.GHOST);
    private final AppButton markReviewedButton =
            new AppButton("标记已核对", AppButton.Style.SECONDARY);
    private final AppButton removeButton = new AppButton("移除选中", AppButton.Style.GHOST);
    private final AppButton importButton = new AppButton("确认导入", AppButton.Style.PRIMARY);
    private final AppButton closeButton = new AppButton("关闭", AppButton.Style.GHOST);

    private ImportResult importResult;
    private boolean imported;
    private boolean duplicateNotice;
    private boolean updatingNotice;

    private NotificationImportDialog(Window owner, DataLayer layer, User currentUser) {
        super(owner, "导入通知", ModalityType.APPLICATION_MODAL);
        this.layer = Objects.requireNonNull(layer, "layer");
        this.currentUser = currentUser;

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        loadOptions();
        setContentPane(createContent());
        pack();
        setMinimumSize(new Dimension(900, 720));
        setSize(new Dimension(1040, 860));
        setLocationRelativeTo(owner);
        setResizable(true);

        getRootPane().registerKeyboardAction(event -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        parseButton.addActionListener(event -> parseNotice());
        pasteButton.addActionListener(event -> pasteNotice());
        clearButton.addActionListener(event -> clearNotice());
        markReviewedButton.addActionListener(event -> markSelectedReviewed());
        removeButton.addActionListener(event -> removeSelectedDrafts());
        importButton.addActionListener(event -> importNotice());
        closeButton.addActionListener(event -> dispose());
        draftTable.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                updateDraftActions();
            }
        });
        draftModel.addTableModelListener(event -> {
            updateDraftSummary();
            updateDraftActions();
        });
        noticeArea.getDocument().addDocumentListener(new DocumentListener() {
            @Override
            public void insertUpdate(DocumentEvent event) {
                noticeChanged();
            }

            @Override
            public void removeUpdate(DocumentEvent event) {
                noticeChanged();
            }

            @Override
            public void changedUpdate(DocumentEvent event) {
                noticeChanged();
            }
        });
        addWindowListener(new WindowAdapter() {
            @Override
            public void windowOpened(WindowEvent event) {
                noticeArea.requestFocusInWindow();
            }
        });
        updateDraftSummary();
        updateDraftActions();
    }

    public static ImportResult show(Window owner, DataLayer layer, User currentUser) {
        NotificationImportDialog dialog = new NotificationImportDialog(owner, layer, currentUser);
        dialog.setVisible(true);
        return dialog.importResult;
    }

    private void loadOptions() {
        courseCombo.addItem(new UiChoice<Long>(null, "自动匹配（仅明确提及课程时关联）"));
        for (Course course : layer.courseService().listCourses(false)) {
            courseCombo.addItem(new UiChoice<Long>(
                    course.getId(), course.getCode() + " · " + course.getName()));
        }
        assigneeCombo.addItem(new UiChoice<Long>(null, "未分配"));
        for (User user : layer.authService().listUsers()) {
            if (user.isActive()) {
                assigneeCombo.addItem(new UiChoice<Long>(
                        user.getId(), user.getDisplayName()));
            }
        }
        priorityCombo.addItem(new UiChoice<TaskPriority>(TaskPriority.HIGH, "高"));
        priorityCombo.addItem(new UiChoice<TaskPriority>(TaskPriority.MEDIUM, "中"));
        priorityCombo.addItem(new UiChoice<TaskPriority>(TaskPriority.LOW, "低"));
        Long currentUserId = currentUser != null && currentUser.isActive()
                ? currentUser.getId()
                : null;
        selectLong(assigneeCombo, currentUserId);
        selectPriority(priorityCombo, TaskPriority.MEDIUM);
        styleCombo(courseCombo, 280);
        styleCombo(assigneeCombo, 190);
        styleCombo(priorityCombo, 90);
    }

    private JPanel createContent() {
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(UiTheme.SURFACE);
        root.setBorder(UiTheme.padding(22, 26, 18, 26));
        root.add(createHeader(), BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(0, 12));
        body.setOpaque(false);
        JPanel top = new JPanel(new BorderLayout(0, 10));
        top.setOpaque(false);
        top.add(createNoticeCard(), BorderLayout.NORTH);
        top.add(createOptionsRow(), BorderLayout.SOUTH);
        body.add(top, BorderLayout.NORTH);
        body.add(createDraftCard(), BorderLayout.CENTER);
        body.add(createResultCard(), BorderLayout.SOUTH);
        root.add(body, BorderLayout.CENTER);
        root.add(createFooter(), BorderLayout.SOUTH);
        return root;
    }

    private JPanel createHeader() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JPanel heading = new JPanel();
        heading.setOpaque(false);
        heading.setLayout(new BoxLayout(heading, BoxLayout.Y_AXIS));
        JLabel title = UiTheme.label("导入通知", Font.BOLD, 22, UiTheme.TEXT);
        title.setAlignmentX(Component.LEFT_ALIGNMENT);
        JLabel subtitle = UiTheme.label(
                "粘贴课程群通知，解析成任务草稿；核对歧义后再确认批量导入。",
                Font.PLAIN, 13, UiTheme.TEXT_MUTED);
        subtitle.setAlignmentX(Component.LEFT_ALIGNMENT);
        heading.add(title);
        heading.add(Box.createVerticalStrut(6));
        heading.add(subtitle);
        header.add(heading, BorderLayout.WEST);
        header.add(UiTheme.label("来源：文本导入", Font.PLAIN, 12, UiTheme.TEXT_MUTED),
                BorderLayout.EAST);
        return header;
    }

    private JPanel createNoticeCard() {
        CardPanel card = new CardPanel(new BorderLayout(0, 8),
                UiTheme.SURFACE_ALT, UiTheme.BORDER, 14);
        card.setBorder(UiTheme.padding(12, 14, 12, 14));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        header.add(UiTheme.label("通知内容", Font.BOLD, 13, UiTheme.TEXT),
                BorderLayout.WEST);
        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        actions.setOpaque(false);
        pasteButton.setToolTipText("从剪贴板读取通知文本并立即生成任务草稿");
        actions.add(pasteButton);
        actions.add(clearButton);
        header.add(actions, BorderLayout.EAST);
        card.add(header, BorderLayout.NORTH);

        noticeArea.setFont(UiTheme.font(Font.PLAIN, 13));
        noticeArea.setForeground(UiTheme.TEXT);
        noticeArea.setBackground(UiTheme.SURFACE);
        noticeArea.setLineWrap(true);
        noticeArea.setWrapStyleWord(true);
        noticeArea.setBorder(UiTheme.padding(7, 9, 7, 9));
        noticeArea.setToolTipText("可直接粘贴通知原文，支持多条任务和中文日期表达");
        JScrollPane noticeScroll = new JScrollPane(noticeArea);
        noticeScroll.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER));
        noticeScroll.getViewport().setBackground(UiTheme.SURFACE);
        noticeScroll.setPreferredSize(new Dimension(880, 80));
        card.add(noticeScroll, BorderLayout.CENTER);

        JPanel parseRow = new JPanel(new BorderLayout(12, 0));
        parseRow.setOpaque(false);
        parseRow.add(parseButton, BorderLayout.WEST);
        JLabel hint = UiTheme.label("解析只生成草稿，不会写入数据库。",
                Font.PLAIN, 11, UiTheme.TEXT_MUTED);
        parseRow.add(hint, BorderLayout.CENTER);
        card.add(parseRow, BorderLayout.SOUTH);
        return card;
    }

    private JPanel createOptionsRow() {
        JPanel row = new JPanel(new FlowLayout(FlowLayout.LEFT, 10, 0));
        row.setOpaque(false);
        row.add(UiTheme.label("课程", Font.BOLD, 12, UiTheme.TEXT));
        row.add(courseCombo);
        row.add(UiTheme.label("默认负责人", Font.BOLD, 12, UiTheme.TEXT));
        row.add(assigneeCombo);
        row.add(UiTheme.label("默认优先级", Font.BOLD, 12, UiTheme.TEXT));
        row.add(priorityCombo);
        return row;
    }

    private JPanel createDraftCard() {
        CardPanel card = new CardPanel(new BorderLayout(0, 8),
                UiTheme.SURFACE_ALT, UiTheme.BORDER, 14);
        card.setBorder(UiTheme.padding(12, 14, 12, 14));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        left.add(UiTheme.label("任务草稿", Font.BOLD, 13, UiTheme.TEXT));
        draftCountLabel.setFont(UiTheme.font(Font.PLAIN, 12));
        draftCountLabel.setForeground(UiTheme.TEXT_MUTED);
        left.add(draftCountLabel);
        header.add(left, BorderLayout.WEST);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 0));
        right.setOpaque(false);
        markReviewedButton.setToolTipText("清空所选草稿的核对提示");
        removeButton.setToolTipText("从本次导入中移除所选草稿");
        right.add(markReviewedButton);
        right.add(removeButton);
        header.add(right, BorderLayout.EAST);
        card.add(header, BorderLayout.NORTH);

        styleDraftTable();
        JScrollPane scroll = new JScrollPane(draftTable);
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER));
        scroll.getViewport().setBackground(UiTheme.SURFACE);
        scroll.setPreferredSize(new Dimension(860, 210));
        card.add(scroll, BorderLayout.CENTER);

        draftHintLabel.setFont(UiTheme.font(Font.PLAIN, 11));
        draftHintLabel.setForeground(UiTheme.TEXT_MUTED);
        draftHintLabel.setText(DRAFT_HINT);
        card.add(draftHintLabel, BorderLayout.SOUTH);
        return card;
    }

    private void styleDraftTable() {
        draftTable.setFont(UiTheme.font(Font.PLAIN, 13));
        draftTable.setRowHeight(30);
        draftTable.setShowGrid(false);
        draftTable.setShowHorizontalLines(false);
        draftTable.setShowVerticalLines(false);
        draftTable.setIntercellSpacing(new Dimension(0, 0));
        draftTable.setFillsViewportHeight(true);
        draftTable.setBackground(UiTheme.SURFACE);
        draftTable.setForeground(UiTheme.TEXT);
        draftTable.setSelectionBackground(UiTheme.PRIMARY_SOFT);
        draftTable.setSelectionForeground(UiTheme.TEXT);
        draftTable.setSelectionMode(ListSelectionModel.MULTIPLE_INTERVAL_SELECTION);
        draftTable.putClientProperty("terminateEditOnFocusLost", Boolean.TRUE);
        draftTable.setSurrendersFocusOnKeystroke(true);
        draftTable.getTableHeader().setReorderingAllowed(false);
        draftTable.getTableHeader().setBackground(UiTheme.SURFACE_ALT);
        draftTable.getTableHeader().setPreferredSize(new Dimension(0, 32));

        DefaultTableCellRenderer header = new DefaultTableCellRenderer();
        header.setOpaque(true);
        header.setBackground(UiTheme.SURFACE_ALT);
        header.setForeground(UiTheme.TEXT_MUTED);
        header.setFont(UiTheme.font(Font.BOLD, 12));
        header.setBorder(UiTheme.padding(8, 8, 8, 8));
        draftTable.getTableHeader().setDefaultRenderer(header);

        DefaultTableCellRenderer cell = new DefaultTableCellRenderer();
        cell.setBorder(UiTheme.padding(0, 8, 0, 8));
        draftTable.setDefaultRenderer(String.class, cell);
        draftTable.getColumnModel().getColumn(DraftTableModel.COLUMN_WARNING)
                .setCellRenderer(new DraftCellRenderer(false));
        draftTable.getColumnModel().getColumn(DraftTableModel.COLUMN_STATUS)
                .setCellRenderer(new DraftCellRenderer(true));

        int[] widths = {280, 100, 62, 350, 84};
        for (int column = 0; column < widths.length; column++) {
            draftTable.getColumnModel().getColumn(column).setPreferredWidth(widths[column]);
        }
    }

    private JPanel createResultCard() {
        CardPanel card = new CardPanel(new BorderLayout(0, 4),
                UiTheme.SURFACE_ALT, null, 12);
        card.setBorder(UiTheme.padding(10, 14, 10, 14));
        card.add(UiTheme.label("导入结果", Font.BOLD, 12, UiTheme.TEXT_MUTED),
                BorderLayout.NORTH);

        resultArea.setEditable(false);
        resultArea.setLineWrap(true);
        resultArea.setWrapStyleWord(true);
        resultArea.setFont(UiTheme.font(Font.PLAIN, 12));
        resultArea.setForeground(UiTheme.TEXT_MUTED);
        resultArea.setOpaque(false);
        resultArea.setBorder(null);
        resultArea.setText("导入完成后，这里会显示成功数量、跳过的任务和提示信息。");
        JScrollPane scroll = new JScrollPane(resultArea);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setPreferredSize(new Dimension(860, 100));
        card.add(scroll, BorderLayout.CENTER);
        return card;
    }

    private JPanel createFooter() {
        messageLabel.setFont(UiTheme.font(Font.PLAIN, 12));
        messageLabel.setForeground(UiTheme.TEXT_MUTED);
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setOpaque(false);
        footer.add(messageLabel, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(importButton);
        buttons.add(closeButton);
        footer.add(buttons, BorderLayout.EAST);
        return footer;
    }

    private void noticeChanged() {
        if (updatingNotice || imported) {
            return;
        }
        duplicateNotice = false;
        clearMessage();
        if (draftModel.getRowCount() > 0) {
            draftModel.clear();
            showMessage("通知内容已修改，请重新点击“解析预览”。", UiTheme.WARNING);
        }
        updateDraftSummary();
        updateDraftActions();
    }

    private void pasteNotice() {
        try {
            Clipboard clipboard = Toolkit.getDefaultToolkit().getSystemClipboard();
            if (!clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)) {
                showMessage("剪贴板中没有可粘贴的文本。", UiTheme.WARNING);
                return;
            }
            Object data = clipboard.getData(DataFlavor.stringFlavor);
            String text = data == null ? "" : data.toString();
            if (text.isBlank()) {
                showMessage("剪贴板中没有可粘贴的文本。", UiTheme.WARNING);
                return;
            }
            noticeArea.setText(text);
            noticeArea.setCaretPosition(0);
            noticeArea.requestFocusInWindow();
            parseNotice();
        } catch (RuntimeException exception) {
            showMessage("粘贴失败：" + exception.getMessage(), UiTheme.DANGER);
        } catch (Exception exception) {
            showMessage("粘贴失败：" + exception.getMessage(), UiTheme.DANGER);
        }
    }

    private void clearNotice() {
        updatingNotice = true;
        try {
            noticeArea.setText("");
        } finally {
            updatingNotice = false;
        }
        duplicateNotice = false;
        draftModel.clear();
        clearMessage();
        updateDraftSummary();
        updateDraftActions();
        noticeArea.requestFocusInWindow();
    }

    private void parseNotice() {
        stopEditing();
        String raw = noticeArea.getText();
        clearMessage();
        if (raw == null || raw.isBlank()) {
            duplicateNotice = false;
            draftModel.clear();
            showMessage("请先粘贴或输入通知内容。", UiTheme.WARNING);
            updateDraftSummary();
            updateDraftActions();
            noticeArea.requestFocusInWindow();
            return;
        }
        try {
            if (layer.notificationImportService().isDuplicateMessage(raw)) {
                duplicateNotice = true;
                draftModel.clear();
                showMessage("该通知内容已经导入过，不能重复导入。", UiTheme.DANGER);
                updateDraftSummary();
                updateDraftActions();
                return;
            }
            List<TaskDraft> drafts = layer.notificationImportService().preview(raw);
            duplicateNotice = false;
            draftModel.setDrafts(drafts);
            updateDraftSummary();
            updateDraftActions();
            if (drafts.isEmpty()) {
                showMessage("未识别到可导入的任务，请检查通知内容。", UiTheme.DANGER);
                return;
            }
            Course inferredCourse = autoSelectCourse(raw);
            String courseNote = inferredCourse == null
                    ? ""
                    : "；已自动关联课程：" + inferredCourse.getName();
            long reviewCount = drafts.stream().filter(TaskDraft::needsReview).count();
            if (reviewCount > 0) {
                showMessage("解析到 " + drafts.size() + " 条草稿，其中 "
                        + reviewCount + " 条需要核对；请修改后点击“标记已核对”。",
                        UiTheme.WARNING);
            } else {
                showMessage("解析到 " + drafts.size()
                        + " 条草稿，均无需核对，可直接确认导入"
                        + courseNote + "。", UiTheme.SUCCESS);
            }
            if (draftModel.getRowCount() > 0) {
                int selectRow = 0;
                for (int row = 0; row < draftModel.getRowCount(); row++) {
                    if (draftModel.entryAt(row).hasWarning()) {
                        selectRow = row;
                        break;
                    }
                }
                draftTable.setRowSelectionInterval(selectRow, selectRow);
            }
            draftTable.requestFocusInWindow();
        } catch (RuntimeException exception) {
            duplicateNotice = false;
            draftModel.clear();
            showMessage("解析失败：" + exception.getMessage(), UiTheme.DANGER);
            updateDraftSummary();
            updateDraftActions();
        }
    }

    private void markSelectedReviewed() {
        stopEditing();
        int[] rows = draftTable.getSelectedRows();
        if (rows.length == 0) {
            showMessage("请先选择需要核对的草稿。", UiTheme.WARNING);
            return;
        }
        boolean marked = false;
        for (int row : rows) {
            if (row >= 0 && row < draftModel.getRowCount()
                    && draftModel.entryAt(row).hasWarning()) {
                draftModel.markReviewed(row);
                marked = true;
            }
        }
        if (marked) {
            showMessage("已标记为已核对，请确认标题和截止时间正确。", UiTheme.SUCCESS);
        } else {
            showMessage("选中的草稿没有需要核对的提示。", UiTheme.TEXT_MUTED);
        }
        updateDraftSummary();
        updateDraftActions();
    }

    private void removeSelectedDrafts() {
        stopEditing();
        int[] rows = draftTable.getSelectedRows();
        if (rows.length == 0) {
            showMessage("请先选择要移除的草稿。", UiTheme.WARNING);
            return;
        }
        draftModel.removeRows(rows);
        showMessage("已移除 " + rows.length + " 条草稿。", UiTheme.TEXT_MUTED);
        updateDraftSummary();
        updateDraftActions();
    }

    private void importNotice() {
        if (imported) {
            return;
        }
        stopEditing();
        String raw = noticeArea.getText();
        clearMessage();
        if (raw == null || raw.isBlank()) {
            showMessage("通知内容不能为空。", UiTheme.WARNING);
            noticeArea.requestFocusInWindow();
            return;
        }
        try {
            if (layer.notificationImportService().isDuplicateMessage(raw)) {
                duplicateNotice = true;
                updateDraftActions();
                showMessage("该通知内容已经导入过，不能重复导入。", UiTheme.DANGER);
                return;
            }
            List<TaskDraft> drafts = collectDrafts();
            ImportOptions options = ImportOptions.defaults()
                    .withCourseId(selectedValue(courseCombo))
                    .withAssigneeId(selectedValue(assigneeCombo))
                    .withPriority(selectedValue(priorityCombo));
            ServiceResult<ImportResult> result =
                    layer.notificationImportService().importDrafts(raw, drafts, options);
            if (!result.isOk()) {
                showMessage("导入失败：" + result.getMessage(), UiTheme.DANGER);
                return;
            }
            importResult = result.getValue();
            imported = true;
            setLocked(true);
            resultArea.setText(UiSupport.formatImportResult(importResult));
            resultArea.setForeground(UiTheme.TEXT);
            resultArea.setCaretPosition(0);
            showMessage("导入成功：成功 " + importResult.getCreatedTasks().size()
                    + " 条，跳过 " + importResult.getWarnings().size() + " 条。",
                    UiTheme.SUCCESS);
        } catch (IllegalArgumentException exception) {
            showMessage(exception.getMessage(), UiTheme.DANGER);
        } catch (RuntimeException exception) {
            showMessage("导入失败：" + exception.getMessage(), UiTheme.DANGER);
        } finally {
            updateDraftActions();
        }
    }

    private List<TaskDraft> collectDrafts() {
        if (draftModel.getRowCount() == 0) {
            throw new IllegalArgumentException("请先点击“解析预览”生成任务草稿");
        }
        List<TaskDraft> drafts = new ArrayList<TaskDraft>();
        for (int row = 0; row < draftModel.getRowCount(); row++) {
            DraftEntry entry = draftModel.entryAt(row);
            if (entry.hasWarning()) {
                selectDraftRow(row);
                throw new IllegalArgumentException("第 " + (row + 1)
                        + " 条草稿仍待核对：" + entry.getWarning());
            }
            try {
                drafts.add(entry.toTaskDraft());
            } catch (IllegalArgumentException exception) {
                selectDraftRow(row);
                throw new IllegalArgumentException("第 " + (row + 1)
                        + " 条草稿：" + exception.getMessage());
            }
        }
        return drafts;
    }

    private Course autoSelectCourse(String raw) {
        if (selectedValue(courseCombo) != null) {
            return null;
        }
        Course matched = UiSupport.inferCourse(
                raw, layer.courseService().listCourses(false));
        if (matched != null) {
            selectLong(courseCombo, matched.getId());
        }
        return matched;
    }

    private void selectDraftRow(int row) {
        if (row < 0 || row >= draftModel.getRowCount()) {
            return;
        }
        draftTable.setRowSelectionInterval(row, row);
        draftTable.scrollRectToVisible(draftTable.getCellRect(row, 0, true));
    }

    private void setLocked(boolean locked) {
        noticeArea.setEditable(!locked);
        pasteButton.setEnabled(!locked);
        clearButton.setEnabled(!locked);
        parseButton.setEnabled(!locked);
        courseCombo.setEnabled(!locked);
        assigneeCombo.setEnabled(!locked);
        priorityCombo.setEnabled(!locked);
        draftModel.setEditable(!locked);
    }

    private void updateDraftSummary() {
        int count = draftModel.getRowCount();
        int review = 0;
        for (DraftEntry entry : draftModel.entries()) {
            if (entry.hasWarning()) {
                review++;
            }
        }
        draftCountLabel.setText("任务草稿（" + count + " 条"
                + (review > 0 ? "，待核对 " + review + " 条" : "") + "）");
    }

    private void updateDraftActions() {
        boolean hasSelection = draftTable.getSelectedRowCount() > 0;
        boolean hasWarning = false;
        String selectedWarning = null;
        for (int row : draftTable.getSelectedRows()) {
            if (row >= 0 && row < draftModel.getRowCount()
                    && draftModel.entryAt(row).hasWarning()) {
                hasWarning = true;
                if (selectedWarning == null) {
                    selectedWarning = draftModel.entryAt(row).getWarning();
                }
            }
        }
        markReviewedButton.setEnabled(!imported && hasWarning);
        removeButton.setEnabled(!imported && hasSelection);
        importButton.setEnabled(!imported && !duplicateNotice
                && draftModel.getRowCount() > 0);
        draftHintLabel.setText(selectedWarning == null
                ? DRAFT_HINT
                : "核对提示：" + selectedWarning + "  修改后点击“标记已核对”。");
    }

    private void stopEditing() {
        if (draftTable.isEditing() && draftTable.getCellEditor() != null) {
            draftTable.getCellEditor().stopCellEditing();
        }
    }

    private void clearMessage() {
        showMessage(" ", UiTheme.TEXT_MUTED);
    }

    private void showMessage(String message, Color color) {
        messageLabel.setText(message == null || message.isBlank() ? " " : message);
        messageLabel.setForeground(color);
    }

    private void styleCombo(JComboBox<?> combo, int width) {
        combo.setFont(UiTheme.font(Font.PLAIN, 13));
        combo.setBackground(UiTheme.SURFACE);
        combo.setPreferredSize(new Dimension(width, 32));
        combo.setMaximumRowCount(16);
    }

    private static <T> void selectLong(JComboBox<UiChoice<Long>> combo, Long value) {
        for (int index = 0; index < combo.getItemCount(); index++) {
            if (Objects.equals(combo.getItemAt(index).value(), value)) {
                combo.setSelectedIndex(index);
                return;
            }
        }
        if (combo.getItemCount() > 0) {
            combo.setSelectedIndex(0);
        }
    }

    private static void selectPriority(JComboBox<UiChoice<TaskPriority>> combo,
            TaskPriority priority) {
        for (int index = 0; index < combo.getItemCount(); index++) {
            if (combo.getItemAt(index).value() == priority) {
                combo.setSelectedIndex(index);
                return;
            }
        }
        if (combo.getItemCount() > 0) {
            combo.setSelectedIndex(0);
        }
    }

    @SuppressWarnings("unchecked")
    private static <T> T selectedValue(JComboBox<UiChoice<T>> combo) {
        Object selected = combo.getSelectedItem();
        return selected == null ? null : ((UiChoice<T>) selected).value();
    }

    private static final class DraftCellRenderer extends DefaultTableCellRenderer {
        private final boolean status;

        private DraftCellRenderer(boolean status) {
            this.status = status;
        }

        @Override
        public Component getTableCellRendererComponent(JTable table, Object value,
                boolean isSelected, boolean hasFocus, int row, int column) {
            Component component = super.getTableCellRendererComponent(
                    table, value, isSelected, hasFocus, row, column);
            setBorder(UiTheme.padding(0, 8, 0, 8));
            setHorizontalAlignment(SwingConstants.LEFT);
            setFont(UiTheme.font(status ? Font.BOLD : Font.PLAIN, 13));
            if (!isSelected) {
                String text = value == null ? "" : value.toString();
                if (status) {
                    setForeground("可导入".equals(text) ? UiTheme.SUCCESS : UiTheme.DANGER);
                } else {
                    setForeground("—".equals(text) ? UiTheme.TEXT_MUTED : UiTheme.WARNING);
                }
            }
            return component;
        }
    }
}

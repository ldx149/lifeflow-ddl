package com.lifeflow.ui;

import com.lifeflow.DataLayer;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.Course;
import com.lifeflow.model.Task;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.TaskStatus;
import com.lifeflow.model.User;
import com.lifeflow.model.UserRole;
import com.lifeflow.notification.ImportResult;
import com.lifeflow.statistics.TaskStatistics;

import javax.swing.AbstractAction;
import javax.swing.BorderFactory;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JFileChooser;
import javax.swing.JFrame;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.KeyStroke;
import javax.swing.ListSelectionModel;
import javax.swing.SwingConstants;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.table.DefaultTableCellRenderer;
import java.awt.BorderLayout;
import java.awt.CardLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.event.ActionEvent;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.io.File;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/**
 * 主窗口：任务列表、筛选、统计概览、提醒、导出以及任务/课程操作。
 */
public final class MainFrame extends JFrame {
    private final DataLayer layer;
    private final User currentUser;

    private final TaskTableModel tableModel = new TaskTableModel();
    private final JTable table = new JTable(tableModel) {
        @Override
        public String getToolTipText(MouseEvent event) {
            int row = rowAtPoint(event.getPoint());
            if (row < 0) {
                return null;
            }
            Task task = tableModel.taskAt(convertRowIndexToModel(row));
            if (task.getDescription() == null || task.getDescription().isBlank()) {
                return task.getTitle();
            }
            return task.getTitle() + "：" + task.getDescription();
        }
    };

    private final JTextField searchField = new HintTextField("搜索标题或描述", 16);
    private final JComboBox<UiChoice<TaskStatus>> statusFilter =
            new JComboBox<UiChoice<TaskStatus>>();
    private final JComboBox<UiChoice<Long>> courseFilter =
            new JComboBox<UiChoice<Long>>();
    private final JComboBox<UiChoice<Long>> assigneeFilter =
            new JComboBox<UiChoice<Long>>();

    private final JLabel totalValue = UiTheme.label("0", Font.BOLD, 26, UiTheme.TEXT);
    private final JLabel pendingValue = UiTheme.label("0", Font.BOLD, 26, UiTheme.WARNING);
    private final JLabel completedValue = UiTheme.label("0", Font.BOLD, 26, UiTheme.SUCCESS);
    private final JLabel overdueValue = UiTheme.label("0", Font.BOLD, 26, UiTheme.DANGER);

    private final AppButton newButton = new AppButton("新建任务", AppButton.Style.PRIMARY);
    private final AppButton importButton = new AppButton("导入通知", AppButton.Style.SECONDARY);
    private final AppButton editButton = new AppButton("编辑", AppButton.Style.SECONDARY);
    private final AppButton completeButton = new AppButton("完成任务", AppButton.Style.SECONDARY);
    private final AppButton reopenButton = new AppButton("恢复", AppButton.Style.SECONDARY);
    private final AppButton deleteButton = new AppButton("删除", AppButton.Style.DANGER);
    private final AppButton courseButton = new AppButton("管理课程", AppButton.Style.SECONDARY);
    private final AppButton refreshButton = new AppButton("刷新", AppButton.Style.GHOST);
    private final AppButton reminderButton = new AppButton("提醒", AppButton.Style.SECONDARY);
    private final AppButton statisticsButton = new AppButton("统计", AppButton.Style.GHOST);
    private final AppButton exportButton = new AppButton("导出", AppButton.Style.GHOST);

    private final JPanel tableCards = new JPanel(new CardLayout());
    private final JTextArea descriptionArea = new JTextArea(2, 20);
    private final JLabel statusLabel = UiTheme.label("", Font.PLAIN, 11, UiTheme.TEXT_MUTED);

    private final Map<Long, Course> coursesById = new LinkedHashMap<Long, Course>();
    private final Map<Long, String> courseLabels = new HashMap<Long, String>();
    private final Map<Long, String> userLabels = new HashMap<Long, String>();
    private final List<Task> allTasks = new ArrayList<Task>();
    private final List<Task> visibleTasks = new ArrayList<Task>();

    private boolean updatingFilters;

    public MainFrame(DataLayer layer, User currentUser) {
        this.layer = Objects.requireNonNull(layer, "layer");
        this.currentUser = Objects.requireNonNull(currentUser, "currentUser");

        setTitle("LifeFlow DDL");
        setDefaultCloseOperation(EXIT_ON_CLOSE);
        setMinimumSize(new Dimension(1040, 680));
        setSize(1200, 780);
        setLocationRelativeTo(null);
        initFilters();
        initActions();
        setContentPane(createRoot());
        installShortcuts();
        loadData(null);
    }

    private void initFilters() {
        statusFilter.addItem(new UiChoice<TaskStatus>(null, "全部状态"));
        statusFilter.addItem(new UiChoice<TaskStatus>(TaskStatus.PENDING, "待完成"));
        statusFilter.addItem(new UiChoice<TaskStatus>(TaskStatus.COMPLETED, "已完成"));
        styleCombo(statusFilter, 110);
        courseFilter.addItem(new UiChoice<Long>(null, "全部课程"));
        styleCombo(courseFilter, 180);
        assigneeFilter.addItem(new UiChoice<Long>(null, "全部负责人"));
        styleCombo(assigneeFilter, 150);

        statusFilter.addActionListener(event -> {
            if (!updatingFilters) {
                applyFilters(null);
            }
        });
        courseFilter.addActionListener(event -> {
            if (!updatingFilters) {
                applyFilters(null);
            }
        });
        assigneeFilter.addActionListener(event -> {
            if (!updatingFilters) {
                applyFilters(null);
            }
        });
        searchField.setPreferredSize(new Dimension(210, 32));
        styleInput(searchField);
        searchField.getDocument().addDocumentListener(new javax.swing.event.DocumentListener() {
            @Override
            public void insertUpdate(javax.swing.event.DocumentEvent event) {
                if (!updatingFilters) {
                    applyFilters(null);
                }
            }

            @Override
            public void removeUpdate(javax.swing.event.DocumentEvent event) {
                if (!updatingFilters) {
                    applyFilters(null);
                }
            }

            @Override
            public void changedUpdate(javax.swing.event.DocumentEvent event) {
                if (!updatingFilters) {
                    applyFilters(null);
                }
            }
        });
    }

    private void initActions() {
        newButton.setToolTipText("新建任务（Ctrl+N）");
        importButton.setToolTipText("粘贴通知并批量导入任务（Ctrl+I）");
        editButton.setToolTipText("编辑选中任务（Enter 或双击）");
        completeButton.setToolTipText("将选中任务标记为已完成");
        reopenButton.setToolTipText("将选中任务恢复为待完成");
        deleteButton.setToolTipText("删除选中任务（Delete）");
        courseButton.setToolTipText("新增、启用或停用课程");
        refreshButton.setToolTipText("重新加载数据（F5）");
        reminderButton.setToolTipText("查看或设置选中任务的提醒");
        statisticsButton.setToolTipText("查看全部任务统计");
        exportButton.setToolTipText("将当前筛选结果导出为 CSV");
        reminderButton.setEnabled(false);
        exportButton.setEnabled(false);

        newButton.addActionListener(event -> createTask());
        importButton.addActionListener(event -> importNotifications());
        editButton.addActionListener(event -> editSelectedTask());
        completeButton.addActionListener(event -> changeStatus(TaskStatus.COMPLETED));
        reopenButton.addActionListener(event -> changeStatus(TaskStatus.PENDING));
        deleteButton.addActionListener(event -> deleteSelectedTask());
        courseButton.addActionListener(event -> manageCourses());
        refreshButton.addActionListener(event -> reloadWithSelection());
        reminderButton.addActionListener(event -> manageReminder());
        statisticsButton.addActionListener(event -> showStatistics());
        exportButton.addActionListener(event -> exportVisibleTasks());
    }

    private JPanel createRoot() {
        JPanel root = new JPanel(new BorderLayout());
        root.setBackground(UiTheme.BACKGROUND);
        root.add(createHeader(), BorderLayout.NORTH);

        JPanel content = new JPanel(new BorderLayout(0, 14));
        content.setOpaque(false);
        content.setBorder(UiTheme.padding(18, 22, 10, 22));

        JPanel top = new JPanel(new BorderLayout(0, 12));
        top.setOpaque(false);
        top.add(createSummaryCards(), BorderLayout.NORTH);
        top.add(createFilterBar(), BorderLayout.SOUTH);
        content.add(top, BorderLayout.NORTH);
        content.add(createTableCard(), BorderLayout.CENTER);
        root.add(content, BorderLayout.CENTER);
        root.add(createStatusBar(), BorderLayout.SOUTH);
        return root;
    }

    private JPanel createHeader() {
        JPanel header = new JPanel(new BorderLayout());
        header.setBackground(UiTheme.SURFACE);
        header.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(0, 0, 1, 0, UiTheme.BORDER),
                UiTheme.padding(12, 22, 12, 22)));

        JPanel brand = new JPanel(new BorderLayout(0, 2));
        brand.setOpaque(false);
        brand.add(UiTheme.label("LifeFlow DDL", Font.BOLD, 20, UiTheme.PRIMARY_DARK),
                BorderLayout.NORTH);
        brand.add(UiTheme.label("课程截止日期与协作任务管理", Font.PLAIN, 12,
                UiTheme.TEXT_MUTED), BorderLayout.SOUTH);
        header.add(brand, BorderLayout.WEST);

        String role = currentUser.getRole() == UserRole.ADMIN ? "管理员" : "成员";
        JLabel userLabel = UiTheme.label(
                currentUser.getDisplayName() + "（" + currentUser.getUsername() + "） · " + role,
                Font.PLAIN, 13, UiTheme.TEXT);
        AppButton logoutButton = new AppButton("退出登录", AppButton.Style.GHOST);
        logoutButton.addActionListener(event -> logout());

        JPanel account = new JPanel(new FlowLayout(FlowLayout.RIGHT, 10, 0));
        account.setOpaque(false);
        account.add(userLabel);
        account.add(logoutButton);
        header.add(account, BorderLayout.EAST);
        return header;
    }

    private JPanel createSummaryCards() {
        JPanel cards = new JPanel(new GridLayout(1, 4, 12, 12));
        cards.setOpaque(false);
        cards.add(createSummaryCard("全部任务", totalValue));
        cards.add(createSummaryCard("待完成", pendingValue));
        cards.add(createSummaryCard("已完成", completedValue));
        cards.add(createSummaryCard("已逾期", overdueValue));
        return cards;
    }

    private JPanel createSummaryCard(String title, JLabel value) {
        CardPanel card = new CardPanel(new BorderLayout(0, 2), UiTheme.SURFACE, UiTheme.BORDER);
        card.setBorder(UiTheme.padding(14, 16, 12, 16));
        card.add(value, BorderLayout.CENTER);
        card.add(UiTheme.label(title, Font.PLAIN, 12, UiTheme.TEXT_MUTED),
                BorderLayout.SOUTH);
        return card;
    }

    private JPanel createFilterBar() {
        CardPanel bar = new CardPanel(new FlowLayout(FlowLayout.LEFT, 10, 8),
                UiTheme.SURFACE, UiTheme.BORDER, 14);
        bar.setBorder(UiTheme.padding(4, 12, 4, 12));

        bar.add(UiTheme.label("搜索", Font.BOLD, 12, UiTheme.TEXT));
        bar.add(searchField);
        bar.add(UiTheme.label("状态", Font.BOLD, 12, UiTheme.TEXT));
        bar.add(statusFilter);
        bar.add(UiTheme.label("课程", Font.BOLD, 12, UiTheme.TEXT));
        bar.add(courseFilter);
        bar.add(UiTheme.label("负责人", Font.BOLD, 12, UiTheme.TEXT));
        bar.add(assigneeFilter);

        AppButton resetButton = new AppButton("重置", AppButton.Style.GHOST);
        resetButton.addActionListener(event -> resetFilters());
        bar.add(resetButton);
        return bar;
    }

    private JPanel createTableCard() {
        CardPanel card = new CardPanel(new BorderLayout(0, 10), UiTheme.SURFACE, UiTheme.BORDER);
        card.setBorder(UiTheme.padding(14, 14, 12, 14));
        card.add(createActionBar(), BorderLayout.NORTH);
        card.add(createTableArea(), BorderLayout.CENTER);
        card.add(createDescriptionPanel(), BorderLayout.SOUTH);
        return card;
    }

    private JPanel createActionBar() {
        JPanel bar = new JPanel(new BorderLayout());
        bar.setOpaque(false);

        JPanel left = new JPanel(new FlowLayout(FlowLayout.LEFT, 8, 0));
        left.setOpaque(false);
        left.add(UiTheme.label("任务列表", Font.BOLD, 15, UiTheme.TEXT));
        left.add(newButton);
        left.add(importButton);
        left.add(editButton);
        left.add(completeButton);
        left.add(reopenButton);
        left.add(reminderButton);
        left.add(deleteButton);

        JPanel right = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        right.setOpaque(false);
        right.add(statisticsButton);
        right.add(exportButton);
        right.add(courseButton);
        right.add(refreshButton);

        bar.add(left, BorderLayout.WEST);
        bar.add(right, BorderLayout.EAST);
        return bar;
    }

    private JPanel createTableArea() {
        tableCards.setOpaque(false);
        styleTable();
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER));
        scroll.getViewport().setBackground(UiTheme.SURFACE);
        tableCards.add(scroll, "table");

        JPanel empty = new JPanel(new GridLayout(1, 1));
        empty.setBackground(UiTheme.SURFACE);
        JLabel hint = UiTheme.label("没有符合条件的任务，试试调整筛选条件或新建任务。",
                Font.PLAIN, 13, UiTheme.TEXT_MUTED);
        hint.setHorizontalAlignment(SwingConstants.CENTER);
        empty.add(hint);
        tableCards.add(empty, "empty");
        return tableCards;
    }

    private void styleTable() {
        table.setFont(UiTheme.font(Font.PLAIN, 13));
        table.setRowHeight(34);
        table.setShowGrid(false);
        table.setShowHorizontalLines(false);
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setBackground(UiTheme.SURFACE);
        table.setForeground(UiTheme.TEXT);
        table.setSelectionBackground(UiTheme.PRIMARY_SOFT);
        table.setSelectionForeground(UiTheme.TEXT);
        table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        table.setAutoCreateRowSorter(true);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setBackground(UiTheme.SURFACE_ALT);
        table.getTableHeader().setPreferredSize(new Dimension(0, 36));

        DefaultTableCellRenderer header = new DefaultTableCellRenderer();
        header.setOpaque(true);
        header.setBackground(UiTheme.SURFACE_ALT);
        header.setForeground(UiTheme.TEXT_MUTED);
        header.setFont(UiTheme.font(Font.BOLD, 12));
        header.setBorder(UiTheme.padding(9, 10, 9, 10));
        table.getTableHeader().setDefaultRenderer(header);

        for (int column = 0; column < table.getColumnCount(); column++) {
            table.getColumnModel().getColumn(column)
                    .setCellRenderer(new TaskCellRenderer(tableModel, table, column));
        }
        int[] widths = {78, 300, 170, 132, 72, 110, 88};
        for (int column = 0; column < widths.length; column++) {
            table.getColumnModel().getColumn(column).setPreferredWidth(widths[column]);
        }

        table.getSelectionModel().addListSelectionListener(event -> {
            if (!event.getValueIsAdjusting()) {
                onSelectionChanged();
            }
        });
        table.addMouseListener(new MouseAdapter() {
            @Override
            public void mouseClicked(MouseEvent event) {
                if (event.getClickCount() == 2 && SwingUtilities.isLeftMouseButton(event)) {
                    int row = table.rowAtPoint(event.getPoint());
                    if (row >= 0) {
                        table.setRowSelectionInterval(row, row);
                        editSelectedTask();
                    }
                }
            }
        });
    }

    private JPanel createDescriptionPanel() {
        CardPanel detail = new CardPanel(new BorderLayout(0, 4), UiTheme.SURFACE_ALT, null, 10);
        detail.setBorder(UiTheme.padding(9, 12, 8, 12));
        detail.add(UiTheme.label("任务描述", Font.BOLD, 11, UiTheme.TEXT_MUTED),
                BorderLayout.NORTH);

        descriptionArea.setEditable(false);
        descriptionArea.setLineWrap(true);
        descriptionArea.setWrapStyleWord(true);
        descriptionArea.setFont(UiTheme.font(Font.PLAIN, 13));
        descriptionArea.setForeground(UiTheme.TEXT_MUTED);
        descriptionArea.setOpaque(false);
        descriptionArea.setBorder(null);
        descriptionArea.setText("选择任务后可在此查看描述。");
        JScrollPane scroll = new JScrollPane(descriptionArea);
        scroll.setBorder(null);
        scroll.setOpaque(false);
        scroll.getViewport().setOpaque(false);
        scroll.setPreferredSize(new Dimension(0, 52));
        detail.add(scroll, BorderLayout.CENTER);
        return detail;
    }

    private JPanel createStatusBar() {
        JPanel status = new JPanel(new BorderLayout());
        status.setBackground(UiTheme.SURFACE);
        status.setBorder(BorderFactory.createCompoundBorder(
                BorderFactory.createMatteBorder(1, 0, 0, 0, UiTheme.BORDER),
                UiTheme.padding(8, 22, 8, 22)));
        status.add(statusLabel, BorderLayout.WEST);
        String databaseName = layer.database().getDatabasePath().getFileName() == null
                ? "ddl-management.db"
                : layer.database().getDatabasePath().getFileName().toString();
        JLabel databaseLabel = UiTheme.label("本地数据库 · " + databaseName,
                Font.PLAIN, 11, UiTheme.TEXT_MUTED);
        databaseLabel.setToolTipText(layer.database().getDatabasePath().toString());
        status.add(databaseLabel, BorderLayout.EAST);
        return status;
    }

    private void installShortcuts() {
        JComponent rootPane = getRootPane();
        bindShortcut(rootPane, KeyStroke.getKeyStroke(KeyEvent.VK_N, InputEvent.CTRL_DOWN_MASK),
                "newTask", this::createTask);
        bindShortcut(rootPane, KeyStroke.getKeyStroke(KeyEvent.VK_I, InputEvent.CTRL_DOWN_MASK),
                "importNotifications", this::importNotifications);
        bindShortcut(rootPane, KeyStroke.getKeyStroke(KeyEvent.VK_F5, 0),
                "refresh", this::reloadWithSelection);
        bindShortcut(rootPane, KeyStroke.getKeyStroke(KeyEvent.VK_F, InputEvent.CTRL_DOWN_MASK),
                "focusSearch", this::focusSearch);

        table.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_DELETE, 0), "deleteTask");
        table.getActionMap().put("deleteTask", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                deleteSelectedTask();
            }
        });
        table.getInputMap(JComponent.WHEN_FOCUSED)
                .put(KeyStroke.getKeyStroke(KeyEvent.VK_ENTER, 0), "editTask");
        table.getActionMap().put("editTask", new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                editSelectedTask();
            }
        });
    }

    private void bindShortcut(JComponent rootPane, KeyStroke keyStroke, String name,
            Runnable action) {
        rootPane.getInputMap(JComponent.WHEN_IN_FOCUSED_WINDOW).put(keyStroke, name);
        rootPane.getActionMap().put(name, new AbstractAction() {
            @Override
            public void actionPerformed(ActionEvent event) {
                action.run();
            }
        });
    }

    private void focusSearch() {
        searchField.requestFocusInWindow();
        searchField.selectAll();
    }

    private void resetFilters() {
        updatingFilters = true;
        searchField.setText("");
        statusFilter.setSelectedIndex(0);
        if (courseFilter.getItemCount() > 0) {
            courseFilter.setSelectedIndex(0);
        }
        if (assigneeFilter.getItemCount() > 0) {
            assigneeFilter.setSelectedIndex(0);
        }
        updatingFilters = false;
        applyFilters(null);
    }

    private void loadData(Long selectTaskId) {
        try {
            List<Task> tasks = layer.taskService().listTasks();
            List<Course> courses = layer.courseService().listCourses(true);
            List<User> users = layer.authService().listUsers();

            allTasks.clear();
            allTasks.addAll(tasks);
            coursesById.clear();
            courseLabels.clear();
            for (Course course : courses) {
                coursesById.put(course.getId(), course);
                courseLabels.put(course.getId(), course.getCode() + " · " + course.getName());
            }
            userLabels.clear();
            for (User user : users) {
                userLabels.put(user.getId(), user.getDisplayName());
            }

            updateFilterChoices(courses, users);
            updateSummary();
            applyFilters(selectTaskId);
        } catch (RuntimeException exception) {
            alert("加载失败", "无法读取任务数据：" + exception.getMessage());
        }
    }

    private void updateFilterChoices(List<Course> courses, List<User> users) {
        Long selectedCourseId = selectedValue(courseFilter);
        Long selectedAssigneeId = selectedValue(assigneeFilter);
        updatingFilters = true;
        try {
            courseFilter.removeAllItems();
            courseFilter.addItem(new UiChoice<Long>(null, "全部课程"));
            for (Course course : courses) {
                courseFilter.addItem(new UiChoice<Long>(
                        course.getId(), course.getCode() + " · " + course.getName()));
            }
            selectChoice(courseFilter, selectedCourseId);

            assigneeFilter.removeAllItems();
            assigneeFilter.addItem(new UiChoice<Long>(null, "全部负责人"));
            for (User user : users) {
                assigneeFilter.addItem(new UiChoice<Long>(
                        user.getId(), user.getDisplayName()));
            }
            selectChoice(assigneeFilter, selectedAssigneeId);
        } finally {
            updatingFilters = false;
        }
    }

    private void updateSummary() {
        TaskStatistics statistics = layer.statisticsService().snapshot(LocalDateTime.now());
        totalValue.setText(String.valueOf(statistics.getTotal()));
        pendingValue.setText(String.valueOf(statistics.getPending()));
        completedValue.setText(String.valueOf(statistics.getCompleted()));
        overdueValue.setText(String.valueOf(statistics.getOverdue()));
    }

    private void applyFilters(Long selectTaskId) {
        TaskStatus status = selectedValue(statusFilter);
        Long courseId = selectedValue(courseFilter);
        Long assigneeId = selectedValue(assigneeFilter);
        List<Task> visible = UiSupport.filterTasks(
                allTasks, searchField.getText(), status, courseId, assigneeId);
        visibleTasks.clear();
        visibleTasks.addAll(visible);
        exportButton.setEnabled(!visible.isEmpty());
        tableModel.setTasks(visible, courseLabels, userLabels);

        CardLayout layout = (CardLayout) tableCards.getLayout();
        layout.show(tableCards, visible.isEmpty() ? "empty" : "table");
        if (!visible.isEmpty() && selectTaskId != null) {
            selectTaskById(selectTaskId);
        }
        onSelectionChanged();
        statusLabel.setText("共 " + allTasks.size() + " 项任务 · 当前显示 " + visible.size() + " 项");
    }

    private void selectTaskById(long taskId) {
        for (int modelRow = 0; modelRow < tableModel.getRowCount(); modelRow++) {
            if (tableModel.taskAt(modelRow).getId() == taskId) {
                int viewRow = table.convertRowIndexToView(modelRow);
                if (viewRow >= 0) {
                    table.setRowSelectionInterval(viewRow, viewRow);
                    table.scrollRectToVisible(table.getCellRect(viewRow, 0, true));
                }
                return;
            }
        }
    }

    private void reloadWithSelection() {
        Task selected = selectedTask();
        loadData(selected == null ? null : selected.getId());
    }

    private void onSelectionChanged() {
        Task task = selectedTask();
        boolean hasSelection = task != null;
        editButton.setEnabled(hasSelection);
        deleteButton.setEnabled(hasSelection);
        reminderButton.setEnabled(hasSelection);
        completeButton.setEnabled(hasSelection && task.getStatus() == TaskStatus.PENDING);
        reopenButton.setEnabled(hasSelection && task.getStatus() == TaskStatus.COMPLETED);

        if (!hasSelection) {
            descriptionArea.setText("选择任务后可在此查看描述。");
            descriptionArea.setForeground(UiTheme.TEXT_MUTED);
        } else {
            String description = task.getDescription();
            descriptionArea.setText(description == null || description.isBlank()
                    ? "（无描述）"
                    : description);
            descriptionArea.setForeground(UiTheme.TEXT);
            descriptionArea.setCaretPosition(0);
        }
    }

    private Task selectedTask() {
        int viewRow = table.getSelectedRow();
        if (viewRow < 0) {
            return null;
        }
        int modelRow = table.convertRowIndexToModel(viewRow);
        if (modelRow < 0 || modelRow >= tableModel.getRowCount()) {
            return null;
        }
        return tableModel.taskAt(modelRow);
    }

    private void createTask() {
        try {
            Long savedId = TaskDialog.show(this, layer, currentUser, null);
            if (savedId != null) {
                loadData(savedId);
            }
        } catch (RuntimeException exception) {
            alert("新建失败", "无法打开新建任务窗口：" + exception.getMessage());
        }
    }

    private void importNotifications() {
        try {
            ImportResult result = NotificationImportDialog.show(this, layer, currentUser);
            if (result != null) {
                Long selectTaskId = result.getCreatedTasks().isEmpty()
                        ? null
                        : result.getCreatedTasks().get(0).getId();
                loadData(selectTaskId);
            }
        } catch (RuntimeException exception) {
            alert("导入通知", "无法打开导入窗口：" + exception.getMessage());
        }
    }

    private void editSelectedTask() {
        Task task = selectedTask();
        if (task == null) {
            return;
        }
        try {
            Long savedId = TaskDialog.show(this, layer, currentUser, task);
            if (savedId != null) {
                loadData(savedId);
            }
        } catch (RuntimeException exception) {
            alert("编辑失败", "无法打开编辑任务窗口：" + exception.getMessage());
        }
    }

    private void changeStatus(TaskStatus target) {
        Task task = selectedTask();
        if (task == null) {
            return;
        }
        try {
            ServiceResult<Task> result = target == TaskStatus.COMPLETED
                    ? layer.taskService().completeTask(task.getId())
                    : layer.taskService().reopenTask(task.getId());
            if (!result.isOk()) {
                alert("操作失败", result.getMessage());
                return;
            }
            loadData(task.getId());
        } catch (RuntimeException exception) {
            alert("操作失败", exception.getMessage());
        }
    }

    private void deleteSelectedTask() {
        Task task = selectedTask();
        if (task == null) {
            return;
        }
        Object[] options = {"删除", "取消"};
        int choice = JOptionPane.showOptionDialog(this,
                "确定删除任务“" + task.getTitle() + "”吗？删除后无法恢复。",
                "删除任务", JOptionPane.YES_NO_OPTION, JOptionPane.WARNING_MESSAGE,
                null, options, options[1]);
        if (choice != 0) {
            return;
        }
        try {
            ServiceResult<Void> result = layer.taskService().deleteTask(task.getId());
            if (!result.isOk()) {
                alert("删除失败", result.getMessage());
                return;
            }
            loadData(null);
        } catch (RuntimeException exception) {
            alert("删除失败", exception.getMessage());
        }
    }

    private void manageCourses() {
        try {
            if (CourseDialog.show(this, layer)) {
                reloadWithSelection();
            }
        } catch (RuntimeException exception) {
            alert("课程管理失败", exception.getMessage());
        }
    }

    private void manageReminder() {
        Task task = selectedTask();
        if (task == null) {
            return;
        }
        try {
            ReminderDialog.show(this, layer, task);
        } catch (RuntimeException exception) {
            alert("提醒", "无法打开提醒窗口：" + exception.getMessage());
        }
    }

    private void showStatistics() {
        try {
            StatisticsDialog.show(this, layer);
        } catch (RuntimeException exception) {
            alert("统计", "无法打开统计窗口：" + exception.getMessage());
        }
    }

    private void exportVisibleTasks() {
        if (visibleTasks.isEmpty()) {
            alert("导出", "当前没有可导出的任务");
            return;
        }
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("导出当前任务列表");
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter("CSV 文件 (*.csv)", "csv"));
        chooser.setSelectedFile(new File("lifeflow-tasks.csv"));
        if (chooser.showSaveDialog(this) != JFileChooser.APPROVE_OPTION) {
            return;
        }
        File selected = chooser.getSelectedFile();
        File target = UiSupport.withCsvExtension(selected);
        if (target == null) {
            return;
        }
        if (UiSupport.needsOverwritePrompt(target)) {
            int choice = JOptionPane.showConfirmDialog(this,
                    "文件已存在：\n" + target.getAbsolutePath() + "\n是否覆盖？",
                    "确认覆盖", JOptionPane.YES_NO_OPTION);
            if (choice != JOptionPane.YES_OPTION) {
                return;
            }
        }
        try {
            ServiceResult<Path> result = layer.exportService()
                    .exportTasks(target.toPath(), new ArrayList<Task>(visibleTasks));
            if (!result.isOk()) {
                alert("导出失败", result.getMessage());
                return;
            }
            JOptionPane.showMessageDialog(this,
                    "已导出 " + visibleTasks.size() + " 项任务到：\n" + target.getAbsolutePath(),
                    "导出完成", JOptionPane.INFORMATION_MESSAGE);
        } catch (RuntimeException exception) {
            alert("导出失败", exception.getMessage());
        }
    }

    private void logout() {
        dispose();
        LoginFrame.open(layer);
    }

    private void alert(String title, String message) {
        JOptionPane.showOptionDialog(this,
                message == null || message.isBlank() ? "操作失败" : message,
                title, JOptionPane.DEFAULT_OPTION, JOptionPane.ERROR_MESSAGE,
                null, new Object[] {"确定"}, "确定");
    }

    private void styleInput(JTextField field) {
        if (field.getBorder() == null) {
            field.setBorder(UiTheme.padding(6, 8, 6, 8));
        } else {
            field.setBorder(BorderFactory.createCompoundBorder(field.getBorder(),
                    UiTheme.padding(5, 7, 5, 7)));
        }
        field.setFont(UiTheme.font(Font.PLAIN, 13));
    }

    private void styleCombo(JComboBox<?> combo, int width) {
        combo.setFont(UiTheme.font(Font.PLAIN, 13));
        combo.setBackground(UiTheme.SURFACE);
        combo.setPreferredSize(new Dimension(width, 32));
        combo.setMaximumRowCount(16);
    }

    @SuppressWarnings("unchecked")
    private static <T> T selectedValue(JComboBox<UiChoice<T>> combo) {
        Object selected = combo.getSelectedItem();
        return selected == null ? null : ((UiChoice<T>) selected).value();
    }

    private static <T> void selectChoice(JComboBox<UiChoice<T>> combo, T value) {
        for (int index = 0; index < combo.getItemCount(); index++) {
            UiChoice<T> choice = combo.getItemAt(index);
            if (Objects.equals(choice.value(), value)) {
                combo.setSelectedIndex(index);
                return;
            }
        }
        if (combo.getItemCount() > 0) {
            combo.setSelectedIndex(0);
        }
    }

    /**
     * 根据列给任务单元格设置不同颜色，并保持选中行文字清晰。
     */
    private static final class TaskCellRenderer extends DefaultTableCellRenderer {
        private final TaskTableModel model;
        private final JTable owner;
        private final int column;

        private TaskCellRenderer(TaskTableModel model, JTable owner, int column) {
            this.model = model;
            this.owner = owner;
            this.column = column;
        }

        @Override
        public Component getTableCellRendererComponent(JTable source, Object value,
                boolean isSelected, boolean hasFocus, int row, int columnIndex) {
            Component component = super.getTableCellRendererComponent(
                    source, value, isSelected, hasFocus, row, columnIndex);
            setBorder(UiTheme.padding(0, 10, 0, 10));
            setHorizontalAlignment(SwingConstants.LEFT);
            int modelRow = owner.convertRowIndexToModel(row);
            Task task = model.taskAt(modelRow);
            setFont(UiTheme.font(column == 1 ? Font.BOLD : Font.PLAIN, 13));

            if (isSelected) {
                setForeground(source.getSelectionForeground());
                return component;
            }
            Color color = UiTheme.TEXT;
            if (column == 0) {
                color = task.getStatus() == TaskStatus.COMPLETED
                        ? UiTheme.SUCCESS
                        : UiTheme.WARNING;
            } else if (column == 3) {
                color = UiSupport.isOverdue(task, LocalDateTime.now())
                        ? UiTheme.DANGER
                        : UiTheme.TEXT;
            } else if (column == 4) {
                TaskPriority priority = task.getPriority();
                color = priority == TaskPriority.HIGH
                        ? UiTheme.DANGER
                        : priority == TaskPriority.MEDIUM ? UiTheme.WARNING : UiTheme.SUCCESS;
            }
            setForeground(color);
            return component;
        }
    }
}

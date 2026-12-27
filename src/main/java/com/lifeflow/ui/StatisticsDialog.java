package com.lifeflow.ui;

import com.lifeflow.DataLayer;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.Task;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.TaskStatus;
import com.lifeflow.model.User;
import com.lifeflow.statistics.TaskStatistics;

import javax.swing.BorderFactory;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTabbedPane;
import javax.swing.JTable;
import javax.swing.KeyStroke;
import javax.swing.table.DefaultTableCellRenderer;
import javax.swing.table.DefaultTableModel;
import javax.swing.filechooser.FileNameExtensionFilter;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.io.File;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

/**
 * 全部任务的统计概览，并支持将当前统计结果导出为 CSV。
 */
public final class StatisticsDialog extends JDialog {
    private final DataLayer layer;
    private final TaskStatistics statistics;
    private final LocalDateTime generatedAt;
    private final JLabel errorLabel = new JLabel(" ");
    private final AppButton exportButton = new AppButton("导出统计 CSV", AppButton.Style.SECONDARY);
    private final AppButton closeButton = new AppButton("关闭", AppButton.Style.GHOST);

    private StatisticsDialog(Window owner, DataLayer layer) {
        super(owner, "统计概览", ModalityType.APPLICATION_MODAL);
        this.layer = Objects.requireNonNull(layer, "layer");
        this.generatedAt = LocalDateTime.now().withSecond(0).withNano(0);
        this.statistics = layer.statisticsService().snapshot(generatedAt);

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setContentPane(createContent());
        pack();
        setMinimumSize(new Dimension(820, 640));
        setResizable(false);
        setLocationRelativeTo(owner);

        getRootPane().registerKeyboardAction(event -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        exportButton.addActionListener(event -> exportStatistics());
        closeButton.addActionListener(event -> dispose());
    }

    public static void show(Window owner, DataLayer layer) {
        StatisticsDialog dialog = new StatisticsDialog(owner, layer);
        dialog.setVisible(true);
    }

    private JPanel createContent() {
        JPanel root = new JPanel(new BorderLayout(0, 14));
        root.setBackground(UiTheme.SURFACE);
        root.setBorder(UiTheme.padding(22, 26, 18, 26));

        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        JPanel heading = new JPanel(new BorderLayout(0, 4));
        heading.setOpaque(false);
        heading.add(UiTheme.label("统计概览", Font.BOLD, 22, UiTheme.TEXT),
                BorderLayout.NORTH);
        heading.add(UiTheme.label(
                "基于全部任务的实时统计，不受主界面筛选条件影响。",
                Font.PLAIN, 13, UiTheme.TEXT_MUTED), BorderLayout.SOUTH);
        header.add(heading, BorderLayout.WEST);
        header.add(UiTheme.label("统计时间：" + UiSupport.formatDateTime(generatedAt),
                Font.PLAIN, 12, UiTheme.TEXT_MUTED), BorderLayout.EAST);
        root.add(header, BorderLayout.NORTH);

        JPanel body = new JPanel(new BorderLayout(0, 14));
        body.setOpaque(false);
        body.add(createSummaryCards(), BorderLayout.NORTH);
        body.add(createBreakdownPanel(), BorderLayout.CENTER);
        root.add(body, BorderLayout.CENTER);

        errorLabel.setFont(UiTheme.font(Font.PLAIN, 12));
        errorLabel.setForeground(UiTheme.DANGER);
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setOpaque(false);
        footer.add(errorLabel, BorderLayout.CENTER);
        JPanel buttons = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        buttons.setOpaque(false);
        buttons.add(exportButton);
        buttons.add(closeButton);
        footer.add(buttons, BorderLayout.EAST);
        root.add(footer, BorderLayout.SOUTH);
        return root;
    }

    private JPanel createSummaryCards() {
        JPanel cards = new JPanel(new GridLayout(2, 4, 12, 12));
        cards.setOpaque(false);
        cards.add(summaryCard("全部任务", String.valueOf(statistics.getTotal()),
                UiTheme.TEXT));
        cards.add(summaryCard("待完成", String.valueOf(statistics.getPending()),
                UiTheme.WARNING));
        cards.add(summaryCard("已完成", String.valueOf(statistics.getCompleted()),
                UiTheme.SUCCESS));
        cards.add(summaryCard("已逾期", String.valueOf(statistics.getOverdue()),
                UiTheme.DANGER));
        cards.add(summaryCard("今日到期", String.valueOf(statistics.getDueToday()),
                UiTheme.WARNING));
        cards.add(summaryCard("7天内到期", String.valueOf(statistics.getDueWithinSevenDays()),
                UiTheme.WARNING));
        cards.add(summaryCard("完成率", UiSupport.formatPercent(statistics.getCompletionRate()),
                UiTheme.SUCCESS));
        cards.add(summaryCard("未设置截止", String.valueOf(statistics.getWithoutDueDate()),
                UiTheme.TEXT_MUTED));
        return cards;
    }

    private JPanel summaryCard(String title, String value, Color valueColor) {
        CardPanel card = new CardPanel(new BorderLayout(0, 2), UiTheme.SURFACE, UiTheme.BORDER);
        card.setBorder(UiTheme.padding(12, 14, 10, 14));
        card.add(UiTheme.label(value, Font.BOLD, 24, valueColor), BorderLayout.CENTER);
        card.add(UiTheme.label(title, Font.PLAIN, 12, UiTheme.TEXT_MUTED),
                BorderLayout.SOUTH);
        return card;
    }

    private JPanel createBreakdownPanel() {
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        JTabbedPane tabs = new JTabbedPane();
        tabs.setFont(UiTheme.font(Font.BOLD, 13));
        tabs.setBackground(UiTheme.SURFACE);
        tabs.addTab("任务明细", createTaskDetailPanel());
        tabs.addTab("负责人进度", createAssigneeProgressPanel());
        tabs.addTab("分类明细", createCategoryTablePanel());
        panel.add(tabs, BorderLayout.CENTER);
        return panel;
    }

    private JPanel createTaskDetailPanel() {
        JTable table = new JTable(buildTaskDetailModel());
        styleTable(table);
        styleTaskColumns(table);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER));
        scroll.getViewport().setBackground(UiTheme.SURFACE);
        scroll.setPreferredSize(new Dimension(720, 280));

        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        panel.add(UiTheme.label(
                "查看具体 DDL 名称、状态、负责人、截止时间和优先级。",
                Font.PLAIN, 12, UiTheme.TEXT_MUTED), BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private DefaultTableModel buildTaskDetailModel() {
        DefaultTableModel model = new DefaultTableModel(
                new Object[] {"状态", "DDL 名称", "负责人", "截止时间", "优先级"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };

        Map<Long, String> userNames = new HashMap<Long, String>();
        for (User user : layer.authService().listUsers()) {
            userNames.put(user.getId(), user.getDisplayName());
        }

        List<Task> tasks = new ArrayList<Task>(layer.taskService().listTasks());
        tasks.sort(Comparator
                .comparing((Task task) -> task.getStatus() == TaskStatus.COMPLETED)
                .thenComparing(task -> task.getDueAt() == null
                        ? LocalDateTime.MAX
                        : task.getDueAt())
                .thenComparing(Task::getTitle));
        for (Task task : tasks) {
            String status = task.getStatus() == TaskStatus.COMPLETED
                    ? "已完成"
                    : UiSupport.isOverdue(task, generatedAt) ? "已逾期" : "待完成";
            model.addRow(new Object[] {
                    status,
                    task.getTitle(),
                    task.getAssigneeId() == null
                            ? "未分配"
                            : userNames.getOrDefault(task.getAssigneeId(), "未知成员"),
                    task.getDueAt() == null ? "未设置" : UiSupport.formatDateTime(task.getDueAt()),
                    UiSupport.priorityLabel(task.getPriority())
            });
        }
        return model;
    }

    private JPanel createCategoryTablePanel() {
        JTable table = new JTable(buildTableModel());
        styleTable(table);
        styleCategoryColumns(table);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER));
        scroll.getViewport().setBackground(UiTheme.SURFACE);
        scroll.setPreferredSize(new Dimension(720, 300));
        JPanel panel = new JPanel(new BorderLayout());
        panel.setOpaque(false);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private JPanel createAssigneeProgressPanel() {
        JTable table = new JTable(buildAssigneeProgressModel());
        styleTable(table);
        styleProgressColumns(table);
        JScrollPane scroll = new JScrollPane(table);
        scroll.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER));
        scroll.getViewport().setBackground(UiTheme.SURFACE);
        scroll.setPreferredSize(new Dimension(720, 280));

        JPanel panel = new JPanel(new BorderLayout(0, 6));
        panel.setOpaque(false);
        panel.add(UiTheme.label(
                "按负责人统计总任务、待完成、已完成、逾期和完成率；逾期只统计截止时间已过的待完成任务。",
                Font.PLAIN, 12, UiTheme.TEXT_MUTED), BorderLayout.NORTH);
        panel.add(scroll, BorderLayout.CENTER);
        return panel;
    }

    private DefaultTableModel buildAssigneeProgressModel() {
        DefaultTableModel model = new DefaultTableModel(
                new Object[] {"负责人", "总任务", "待完成", "已完成", "逾期", "完成率"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        List<Task> tasks = layer.taskService().listTasks();
        List<User> users = layer.authService().listUsers();
        for (AssigneeProgress progress
                : UiSupport.assigneeProgress(tasks, users, generatedAt)) {
            model.addRow(new Object[] {
                    progress.getName(),
                    progress.getTotal(),
                    progress.getPending(),
                    progress.getCompleted(),
                    progress.getOverdue(),
                    UiSupport.formatPercent(progress.getCompletionRate())
            });
        }
        return model;
    }

    private DefaultTableModel buildTableModel() {
        DefaultTableModel model = new DefaultTableModel(
                new Object[] {"维度", "项目", "数量"}, 0) {
            @Override
            public boolean isCellEditable(int row, int column) {
                return false;
            }
        };
        model.addRow(new Object[] {"状态", "待完成", statistics.getPending()});
        model.addRow(new Object[] {"状态", "已完成", statistics.getCompleted()});
        for (TaskPriority priority : TaskPriority.values()) {
            model.addRow(new Object[] {"优先级", UiSupport.priorityLabel(priority),
                    statistics.getPriorityCounts().getOrDefault(priority, 0)});
        }

        List<User> users = layer.authService().listUsers();
        Map<Long, String> userNames = new HashMap<Long, String>();
        Set<Long> knownUserIds = new HashSet<Long>();
        for (User user : users) {
            userNames.put(user.getId(), user.getDisplayName());
            knownUserIds.add(user.getId());
            model.addRow(new Object[] {"负责人", userNames.get(user.getId()),
                    statistics.getAssigneeCounts().getOrDefault(user.getId(), 0)});
        }
        for (Map.Entry<Long, Integer> entry : statistics.getAssigneeCounts().entrySet()) {
            if (!knownUserIds.contains(entry.getKey())) {
                model.addRow(new Object[] {"负责人", "未知成员（" + entry.getKey() + "）",
                        entry.getValue()});
            }
        }
        if (statistics.getUnassigned() > 0) {
            model.addRow(new Object[] {"负责人", "未分配", statistics.getUnassigned()});
        }
        return model;
    }

    private void styleTable(JTable table) {
        table.setFont(UiTheme.font(Font.PLAIN, 13));
        table.setRowHeight(30);
        table.setShowGrid(false);
        table.setShowHorizontalLines(false);
        table.setShowVerticalLines(false);
        table.setIntercellSpacing(new Dimension(0, 0));
        table.setFillsViewportHeight(true);
        table.setBackground(UiTheme.SURFACE);
        table.setForeground(UiTheme.TEXT);
        table.setSelectionBackground(UiTheme.PRIMARY_SOFT);
        table.setSelectionForeground(UiTheme.TEXT);
        table.setRowSelectionAllowed(false);
        table.setFocusable(false);
        table.getTableHeader().setReorderingAllowed(false);
        table.getTableHeader().setBackground(UiTheme.SURFACE_ALT);
        table.getTableHeader().setPreferredSize(new Dimension(0, 34));

        DefaultTableCellRenderer header = new DefaultTableCellRenderer();
        header.setOpaque(true);
        header.setBackground(UiTheme.SURFACE_ALT);
        header.setForeground(UiTheme.TEXT_MUTED);
        header.setFont(UiTheme.font(Font.BOLD, 12));
        header.setBorder(UiTheme.padding(8, 10, 8, 10));
        table.getTableHeader().setDefaultRenderer(header);
    }

    private void styleCategoryColumns(JTable table) {
        DefaultTableCellRenderer countRenderer = new DefaultTableCellRenderer();
        countRenderer.setHorizontalAlignment(JLabel.RIGHT);
        countRenderer.setBorder(UiTheme.padding(0, 10, 0, 12));
        table.getColumnModel().getColumn(2).setCellRenderer(countRenderer);
        table.getColumnModel().getColumn(0).setPreferredWidth(90);
        table.getColumnModel().getColumn(1).setPreferredWidth(380);
        table.getColumnModel().getColumn(2).setPreferredWidth(80);
    }

    private void styleTaskColumns(JTable table) {
        table.getColumnModel().getColumn(0).setPreferredWidth(72);
        table.getColumnModel().getColumn(1).setPreferredWidth(280);
        table.getColumnModel().getColumn(2).setPreferredWidth(100);
        table.getColumnModel().getColumn(3).setPreferredWidth(150);
        table.getColumnModel().getColumn(4).setPreferredWidth(64);
    }

    private void styleProgressColumns(JTable table) {
        DefaultTableCellRenderer numberRenderer = new DefaultTableCellRenderer();
        numberRenderer.setHorizontalAlignment(JLabel.RIGHT);
        numberRenderer.setBorder(UiTheme.padding(0, 10, 0, 12));
        for (int column = 1; column < table.getColumnCount(); column++) {
            table.getColumnModel().getColumn(column).setCellRenderer(numberRenderer);
        }
        DefaultTableCellRenderer overdueRenderer = new DefaultTableCellRenderer() {
            @Override
            public Component getTableCellRendererComponent(JTable source, Object value,
                    boolean isSelected, boolean hasFocus, int row, int column) {
                Component component = super.getTableCellRendererComponent(
                        source, value, isSelected, hasFocus, row, column);
                setHorizontalAlignment(JLabel.RIGHT);
                setBorder(UiTheme.padding(0, 10, 0, 12));
                if (!isSelected) {
                    setForeground(value instanceof Number number && number.intValue() > 0
                            ? UiTheme.DANGER
                            : UiTheme.TEXT);
                }
                return component;
            }
        };
        table.getColumnModel().getColumn(4).setCellRenderer(overdueRenderer);
        table.getColumnModel().getColumn(0).setPreferredWidth(220);
        table.getColumnModel().getColumn(1).setPreferredWidth(80);
        table.getColumnModel().getColumn(2).setPreferredWidth(80);
        table.getColumnModel().getColumn(3).setPreferredWidth(80);
        table.getColumnModel().getColumn(4).setPreferredWidth(70);
        table.getColumnModel().getColumn(5).setPreferredWidth(90);
    }

    private void exportStatistics() {
        errorLabel.setText(" ");
        JFileChooser chooser = new JFileChooser();
        chooser.setDialogTitle("导出统计");
        chooser.setAcceptAllFileFilterUsed(false);
        chooser.setFileFilter(new FileNameExtensionFilter("CSV 文件 (*.csv)", "csv"));
        chooser.setSelectedFile(new File("lifeflow-statistics.csv"));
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
                    .exportStatistics(target.toPath(), statistics);
            if (!result.isOk()) {
                showError(result.getMessage());
                return;
            }
            JOptionPane.showMessageDialog(this,
                    "统计结果已导出到：\n" + target.getAbsolutePath(),
                    "导出完成", JOptionPane.INFORMATION_MESSAGE);
        } catch (RuntimeException exception) {
            showError("导出失败：" + exception.getMessage());
        }
    }

    private void showError(String message) {
        errorLabel.setText(message == null || message.isBlank() ? "操作失败" : message);
    }
}

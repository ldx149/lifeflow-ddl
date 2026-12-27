package com.lifeflow.ui;

import com.lifeflow.model.Task;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

/**
 * 任务列表表格模型。
 */
public final class TaskTableModel extends AbstractTableModel {
    private static final String[] COLUMNS = {
            "状态", "标题", "截止时间", "优先级", "负责人", "来源"
    };

    private List<Task> tasks = new ArrayList<Task>();
    private Map<Long, String> userNames = Collections.emptyMap();

    public void setTasks(List<Task> tasks, Map<Long, String> userNames) {
        this.tasks = tasks == null ? new ArrayList<Task>() : new ArrayList<Task>(tasks);
        this.userNames = userNames == null ? Collections.emptyMap() : userNames;
        fireTableDataChanged();
    }

    public Task taskAt(int row) {
        return tasks.get(row);
    }

    public List<Task> tasks() {
        return Collections.unmodifiableList(tasks);
    }

    @Override
    public int getRowCount() {
        return tasks.size();
    }

    @Override
    public int getColumnCount() {
        return COLUMNS.length;
    }

    @Override
    public String getColumnName(int column) {
        return COLUMNS[column];
    }

    @Override
    public Class<?> getColumnClass(int columnIndex) {
        return String.class;
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        Task task = tasks.get(rowIndex);
        return switch (columnIndex) {
            case 0 -> UiSupport.statusLabel(task.getStatus());
            case 1 -> task.getTitle();
            case 2 -> UiSupport.formatDateTime(task.getDueAt());
            case 3 -> UiSupport.priorityLabel(task.getPriority());
            case 4 -> task.getAssigneeId() == null
                    ? "未分配"
                    : userNames.getOrDefault(task.getAssigneeId(), "未知成员");
            case 5 -> UiSupport.sourceLabel(task.getSourceType());
            default -> "";
        };
    }
}

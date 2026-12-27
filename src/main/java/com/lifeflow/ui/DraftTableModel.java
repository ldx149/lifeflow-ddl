package com.lifeflow.ui;

import com.lifeflow.parser.TaskDraft;

import javax.swing.table.AbstractTableModel;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * 通知导入预览表格模型：标题、日期和时刻可编辑，提示与状态只读。
 */
final class DraftTableModel extends AbstractTableModel {
    static final int COLUMN_TITLE = 0;
    static final int COLUMN_DATE = 1;
    static final int COLUMN_TIME = 2;
    static final int COLUMN_DESCRIPTION = 3;
    static final int COLUMN_WARNING = 4;
    static final int COLUMN_STATUS = 5;

    private static final String[] COLUMNS = {
            "标题", "截止日期", "时刻", "补充说明", "核对提示", "状态"
    };

    private final List<DraftEntry> entries = new ArrayList<DraftEntry>();
    private boolean editable = true;

    void setDrafts(List<TaskDraft> drafts) {
        entries.clear();
        if (drafts != null) {
            for (TaskDraft draft : drafts) {
                entries.add(new DraftEntry(draft));
            }
        }
        fireTableDataChanged();
    }

    void clear() {
        if (entries.isEmpty()) {
            return;
        }
        entries.clear();
        fireTableDataChanged();
    }

    List<DraftEntry> entries() {
        return Collections.unmodifiableList(entries);
    }

    DraftEntry entryAt(int row) {
        return entries.get(row);
    }

    void markReviewed(int row) {
        entries.get(row).markReviewed();
        fireTableRowsUpdated(row, row);
    }

    void removeRows(int[] rows) {
        int[] sorted = Arrays.copyOf(rows, rows.length);
        Arrays.sort(sorted);
        for (int index = sorted.length - 1; index >= 0; index--) {
            int row = sorted[index];
            if (row >= 0 && row < entries.size()) {
                entries.remove(row);
            }
        }
        fireTableDataChanged();
    }

    void setEditable(boolean editable) {
        if (this.editable == editable) {
            return;
        }
        this.editable = editable;
        fireTableDataChanged();
    }

    @Override
    public int getRowCount() {
        return entries.size();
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
    public boolean isCellEditable(int rowIndex, int columnIndex) {
        return editable
                && columnIndex >= COLUMN_TITLE
                && columnIndex <= COLUMN_TIME;
    }

    @Override
    public Object getValueAt(int rowIndex, int columnIndex) {
        DraftEntry entry = entries.get(rowIndex);
        return switch (columnIndex) {
            case COLUMN_TITLE -> entry.getTitle();
            case COLUMN_DATE -> entry.getDueDate();
            case COLUMN_TIME -> entry.getDueTime();
            case COLUMN_DESCRIPTION -> entry.getDescription();
            case COLUMN_WARNING -> entry.hasWarning() ? entry.getWarning() : "—";
            case COLUMN_STATUS -> entry.status();
            default -> "";
        };
    }

    @Override
    public void setValueAt(Object value, int rowIndex, int columnIndex) {
        DraftEntry entry = entries.get(rowIndex);
        String text = value == null ? "" : value.toString();
        switch (columnIndex) {
            case COLUMN_TITLE -> entry.setTitle(text);
            case COLUMN_DATE -> entry.setDueDate(text);
            case COLUMN_TIME -> entry.setDueTime(text);
            default -> {
                return;
            }
        }
        fireTableCellUpdated(rowIndex, columnIndex);
        fireTableCellUpdated(rowIndex, COLUMN_STATUS);
    }
}

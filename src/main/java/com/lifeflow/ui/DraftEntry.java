package com.lifeflow.ui;

import com.lifeflow.parser.TaskDraft;

import java.time.LocalDate;
import java.time.LocalTime;

/**
 * 导入预览表格中的一行草稿，保存用户可编辑的文本和核对状态。
 */
final class DraftEntry {
    private String title;
    private String dueDate;
    private String dueTime;
    private final String description;
    private String warning;

    DraftEntry(TaskDraft draft) {
        this.title = draft.getTitle() == null ? "" : draft.getTitle();
        this.dueDate = UiSupport.formatDraftDate(draft.getDueOn());
        this.dueTime = UiSupport.formatDraftTime(draft.getDueTime());
        this.description = draft.getDescription() == null ? "" : draft.getDescription();
        this.warning = draft.getWarning() == null ? "" : draft.getWarning();
    }

    String getTitle() {
        return title;
    }

    void setTitle(String title) {
        this.title = title == null ? "" : title;
    }

    String getDueDate() {
        return dueDate;
    }

    void setDueDate(String dueDate) {
        this.dueDate = dueDate == null ? "" : dueDate;
    }

    String getDueTime() {
        return dueTime;
    }

    String getDescription() {
        return description;
    }

    void setDueTime(String dueTime) {
        this.dueTime = dueTime == null ? "" : dueTime;
    }

    String getWarning() {
        return warning;
    }

    boolean hasWarning() {
        return warning != null && !warning.isBlank();
    }

    void markReviewed() {
        warning = "";
    }

    /** 表格和导入校验共同使用的状态文本。 */
    String status() {
        if (hasWarning()) {
            return "待核对";
        }
        String trimmedTitle = title == null ? "" : title.trim();
        if (trimmedTitle.isEmpty()) {
            return "缺少标题";
        }
        if (trimmedTitle.length() > 120) {
            return "标题过长";
        }
        LocalDate date;
        LocalTime time;
        try {
            date = UiSupport.parseDraftDate(dueDate);
        } catch (IllegalArgumentException exception) {
            return "日期无效";
        }
        try {
            time = UiSupport.parseDraftTime(dueTime);
        } catch (IllegalArgumentException exception) {
            return "时刻无效";
        }
        if (time != null && date == null) {
            return "缺少日期";
        }
        return "可导入";
    }

    TaskDraft toTaskDraft() {
        String trimmedTitle = title == null ? "" : title.trim();
        if (trimmedTitle.isEmpty()) {
            throw new IllegalArgumentException("任务标题不能为空");
        }
        if (trimmedTitle.length() > 120) {
            throw new IllegalArgumentException("任务标题不能超过 120 个字符");
        }
        if (hasWarning()) {
            throw new IllegalArgumentException("草稿仍待核对：" + warning);
        }
        LocalDate date = UiSupport.parseDraftDate(dueDate);
        LocalTime time = UiSupport.parseDraftTime(dueTime);
        if (time != null && date == null) {
            throw new IllegalArgumentException("填写时刻时必须同时填写日期");
        }
        TaskDraft draft = new TaskDraft(trimmedTitle, date, time);
        draft.setDescription(description);
        return draft;
    }
}

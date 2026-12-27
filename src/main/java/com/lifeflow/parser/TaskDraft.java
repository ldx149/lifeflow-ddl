package com.lifeflow.parser;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.Objects;

/**
 * 从一句话或一条通知中解析出的任务草稿。
 *
 * <p>草稿还没有写入数据库：界面可以先展示、修改标题和截止日期，再交给导入服务保存。
 * 截止时间拆成日期和可选时刻保存；只解析到日期时，{@link #getDueAt()} 默认使用当天
 * 23:59，这与“当天结束前完成都算按时”的业务约定一致。</p>
 *
 * <p>当解析结果存在歧义（例如一句话里出现两个截止时间）时，草稿会带有
 * {@link #getWarning()} 提示，此时不应直接自动导入，而应由用户核对。</p>
 */
public class TaskDraft {

    /** 只解析到日期时使用的默认截止时刻。 */
    public static final LocalTime DEFAULT_DUE_TIME = LocalTime.of(23, 59);

    private String title;
    private LocalDate dueOn;
    private LocalTime dueTime;
    private String description = "";
    private String warning = "";

    public TaskDraft() {
    }

    public TaskDraft(String title, LocalDate dueOn, LocalTime dueTime) {
        this(title, dueOn, dueTime, "");
    }

    public TaskDraft(String title, LocalDate dueOn, LocalTime dueTime, String warning) {
        this.title = title;
        this.dueOn = dueOn;
        this.dueTime = dueTime;
        setWarning(warning);
    }

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }

    public LocalDate getDueOn() {
        return dueOn;
    }

    public void setDueOn(LocalDate dueOn) {
        this.dueOn = dueOn;
    }

    public LocalTime getDueTime() {
        return dueTime;
    }

    public void setDueTime(LocalTime dueTime) {
        this.dueTime = dueTime;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description == null ? "" : description;
    }

    public String getWarning() {
        return warning;
    }

    public void setWarning(String warning) {
        this.warning = warning == null ? "" : warning;
    }

    /** 是否需要用户核对后才能导入。 */
    public boolean needsReview() {
        return warning != null && !warning.isBlank();
    }

    public boolean hasDueDate() {
        return dueOn != null;
    }

    /**
     * 把日期与时刻组合成数据库使用的 {@link LocalDateTime}。
     * 没有日期时返回 {@code null}；只有日期时使用 {@link #DEFAULT_DUE_TIME}。
     */
    public LocalDateTime getDueAt() {
        if (dueOn == null) {
            return null;
        }
        return dueOn.atTime(dueTime == null ? DEFAULT_DUE_TIME : dueTime);
    }

    /** 截止时间是否自洽：没有日期时不能单独带时刻。 */
    public boolean hasConsistentDeadline() {
        return dueTime == null || dueOn != null;
    }

    /** 标题非空、截止时间自洽且没有待核对提示。 */
    public boolean isReady() {
        return title != null && !title.isBlank() && !needsReview() && hasConsistentDeadline();
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof TaskDraft draft)) {
            return false;
        }
        return Objects.equals(title, draft.title)
                && Objects.equals(dueOn, draft.dueOn)
                && Objects.equals(dueTime, draft.dueTime)
                && Objects.equals(description, draft.description)
                && Objects.equals(warning, draft.warning);
    }

    @Override
    public int hashCode() {
        return Objects.hash(title, dueOn, dueTime, description, warning);
    }

    @Override
    public String toString() {
        return "TaskDraft{title='" + title + "', dueOn=" + dueOn
                + ", dueTime=" + dueTime + ", description='" + description
                + "', warning='" + warning + "'}";
    }
}

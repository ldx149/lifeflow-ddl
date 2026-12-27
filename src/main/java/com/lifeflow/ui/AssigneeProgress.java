package com.lifeflow.ui;

/**
 * 统计窗口中按负责人汇总的任务进度。
 */
public final class AssigneeProgress {
    private final Long assigneeId;
    private final String name;
    private final int total;
    private final int pending;
    private final int completed;
    private final int overdue;
    private final double completionRate;

    AssigneeProgress(Long assigneeId, String name, int total, int pending,
            int completed, int overdue) {
        this.assigneeId = assigneeId;
        this.name = name == null ? "—" : name;
        this.total = total;
        this.pending = pending;
        this.completed = completed;
        this.overdue = overdue;
        this.completionRate = total == 0
                ? 0.0
                : Math.round(completed * 1000.0 / total) / 10.0;
    }

    public Long getAssigneeId() {
        return assigneeId;
    }

    public String getName() {
        return name;
    }

    public int getTotal() {
        return total;
    }

    public int getPending() {
        return pending;
    }

    public int getCompleted() {
        return completed;
    }

    public int getOverdue() {
        return overdue;
    }

    /** 完成率，范围 0.0 到 100.0，保留一位小数。 */
    public double getCompletionRate() {
        return completionRate;
    }

    public boolean isUnassigned() {
        return assigneeId == null;
    }
}

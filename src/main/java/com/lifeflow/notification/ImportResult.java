package com.lifeflow.notification;

import com.lifeflow.model.IncomingMessage;
import com.lifeflow.model.Task;

import java.util.List;

/**
 * 一次消息导入成功后的结果。
 *
 * <p>{@code createdTasks} 是本次新写入的任务；{@code warnings} 记录当前仍存在而被跳过的
 * 未完成任务等提示。只要至少有一条新任务写入成功，就会创建或复用对应的来源通知记录。</p>
 */
public final class ImportResult {

    private final IncomingMessage incomingMessage;
    private final List<Task> createdTasks;
    private final List<String> warnings;

    public ImportResult(IncomingMessage incomingMessage, List<Task> createdTasks,
            List<String> warnings) {
        this.incomingMessage = incomingMessage;
        this.createdTasks = List.copyOf(createdTasks);
        this.warnings = List.copyOf(warnings);
    }

    public IncomingMessage getIncomingMessage() {
        return incomingMessage;
    }

    public List<Task> getCreatedTasks() {
        return createdTasks;
    }

    public List<String> getWarnings() {
        return warnings;
    }
}

package com.lifeflow.notification;

import com.lifeflow.DataLayer;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.common.ValidationException;
import com.lifeflow.dao.CourseRepository;
import com.lifeflow.dao.IncomingMessageRepository;
import com.lifeflow.dao.TaskRepository;
import com.lifeflow.dao.UserRepository;
import com.lifeflow.database.Database;
import com.lifeflow.model.IncomingMessage;
import com.lifeflow.model.Task;
import com.lifeflow.parser.MessageParser;
import com.lifeflow.parser.TaskDraft;

import java.sql.Connection;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * 通知文本导入服务：解析通知、保存来源消息并批量创建任务。
 *
 * <p>一次导入在一个数据库事务中完成：校验课程和负责人，跳过当前仍然存在的未完成任务，
 * 写入新任务并创建或复用来源消息。已经删除的任务不会阻止相同通知再次导入。
 * 任意一步失败都会回滚本次导入。</p>
 *
 * <p>带 {@link TaskDraft#needsReview()} 提示的草稿（例如存在多个可能截止时间）不会被自动导入；
 * 界面可以先调用 {@link #preview(String)} 让用户核对、修改后再调用
 * {@link #importDrafts(String, List, ImportOptions)}。</p>
 */
public final class NotificationImportService {

    private final Database database;
    private final IncomingMessageRepository messageRepository;
    private final TaskRepository taskRepository;
    private final CourseRepository courseRepository;
    private final UserRepository userRepository;
    private final MessageParser parser;

    public NotificationImportService(DataLayer layer) {
        this(layer.database(), layer.messages(), layer.tasks(),
                layer.courses(), layer.users(), layer.messageParser());
    }

    public NotificationImportService(Database database,
            IncomingMessageRepository messageRepository,
            TaskRepository taskRepository,
            CourseRepository courseRepository,
            UserRepository userRepository,
            MessageParser parser) {
        this.database = database;
        this.messageRepository = messageRepository;
        this.taskRepository = taskRepository;
        this.courseRepository = courseRepository;
        this.userRepository = userRepository;
        this.parser = parser;
    }

    /**
     * 解析一条通知并尝试自动导入。
     *
     * <p>如果解析结果中有需要人工核对的草稿，本次导入会失败且不写入任何数据；
     * 请使用 {@link #preview(String)} 和 {@link #importDrafts(String, List, ImportOptions)}。</p>
     */
    public ServiceResult<ImportResult> importMessage(String rawText) {
        return importMessage(rawText, ImportOptions.defaults());
    }

    public ServiceResult<ImportResult> importMessage(String rawText, ImportOptions options) {
        try {
            String normalized = MessageHash.normalize(rawText);
            if (normalized.isEmpty()) {
                throw new ValidationException("通知内容不能为空");
            }
            List<TaskDraft> drafts = parseWithOriginalDescription(normalized);
            if (drafts.isEmpty()) {
                throw new ValidationException("未识别到可导入的任务");
            }
            return importDrafts(normalized, drafts, options);
        } catch (RuntimeException exception) {
            return ServiceResult.failure(exception.getMessage());
        }
    }

    /**
     * 导入已经核对过的任务草稿。原始通知文本用于关联来源记录。
     */
    public ServiceResult<ImportResult> importDrafts(String rawText, List<TaskDraft> drafts,
            ImportOptions options) {
        try {
            return createResult(rawText, drafts, options);
        } catch (RuntimeException exception) {
            return ServiceResult.failure(exception.getMessage());
        }
    }

    /** 解析通知但不写入数据库，供界面预览和人工修正。 */
    public List<TaskDraft> preview(String rawText) {
        String normalized = MessageHash.normalize(rawText);
        if (normalized.isEmpty()) {
            return List.of();
        }
        return parseWithOriginalDescription(normalized);
    }

    private List<TaskDraft> parseWithOriginalDescription(String normalized) {
        List<TaskDraft> drafts = parser.parseMessage(normalized);
        attachOriginalDescription(drafts, normalized, true);
        return collapseToSingleDraft(drafts);
    }

    private static void attachOriginalDescription(List<TaskDraft> drafts,
            String originalText, boolean overwriteExisting) {
        for (TaskDraft draft : drafts) {
            if (draft == null) {
                continue;
            }
            if (overwriteExisting || draft.getDescription() == null
                    || draft.getDescription().isBlank()) {
                draft.setDescription(originalText);
            }
        }
    }

    private static List<TaskDraft> collapseToSingleDraft(List<TaskDraft> drafts) {
        List<TaskDraft> valid = drafts == null ? List.of() : drafts.stream()
                .filter(draft -> draft != null)
                .toList();
        if (valid.isEmpty()) {
            return List.of();
        }
        if (valid.size() == 1) {
            return List.of(valid.get(0));
        }

        Set<String> titles = new LinkedHashSet<String>();
        Set<String> warnings = new LinkedHashSet<String>();
        TaskDraft earliest = null;
        for (TaskDraft draft : valid) {
            if (draft.getTitle() != null && !draft.getTitle().isBlank()) {
                titles.add(draft.getTitle().strip());
            }
            if (draft.getWarning() != null && !draft.getWarning().isBlank()) {
                warnings.add(draft.getWarning().strip());
            }
            LocalDateTime dueAt = draft.getDueAt();
            if (dueAt != null) {
                if (earliest == null || dueAt.isBefore(earliest.getDueAt())) {
                    earliest = draft;
                }
            }
        }
        String title = String.join("；", titles);
        if (title.isBlank()) {
            title = "通知事项";
        }
        if (title.length() > 120) {
            title = title.substring(0, 117) + "...";
        }
        TaskDraft combined = new TaskDraft(
                title,
                earliest == null ? null : earliest.getDueOn(),
                earliest == null ? null : earliest.getDueTime(),
                String.join("；", warnings));
        combined.setDescription(valid.stream()
                .map(TaskDraft::getDescription)
                .filter(description -> description != null && !description.isBlank())
                .findFirst()
                .orElse(""));
        return List.of(combined);
    }

    private ServiceResult<ImportResult> createResult(String rawText, List<TaskDraft> drafts,
            ImportOptions options) {
        String normalized = MessageHash.normalize(rawText);
        if (normalized.isEmpty()) {
            throw new ValidationException("通知内容不能为空");
        }
        ImportOptions effectiveOptions = options == null ? ImportOptions.defaults() : options;
        if (drafts == null || drafts.isEmpty()) {
            throw new ValidationException("没有可导入的任务草稿");
        }
        attachOriginalDescription(drafts, normalized, false);
        List<TaskDraft> effectiveDrafts = collapseToSingleDraft(drafts);
        validateDrafts(effectiveDrafts);

        String contentHash = MessageHash.contentHash(normalized);
        ImportOutcome outcome = database.inTransaction(connection -> {
            Optional<IncomingMessage> existingMessage =
                    messageRepository.findByHash(connection, contentHash);
            validateReferences(connection, effectiveOptions);
            List<Task> createdTasks = new ArrayList<Task>();
            List<String> warnings = new ArrayList<String>();
            for (TaskDraft draft : effectiveDrafts) {
                Task task = toTask(draft, effectiveOptions);
                if (taskRepository.existsDuplicate(connection, task.getTitle(),
                        task.getCourseId(),
                        task.getDueAt() == null ? null : task.getDueAt().toString())) {
                    warnings.add("任务已存在，已跳过：" + task.getTitle());
                    continue;
                }
                taskRepository.insert(connection, task);
                createdTasks.add(task);
            }
            if (createdTasks.isEmpty()) {
                throw new ValidationException("没有可导入的新任务（任务均已存在）");
            }
            IncomingMessage message;
            if (existingMessage.isPresent()) {
                message = existingMessage.get();
            } else {
                message = new IncomingMessage(
                        effectiveOptions.getSource().value(), normalized, contentHash);
                messageRepository.insert(connection, message);
            }
            return new ImportOutcome(message, createdTasks, warnings);
        });
        return ServiceResult.success(
                new ImportResult(outcome.message(), outcome.createdTasks(), outcome.warnings()));
    }

    private static void validateDrafts(List<TaskDraft> drafts) {
        for (TaskDraft draft : drafts) {
            if (draft == null) {
                throw new ValidationException("任务草稿不能为空");
            }
            if (draft.needsReview()) {
                throw new ValidationException(draft.getWarning());
            }
            if (draft.getTitle() == null || draft.getTitle().isBlank()) {
                throw new ValidationException("任务标题不能为空");
            }
            if (draft.getTitle().trim().length() > 120) {
                throw new ValidationException("任务标题不能超过 120 个字符");
            }
            if (!draft.hasConsistentDeadline()) {
                throw new ValidationException("截止时间无效：填写时刻时必须同时填写日期");
            }
        }
    }

    private void validateReferences(Connection connection, ImportOptions options)
            throws java.sql.SQLException {
        if (options.getCourseId() != null
                && courseRepository.findById(connection, options.getCourseId()).isEmpty()) {
            throw new ValidationException("任务关联的课程不存在");
        }
        if (options.getAssigneeId() != null
                && userRepository.findById(connection, options.getAssigneeId()).isEmpty()) {
            throw new ValidationException("任务负责人不存在");
        }
    }

    private static Task toTask(TaskDraft draft, ImportOptions options) {
        Task task = new Task(
                draft.getTitle().trim(),
                draft.getDescription(),
                options.getCourseId(),
                draft.getDueAt(),
                options.getPriority(),
                options.getAssigneeId());
        task.setSourceType(options.getSource().value());
        return task;
    }

    private record ImportOutcome(IncomingMessage message, List<Task> createdTasks,
            List<String> warnings) {
    }
}

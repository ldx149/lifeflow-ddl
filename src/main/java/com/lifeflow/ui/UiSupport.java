package com.lifeflow.ui;

import com.lifeflow.model.Course;
import com.lifeflow.model.Task;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.TaskStatus;
import com.lifeflow.model.User;
import com.lifeflow.notification.ImportResult;
import com.lifeflow.parser.MessageParser;
import com.lifeflow.parser.TaskDraft;

import java.io.File;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 与 Swing 无关的界面辅助逻辑，便于单元测试。
 */
public final class UiSupport {
    public static final DateTimeFormatter DATE_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm");
    private static final DateTimeFormatter DRAFT_DATE_FORMAT =
            DateTimeFormatter.ofPattern("uuuu-M-d").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DRAFT_TIME_FORMAT =
            DateTimeFormatter.ofPattern("H:mm").withResolverStyle(ResolverStyle.STRICT);
    private static final DateTimeFormatter DRAFT_TIME_OUTPUT =
            DateTimeFormatter.ofPattern("HH:mm");
    private static final Pattern COURSE_WORD =
            Pattern.compile("[a-z][a-z0-9]{2,}", Pattern.CASE_INSENSITIVE);

    private UiSupport() {
    }

    public static String formatDateTime(LocalDateTime value) {
        return value == null ? "—" : DATE_TIME_FORMAT.format(value);
    }

    /**
     * 将输入框中的文本解析为截止时间；空白表示不设置截止时间。
     */
    public static LocalDateTime parseDeadline(String text) {
        return parseDeadline(text, new MessageParser());
    }

    /**
     * 使用指定解析器解析自然日期，例如“明天下午5点”“周五18:00”或标准日期时间。
     */
    public static LocalDateTime parseDeadline(String text, MessageParser parser) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            TaskDraft draft = parser.parseDeadline(text);
            return draft.getDueAt();
        } catch (RuntimeException exception) {
            throw new IllegalArgumentException(exception.getMessage(), exception);
        }
    }

    public static String statusLabel(TaskStatus status) {
        if (status == null) {
            return "—";
        }
        return status == TaskStatus.COMPLETED ? "已完成" : "待完成";
    }

    public static String priorityLabel(TaskPriority priority) {
        if (priority == null) {
            return "—";
        }
        return switch (priority) {
            case HIGH -> "高";
            case MEDIUM -> "中";
            case LOW -> "低";
        };
    }

    public static String sourceLabel(String sourceType) {
        if (sourceType == null || sourceType.isBlank()) {
            return "—";
        }
        return switch (sourceType) {
            case "manual" -> "手动";
            case "demo" -> "演示";
            case "message", "text_import" -> "消息导入";
            default -> sourceType;
        };
    }

    public static String reminderStatusLabel(String status) {
        if (status == null || status.isBlank()) {
            return "—";
        }
        return switch (status) {
            case "pending" -> "待发送";
            case "sent" -> "已发送";
            case "cancelled" -> "已取消";
            default -> status;
        };
    }

    public static String formatPercent(double value) {
        return String.format(Locale.ROOT, "%.1f%%", value);
    }

    /**
     * 从通知文字中匹配课程名称、课程代码或英文关键词。
     *
     * <p>多个课程得分相同或没有明确匹配时返回 null，避免盲目关联。</p>
     */
    public static Course inferCourse(String text, List<Course> courses) {
        if (text == null || text.isBlank() || courses == null || courses.isEmpty()) {
            return null;
        }
        String haystack = normalizeCourseText(text);
        Course best = null;
        int bestScore = 0;
        boolean tied = false;
        for (Course course : courses) {
            if (course == null) {
                continue;
            }
            int score = Math.max(
                    courseMatchScore(haystack, course.getName()),
                    courseMatchScore(haystack, course.getCode()));
            if (score == 0) {
                continue;
            }
            if (score > bestScore) {
                best = course;
                bestScore = score;
                tied = false;
            } else if (score == bestScore) {
                tied = true;
            }
        }
        if (best != null || tied) {
            return tied ? null : best;
        }
        return inferCourseKind(haystack, courses);
    }

    private static Course inferCourseKind(String haystack, List<Course> courses) {
        boolean practical = haystack.contains("实训")
                || haystack.contains("实验")
                || haystack.contains("实践");
        if (practical) {
            Course matched = null;
            for (Course course : courses) {
                if (course == null || course.getName() == null) {
                    continue;
                }
                String name = normalizeCourseText(course.getName());
                if (name.contains("实训") || name.contains("实验") || name.contains("实践")) {
                    if (matched != null) {
                        return null;
                    }
                    matched = course;
                }
            }
            return matched;
        }
        if (haystack.contains("理论课") || haystack.contains("理论")) {
            Course matched = null;
            for (Course course : courses) {
                if (course == null || course.getName() == null) {
                    continue;
                }
                String name = normalizeCourseText(course.getName());
                if (!name.contains("实训") && !name.contains("实验") && !name.contains("实践")) {
                    if (matched != null) {
                        return null;
                    }
                    matched = course;
                }
            }
            return matched;
        }
        return null;
    }

    private static int courseMatchScore(String haystack, String candidate) {
        if (candidate == null || candidate.isBlank()) {
            return 0;
        }
        String normalized = normalizeCourseText(candidate);
        int best = 0;
        if (normalized.length() >= 3 && haystack.contains(normalized)) {
            best = normalized.length() * 10;
        }
        Matcher words = COURSE_WORD.matcher(candidate);
        while (words.find()) {
            String word = words.group().toLowerCase(Locale.ROOT);
            if (word.length() >= 3 && haystack.contains(word)) {
                best = Math.max(best, word.length() * 8);
            }
        }
        return best;
    }

    private static String normalizeCourseText(String text) {
        return text.toLowerCase(Locale.ROOT)
                .replaceAll("[\\s，,。.!！?？:：;；、()（）\\[\\]【】《》“”\"'·_-]+", "");
    }

    /**
     * 保存对话框里用户可能没有写扩展名，统一补成 .csv。
     */
    public static File withCsvExtension(File file) {
        if (file == null) {
            return null;
        }
        String name = file.getName();
        if (name.toLowerCase(Locale.ROOT).endsWith(".csv")) {
            return file;
        }
        return new File(file.getParentFile(), name + ".csv");
    }

    public static boolean isOverdue(Task task, LocalDateTime now) {
        return task != null
                && task.getStatus() == TaskStatus.PENDING
                && task.getDueAt() != null
                && task.getDueAt().isBefore(now);
    }

    /**
     * 导入预览表格使用的日期解析；空白表示未设置截止日期。
     */
    public static LocalDate parseDraftDate(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalDate.parse(text.trim(), DRAFT_DATE_FORMAT);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException(
                    "截止日期格式应为 yyyy-MM-dd，例如 2026-12-31");
        }
    }

    /**
     * 导入预览表格使用的时刻解析；空白表示使用当天默认截止时刻。
     */
    public static LocalTime parseDraftTime(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return LocalTime.parse(text.trim(), DRAFT_TIME_FORMAT);
        } catch (DateTimeParseException exception) {
            throw new IllegalArgumentException("时刻格式应为 HH:mm，例如 17:00");
        }
    }

    public static String formatDraftDate(LocalDate date) {
        return date == null ? "" : date.toString();
    }

    public static String formatDraftTime(LocalTime time) {
        return time == null ? "" : DRAFT_TIME_OUTPUT.format(time);
    }

    /**
     * 将导入结果整理成多行文本，供导入窗口显示成功、跳过和错误信息。
     */
    public static String formatImportResult(ImportResult result) {
        if (result == null) {
            return "";
        }
        StringBuilder text = new StringBuilder();
        text.append("导入完成：成功 ")
                .append(result.getCreatedTasks().size())
                .append(" 条，跳过 ")
                .append(result.getWarnings().size())
                .append(" 条。");
        if (!result.getCreatedTasks().isEmpty()) {
            text.append("\n已创建任务：");
            for (Task task : result.getCreatedTasks()) {
                text.append("\n· ").append(task.getTitle());
            }
        }
        if (!result.getWarnings().isEmpty()) {
            text.append("\n跳过任务：");
            for (String warning : result.getWarnings()) {
                text.append("\n· ").append(warning);
            }
        }
        return text.toString();
    }

    /**
     * 只要最终导出的文件已经存在，就必须让用户确认覆盖。
     */
    public static boolean needsOverwritePrompt(File target) {
        return target != null && target.exists();
    }

    /**
     * 按负责人汇总总任务、待完成、已完成、逾期和完成率。
     *
     * <p>负责人列表按用户编号顺序展示，随后追加未知负责人和未分配任务。
     * 没有任务的用户也会保留一行，方便在统计窗口观察进度。</p>
     */
    public static List<AssigneeProgress> assigneeProgress(List<Task> tasks,
            List<User> users, LocalDateTime now) {
        LocalDateTime referenceTime = now == null ? LocalDateTime.now() : now;
        Map<Long, ProgressCounter> counters = new LinkedHashMap<Long, ProgressCounter>();
        if (users != null) {
            for (User user : users) {
                String name = user.getDisplayName()
                        + (user.isActive() ? "" : "（已停用）");
                counters.put(user.getId(), new ProgressCounter(user.getId(), name));
            }
        }
        Map<Long, ProgressCounter> unknown = new LinkedHashMap<Long, ProgressCounter>();
        ProgressCounter unassigned = new ProgressCounter(null, "未分配");
        if (tasks != null) {
            for (Task task : tasks) {
                ProgressCounter target;
                if (task.getAssigneeId() == null) {
                    target = unassigned;
                } else {
                    target = counters.get(task.getAssigneeId());
                    if (target == null) {
                        target = unknown.computeIfAbsent(task.getAssigneeId(),
                                id -> new ProgressCounter(id, "未知成员（" + id + "）"));
                    }
                }
                target.add(task, referenceTime);
            }
        }
        List<AssigneeProgress> progress = new ArrayList<AssigneeProgress>();
        for (ProgressCounter counter : counters.values()) {
            progress.add(counter.toProgress());
        }
        for (ProgressCounter counter : unknown.values()) {
            progress.add(counter.toProgress());
        }
        if (unassigned.total > 0) {
            progress.add(unassigned.toProgress());
        }
        return progress;
    }

    private static final class ProgressCounter {
        private final Long assigneeId;
        private final String name;
        private int total;
        private int pending;
        private int completed;
        private int overdue;

        private ProgressCounter(Long assigneeId, String name) {
            this.assigneeId = assigneeId;
            this.name = name;
        }

        private void add(Task task, LocalDateTime now) {
            total++;
            if (task.getStatus() == TaskStatus.COMPLETED) {
                completed++;
            } else {
                pending++;
            }
            if (isOverdue(task, now)) {
                overdue++;
            }
        }

        private AssigneeProgress toProgress() {
            return new AssigneeProgress(
                    assigneeId, name, total, pending, completed, overdue);
        }
    }

    /**
     * 按关键词、状态、课程和负责人筛选任务。null 表示该条件不限制。
     */
    public static List<Task> filterTasks(List<Task> tasks, String keyword, TaskStatus status,
            Long courseId, Long assigneeId) {
        List<Task> result = new ArrayList<Task>();
        if (tasks == null) {
            return result;
        }
        String normalizedKeyword = keyword == null
                ? ""
                : keyword.trim().toLowerCase(Locale.ROOT);
        for (Task task : tasks) {
            if (status != null && task.getStatus() != status) {
                continue;
            }
            if (courseId != null && !courseId.equals(task.getCourseId())) {
                continue;
            }
            if (assigneeId != null && !assigneeId.equals(task.getAssigneeId())) {
                continue;
            }
            if (!normalizedKeyword.isEmpty() && !matchesKeyword(task, normalizedKeyword)) {
                continue;
            }
            result.add(task);
        }
        return result;
    }

    private static boolean matchesKeyword(Task task, String keyword) {
        return contains(task.getTitle(), keyword)
                || contains(task.getDescription(), keyword)
                || contains(task.getSourceType(), keyword);
    }

    private static boolean contains(String text, String keyword) {
        return text != null && text.toLowerCase(Locale.ROOT).contains(keyword);
    }
}

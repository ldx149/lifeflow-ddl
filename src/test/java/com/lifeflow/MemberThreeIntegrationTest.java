package com.lifeflow;

import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.Course;
import com.lifeflow.model.IncomingMessage;
import com.lifeflow.model.MessageSource;
import com.lifeflow.model.Task;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.TaskStatus;
import com.lifeflow.model.User;
import com.lifeflow.model.UserRole;
import com.lifeflow.notification.ImportOptions;
import com.lifeflow.notification.ImportResult;
import com.lifeflow.notification.MessageHash;
import com.lifeflow.notification.NotificationImportService;
import com.lifeflow.parser.TaskDraft;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemberThreeIntegrationTest {

    private static final String MULTI_TASK_NOTICE =
            "请提交实验报告。\n"
                    + "截止时间为 2026 年 12 月 30 日下午 5 点。\n"
                    + "请在 2026 年 12 月 31 日前上传附件；别忘了打印回执。";

    private static final String ONE_TASK_NOTICE =
            "请提交实验报告。\n"
                    + "截止时间为 2026 年 12 月 30 日下午 5 点。";

    @TempDir
    Path tempDirectory;

    @Test
    void messageImportCollapsesMultipleCandidatesIntoOneTaskAndMessage() {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("import.db"));
        User user = success(layer.authService().createUser(
                "member03", "secret123", "三号成员", UserRole.MEMBER));
        Course course = success(
                layer.courseService().createCourse("Java 程序设计", "M3-01"));
        NotificationImportService service = layer.notificationImportService();
        ImportOptions options = ImportOptions.defaults()
                .withCourseId(course.getId())
                .withAssigneeId(user.getId())
                .withPriority(TaskPriority.HIGH);

        assertNotNull(layer.messageParser());

        List<TaskDraft> preview = service.preview(MULTI_TASK_NOTICE);
        assertEquals(1, preview.size());
        assertEquals("提交实验报告；上传附件；打印回执", preview.get(0).getTitle());
        assertTrue(preview.stream().noneMatch(TaskDraft::needsReview));
        assertTrue(preview.stream().allMatch(draft ->
                MULTI_TASK_NOTICE.equals(draft.getDescription())));

        ServiceResult<ImportResult> imported = service.importMessage(MULTI_TASK_NOTICE, options);
        assertTrue(imported.isOk(), imported.getMessage());
        ImportResult result = imported.getValue();

        assertEquals(1, result.getCreatedTasks().size());
        assertTrue(result.getWarnings().isEmpty());
        assertEquals(MessageSource.TEXT_IMPORT.value(), result.getIncomingMessage().getSource());
        assertEquals(MessageHash.contentHash(MULTI_TASK_NOTICE),
                result.getIncomingMessage().getContentHash());
        assertEquals(MULTI_TASK_NOTICE, result.getIncomingMessage().getRawText());
        assertNotNull(result.getIncomingMessage().getId());

        Task report = findTask(layer, "提交实验报告；上传附件；打印回执");
        assertEquals(LocalDateTime.of(2026, 12, 30, 17, 0), report.getDueAt());
        assertEquals(MULTI_TASK_NOTICE, report.getDescription());
        assertEquals(course.getId(), report.getCourseId());
        assertEquals(user.getId(), report.getAssigneeId());
        assertEquals(TaskPriority.HIGH, report.getPriority());
        assertEquals(TaskStatus.PENDING, report.getStatus());
        assertEquals("text_import", report.getSourceType());
    }

    @Test
    void sameMessageIsBlockedOnlyWhileItsTaskStillExists() {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("duplicate-message.db"));
        User user = success(layer.authService().createUser(
                "member03", "secret123", "三号成员", UserRole.MEMBER));
        Course course = success(
                layer.courseService().createCourse("Java 程序设计", "M3-02"));
        NotificationImportService service = layer.notificationImportService();
        ImportOptions options = ImportOptions.defaults()
                .withCourseId(course.getId())
                .withAssigneeId(user.getId());

        ServiceResult<ImportResult> first =
                service.importMessage(ONE_TASK_NOTICE, options);
        assertTrue(first.isOk(), first.getMessage());
        int taskCount = layer.taskService().listTasks().size();
        Task existing = layer.taskService().listTasks().get(0);
        success(layer.taskService().completeTask(existing.getId()));

        String variant = "  " + ONE_TASK_NOTICE.replace("\n", "\r\n") + "\r\n";
        ServiceResult<ImportResult> whileTaskExists =
                service.importMessage(variant, options);

        assertFalse(whileTaskExists.isOk());
        assertTrue(whileTaskExists.getMessage().contains("没有可导入的新任务"));
        assertEquals(taskCount, layer.taskService().listTasks().size());

        success(layer.taskService().deleteTask(existing.getId()));
        ServiceResult<ImportResult> afterDelete =
                service.importMessage(variant, options);

        assertTrue(afterDelete.isOk(), afterDelete.getMessage());
        assertEquals(1, afterDelete.getValue().getCreatedTasks().size());
        assertEquals(taskCount, layer.taskService().listTasks().size());
        assertEquals(first.getValue().getIncomingMessage().getId(),
                afterDelete.getValue().getIncomingMessage().getId());
    }

    @Test
    void openingAnExistingProfileBackfillsLegacyNotificationDescriptions() {
        Path databasePath = tempDirectory.resolve("legacy-description.db");
        DataLayer initial = DataLayer.open(databasePath);
        LocalDateTime createdAt = LocalDateTime.of(2026, 12, 27, 18, 30, 0);
        String rawText = "旧版通知：请提交实验报告，并上传附件。";

        Task first = new Task(
                "提交实验报告", "", null, LocalDateTime.of(2026, 12, 30, 17, 0),
                TaskPriority.MEDIUM, null);
        first.setSourceType("text_import");
        first.setCreatedAt(createdAt);
        first.setUpdatedAt(createdAt);
        Task second = new Task(
                "上传附件", "", null, null, TaskPriority.MEDIUM, null);
        second.setSourceType("text_import");
        second.setCreatedAt(createdAt.plusSeconds(1));
        second.setUpdatedAt(createdAt.plusSeconds(1));
        IncomingMessage message = new IncomingMessage(
                "text_import", rawText, MessageHash.contentHash(rawText));
        message.setCreatedAt(createdAt.plusSeconds(2));

        initial.database().inTransaction(connection -> {
            initial.tasks().insert(connection, first);
            initial.tasks().insert(connection, second);
            initial.messages().insert(connection, message);
            return null;
        });

        DataLayer reopened = DataLayer.open(databasePath);
        assertEquals(rawText,
                reopened.taskService().findById(first.getId()).orElseThrow().getDescription());
        assertEquals(rawText,
                reopened.taskService().findById(second.getId()).orElseThrow().getDescription());
    }

    @Test
    void allDuplicateTasksCauseFailureWithoutStoringMessage() {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("all-duplicates.db"));
        User user = success(layer.authService().createUser(
                "member03", "secret123", "三号成员", UserRole.MEMBER));
        Course course = success(
                layer.courseService().createCourse("Java 程序设计", "M3-04"));
        success(layer.taskService().createTask(new Task(
                "提交实验报告",
                "",
                course.getId(),
                LocalDateTime.of(2026, 12, 30, 17, 0),
                TaskPriority.MEDIUM,
                user.getId())));
        NotificationImportService service = layer.notificationImportService();
        ImportOptions options = ImportOptions.defaults()
                .withCourseId(course.getId())
                .withAssigneeId(user.getId());

        ServiceResult<ImportResult> imported = service.importMessage(ONE_TASK_NOTICE, options);

        assertFalse(imported.isOk());
        assertTrue(imported.getMessage().contains("没有可导入的新任务"));
        assertEquals(1, layer.taskService().listTasks().size());
    }

    @Test
    void reviewDraftsCanBeFixedAndImportedAfterPreview() {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("review.db"));
        NotificationImportService service = layer.notificationImportService();
        String text = "提交报告 明天下午5点后";
        ImportOptions options = ImportOptions.defaults();

        List<TaskDraft> preview = service.preview(text);
        assertEquals(1, preview.size());
        TaskDraft draft = preview.get(0);
        assertTrue(draft.needsReview());
        assertTrue(draft.getWarning().contains("无法识别截止时间"));

        ServiceResult<ImportResult> automatic = service.importMessage(text, options);
        assertFalse(automatic.isOk());
        assertTrue(layer.taskService().listTasks().isEmpty());

        ServiceResult<ImportResult> withWarning = service.importDrafts(text, List.of(draft), options);
        assertFalse(withWarning.isOk());

        draft.setTitle("提交报告");
        draft.setDueOn(LocalDate.of(2026, 12, 31));
        draft.setDueTime(LocalTime.of(17, 0));
        draft.setWarning("");
        draft.setDescription("预览时手动修改的说明");

        ServiceResult<ImportResult> fixed = service.importDrafts(text, List.of(draft), options);
        assertTrue(fixed.isOk(), fixed.getMessage());
        assertEquals(1, fixed.getValue().getCreatedTasks().size());
        assertEquals(LocalDateTime.of(2026, 12, 31, 17, 0),
                fixed.getValue().getCreatedTasks().get(0).getDueAt());
        assertEquals("预览时手动修改的说明",
                fixed.getValue().getCreatedTasks().get(0).getDescription());
    }

    @Test
    void invalidCourseOrAssigneeFailsWithoutSavingMessage() {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("references.db"));
        NotificationImportService service = layer.notificationImportService();

        ServiceResult<ImportResult> invalidCourse = service.importMessage(
                ONE_TASK_NOTICE, ImportOptions.defaults().withCourseId(99_999L));
        assertFalse(invalidCourse.isOk());
        assertTrue(invalidCourse.getMessage().contains("任务关联的课程不存在"));

        ServiceResult<ImportResult> invalidAssignee = service.importMessage(
                ONE_TASK_NOTICE, ImportOptions.defaults().withAssigneeId(88_888L));
        assertFalse(invalidAssignee.isOk());
        assertTrue(invalidAssignee.getMessage().contains("任务负责人不存在"));

        assertTrue(layer.taskService().listTasks().isEmpty());
    }

    @Test
    void messageWithoutTasksIsRejected() {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("no-tasks.db"));
        String text = "温馨提示：系统维护已经完成。谢谢。";
        NotificationImportService service = layer.notificationImportService();

        ServiceResult<ImportResult> imported = service.importMessage(text, ImportOptions.defaults());

        assertFalse(imported.isOk());
        assertTrue(imported.getMessage().contains("未识别到可导入的任务"));
        assertTrue(layer.taskService().listTasks().isEmpty());
    }

    @Test
    void importOptionsControlSourceAndPriority() {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("options.db"));
        NotificationImportService service = layer.notificationImportService();
        TaskDraft draft = new TaskDraft("提交实验报告",
                LocalDate.of(2026, 12, 30), LocalTime.of(17, 0));
        String text = "来自 HTTP 接口的一条通知";
        ImportOptions options = ImportOptions.defaults()
                .withSource(MessageSource.HTTP)
                .withPriority(TaskPriority.LOW);

        ServiceResult<ImportResult> imported = service.importDrafts(text, List.of(draft), options);

        assertTrue(imported.isOk(), imported.getMessage());
        Task task = imported.getValue().getCreatedTasks().get(0);
        assertEquals("http", task.getSourceType());
        assertEquals(TaskPriority.LOW, task.getPriority());
        assertEquals("http", imported.getValue().getIncomingMessage().getSource());
    }

    @Test
    void registrationNoticeImportsOneDeadlineAndKeepsRegistrationLink() {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("registration-notice.db"));
        String notice = """
                2027年寒假“科技返家乡”社会实践活动招募啦！
                你将获得：
                - 发挥专业特长
                - 志愿服务时长
                报名截止时间：2027年1月1日 23:59
                报名链接：https://v.wjx.cn/vm/evyZFtf.aspx
                """;

        List<TaskDraft> drafts = layer.notificationImportService().preview(notice);
        assertEquals(1, drafts.size());
        TaskDraft draft = drafts.get(0);
        assertEquals("报名“科技返家乡”社会实践活动", draft.getTitle());
        assertEquals(LocalDate.of(2027, 1, 1), draft.getDueOn());
        assertEquals(LocalTime.of(23, 59), draft.getDueTime());
        assertEquals(MessageHash.normalize(notice), draft.getDescription());

        ServiceResult<ImportResult> imported = layer.notificationImportService()
                .importDrafts(notice, drafts, ImportOptions.defaults());
        assertTrue(imported.isOk(), imported.getMessage());
        Task task = imported.getValue().getCreatedTasks().get(0);
        assertEquals("报名“科技返家乡”社会实践活动", task.getTitle());
        assertEquals(MessageHash.normalize(notice), task.getDescription());
    }

    private static Task findTask(DataLayer layer, String title) {
        return layer.taskService().listTasks().stream()
                .filter(task -> title.equals(task.getTitle()))
                .findFirst()
                .orElseThrow();
    }

    private static <T> T success(ServiceResult<T> result) {
        assertTrue(result.isOk(), result.getMessage());
        return result.getValue();
    }
}

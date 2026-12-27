package com.lifeflow.ui;

import com.lifeflow.model.IncomingMessage;
import com.lifeflow.model.Course;
import com.lifeflow.model.Task;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.TaskStatus;
import com.lifeflow.model.User;
import com.lifeflow.model.UserRole;
import com.lifeflow.notification.ImportResult;
import com.lifeflow.parser.MessageParser;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.LocalTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class UiSupportTest {
    @Test
    void parsesAndFormatsDeadlines() {
        assertEquals(LocalDateTime.of(2026, 12, 30, 17, 0),
                UiSupport.parseDeadline("2026-12-30 17:00"));
        assertNull(UiSupport.parseDeadline("   "));
        assertNull(UiSupport.parseDeadline(null));
        assertEquals("2026-12-30 17:00",
                UiSupport.formatDateTime(LocalDateTime.of(2026, 12, 30, 17, 0)));
        assertEquals("—", UiSupport.formatDateTime(null));
        MessageParser parser = new MessageParser(LocalDate.of(2026, 11, 11));
        assertEquals(LocalDateTime.of(2026, 11, 12, 17, 0),
                UiSupport.parseDeadline("明天下午5点", parser));
        assertEquals(LocalDateTime.of(2026, 11, 13, 23, 59),
                UiSupport.parseDeadline("周五", parser));
        assertEquals(LocalDateTime.of(2026, 12, 30, 23, 59),
                UiSupport.parseDeadline("2026/12/30", parser));
        IllegalArgumentException error = assertThrows(IllegalArgumentException.class,
                () -> UiSupport.parseDeadline("下午5点", parser));
        assertFalse(error.getMessage().isBlank());
    }

    @Test
    void formatsReminderStatusesPercentagesAndCsvExtensions() {
        assertEquals("待发送", UiSupport.reminderStatusLabel("pending"));
        assertEquals("已发送", UiSupport.reminderStatusLabel("sent"));
        assertEquals("已取消", UiSupport.reminderStatusLabel("cancelled"));
        assertEquals("other", UiSupport.reminderStatusLabel("other"));
        assertEquals("—", UiSupport.reminderStatusLabel(null));
        assertEquals("消息导入", UiSupport.sourceLabel("text_import"));
        assertEquals("12.5%", UiSupport.formatPercent(12.5));

        assertEquals(new File("tasks.csv"), UiSupport.withCsvExtension(new File("tasks")));
        assertEquals(new File("tasks.CSV"), UiSupport.withCsvExtension(new File("tasks.CSV")));
        assertEquals(new File("out/tasks.csv"),
                UiSupport.withCsvExtension(new File("out/tasks")));
        assertNull(UiSupport.withCsvExtension(null));
    }

    @Test
    void infersCourseFromNameCodeOrDistinctiveKeywordWithoutGuessing() {
        Course javaCourse = new Course("Java 程序设计", "JAVA-01");
        javaCourse.setId(1L);
        Course practice = new Course("软件工程实训", "SE-01");
        practice.setId(2L);
        List<Course> courses = List.of(javaCourse, practice);

        assertSame(javaCourse,
                UiSupport.inferCourse("JAVA-01 第六次作业：查找与排序", courses));
        assertSame(javaCourse,
                UiSupport.inferCourse("Java 课程作业请按时提交", courses));
        assertSame(javaCourse,
                UiSupport.inferCourse("理论课第六次作业：查找与排序", courses));
        assertSame(practice,
                UiSupport.inferCourse("软件工程实训本周任务安排", courses));
        assertSame(practice,
                UiSupport.inferCourse("本次实训课任务安排", courses));
        assertNull(UiSupport.inferCourse("周末交流音乐会通知", courses));
    }

    @Test
    void parsesDraftDatesAndTimesForImportPreview() {
        assertEquals(LocalDate.of(2026, 12, 31), UiSupport.parseDraftDate("2026-12-31"));
        assertEquals(LocalDate.of(2026, 2, 3), UiSupport.parseDraftDate("2026-2-3"));
        assertNull(UiSupport.parseDraftDate(""));
        IllegalArgumentException dateError = assertThrows(IllegalArgumentException.class,
                () -> UiSupport.parseDraftDate("2026/12/31"));
        assertTrue(dateError.getMessage().contains("yyyy-MM-dd"));

        assertEquals(LocalTime.of(17, 0), UiSupport.parseDraftTime("17:00"));
        assertEquals(LocalTime.of(9, 30), UiSupport.parseDraftTime("9:30"));
        assertNull(UiSupport.parseDraftTime("  "));
        IllegalArgumentException timeError = assertThrows(IllegalArgumentException.class,
                () -> UiSupport.parseDraftTime("下午5点"));
        assertTrue(timeError.getMessage().contains("HH:mm"));

        assertEquals("2026-02-03", UiSupport.formatDraftDate(LocalDate.of(2026, 2, 3)));
        assertEquals("09:30", UiSupport.formatDraftTime(LocalTime.of(9, 30)));
        assertEquals("", UiSupport.formatDraftDate(null));
        assertEquals("", UiSupport.formatDraftTime(null));
    }

    @Test
    void formatsImportResultsWithCreatedAndSkippedTasks() {
        Task created = task(1, "提交实验报告", "", null,
                LocalDateTime.of(2026, 12, 31, 17, 0), TaskStatus.PENDING, null);
        ImportResult result = new ImportResult(
                new IncomingMessage("text_import", "通知原文", "hash"),
                List.of(created),
                List.of("任务已存在，已跳过：旧任务"));

        String summary = UiSupport.formatImportResult(result);

        assertTrue(summary.contains("成功 1 条"));
        assertTrue(summary.contains("跳过 1 条"));
        assertTrue(summary.contains("已创建任务"));
        assertTrue(summary.contains("提交实验报告"));
        assertTrue(summary.contains("任务已存在，已跳过：旧任务"));
        assertEquals("", UiSupport.formatImportResult(null));
    }

    @Test
    void promptsForOverwriteWheneverFinalCsvFileExists(@TempDir Path directory)
            throws IOException {
        File existing = directory.resolve("existing.csv").toFile();
        Files.writeString(existing.toPath(), "old");
        File missing = directory.resolve("missing.csv").toFile();

        assertTrue(UiSupport.needsOverwritePrompt(existing));
        assertFalse(UiSupport.needsOverwritePrompt(missing));
        assertFalse(UiSupport.needsOverwritePrompt(null));
        assertTrue(UiSupport.needsOverwritePrompt(
                UiSupport.withCsvExtension(directory.resolve("existing").toFile())));
    }

    @Test
    void buildsAssigneeProgressWithOverdueAndCompletionRate() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 27, 12, 0);
        List<User> users = List.of(
                user(1L, "alice", "Alice", true),
                user(2L, "bob", "Bob", false),
                user(3L, "carol", "Carol", true));
        List<Task> tasks = List.of(
                task(1, "Alice 待完成", "", null, now.minusHours(1),
                        TaskStatus.PENDING, 1L),
                task(2, "Alice 已完成", "", null, now.plusDays(1),
                        TaskStatus.COMPLETED, 1L),
                task(3, "Bob 待完成", "", null, now.plusDays(2),
                        TaskStatus.PENDING, 2L),
                task(4, "未分配任务", "", null, now.plusDays(3),
                        TaskStatus.PENDING, null),
                task(5, "未知成员任务", "", null, now.plusDays(4),
                        TaskStatus.PENDING, 99L));

        List<AssigneeProgress> progress = UiSupport.assigneeProgress(tasks, users, now);

        assertEquals(5, progress.size());
        AssigneeProgress alice = progress.get(0);
        assertEquals("Alice", alice.getName());
        assertEquals(2, alice.getTotal());
        assertEquals(1, alice.getPending());
        assertEquals(1, alice.getCompleted());
        assertEquals(1, alice.getOverdue());
        assertEquals(50.0, alice.getCompletionRate());
        assertEquals("Bob（已停用）", progress.get(1).getName());
        assertEquals(1, progress.get(1).getTotal());
        assertEquals("Carol", progress.get(2).getName());
        assertEquals(0, progress.get(2).getTotal());
        assertEquals(0.0, progress.get(2).getCompletionRate());
        assertEquals("未知成员（99）", progress.get(3).getName());
        assertEquals(1, progress.get(3).getTotal());
        assertEquals("未分配", progress.get(4).getName());
        assertTrue(progress.get(4).isUnassigned());
    }

    @Test
    void filtersByKeywordStatusCourseAndAssignee() {
        LocalDateTime due = LocalDateTime.of(2026, 12, 30, 17, 0);
        Task report = task(1, "提交实验报告", "包含测试和截图", 10L, due,
                TaskStatus.PENDING, 100L);
        Task otherCourse = task(2, "提交实验报告", "课程不同", 20L, due,
                TaskStatus.PENDING, 100L);
        Task completed = task(3, "报告已完成", "状态不同", 10L, due,
                TaskStatus.COMPLETED, 100L);
        Task otherAssignee = task(4, "报告待分配", "负责人不同", 10L, due,
                TaskStatus.PENDING, 200L);
        List<Task> tasks = List.of(report, otherCourse, completed, otherAssignee);

        assertEquals(List.of(report), UiSupport.filterTasks(
                tasks, "报告", TaskStatus.PENDING, 10L, 100L));
        assertEquals(List.of(report, otherCourse, completed, otherAssignee),
                UiSupport.filterTasks(tasks, "", null, null, null));
        assertEquals(List.of(report), UiSupport.filterTasks(
                tasks, "测试", null, null, null));
        assertEquals(List.of(otherAssignee), UiSupport.filterTasks(
                tasks, "", TaskStatus.PENDING, 10L, 200L));
        assertEquals(List.of(), UiSupport.filterTasks(
                tasks, "不存在的关键词", null, null, null));
        assertTrue(UiSupport.filterTasks(null, "", null, null, null).isEmpty());
    }

    @Test
    void detectsOverdueOnlyForPendingTasksWithPastDeadlines() {
        LocalDateTime now = LocalDateTime.of(2026, 12, 26, 12, 0);
        Task pending = task(1, "待完成", "", null, now.minusMinutes(1),
                TaskStatus.PENDING, null);
        Task completed = task(2, "已完成", "", null, now.minusDays(1),
                TaskStatus.COMPLETED, null);
        Task withoutDeadline = task(3, "无截止时间", "", null, null,
                TaskStatus.PENDING, null);

        assertTrue(UiSupport.isOverdue(pending, now));
        assertFalse(UiSupport.isOverdue(completed, now));
        assertFalse(UiSupport.isOverdue(withoutDeadline, now));
        assertFalse(UiSupport.isOverdue(null, now));
    }

    @Test
    void tableModelResolvesCourseAndAssigneeNames() {
        Task pendingTask = task(1, "提交实验报告", "包含测试和截图", 10L,
                LocalDateTime.of(2026, 12, 30, 17, 0), TaskStatus.PENDING, 100L);
        Map<Long, String> courseNames = new HashMap<Long, String>();
        courseNames.put(10L, "JAVA-01 · Java 程序设计");
        Map<Long, String> userNames = new HashMap<Long, String>();
        userNames.put(100L, "演示成员");

        TaskTableModel model = new TaskTableModel();
        model.setTasks(List.of(pendingTask), courseNames, userNames);

        assertEquals(1, model.getRowCount());
        assertEquals(7, model.getColumnCount());
        assertEquals("待完成", model.getValueAt(0, 0));
        assertEquals("提交实验报告", model.getValueAt(0, 1));
        assertEquals("JAVA-01 · Java 程序设计", model.getValueAt(0, 2));
        assertEquals("2026-12-30 17:00", model.getValueAt(0, 3));
        assertEquals("中", model.getValueAt(0, 4));
        assertEquals("演示成员", model.getValueAt(0, 5));
        assertEquals("手动", model.getValueAt(0, 6));

        pendingTask.setStatus(TaskStatus.COMPLETED);
        pendingTask.setDueAt(null);
        pendingTask.setCourseId(null);
        pendingTask.setAssigneeId(null);
        model.setTasks(List.of(pendingTask), courseNames, userNames);
        assertEquals("已完成", model.getValueAt(0, 0));
        assertEquals("—", model.getValueAt(0, 2));
        assertEquals("—", model.getValueAt(0, 3));
        assertEquals("未分配", model.getValueAt(0, 5));
    }

    private static Task task(long id, String title, String description, Long courseId,
            LocalDateTime dueAt, TaskStatus status, Long assigneeId) {
        Task task = new Task(title, description, courseId, dueAt, TaskPriority.MEDIUM,
                assigneeId);
        task.setId(id);
        task.setStatus(status);
        return task;
    }

    private static User user(long id, String username, String displayName, boolean active) {
        User user = new User(username, "hash", displayName, UserRole.MEMBER);
        user.setId(id);
        user.setActive(active);
        return user;
    }
}

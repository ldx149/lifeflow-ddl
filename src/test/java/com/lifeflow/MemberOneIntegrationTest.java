package com.lifeflow;

import com.lifeflow.common.BusinessException;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.Course;
import com.lifeflow.model.IncomingMessage;
import com.lifeflow.model.Reminder;
import com.lifeflow.model.Task;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.TaskStatus;
import com.lifeflow.model.User;
import com.lifeflow.model.UserRole;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.nio.file.Path;
import java.time.LocalDateTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class MemberOneIntegrationTest {
    @TempDir
    Path tempDirectory;

    @Test
    void schemaAndDemoDataAreCreated() {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("demo.db"));

        layer.createDemoDataIfEmpty();

        assertEquals(2, layer.authService().listUsers().size());
        assertEquals(2, layer.courseService().listCourses(true).size());
        assertEquals(2, layer.taskService().listTasks().size());

        layer.createDemoDataIfEmpty();
        assertEquals(2, layer.taskService().listTasks().size(),
                "重复初始化不能重复插入演示任务");
    }

    @Test
    void taskCrudAndPersistenceWork() {
        Path databasePath = tempDirectory.resolve("tasks.db");
        DataLayer layer = DataLayer.open(databasePath);

        User user = success(layer.authService().createUser(
                "student01", "secret123", "学生一号", UserRole.MEMBER));
        Course course = success(
                layer.courseService().createCourse("Java 程序设计", "JAVA-01"));
        Task task = new Task(
                "提交实验报告",
                "包含测试和截图",
                course.getId(),
                LocalDateTime.of(2026, 12, 30, 17, 0),
                TaskPriority.HIGH,
                user.getId());

        Task created = success(layer.taskService().createTask(task));
        assertNotNull(created.getId());
        assertEquals(TaskStatus.PENDING, created.getStatus());

        Task completed = success(layer.taskService().completeTask(created.getId()));
        assertEquals(TaskStatus.COMPLETED, completed.getStatus());
        assertNotNull(completed.getCompletedAt());

        DataLayer reopened = DataLayer.open(databasePath);
        Task persisted = reopened.taskService().findById(created.getId()).orElseThrow();
        assertEquals("提交实验报告", persisted.getTitle());
        assertEquals(TaskStatus.COMPLETED, persisted.getStatus());

        persisted.setTitle("提交 Java 实验报告");
        success(reopened.taskService().updateTask(persisted));
        Task reopenedTask = success(reopened.taskService().reopenTask(created.getId()));
        assertEquals(TaskStatus.PENDING, reopenedTask.getStatus());

        success(reopened.taskService().deleteTask(created.getId()));
        assertTrue(reopened.taskService().findById(created.getId()).isEmpty());
    }

    @Test
    void authenticationUsesPasswordHash() {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("auth.db"));
        User created = success(layer.authService().createUser(
                "tester", "verySecure1", "测试用户", UserRole.MEMBER));

        assertNotEquals("verySecure1", created.getPasswordHash());
        assertTrue(created.getPasswordHash().startsWith("pbkdf2_sha256$"));
        assertTrue(layer.authService().login("tester", "verySecure1").isOk());
        assertFalse(layer.authService().login("tester", "wrong-pass").isOk());
        assertTrue(layer.authService().loginWithoutPassword("tester").isOk());
        assertFalse(layer.authService().loginWithoutPassword("missing-user").isOk());

        ServiceResult<User> duplicate = layer.authService().createUser(
                "tester", "anotherPassword", "重复用户", UserRole.MEMBER);
        assertFalse(duplicate.isOk());
        assertTrue(duplicate.getMessage().contains("用户名已存在"));

        created.setActive(false);
        layer.database().inTransaction(connection -> {
            layer.users().update(connection, created);
            return null;
        });
        assertFalse(layer.authService().login("tester", "verySecure1").isOk());
        assertFalse(layer.authService().loginWithoutPassword("tester").isOk());
    }

    @Test
    void transactionRollsBackAndMessageReminderConstraintsWork() {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("transaction.db"));
        User user = new User(
                "rollback",
                layer.passwordHasher().hash("secret123"),
                "回滚用户",
                UserRole.MEMBER);

        assertThrows(BusinessException.class, () -> layer.database().inTransaction(connection -> {
            layer.users().insert(connection, user);
            throw new BusinessException("模拟写入失败");
        }));
        assertTrue(layer.authService().listUsers().isEmpty(),
                "事务失败后用户必须回滚");

        IncomingMessage message = new IncomingMessage("import", "明天提交作业", "hash-001");
        layer.database().inTransaction(connection -> {
            layer.messages().insert(connection, message);
            return null;
        });
        boolean messageExists = layer.database().inTransaction(
                connection -> layer.messages().existsByHash(connection, "hash-001"));
        assertTrue(messageExists);

        User owner = success(layer.authService().createUser(
                "owner", "secret123", "任务负责人", UserRole.MEMBER));
        Task task = success(layer.taskService().createTask(new Task(
                "带提醒的任务",
                "",
                null,
                LocalDateTime.now().plusHours(2),
                TaskPriority.MEDIUM,
                owner.getId())));
        Reminder reminder = new Reminder(
                task.getId(), LocalDateTime.now().minusMinutes(1));
        long reminderId = layer.database().inTransaction(
                connection -> layer.reminders().insert(connection, reminder));

        assertEquals(1, layer.database().inTransaction(
                connection -> layer.reminders().findDue(connection, LocalDateTime.now())).size());
        boolean markedSent = layer.database().inTransaction(
                connection -> layer.reminders().markSent(
                        connection, reminderId, LocalDateTime.now()));
        assertTrue(markedSent);
        assertTrue(layer.database().inTransaction(
                connection -> layer.reminders().findDue(connection, LocalDateTime.now())).isEmpty());
    }

    private static <T> T success(ServiceResult<T> result) {
        assertTrue(result.isOk(), result.getMessage());
        return result.getValue();
    }
}

package com.lifeflow;

import com.lifeflow.common.BusinessException;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.backup.BackupService;
import com.lifeflow.dao.CourseRepository;
import com.lifeflow.dao.IncomingMessageRepository;
import com.lifeflow.dao.JdbcCourseRepository;
import com.lifeflow.dao.JdbcIncomingMessageRepository;
import com.lifeflow.dao.JdbcReminderRepository;
import com.lifeflow.dao.JdbcTaskRepository;
import com.lifeflow.dao.JdbcUserRepository;
import com.lifeflow.dao.ReminderRepository;
import com.lifeflow.dao.TaskRepository;
import com.lifeflow.dao.UserRepository;
import com.lifeflow.database.Database;
import com.lifeflow.export.ExportService;
import com.lifeflow.model.Course;
import com.lifeflow.model.Reminder;
import com.lifeflow.model.Task;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.User;
import com.lifeflow.model.UserRole;
import com.lifeflow.notification.NotificationImportService;
import com.lifeflow.notification.NotificationHttpServer;
import com.lifeflow.parser.MessageParser;
import com.lifeflow.reminder.ReminderNotifier;
import com.lifeflow.reminder.ReminderScheduler;
import com.lifeflow.reminder.ReminderService;
import com.lifeflow.service.AuthService;
import com.lifeflow.service.CourseService;
import com.lifeflow.service.PasswordHasher;
import com.lifeflow.service.TaskService;
import com.lifeflow.statistics.StatisticsService;

import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDateTime;

public final class DataLayer {
    private final Database database;
    private final UserRepository userRepository;
    private final CourseRepository courseRepository;
    private final TaskRepository taskRepository;
    private final IncomingMessageRepository messageRepository;
    private final ReminderRepository reminderRepository;
    private final PasswordHasher passwordHasher;
    private final AuthService authService;
    private final CourseService courseService;
    private final TaskService taskService;
    private final MessageParser messageParser;
    private final NotificationImportService notificationImportService;
    private final ReminderService reminderService;
    private final StatisticsService statisticsService;
    private final ExportService exportService;
    private final BackupService backupService;

    private DataLayer(Path databasePath) {
        database = new Database(databasePath);
        database.initialize();

        userRepository = new JdbcUserRepository();
        courseRepository = new JdbcCourseRepository();
        taskRepository = new JdbcTaskRepository();
        messageRepository = new JdbcIncomingMessageRepository();
        reminderRepository = new JdbcReminderRepository();
        passwordHasher = new PasswordHasher();

        authService = new AuthService(database, userRepository, passwordHasher);
        courseService = new CourseService(database, courseRepository);
        taskService = new TaskService(
                database, taskRepository, courseRepository, userRepository);
        messageParser = new MessageParser();
        notificationImportService = new NotificationImportService(
                database, messageRepository, taskRepository, courseRepository,
                userRepository, messageParser);
        reminderService = new ReminderService(database, reminderRepository, taskRepository);
        statisticsService = new StatisticsService(database, taskRepository);
        exportService = new ExportService(courseService, authService, statisticsService);
        backupService = new BackupService(database);
        backfillNotificationDescriptions();
    }

    public static DataLayer open(Path databasePath) {
        return new DataLayer(databasePath);
    }

    public static DataLayer openDefault() {
        return open(Paths.get(
                System.getProperty("user.home"), ".lifeflow", "ddl-management.db"));
    }

    public Database database() {
        return database;
    }

    public UserRepository users() {
        return userRepository;
    }

    public CourseRepository courses() {
        return courseRepository;
    }

    public TaskRepository tasks() {
        return taskRepository;
    }

    public IncomingMessageRepository messages() {
        return messageRepository;
    }

    public ReminderRepository reminders() {
        return reminderRepository;
    }

    public PasswordHasher passwordHasher() {
        return passwordHasher;
    }

    public AuthService authService() {
        return authService;
    }

    public CourseService courseService() {
        return courseService;
    }

    public TaskService taskService() {
        return taskService;
    }

    public MessageParser messageParser() {
        return messageParser;
    }

    public NotificationImportService notificationImportService() {
        return notificationImportService;
    }

    public ReminderService reminderService() {
        return reminderService;
    }

    public StatisticsService statisticsService() {
        return statisticsService;
    }

    public ExportService exportService() {
        return exportService;
    }

    public BackupService backupService() {
        return backupService;
    }

    public ReminderScheduler createReminderScheduler(ReminderNotifier notifier) {
        return new ReminderScheduler(reminderService, notifier);
    }

    public NotificationHttpServer createNotificationHttpServer(int port) {
        return new NotificationHttpServer(notificationImportService, port);
    }

    public NotificationHttpServer createNotificationHttpServer() {
        return createNotificationHttpServer(NotificationHttpServer.DEFAULT_PORT);
    }

    public void createDemoDataIfEmpty() {
        if (!authService.listUsers().isEmpty()) {
            return;
        }

        User admin = requireSuccess(
                authService.createUser(
                        "demo-admin", "Admin123", "演示管理员", UserRole.ADMIN),
                "创建演示管理员失败");
        User member = requireSuccess(
                authService.createUser(
                        "demo-member", "Member123", "演示成员", UserRole.MEMBER),
                "创建演示成员失败");

        Course javaCourse = requireSuccess(
                courseService.createCourse("Java 程序设计", "JAVA-01"),
                "创建 Java 课程失败");
        Course practice = requireSuccess(
                courseService.createCourse("软件工程实训", "SE-01"),
                "创建实训课程失败");

        LocalDateTime now = LocalDateTime.now();
        Task report = new Task(
                "提交 Java 课程设计报告",
                "完成源码、测试和项目报告",
                javaCourse.getId(),
                now.plusDays(1).withHour(17).withMinute(0).withSecond(0).withNano(0),
                TaskPriority.HIGH,
                admin.getId());
        report.setSourceType("demo");
        requireSuccess(taskService.createTask(report), "创建演示任务失败");

        Task practiceTask = new Task(
                "准备实训项目展示",
                "检查演示账号、数据库和关键页面",
                practice.getId(),
                now.plusDays(3).withHour(18).withMinute(0).withSecond(0).withNano(0),
                TaskPriority.MEDIUM,
                member.getId());
        practiceTask.setSourceType("demo");
        requireSuccess(taskService.createTask(practiceTask), "创建演示任务失败");

        database.inTransaction(connection -> reminderRepository.insert(
                connection,
                new Reminder(report.getId(), report.getDueAt().minusHours(1))));
    }

    private void backfillNotificationDescriptions() {
        database.inTransaction(connection -> {
            record MissingDescription(long id, String sourceType, String createdAt) {
            }
            var tasks = new java.util.ArrayList<MissingDescription>();
            try (var statement = connection.createStatement();
                 var resultSet = statement.executeQuery("""
                         SELECT id, source_type, created_at
                         FROM tasks
                         WHERE COALESCE(description, '') = ''
                           AND source_type IN ('text_import', 'message', 'http')
                         """)) {
                while (resultSet.next()) {
                    tasks.add(new MissingDescription(
                            resultSet.getLong("id"),
                            resultSet.getString("source_type"),
                            resultSet.getString("created_at")));
                }
            }

            String findMessage = """
                    SELECT raw_text
                    FROM incoming_messages
                    WHERE ABS((julianday(?) - julianday(created_at)) * 86400.0) <= 10.0
                      AND (
                            (? = 'http' AND source = 'http')
                            OR (
                                ? IN ('text_import', 'message')
                                AND source IN ('text_import', 'message')
                            )
                      )
                    ORDER BY ABS(julianday(?) - julianday(created_at)), id
                    LIMIT 1
                    """;
            String updateTask =
                    "UPDATE tasks SET description = ? "
                            + "WHERE id = ? AND COALESCE(description, '') = ''";
            try (var find = connection.prepareStatement(findMessage);
                 var update = connection.prepareStatement(updateTask)) {
                for (MissingDescription task : tasks) {
                    find.setString(1, task.createdAt());
                    find.setString(2, task.sourceType());
                    find.setString(3, task.sourceType());
                    find.setString(4, task.createdAt());
                    try (var resultSet = find.executeQuery()) {
                        if (!resultSet.next()) {
                            continue;
                        }
                        update.setString(1, resultSet.getString("raw_text"));
                        update.setLong(2, task.id());
                        update.executeUpdate();
                    }
                }
            }
            return null;
        });
    }

    private static <T> T requireSuccess(ServiceResult<T> result, String message) {
        if (!result.isOk()) {
            throw new BusinessException(message + "：" + result.getMessage());
        }
        return result.getValue();
    }
}

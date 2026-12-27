package com.lifeflow.notification;

import com.lifeflow.DataLayer;
import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.IncomingMessage;
import com.lifeflow.model.Task;
import com.lifeflow.model.TaskPriority;
import com.lifeflow.model.TaskStatus;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.time.Duration;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class NotificationHttpServerTest {

    private static final String ONE_TASK_NOTICE =
            "请提交实验报告。\n"
                    + "截止时间为 2026 年 12 月 30 日下午 5 点。";

    private static final String MULTI_TASK_NOTICE =
            "请提交实验报告。\n"
                    + "截止时间为 2026 年 12 月 30 日下午 5 点。\n"
                    + "请在 2026 年 12 月 31 日前上传附件；别忘了打印回执。";

    @TempDir
    Path tempDirectory;

    private DataLayer layer;
    private NotificationHttpServer server;
    private HttpClient client;

    @BeforeEach
    void setUp() throws IOException {
        layer = DataLayer.open(tempDirectory.resolve("http-import.db"));
        server = new NotificationHttpServer(layer.notificationImportService(), 0);
        server.start();
        client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(2))
                .build();
    }

    @AfterEach
    void tearDown() {
        if (server != null) {
            server.stop();
        }
    }

    @Test
    void postNotificationCreatesHttpSourcedTaskAndReturnsImportResult() throws Exception {
        HttpResponse<String> response = send(post(server.getEndpoint(), ONE_TASK_NOTICE));

        assertEquals(201, response.statusCode());
        assertEquals("application/json; charset=utf-8",
                response.headers().firstValue("Content-Type").orElse(""));
        assertEquals("{\"ok\":true,\"messageId\":1,\"source\":\"http\",\"importedCount\":1,"
                        + "\"createdTasks\":[{\"id\":1,\"title\":\"提交实验报告\","
                        + "\"dueAt\":\"2026-12-30T17:00\",\"priority\":\"medium\","
                        + "\"status\":\"pending\",\"sourceType\":\"http\"}],\"warnings\":[]}",
                response.body());

        List<Task> tasks = layer.taskService().listTasks();
        assertEquals(1, tasks.size());
        Task task = tasks.get(0);
        assertEquals("提交实验报告", task.getTitle());
        assertEquals(LocalDateTime.of(2026, 12, 30, 17, 0), task.getDueAt());
        assertEquals(TaskPriority.MEDIUM, task.getPriority());
        assertEquals(TaskStatus.PENDING, task.getStatus());
        assertEquals("http", task.getSourceType());

        IncomingMessage message = layer.database().inTransaction(connection ->
                layer.messages().findById(connection, 1)).orElseThrow();
        assertEquals("http", message.getSource());
        assertEquals(ONE_TASK_NOTICE, message.getRawText());
        assertEquals(1, countMessages());
    }

    @Test
    void missingContentTypeIsTreatedAsUtf8Text() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(server.getEndpoint())
                .timeout(Duration.ofSeconds(10))
                .POST(HttpRequest.BodyPublishers.ofString(ONE_TASK_NOTICE,
                        StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = send(request);

        assertEquals(201, response.statusCode());
        assertEquals(1, layer.taskService().listTasks().size());
    }

    @Test
    void duplicateNotificationCanBeImportedAgainAfterTheTaskIsDeleted() throws Exception {
        assertEquals(201, send(post(server.getEndpoint(), ONE_TASK_NOTICE)).statusCode());
        String variant = "  " + ONE_TASK_NOTICE.replace("\n", "\r\n") + "\r\n";
        Task existing = layer.taskService().listTasks().get(0);
        assertTrue(layer.taskService().completeTask(existing.getId()).isOk());

        HttpResponse<String> duplicate = send(post(server.getEndpoint(), variant));

        assertEquals(409, duplicate.statusCode());
        assertEquals(error("no_new_tasks", "没有可导入的新任务（任务均已存在）"),
                duplicate.body());
        assertEquals(1, layer.taskService().listTasks().size());
        assertEquals(1, countMessages());

        assertTrue(layer.taskService().deleteTask(existing.getId()).isOk());

        HttpResponse<String> afterDelete = send(post(server.getEndpoint(), variant));

        assertEquals(201, afterDelete.statusCode(), afterDelete.body());
        assertEquals(1, layer.taskService().listTasks().size());
        assertEquals(1, countMessages());
    }

    @Test
    void partialDuplicateTasksReturnCreatedResultWithWarnings() throws Exception {
        ServiceResult<Task> existing = layer.taskService().createTask(new Task(
                "提交实验报告", "", null, LocalDateTime.of(2026, 12, 30, 17, 0),
                TaskPriority.MEDIUM, null));
        assertTrue(existing.isOk(), existing.getMessage());

        HttpResponse<String> response = send(post(server.getEndpoint(), MULTI_TASK_NOTICE));

        assertEquals(201, response.statusCode());
        assertEquals("{\"ok\":true,\"messageId\":1,\"source\":\"http\",\"importedCount\":2,"
                        + "\"createdTasks\":["
                        + "{\"id\":2,\"title\":\"上传附件\",\"dueAt\":\"2026-12-31T23:59\","
                        + "\"priority\":\"medium\",\"status\":\"pending\",\"sourceType\":\"http\"},"
                        + "{\"id\":3,\"title\":\"打印回执\",\"dueAt\":null,"
                        + "\"priority\":\"medium\",\"status\":\"pending\",\"sourceType\":\"http\"}],"
                        + "\"warnings\":[\"任务已存在，已跳过：提交实验报告\"]}",
                response.body());
        assertEquals(3, layer.taskService().listTasks().size());
        assertEquals(1, countMessages());
    }

    @Test
    void allExistingTasksReturnConflictWithoutStoringNotification() throws Exception {
        ServiceResult<Task> existing = layer.taskService().createTask(new Task(
                "提交实验报告", "", null, LocalDateTime.of(2026, 12, 30, 17, 0),
                TaskPriority.MEDIUM, null));
        assertTrue(existing.isOk(), existing.getMessage());

        HttpResponse<String> response = send(post(server.getEndpoint(), ONE_TASK_NOTICE));

        assertEquals(409, response.statusCode());
        assertEquals(error("no_new_tasks", "没有可导入的新任务（任务均已存在）"),
                response.body());
        assertEquals(1, layer.taskService().listTasks().size());
        assertEquals(0, countMessages());
    }

    @Test
    void emptyBodyReturnsClearBadRequest() throws Exception {
        for (String body : List.of("", "   \r\n\t ")) {
            HttpResponse<String> response = send(post(server.getEndpoint(), body));

            assertEquals(400, response.statusCode());
            assertEquals(error("empty_notification", "通知内容不能为空"), response.body());
        }
        assertTrue(layer.taskService().listTasks().isEmpty());
        assertEquals(0, countMessages());
    }

    @Test
    void invalidUtf8ReturnsClearBadRequest() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(server.getEndpoint())
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "text/plain; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofByteArray(
                        new byte[] {(byte) 0xFF, (byte) 0xFE, (byte) 0xC3}))
                .build();

        HttpResponse<String> response = send(request);

        assertEquals(400, response.statusCode());
        assertEquals(error("invalid_utf8", "请求体不是有效的 UTF-8 文本"), response.body());
        assertTrue(layer.taskService().listTasks().isEmpty());
    }

    @Test
    void invalidContentTypeOrCharsetReturnsUnsupportedMediaType() throws Exception {
        for (String contentType : List.of("application/json", "text/plain; charset=GBK")) {
            HttpRequest request = HttpRequest.newBuilder(server.getEndpoint())
                    .timeout(Duration.ofSeconds(10))
                    .header("Content-Type", contentType)
                    .POST(HttpRequest.BodyPublishers.ofString(ONE_TASK_NOTICE,
                            StandardCharsets.UTF_8))
                    .build();

            HttpResponse<String> response = send(request);

            assertEquals(415, response.statusCode(), contentType);
            assertEquals(error("unsupported_media_type",
                    "仅支持 text/plain 和 UTF-8 编码"), response.body());
        }
        assertTrue(layer.taskService().listTasks().isEmpty());
    }

    @Test
    void unrecognizedNotificationReturnsUnprocessableEntity() throws Exception {
        String text = "温馨提示：系统维护已经完成。谢谢。";

        HttpResponse<String> response = send(post(server.getEndpoint(), text));

        assertEquals(422, response.statusCode());
        assertEquals(error("invalid_notification", "未识别到可导入的任务"), response.body());
        assertEquals(0, countMessages());
    }

    @Test
    void oversizedNotificationReturnsPayloadTooLarge() throws Exception {
        String body = "a".repeat(NotificationHttpServer.MAX_BODY_BYTES + 1);

        HttpResponse<String> response = send(post(server.getEndpoint(), body));

        assertEquals(413, response.statusCode());
        assertEquals(error("payload_too_large", "通知内容不能超过 64 KiB"),
                response.body());
        assertTrue(layer.taskService().listTasks().isEmpty());
    }

    @Test
    void wrongMethodReturnsMethodNotAllowedWithAllowHeader() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(server.getEndpoint())
                .timeout(Duration.ofSeconds(10))
                .GET()
                .build();

        HttpResponse<String> response = send(request);

        assertEquals(405, response.statusCode());
        assertEquals("POST", response.headers().firstValue("Allow").orElse(""));
        assertEquals(error("method_not_allowed", "仅支持 POST 方法"), response.body());
    }

    @Test
    void unknownPathReturnsNotFound() throws Exception {
        HttpRequest request = HttpRequest.newBuilder(
                        server.getEndpoint().resolve("/api/other"))
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "text/plain; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(ONE_TASK_NOTICE,
                        StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response = send(request);

        assertEquals(404, response.statusCode());
        assertEquals(error("not_found", "接口不存在"), response.body());
    }

    @Test
    void serverBindsLoopbackIpv4AddressOnly() {
        assertEquals("127.0.0.1", server.getEndpoint().getHost());
        assertEquals(server.getPort(), server.getEndpoint().getPort());
        assertEquals("127.0.0.1", server.getAddress().getAddress().getHostAddress());
        assertTrue(server.getAddress().getAddress().isLoopbackAddress());
        assertFalse(server.getAddress().getAddress().isAnyLocalAddress());
        assertTrue(server.isRunning());
    }

    @Test
    void startIsIdempotentAndStoppedServerCanBeStartedAgain() throws Exception {
        int originalPort = server.getPort();

        server.start();

        assertTrue(server.isRunning());
        assertEquals(originalPort, server.getPort());
        assertEquals(201, send(post(server.getEndpoint(), ONE_TASK_NOTICE)).statusCode());

        server.stop();
        server.stop();

        assertFalse(server.isRunning());
        assertThrows(IOException.class,
                () -> send(post(server.getEndpoint(), ONE_TASK_NOTICE)));
        assertEquals(1, layer.taskService().listTasks().size());

        server.start();

        assertTrue(server.isRunning());
        assertEquals(201, send(post(server.getEndpoint(),
                "请提交课程论文。\n截止时间为 2026 年 12 月 31 日下午 5 点。")).statusCode());
        assertEquals(2, layer.taskService().listTasks().size());
    }

    @Test
    void concurrentDuplicateRequestsImportExactlyOnce() throws Exception {
        int requestCount = 8;
        ExecutorService pool = Executors.newFixedThreadPool(requestCount);
        CountDownLatch ready = new CountDownLatch(requestCount);
        CountDownLatch start = new CountDownLatch(1);
        try {
            List<Future<Integer>> futures = new ArrayList<>();
            for (int i = 0; i < requestCount; i++) {
                futures.add(pool.submit(() -> {
                    ready.countDown();
                    start.await();
                    return send(post(server.getEndpoint(), ONE_TASK_NOTICE)).statusCode();
                }));
            }
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();

            List<Integer> statuses = new ArrayList<>();
            for (Future<Integer> future : futures) {
                statuses.add(future.get(20, TimeUnit.SECONDS));
            }
            assertEquals(1, Collections.frequency(statuses, 201), statuses.toString());
            assertEquals(requestCount - 1,
                    Collections.frequency(statuses, 409), statuses.toString());
        } finally {
            start.countDown();
            pool.shutdownNow();
            assertTrue(pool.awaitTermination(5, TimeUnit.SECONDS));
        }
        assertEquals(1, layer.taskService().listTasks().size());
        assertEquals(1, countMessages());
    }

    private HttpResponse<String> send(HttpRequest request) throws IOException,
            InterruptedException {
        return client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private static HttpRequest post(java.net.URI endpoint, String body) {
        return HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(10))
                .header("Content-Type", "text/plain; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8))
                .build();
    }

    private static String error(String code, String message) {
        return "{\"ok\":false,\"error\":\"" + code + "\",\"message\":\""
                + message.replace("\\", "\\\\").replace("\"", "\\\"") + "\"}";
    }

    private int countMessages() {
        return layer.database().inTransaction(connection -> {
            try (PreparedStatement statement = connection.prepareStatement(
                    "SELECT COUNT(*) FROM incoming_messages");
                    ResultSet resultSet = statement.executeQuery()) {
                resultSet.next();
                return resultSet.getInt(1);
            }
        });
    }
}

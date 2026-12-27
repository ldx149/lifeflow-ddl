package com.lifeflow;

import com.lifeflow.model.Task;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.charset.StandardCharsets;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class ApplicationRuntimeTest {

    @TempDir
    Path tempDirectory;

    @Test
    void startsSharedServicesImportsNotificationAndClosesIdempotently() throws Exception {
        DataLayer layer = DataLayer.open(tempDirectory.resolve("runtime.db"));
        assertNotNull(layer.backupService());

        ApplicationRuntime runtime =
                ApplicationRuntime.start(layer, reminders -> { }, 0);
        URI endpoint = runtime.notificationHttpServer().getEndpoint();

        assertTrue(runtime.reminderScheduler().isRunning());
        assertTrue(runtime.notificationHttpServer().isRunning());
        assertEquals("127.0.0.1", endpoint.getHost());

        String notice = "请提交课程设计报告。\n"
                + "截止时间为 2026 年 12 月 30 日下午 5 点。";
        HttpClient client = HttpClient.newBuilder()
                .connectTimeout(Duration.ofSeconds(3))
                .build();
        HttpRequest request = HttpRequest.newBuilder(endpoint)
                .timeout(Duration.ofSeconds(5))
                .header("Content-Type", "text/plain; charset=utf-8")
                .POST(HttpRequest.BodyPublishers.ofString(notice, StandardCharsets.UTF_8))
                .build();

        HttpResponse<String> response =
                client.send(request, HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        assertEquals(201, response.statusCode(), response.body());

        List<Task> tasks = layer.taskService().listTasks();
        assertTrue(tasks.stream().anyMatch(task -> "http".equals(task.getSourceType())));

        runtime.close();
        runtime.close();

        assertTrue(runtime.isClosed());
        assertFalse(runtime.reminderScheduler().isRunning());
        assertFalse(runtime.notificationHttpServer().isRunning());
    }
}

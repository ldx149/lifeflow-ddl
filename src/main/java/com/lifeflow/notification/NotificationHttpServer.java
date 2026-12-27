package com.lifeflow.notification;

import com.lifeflow.common.ServiceResult;
import com.lifeflow.model.IncomingMessage;
import com.lifeflow.model.MessageSource;
import com.lifeflow.model.Task;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpExchange;
import com.sun.net.httpserver.HttpServer;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.URI;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CharsetDecoder;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicLong;
import java.util.logging.Level;
import java.util.logging.Logger;

/**
 * 只监听本机回环地址的轻量通知 HTTP 接口。
 *
 * <p>接口只有一个端点：{@code POST /api/notifications}，请求体为 UTF-8 通知文本。
 * 通知交给 {@link NotificationImportService}，并以 {@link MessageSource#HTTP} 保存来源。
 * 不依赖 Spring、Tomcat 或第三方 JSON 库。</p>
 *
 * <p>{@link #start()}、{@link #stop()} 与 {@link #close()} 都是线程安全的且可重复调用。
 * 停止后可以再次启动。典型生命周期由成员 1 的 {@code LifeFlowApp} 管理：</p>
 *
 * <pre>{@code
 * NotificationHttpServer server = new NotificationHttpServer(
 *         layer.notificationImportService(), NotificationHttpServer.DEFAULT_PORT);
 * server.start();
 * try {
 *     // 程序运行期间，HTTP 线程负责接收通知
 * } finally {
 *     server.stop();
 * }
 * }</pre>
 *
 * <p>成功时返回 201 和 {@code createdTasks}、{@code warnings} 等导入结果；失败时返回
 * {@code {"ok":false,"error":"错误代码","message":"说明"}}。请求体上限为
 * {@value #MAX_BODY_BYTES} 字节（64 KiB）。</p>
 */
public final class NotificationHttpServer implements AutoCloseable {

    public static final String HOST = "127.0.0.1";
    public static final int DEFAULT_PORT = 8765;
    public static final String ENDPOINT_PATH = "/api/notifications";
    public static final int MAX_BODY_BYTES = 64 * 1024;

    private static final Logger LOGGER =
            Logger.getLogger(NotificationHttpServer.class.getName());
    private static final AtomicLong SERVER_SEQUENCE = new AtomicLong();
    private static final long STOP_TIMEOUT_SECONDS = 5;

    private final NotificationImportService importService;
    private final int requestedPort;
    private final String workerThreadName;
    private HttpServer server;
    private ExecutorService executor;
    private InetSocketAddress boundAddress;

    /** 使用默认端口 {@value #DEFAULT_PORT} 创建尚未启动的接口。 */
    public NotificationHttpServer(NotificationImportService importService) {
        this(importService, DEFAULT_PORT);
    }

    /**
     * 创建尚未启动的接口。
     *
     * @param importService 通知导入服务，不能为 null
     * @param port 本机监听端口；传 0 由系统分配空闲端口，适合测试或多实例
     */
    public NotificationHttpServer(NotificationImportService importService, int port) {
        this.importService = Objects.requireNonNull(importService, "importService");
        if (port < 0 || port > 65_535) {
            throw new IllegalArgumentException("端口必须在 0 到 65535 之间");
        }
        this.requestedPort = port;
        this.workerThreadName = "lifeflow-http-" + SERVER_SEQUENCE.incrementAndGet();
    }

    /**
     * 启动接口。已经运行时重复调用不会创建第二个监听器。
     *
     * @throws IOException 端口已被占用或无法绑定到 127.0.0.1 时抛出
     */
    public synchronized void start() throws IOException {
        if (server != null) {
            return;
        }
        HttpServer candidate = HttpServer.create(
                new InetSocketAddress(HOST, requestedPort), 0);
        ExecutorService candidateExecutor = Executors.newSingleThreadExecutor(runnable -> {
            Thread thread = new Thread(runnable, workerThreadName);
            thread.setDaemon(true);
            return thread;
        });
        try {
            // 注册根上下文，让未知路径也返回统一的 JSON 错误，而不是 JDK 的 HTML 404。
            candidate.createContext("/", this::handle);
            candidate.setExecutor(candidateExecutor);
            candidate.start();
        } catch (RuntimeException | Error exception) {
            candidate.stop(0);
            candidateExecutor.shutdownNow();
            throw exception;
        }
        this.server = candidate;
        this.executor = candidateExecutor;
        this.boundAddress = candidate.getAddress();
    }

    /**
     * 停止接口并关闭工作线程。重复调用是安全的；停止后可以再次调用 {@link #start()}。
     *
     * <p>返回后原监听端口不再接收连接；正在处理的请求会被终止。</p>
     */
    public synchronized void stop() {
        HttpServer runningServer = server;
        ExecutorService runningExecutor = executor;
        if (runningServer == null) {
            return;
        }
        server = null;
        executor = null;
        runningServer.stop(0);
        runningExecutor.shutdownNow();
        try {
            if (!runningExecutor.awaitTermination(STOP_TIMEOUT_SECONDS, TimeUnit.SECONDS)) {
                LOGGER.warning("HTTP 通知工作线程未在超时时间内结束");
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    /** 与 {@link #stop()} 相同，便于使用 try-with-resources。 */
    @Override
    public void close() {
        stop();
    }

    /** 接口当前是否正在监听。 */
    public synchronized boolean isRunning() {
        return server != null;
    }

    /**
     * 最近一次启动后实际绑定的端口。
     *
     * <p>构造时端口为 0 的实例在首次启动前返回 0；停止后保留最近一次的实际端口。</p>
     */
    public synchronized int getPort() {
        return boundAddress == null ? 0 : boundAddress.getPort();
    }

    /** 最近一次启动后实际绑定的地址（始终是 127.0.0.1）。 */
    public synchronized InetSocketAddress getAddress() {
        if (boundAddress == null) {
            throw new IllegalStateException("HTTP 通知接口尚未启动");
        }
        return boundAddress;
    }

    /** 最近一次启动绑定的调用地址，例如 http://127.0.0.1:8765/api/notifications。 */
    public synchronized URI getEndpoint() {
        if (boundAddress == null) {
            throw new IllegalStateException("HTTP 通知接口尚未启动");
        }
        return URI.create("http://" + HOST + ":" + boundAddress.getPort() + ENDPOINT_PATH);
    }

    private void handle(HttpExchange exchange) {
        try {
            handleRequest(exchange);
        } catch (IOException exception) {
            LOGGER.log(Level.FINE, "写入 HTTP 通知响应失败", exception);
        } catch (RuntimeException exception) {
            LOGGER.log(Level.WARNING, "处理 HTTP 通知请求失败", exception);
            try {
                sendError(exchange, 500, "internal_error", "服务器内部错误");
            } catch (IOException ignored) {
                // 连接已断开时无法再返回错误响应。
            }
        } finally {
            exchange.close();
        }
    }

    private void handleRequest(HttpExchange exchange) throws IOException {
        if (!ENDPOINT_PATH.equals(exchange.getRequestURI().getPath())) {
            sendError(exchange, 404, "not_found", "接口不存在");
            return;
        }
        if (!"POST".equals(exchange.getRequestMethod())) {
            exchange.getResponseHeaders().set("Allow", "POST");
            sendError(exchange, 405, "method_not_allowed", "仅支持 POST 方法");
            return;
        }
        if (!supportsUtf8PlainText(exchange.getRequestHeaders().getFirst("Content-Type"))) {
            sendError(exchange, 415, "unsupported_media_type",
                    "仅支持 text/plain 和 UTF-8 编码");
            return;
        }
        if (declaredTooLarge(exchange.getRequestHeaders().getFirst("Content-Length"))) {
            sendTooLarge(exchange);
            return;
        }

        byte[] requestBody;
        try (InputStream input = exchange.getRequestBody()) {
            requestBody = input.readNBytes(MAX_BODY_BYTES + 1);
        }
        if (requestBody.length > MAX_BODY_BYTES) {
            sendTooLarge(exchange);
            return;
        }

        String rawText;
        try {
            rawText = decodeUtf8Strict(requestBody);
        } catch (CharacterCodingException exception) {
            sendError(exchange, 400, "invalid_utf8", "请求体不是有效的 UTF-8 文本");
            return;
        }
        if (rawText.isBlank()) {
            sendError(exchange, 400, "empty_notification", "通知内容不能为空");
            return;
        }

        ImportOptions options = ImportOptions.defaults().withSource(MessageSource.HTTP);
        ServiceResult<ImportResult> result = importService.importMessage(rawText, options);
        if (!result.isOk()) {
            sendImportFailure(exchange, result.getMessage());
            return;
        }
        sendImportResult(exchange, result.getValue());
    }

    private static void sendImportFailure(HttpExchange exchange, String message)
            throws IOException {
        String detail = message == null || message.isBlank() ? "通知导入失败" : message;
        switch (detail) {
            case "没有可导入的新任务（任务均已存在）" ->
                    sendError(exchange, 409, "no_new_tasks", detail);
            case "通知内容不能为空" ->
                    sendError(exchange, 400, "empty_notification", detail);
            default -> sendError(exchange, 422, "invalid_notification", detail);
        }
    }

    private static void sendImportResult(HttpExchange exchange, ImportResult result)
            throws IOException {
        IncomingMessage message = result.getIncomingMessage();
        List<Task> createdTasks = result.getCreatedTasks();
        StringBuilder json = new StringBuilder(256);
        json.append("{\"ok\":true,\"messageId\":").append(message.getId())
                .append(",\"source\":");
        appendJsonString(json, message.getSource());
        json.append(",\"importedCount\":").append(createdTasks.size())
                .append(",\"createdTasks\":[");
        for (int index = 0; index < createdTasks.size(); index++) {
            Task task = createdTasks.get(index);
            if (index > 0) {
                json.append(',');
            }
            json.append("{\"id\":").append(task.getId()).append(",\"title\":");
            appendJsonString(json, task.getTitle());
            json.append(",\"dueAt\":");
            appendJsonString(json, task.getDueAt() == null ? null : task.getDueAt().toString());
            json.append(",\"priority\":");
            appendJsonString(json, task.getPriority() == null ? null : task.getPriority().value());
            json.append(",\"status\":");
            appendJsonString(json, task.getStatus() == null ? null : task.getStatus().value());
            json.append(",\"sourceType\":");
            appendJsonString(json, task.getSourceType());
            json.append('}');
        }
        json.append("],\"warnings\":[");
        List<String> warnings = result.getWarnings();
        for (int index = 0; index < warnings.size(); index++) {
            if (index > 0) {
                json.append(',');
            }
            appendJsonString(json, warnings.get(index));
        }
        json.append("]}");
        sendJson(exchange, 201, json.toString());
    }

    private static void sendTooLarge(HttpExchange exchange) throws IOException {
        sendError(exchange, 413, "payload_too_large", "通知内容不能超过 64 KiB");
    }

    private static void sendError(HttpExchange exchange, int status, String code,
            String message) throws IOException {
        StringBuilder json = new StringBuilder(96);
        json.append("{\"ok\":false,\"error\":");
        appendJsonString(json, code);
        json.append(",\"message\":");
        appendJsonString(json, message);
        json.append('}');
        sendJson(exchange, status, json.toString());
    }

    private static void sendJson(HttpExchange exchange, int status, String json)
            throws IOException {
        byte[] body = json.getBytes(StandardCharsets.UTF_8);
        Headers headers = exchange.getResponseHeaders();
        headers.set("Content-Type", "application/json; charset=utf-8");
        headers.set("Cache-Control", "no-store");
        headers.set("X-Content-Type-Options", "nosniff");
        exchange.sendResponseHeaders(status, body.length);
        try (OutputStream output = exchange.getResponseBody()) {
            output.write(body);
        }
    }

    private static void appendJsonString(StringBuilder json, String value) {
        if (value == null) {
            json.append("null");
            return;
        }
        json.append('"');
        for (int index = 0; index < value.length(); index++) {
            char character = value.charAt(index);
            switch (character) {
                case '"' -> json.append("\\\"");
                case '\\' -> json.append("\\\\");
                case '\b' -> json.append("\\b");
                case '\f' -> json.append("\\f");
                case '\n' -> json.append("\\n");
                case '\r' -> json.append("\\r");
                case '\t' -> json.append("\\t");
                default -> {
                    if (character < 0x20) {
                        json.append("\\u00")
                                .append(Character.forDigit((character >> 4) & 0xF, 16))
                                .append(Character.forDigit(character & 0xF, 16));
                    } else {
                        json.append(character);
                    }
                }
            }
        }
        json.append('"');
    }

    private static String decodeUtf8Strict(byte[] body) throws CharacterCodingException {
        CharsetDecoder decoder = StandardCharsets.UTF_8.newDecoder()
                .onMalformedInput(CodingErrorAction.REPORT)
                .onUnmappableCharacter(CodingErrorAction.REPORT);
        return decoder.decode(ByteBuffer.wrap(body)).toString();
    }

    private static boolean declaredTooLarge(String contentLength) {
        if (contentLength == null) {
            return false;
        }
        try {
            return Long.parseLong(contentLength.trim()) > MAX_BODY_BYTES;
        } catch (NumberFormatException exception) {
            return false;
        }
    }

    private static boolean supportsUtf8PlainText(String contentType) {
        if (contentType == null || contentType.isBlank()) {
            return true;
        }
        String[] parts = contentType.split(";");
        if (!"text/plain".equalsIgnoreCase(parts[0].trim())) {
            return false;
        }
        for (int index = 1; index < parts.length; index++) {
            String parameter = parts[index].trim();
            int equals = parameter.indexOf('=');
            if (equals < 0) {
                continue;
            }
            String name = parameter.substring(0, equals).trim();
            if (!"charset".equalsIgnoreCase(name)) {
                continue;
            }
            String charset = parameter.substring(equals + 1).trim();
            if (charset.length() >= 2 && charset.startsWith("\"") && charset.endsWith("\"")) {
                charset = charset.substring(1, charset.length() - 1).trim();
            }
            return "utf-8".equalsIgnoreCase(charset) || "utf8".equalsIgnoreCase(charset);
        }
        return true;
    }
}

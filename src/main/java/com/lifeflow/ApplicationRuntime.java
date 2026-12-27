package com.lifeflow;

import com.lifeflow.notification.NotificationHttpServer;
import com.lifeflow.reminder.ReminderNotifier;
import com.lifeflow.reminder.ReminderScheduler;

import java.io.IOException;
import java.util.Objects;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * 管理随桌面程序运行的后台组件。
 *
 * <p>本机 HTTP 通知接口和提醒调度器跟随整个程序生命周期运行，
 * 登录窗口和主窗口切换时不会重复启动或错误关闭。</p>
 */
public final class ApplicationRuntime implements AutoCloseable {

    private final DataLayer layer;
    private final ReminderScheduler reminderScheduler;
    private final NotificationHttpServer notificationHttpServer;
    private final AtomicBoolean closed = new AtomicBoolean();

    private ApplicationRuntime(DataLayer layer,
            ReminderScheduler reminderScheduler,
            NotificationHttpServer notificationHttpServer) {
        this.layer = layer;
        this.reminderScheduler = reminderScheduler;
        this.notificationHttpServer = notificationHttpServer;
    }

    public static ApplicationRuntime start(DataLayer layer, ReminderNotifier notifier)
            throws IOException {
        return start(layer, notifier, NotificationHttpServer.DEFAULT_PORT);
    }

    public static ApplicationRuntime start(DataLayer layer,
            ReminderNotifier notifier,
            int notificationPort) throws IOException {
        Objects.requireNonNull(layer, "layer");
        Objects.requireNonNull(notifier, "notifier");

        ReminderScheduler scheduler = layer.createReminderScheduler(notifier);
        NotificationHttpServer httpServer =
                layer.createNotificationHttpServer(notificationPort);
        httpServer.start();
        try {
            scheduler.start();
        } catch (RuntimeException | Error exception) {
            httpServer.close();
            throw exception;
        }
        return new ApplicationRuntime(layer, scheduler, httpServer);
    }

    public DataLayer layer() {
        return layer;
    }

    public ReminderScheduler reminderScheduler() {
        return reminderScheduler;
    }

    public NotificationHttpServer notificationHttpServer() {
        return notificationHttpServer;
    }

    public boolean isClosed() {
        return closed.get();
    }

    @Override
    public void close() {
        if (!closed.compareAndSet(false, true)) {
            return;
        }
        notificationHttpServer.close();
        reminderScheduler.close();
    }
}

package com.lifeflow.reminder;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Objects;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;

/**
 * 在后台线程检查到期提醒，并把认领结果交给通知接口。
 *
 * <p>提醒认领和 SQLite 查询在后台调度线程执行，不占用 Swing 事件线程。调用方负责在
 * 程序启动后调用 {@link #start()}，在程序退出时调用 {@link #close()}。</p>
 *
 * <pre>{@code
 * ReminderScheduler scheduler = new ReminderScheduler(
 *         layer.reminderService(), new SwingReminderNotifier());
 * scheduler.start();
 * // 程序退出时
 * scheduler.close();
 * }</pre>
 */
public final class ReminderScheduler implements AutoCloseable {

    static final String THREAD_NAME = "lifeflow-reminder-scheduler";
    private static final long DEFAULT_INITIAL_DELAY_MILLIS = 3_000L;
    private static final long DEFAULT_INTERVAL_MILLIS = 30_000L;

    private final ReminderService reminderService;
    private final ReminderNotifier notifier;
    private final long initialDelayMillis;
    private final long intervalMillis;

    private ScheduledExecutorService executor;
    private ScheduledFuture<?> scanFuture;
    private Thread workerThread;
    private volatile boolean running;

    public ReminderScheduler(ReminderService reminderService, ReminderNotifier notifier) {
        this(reminderService, notifier, DEFAULT_INITIAL_DELAY_MILLIS, DEFAULT_INTERVAL_MILLIS);
    }

    public ReminderScheduler(ReminderService reminderService, ReminderNotifier notifier,
            long initialDelayMillis, long intervalMillis) {
        this.reminderService = Objects.requireNonNull(reminderService, "reminderService");
        this.notifier = Objects.requireNonNull(notifier, "notifier");
        if (initialDelayMillis < 0) {
            throw new IllegalArgumentException("initialDelayMillis 不能为负数");
        }
        if (intervalMillis <= 0) {
            throw new IllegalArgumentException("intervalMillis 必须大于 0");
        }
        this.initialDelayMillis = initialDelayMillis;
        this.intervalMillis = intervalMillis;
    }

    /**
     * 线程安全地启动调度器。重复调用不会创建第二个调度任务。
     */
    public synchronized void start() {
        if (running) {
            return;
        }
        if (executor == null || executor.isShutdown()) {
            executor = Executors.newSingleThreadScheduledExecutor(runnable -> {
                Thread thread = new Thread(runnable, THREAD_NAME);
                thread.setDaemon(true);
                workerThread = thread;
                return thread;
            });
        }
        try {
            scanFuture = executor.scheduleWithFixedDelay(
                    this::scan, initialDelayMillis, intervalMillis, TimeUnit.MILLISECONDS);
            running = true;
        } catch (RuntimeException exception) {
            executor.shutdownNow();
            executor = null;
            scanFuture = null;
            running = false;
            throw exception;
        }
    }

    public synchronized boolean isRunning() {
        return running;
    }

    /**
     * 线程安全地停止调度器并等待后台线程退出；重复调用是安全的。
     */
    @Override
    public synchronized void close() {
        running = false;
        ScheduledFuture<?> currentFuture = scanFuture;
        scanFuture = null;
        if (currentFuture != null) {
            currentFuture.cancel(false);
        }
        ScheduledExecutorService currentExecutor = executor;
        executor = null;
        Thread currentWorker = workerThread;
        workerThread = null;
        if (currentExecutor == null) {
            return;
        }
        currentExecutor.shutdownNow();
        if (Thread.currentThread() == currentWorker) {
            return;
        }
        try {
            currentExecutor.awaitTermination(2, TimeUnit.SECONDS);
            if (currentWorker != null) {
                currentWorker.join(1_000L);
            }
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }

    private void scan() {
        if (!running) {
            return;
        }
        try {
            List<DueReminder> dueReminders = reminderService.claimDue(LocalDateTime.now());
            if (!dueReminders.isEmpty()) {
                notifier.notifyDue(List.copyOf(dueReminders));
            }
        } catch (RuntimeException exception) {
            System.err.println("LifeFlow 提醒检查失败：" + exception.getMessage());
        }
    }
}

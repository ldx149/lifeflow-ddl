package com.lifeflow.ui;

import com.lifeflow.model.Task;
import com.lifeflow.reminder.DueReminder;
import com.lifeflow.reminder.ReminderNotifier;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import java.awt.KeyboardFocusManager;
import java.awt.Window;
import java.util.List;
import java.util.Objects;

/**
 * 用 Swing 对话框显示到期提醒。
 *
 * <p>调度器在后台线程调用该通知接口；对话框会通过
 * {@link SwingUtilities#invokeLater(Runnable)} 切换到事件分发线程显示。</p>
 */
public final class SwingReminderNotifier implements ReminderNotifier {

    @Override
    public void notifyDue(List<DueReminder> reminders) {
        if (reminders == null || reminders.isEmpty()) {
            return;
        }
        List<DueReminder> snapshot = reminders.stream()
                .filter(Objects::nonNull)
                .toList();
        if (snapshot.isEmpty()) {
            return;
        }
        SwingUtilities.invokeLater(() -> JOptionPane.showMessageDialog(
                activeWindow(),
                formatMessage(snapshot),
                "任务提醒",
                JOptionPane.INFORMATION_MESSAGE));
    }

    private static Window activeWindow() {
        Window active = KeyboardFocusManager.getCurrentKeyboardFocusManager()
                .getActiveWindow();
        if (active != null && active.isShowing()) {
            return active;
        }
        for (Window window : Window.getWindows()) {
            if (window.isShowing() && window.isActive()) {
                return window;
            }
        }
        return null;
    }

    /**
     * 生成提醒对话框的文本内容，便于独立测试。
     */
    public static String formatMessage(List<DueReminder> reminders) {
        StringBuilder message = new StringBuilder("以下任务到了提醒时间：\n\n");
        if (reminders != null) {
            for (DueReminder reminder : reminders) {
                if (reminder == null) {
                    continue;
                }
                Task task = reminder.getTask();
                message.append("· ").append(task == null ? "任务" : task.getTitle());
                if (task != null && task.getDueAt() != null) {
                    message.append("（截止 ")
                            .append(UiSupport.formatDateTime(task.getDueAt()))
                            .append("）");
                }
                message.append('\n');
            }
        }
        return message.toString();
    }
}

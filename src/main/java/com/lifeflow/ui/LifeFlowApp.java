package com.lifeflow.ui;

import com.lifeflow.ApplicationRuntime;
import com.lifeflow.DataLayer;
import com.lifeflow.notification.NotificationHttpServer;

import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.UIManager;

/**
 * 应用入口：初始化数据库与演示数据，然后打开登录窗口。
 */
public final class LifeFlowApp {
    private LifeFlowApp() {
    }

    public static void main(String[] args) {
        // 固定 Swing 的界面缩放，避免 Windows 高 DPI 下出现窗口被二次放大的裁切问题。
        System.setProperty("sun.java2d.uiScale", "1.0");
        SwingUtilities.invokeLater(() -> {
            configureLookAndFeel();
            start();
        });
    }

    private static void configureLookAndFeel() {
        try {
            UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName());
        } catch (Exception ignored) {
            // 系统外观不可用时退回 Swing 默认外观。
        }
        UiTheme.installFonts();
    }

    private static void start() {
        try {
            DataLayer layer = DataLayer.openDefault();
            layer.createDemoDataIfEmpty();
            ApplicationRuntime runtime = ApplicationRuntime.start(
                    layer,
                    new SwingReminderNotifier(),
                    configuredNotificationPort());
            Runtime.getRuntime().addShutdownHook(new Thread(
                    runtime::close,
                    "lifeflow-application-shutdown"));
            System.out.println("LifeFlow 本机通知接口："
                    + runtime.notificationHttpServer().getEndpoint());
            LoginFrame.open(layer);
        } catch (Exception exception) {
            JOptionPane.showOptionDialog(null,
                    "应用启动失败：" + exception.getMessage(),
                    "LifeFlow DDL", JOptionPane.DEFAULT_OPTION, JOptionPane.ERROR_MESSAGE,
                    null, new Object[] {"确定"}, "确定");
        }
    }

    private static int configuredNotificationPort() {
        String configured = System.getProperty("lifeflow.http.port");
        if (configured == null || configured.isBlank()) {
            return NotificationHttpServer.DEFAULT_PORT;
        }
        try {
            return Integer.parseInt(configured.trim());
        } catch (NumberFormatException exception) {
            throw new IllegalArgumentException(
                    "系统属性 lifeflow.http.port 必须是有效的端口号", exception);
        }
    }
}

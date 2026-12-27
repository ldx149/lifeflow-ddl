package com.lifeflow.ui;

import javax.swing.BorderFactory;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JPanel;
import javax.swing.JSpinner;
import javax.swing.KeyStroke;
import javax.swing.SpinnerNumberModel;
import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.YearMonth;
import java.util.Optional;

/**
 * 简单的月历与时间选择窗口，不依赖第三方日期组件。
 */
public final class DateTimePickerDialog extends JDialog {
    private static final String[] WEEK_DAYS = {
            "日", "一", "二", "三", "四", "五", "六"
    };

    private final JLabel monthLabel = UiTheme.label("", Font.BOLD, 17, UiTheme.TEXT);
    private final JPanel daysPanel = new JPanel(new GridLayout(6, 7, 4, 4));
    private final JSpinner hourSpinner =
            new JSpinner(new SpinnerNumberModel(0, 0, 23, 1));
    private final JSpinner minuteSpinner =
            new JSpinner(new SpinnerNumberModel(0, 0, 59, 1));
    private final AppButton confirmButton =
            new AppButton("确定", AppButton.Style.PRIMARY);
    private final AppButton cancelButton =
            new AppButton("取消", AppButton.Style.GHOST);

    private YearMonth visibleMonth;
    private LocalDate selectedDate;
    private LocalDateTime result;

    private DateTimePickerDialog(Window owner, LocalDateTime initialValue) {
        super(owner, "选择提醒日期和时间", ModalityType.APPLICATION_MODAL);
        LocalDateTime initial = initialValue == null
                ? LocalDateTime.now().withSecond(0).withNano(0)
                : initialValue.withSecond(0).withNano(0);
        visibleMonth = YearMonth.from(initial);
        selectedDate = initial.toLocalDate();

        setDefaultCloseOperation(DISPOSE_ON_CLOSE);
        setResizable(false);
        setContentPane(createContent());
        configureSpinner(hourSpinner);
        configureSpinner(minuteSpinner);
        hourSpinner.setValue(initial.getHour());
        minuteSpinner.setValue(initial.getMinute());
        refreshCalendar();
        pack();
        setMinimumSize(new Dimension(430, 420));
        setLocationRelativeTo(owner);

        getRootPane().setDefaultButton(confirmButton);
        getRootPane().registerKeyboardAction(event -> dispose(),
                KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0),
                JComponent.WHEN_IN_FOCUSED_WINDOW);
        confirmButton.addActionListener(event -> confirmSelection());
        cancelButton.addActionListener(event -> dispose());
    }

    public static Optional<LocalDateTime> show(Window owner, LocalDateTime initialValue) {
        DateTimePickerDialog dialog = new DateTimePickerDialog(owner, initialValue);
        dialog.setVisible(true);
        return Optional.ofNullable(dialog.result);
    }

    private JPanel createContent() {
        JPanel root = new JPanel(new BorderLayout(0, 12));
        root.setBackground(UiTheme.SURFACE);
        root.setBorder(UiTheme.padding(18, 20, 16, 20));

        JPanel calendar = new JPanel(new BorderLayout(0, 10));
        calendar.setOpaque(false);
        calendar.add(createMonthHeader(), BorderLayout.NORTH);

        JPanel gridArea = new JPanel(new BorderLayout(0, 6));
        gridArea.setOpaque(false);
        gridArea.add(createWeekHeader(), BorderLayout.NORTH);
        daysPanel.setOpaque(false);
        daysPanel.setPreferredSize(new Dimension(380, 230));
        gridArea.add(daysPanel, BorderLayout.CENTER);
        calendar.add(gridArea, BorderLayout.CENTER);
        root.add(calendar, BorderLayout.CENTER);
        root.add(createFooter(), BorderLayout.SOUTH);
        return root;
    }

    private JPanel createMonthHeader() {
        JPanel header = new JPanel(new BorderLayout());
        header.setOpaque(false);
        AppButton previous = new AppButton("上个月", AppButton.Style.GHOST);
        AppButton next = new AppButton("下个月", AppButton.Style.GHOST);
        previous.addActionListener(event -> moveMonth(-1));
        next.addActionListener(event -> moveMonth(1));
        monthLabel.setHorizontalAlignment(JLabel.CENTER);
        header.add(previous, BorderLayout.WEST);
        header.add(monthLabel, BorderLayout.CENTER);
        header.add(next, BorderLayout.EAST);
        return header;
    }

    private JPanel createWeekHeader() {
        JPanel header = new JPanel(new GridLayout(1, 7, 4, 0));
        header.setOpaque(false);
        for (String weekDay : WEEK_DAYS) {
            JLabel label = UiTheme.label(weekDay, Font.BOLD, 12, UiTheme.TEXT_MUTED);
            label.setHorizontalAlignment(JLabel.CENTER);
            header.add(label);
        }
        return header;
    }

    private JPanel createFooter() {
        JPanel footer = new JPanel(new BorderLayout(12, 0));
        footer.setOpaque(false);

        JPanel timePanel = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 0));
        timePanel.setOpaque(false);
        timePanel.add(UiTheme.label("时间", Font.BOLD, 12, UiTheme.TEXT));
        timePanel.add(hourSpinner);
        timePanel.add(UiTheme.label(":", Font.BOLD, 15, UiTheme.TEXT));
        timePanel.add(minuteSpinner);
        footer.add(timePanel, BorderLayout.WEST);

        JPanel actions = new JPanel(new FlowLayout(FlowLayout.RIGHT, 8, 0));
        actions.setOpaque(false);
        actions.add(cancelButton);
        actions.add(confirmButton);
        footer.add(actions, BorderLayout.EAST);
        return footer;
    }

    private void configureSpinner(JSpinner spinner) {
        spinner.setEditor(new JSpinner.NumberEditor(spinner, "00"));
        spinner.setFont(UiTheme.font(Font.PLAIN, 13));
        spinner.setPreferredSize(new Dimension(64, 32));
    }

    private void moveMonth(int amount) {
        visibleMonth = visibleMonth.plusMonths(amount);
        int day = Math.min(selectedDate.getDayOfMonth(), visibleMonth.lengthOfMonth());
        selectedDate = visibleMonth.atDay(day);
        refreshCalendar();
    }

    private void refreshCalendar() {
        monthLabel.setText(visibleMonth.getYear() + " 年 "
                + String.format("%02d", visibleMonth.getMonthValue()) + " 月");
        daysPanel.removeAll();

        LocalDate firstDay = visibleMonth.atDay(1);
        int leadingBlanks = firstDay.getDayOfWeek().getValue() % 7;
        int monthDays = visibleMonth.lengthOfMonth();
        for (int cell = 0; cell < 42; cell++) {
            int day = cell - leadingBlanks + 1;
            if (day < 1 || day > monthDays) {
                daysPanel.add(new JLabel(""));
                continue;
            }
            LocalDate date = visibleMonth.atDay(day);
            JButton button = createDayButton(date);
            daysPanel.add(button);
        }
        daysPanel.revalidate();
        daysPanel.repaint();
    }

    private JButton createDayButton(LocalDate date) {
        JButton button = new JButton(String.valueOf(date.getDayOfMonth()));
        button.setFont(UiTheme.font(Font.PLAIN, 13));
        button.setFocusPainted(false);
        button.setMargin(new Insets(3, 3, 3, 3));
        button.setBorder(BorderFactory.createLineBorder(UiTheme.BORDER));
        button.setOpaque(true);
        if (date.equals(selectedDate)) {
            button.setBackground(UiTheme.PRIMARY);
            button.setForeground(Color.WHITE);
        } else {
            button.setBackground(UiTheme.SURFACE);
            button.setForeground(UiTheme.TEXT);
        }
        button.setAlignmentX(Component.CENTER_ALIGNMENT);
        button.addActionListener(event -> {
            selectedDate = date;
            refreshCalendar();
        });
        return button;
    }

    private void confirmSelection() {
        int hour = ((Number) hourSpinner.getValue()).intValue();
        int minute = ((Number) minuteSpinner.getValue()).intValue();
        result = selectedDate.atTime(hour, minute);
        dispose();
    }
}

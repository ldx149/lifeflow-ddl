package com.lifeflow.ui;

import com.lifeflow.parser.TaskDraft;
import org.junit.jupiter.api.Test;

import java.time.LocalDate;
import java.time.LocalTime;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

class DraftEntryTest {
    @Test
    void reviewWarningMustBeClearedBeforeImport() {
        TaskDraft source = new TaskDraft(
                "提交报告", null, null, "有多个可能的截止时间，请只保留一个。");
        source.setDescription("报名链接：https://example.test");
        DraftEntry entry = new DraftEntry(source);
        assertEquals("待核对", entry.status());
        assertTrue(entry.hasWarning());
        assertThrows(IllegalArgumentException.class, entry::toTaskDraft);

        entry.setTitle("提交报告");
        entry.setDueDate("2026-12-31");
        entry.setDueTime("17:00");
        entry.markReviewed();

        assertFalse(entry.hasWarning());
        assertEquals("可导入", entry.status());
        TaskDraft draft = entry.toTaskDraft();
        assertEquals("提交报告", draft.getTitle());
        assertEquals(LocalDate.of(2026, 12, 31), draft.getDueOn());
        assertEquals(LocalTime.of(17, 0), draft.getDueTime());
        assertEquals("报名链接：https://example.test", draft.getDescription());
    }

    @Test
    void reportsMissingOrInvalidFields() {
        DraftEntry missingTitle = new DraftEntry(
                new TaskDraft(" ", LocalDate.of(2026, 12, 31), null));
        assertEquals("缺少标题", missingTitle.status());

        DraftEntry missingDate = new DraftEntry(
                new TaskDraft("提交报告", null, LocalTime.of(17, 0)));
        assertEquals("缺少日期", missingDate.status());
        assertThrows(IllegalArgumentException.class, missingDate::toTaskDraft);

        DraftEntry invalidDate = new DraftEntry(
                new TaskDraft("提交报告", null, null));
        invalidDate.setDueDate("2026/12/31");
        assertEquals("日期无效", invalidDate.status());

        DraftEntry invalidTime = new DraftEntry(
                new TaskDraft("提交报告", LocalDate.of(2026, 12, 31), null));
        invalidTime.setDueTime("下午5点");
        assertEquals("时刻无效", invalidTime.status());
    }
}

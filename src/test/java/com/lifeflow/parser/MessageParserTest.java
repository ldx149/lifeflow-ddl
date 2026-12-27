package com.lifeflow.parser;

import com.lifeflow.common.ValidationException;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.List;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.params.provider.Arguments.arguments;

class MessageParserTest {

    private static final LocalDate NOV_11 = LocalDate.of(2026, 11, 11);

    private static MessageParser parser() {
        return new MessageParser(NOV_11);
    }

    private static TaskDraft task(String title) {
        return new TaskDraft(title, null, null);
    }

    private static TaskDraft task(String title, LocalDate dueOn) {
        return new TaskDraft(title, dueOn, null);
    }

    private static TaskDraft task(String title, LocalDate dueOn, LocalTime dueTime) {
        return new TaskDraft(title, dueOn, dueTime);
    }

    private static List<TaskDraft> drafts(String message) {
        return parser().parseMessage(message);
    }

    private static void assertReviewDraft(String expectedTitle, TaskDraft draft) {
        assertEquals(expectedTitle, draft.getTitle());
        assertNull(draft.getDueOn());
        assertNull(draft.getDueTime());
        assertTrue(draft.needsReview(), "草稿应带有待核对提示");
    }

    // ── 快速添加：标题清理与截止时间提取 ─────────────────────────────────────

    static Stream<Arguments> quickEntries() {
        return Stream.of(
                arguments("准备项目汇报", task("准备项目汇报")),
                arguments("核对报名截止日期", task("核对报名截止日期")),
                arguments("请家长签字", task("家长签字")),
                arguments("整理这周五的会议纪要", task("整理这周五的会议纪要")),
                arguments("整理明天后的会议纪要", task("整理明天后的会议纪要")),
                arguments("支付1,200元", task("支付1,200元")),
                arguments("交报告 DDL: 2026-12-18",
                        task("交报告", LocalDate.of(2026, 12, 18))),
                arguments("提交报告 2026.12.18 18:00",
                        task("提交报告", LocalDate.of(2026, 12, 18), LocalTime.of(18, 0))),
                arguments("2026年12月18日17:30前提交实验报告",
                        task("提交实验报告", LocalDate.of(2026, 12, 18), LocalTime.of(17, 30))),
                arguments("各位同学请在明天下午五点半前提交报告",
                        task("提交报告", LocalDate.of(2026, 11, 12), LocalTime.of(17, 30))),
                arguments("明天下午5点20分前提交报告",
                        task("提交报告", LocalDate.of(2026, 11, 12), LocalTime.of(17, 20))),
                arguments("交报告，明晚8点",
                        task("交报告", LocalDate.of(2026, 11, 12), LocalTime.of(20, 0))),
                arguments("请于12月20日晚8点前提交报告",
                        task("提交报告", LocalDate.of(2026, 12, 20), LocalTime.of(20, 0))),
                arguments("【周末安排】报名表提交：周五 17:30",
                        task("提交报名表", LocalDate.of(2026, 11, 13), LocalTime.of(17, 30))),
                arguments("交报告截止到明天",
                        task("交报告", LocalDate.of(2026, 11, 12))),
                arguments("提交报告（截止：明天）",
                        task("提交报告", LocalDate.of(2026, 11, 12))),
                arguments("下周一交报告",
                        task("交报告", LocalDate.of(2026, 11, 16))),
                arguments("12 月 22 日前上传附件",
                        task("上传附件", LocalDate.of(2026, 12, 22))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("quickEntries")
    void quickEntryCleansTheTitleAndExtractsOnlyAnIdentifiableDeadline(
            String entry, TaskDraft expected) {
        assertEquals(expected, parser().parseTask(entry));
    }

    static Stream<Arguments> quickErrors() {
        return Stream.of(
                arguments("交表 DDL: 2026-02-29", "截止时间无效"),
                arguments("明天上午17点交表", "截止时间无效"),
                arguments("下午5点前交表", "补充截止日期"),
                arguments("提交截止", "无法识别截止时间"),
                arguments("提交报告 明天下午5点后", "无法识别截止时间"),
                arguments("提交报告 明天下午5点左右", "无法识别截止时间"),
                arguments("提交报告 2026-12-18 17:30:45", "截止时间无效"),
                arguments("提交报告 2026-12-18 17:30 UTC", "截止时间无效"),
                arguments("提交报告 2026-12-18 17:30+08:00", "截止时间无效"),
                arguments("明天下午5点20提交报告", "截止时间无效"),
                arguments("交报告 DDL: 周五或下周一", "多个可能的截止时间"),
                arguments("请于12月20日至22日之间提交报告", "多个可能的截止时间"),
                arguments("请交实验报告，并填写问卷", "消息导入"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("quickErrors")
    void quickEntryReportsWhenItCannotChooseASingleDeadlineOrTask(
            String entry, String feedback) {
        ValidationException error = assertThrows(ValidationException.class,
                () -> parser().parseTask(entry));
        assertTrue(error.getMessage().contains(feedback),
                () -> "期望提示包含「" + feedback + "」，实际为：" + error.getMessage());
    }

    // ── 通知导入 ────────────────────────────────────────────────────────────

    @Test
    void noticeExtractsActionsAcrossLinesAndInOneSentence() {
        List<TaskDraft> tasks = drafts(
                "各位同学好，下面是本周安排。\n"
                        + "请提交报名表。\n"
                        + "截止时间为 2026 年 12 月 20 日下午 6 点。\n"
                        + "请在 12 月 22 日前上传附件；别忘了打印回执。\n"
                        + "不要在明天前提交其他附件。报名已结束。\n"
                        + "地点：教学楼101。谢谢配合！");

        assertEquals(List.of(
                task("提交报名表", LocalDate.of(2026, 12, 20), LocalTime.of(18, 0)),
                task("上传附件", LocalDate.of(2026, 12, 22)),
                task("打印回执")), tasks);
    }

    @Test
    void noticeAppliesExplicitlySharedDeadlineToDocumentsInScope() {
        List<TaskDraft> tasks = drafts(
                "通知：以下材料请在周五17:30前提交：\n"
                        + "1. 实验报告\n"
                        + "2. 原始数据\n"
                        + "表格下载链接见群文件。\n"
                        + "另外，请复习第五章。");

        assertEquals(List.of(
                task("提交实验报告", LocalDate.of(2026, 11, 13), LocalTime.of(17, 30)),
                task("提交原始数据", LocalDate.of(2026, 11, 13), LocalTime.of(17, 30)),
                task("复习第五章")), tasks);
    }

    @Test
    void noticeAppliesSharedDeadlineAfterAList() {
        assertEquals(List.of(
                task("提交报告", LocalDate.of(2026, 11, 13), LocalTime.of(18, 0)),
                task("填写问卷", LocalDate.of(2026, 11, 13), LocalTime.of(18, 0))),
                drafts("提交报告；填写问卷。以上事项统一截止时间：周五18:00。"));
    }

    @Test
    void noticeIgnoresABareChatTimestampButKeepsALabeledDeadline() {
        assertEquals(List.of(task("提交实验报告"), task("填写问卷")), drafts(
                "2026-11-11 10:28\n请提交实验报告。\n请填写问卷。\n"
                        + "2026-11-11 10:30\n截止时间：明天17:30。"));
        assertEquals(List.of(task("提交实验报告", LocalDate.of(2026, 11, 12), LocalTime.of(17, 30))),
                drafts("2026-11-11 10:28\n请提交实验报告。\n截止时间：明天17:30。"));
        assertEquals(List.of(task("提交实验报告", LocalDate.of(2026, 12, 18), LocalTime.of(17, 30))),
                drafts("2026-12-18 17:30，提交实验报告。"));
    }

    @Test
    void noticeFallsBackToAMeaningfulEventWithDateAndStartTime() {
        List<TaskDraft> tasks = drafts(
                "广州新华学院与中山大学联合主办的“艺心向党 乐润初心”交流音乐会"
                        + "将于12月25日（周五）19:30—21:00在珠海校区音乐厅举行。"
                        + "两校师生同台献艺，欢迎各位同学前往观看。");

        assertEquals(List.of(task(
                "“艺心向党 乐润初心”交流音乐会",
                LocalDate.of(2026, 12, 25),
                LocalTime.of(19, 30))), tasks);
    }

    @Test
    void noticeKeepsTheAssignmentSubjectAndDropsFragmentedInstructions() {
        List<TaskDraft> tasks = drafts(
                "@所有人各位同学们好，理论课的第六次作业（查找与排序）如上。"
                        + "同学们自行查看文件完成并提交\n\n"
                        + "作业提交链接为：https://send2me.cn/example-link");

        assertEquals(List.of(task("理论课的第六次作业（查找与排序）")), tasks);
    }

    @Test
    void structuredNoticeUsesWorkContentAndKeepsMetadataInDescription() {
        List<TaskDraft> tasks = drafts(
                "工作地点：教学大楼F309\n"
                        + "工作内容：清点并分发寒招物资\n"
                        + "志愿者人数：7人\n"
                        + "志愿者保障：志愿时\n"
                        + "报名方式：私信负责人郑淇雯，联系电话13422384201");

        assertEquals(1, tasks.size());
        TaskDraft draft = tasks.get(0);
        assertEquals("清点并分发寒招物资", draft.getTitle());
        assertNull(draft.getDueOn());
        assertNull(draft.getDueTime());
        assertTrue(draft.getDescription().contains("教学大楼F309"));
        assertTrue(draft.getDescription().contains("志愿者人数：7人"));
        assertTrue(draft.getDescription().contains("联系电话13422384201"));
    }

    @Test
    void explicitLabeledDeadlineUsesTheLeadingSubjectAsTheTaskTitle() {
        List<TaskDraft> tasks = drafts(
                "提醒：2027年度大创项目申报DDL为12月28日14:00，"
                        + "请大家及时登录系统完成填报。\n\n"
                        + "表格中有不少老师陆续更新了课题，鼓励大家积极揭榜。");

        assertEquals(List.of(task(
                "2027年度大创项目申报",
                LocalDate.of(2026, 12, 28),
                LocalTime.of(14, 0))), tasks);
    }

    @Test
    void separatePlatformDeadlineBindsToThePreviousActionAndIgnoresNoMakeupText() {
        List<TaskDraft> tasks = drafts(
                "@所有人《新时代明德大学英语综合教程2》为课后在线自主学习教材，"
                        + "需在课后完成教材教学平台iSmart上1-8单元的练习"
                        + "（https://www.ismartlearning.cn/）。"
                        + "平台截止时间为第16周周日（2026年12月27日）的23:59，不设补交。");

        assertEquals(1, tasks.size());
        TaskDraft draft = tasks.get(0);
        assertEquals("完成教材教学平台iSmart上1-8单元的练习", draft.getTitle());
        assertEquals(LocalDate.of(2026, 12, 27), draft.getDueOn());
        assertEquals(LocalTime.of(23, 59), draft.getDueTime());
        assertTrue(draft.getDescription().contains("相关链接：https://www.ismartlearning.cn/"));
        assertTrue(draft.getDescription().contains("不设补交"));
        assertFalse(draft.getTitle().contains("补交"));
    }

    @Test
    void recruitmentNoticeCreatesOneRegistrationDeadlineInsteadOfPromotionalHeadings() {
        String notice = """
                2027年寒假“科技返家乡”社会实践活动招募啦！
                这个寒假，想不想用自己的专业知识，为家乡做点有意义的事情？
                今年的“科技返家乡”社会实践活动全面升级，面向软件工程学院全体本科生开放。

                你将获得：
                - 发挥专业特长，解决真实问题；
                - 收获志愿服务时长和寒假实践证明。

                报名方式：
                报名截止时间：2027年1月1日 23:59
                报名链接：https://v.wjx.cn/vm/evyZFtf.aspx
                """;

        List<TaskDraft> tasks = drafts(notice);
        TaskDraft expected = task(
                "报名“科技返家乡”社会实践活动",
                LocalDate.of(2027, 1, 1),
                LocalTime.of(23, 59));
        expected.setDescription("报名链接：https://v.wjx.cn/vm/evyZFtf.aspx");

        assertEquals(List.of(expected), tasks);
    }

    @Test
    void structuredVolunteerNoticeUsesWorkContentInsteadOfContactPhoneAsTask() {
        String notice = """
                【中山大学珠海校区寒招物资分发志愿者招募】
                活动时间：12月27日（明天）下午14:00-17:30
                工作地点：教学大楼F309
                工作内容：清点并分发寒招物资
                志愿者人数：7人
                志愿者保障：志愿时
                报名方式：私信负责人郑淇蔓，联系电话13422384201
                """;

        List<TaskDraft> tasks = drafts(notice);
        assertEquals(1, tasks.size());
        TaskDraft draft = tasks.get(0);
        assertEquals("清点并分发寒招物资", draft.getTitle());
        assertEquals(LocalDate.of(2026, 12, 27), draft.getDueOn());
        assertEquals(LocalTime.of(14, 0), draft.getDueTime());
        assertTrue(draft.getDescription().contains("工作地点：教学大楼F309"));
        assertTrue(draft.getDescription().contains("志愿者人数：7人"));
        assertTrue(draft.getDescription().contains("报名方式：私信负责人郑淇蔓"));
        assertFalse(draft.getTitle().contains("联系电话"));
    }

    @Test
    void structuredFieldsWorkForAssignmentsAndMultipleActivityTasks() {
        List<TaskDraft> assignment = drafts("""
                任务内容：完成实验报告
                提交截止时间：2026年12月30日 17:00
                提交方式：上传到课程平台
                备注：附上源代码
                """);
        assertEquals(1, assignment.size());
        assertEquals("完成实验报告", assignment.get(0).getTitle());
        assertEquals(LocalDate.of(2026, 12, 30), assignment.get(0).getDueOn());
        assertEquals(LocalTime.of(17, 0), assignment.get(0).getDueTime());
        assertTrue(assignment.get(0).getDescription().contains("提交方式：上传到课程平台"));

        List<TaskDraft> activity = drafts("""
                活动内容：参加程序设计竞赛；上传报名表
                活动时间：2026-12-20 09:00-11:00
                活动地点：实验楼A201
                联系人：张老师
                """);
        assertEquals(List.of("参加程序设计竞赛", "上传报名表"),
                activity.stream().map(TaskDraft::getTitle).toList());
        assertTrue(activity.stream().allMatch(draft ->
                LocalDate.of(2026, 12, 20).equals(draft.getDueOn())
                        && LocalTime.of(9, 0).equals(draft.getDueTime())
                        && draft.getDescription().contains("活动地点：实验楼A201")));
    }

    @Test
    void promotionalEventNoticeCreatesOneRegistrationTaskInsteadOfBenefitSentences() {
        String notice = """
                🥟饺香传情，冬至团圆🥟
                这个冬天，我们一起包饺子！
                🔗活动报名入口：[https://v.wjx.cn/vm/OtiDHb3.aspx]

                你可以发挥创意，包出属于自己的特色饺子。
                完成合照还可以领取小零食奖励！

                ⏰活动时间：2026年12月27日（星期日）16:30-19:00
                📍活动地点：珠海校区槿园餐厅二楼
                👥参与对象：软件工程学院全体师生

                ✨「饺香传情」冬至包饺子活动，等待你的参与。
                👉点击链接，立即报名：[https://v.wjx.cn/vm/OtiDHb3.aspx]
                """;

        List<TaskDraft> tasks = drafts(notice);
        assertEquals(1, tasks.size());
        TaskDraft draft = tasks.get(0);
        assertEquals("报名「饺香传情」冬至包饺子活动", draft.getTitle());
        assertEquals(LocalDate.of(2026, 12, 27), draft.getDueOn());
        assertEquals(LocalTime.of(16, 30), draft.getDueTime());
        assertTrue(draft.getDescription().contains("活动地点：珠海校区槿园餐厅二楼"));
        assertTrue(draft.getDescription().contains("https://v.wjx.cn/vm/OtiDHb3.aspx"));
        assertFalse(draft.getTitle().contains("发挥创意"));
        assertFalse(draft.getTitle().contains("小零食"));
    }

    @Test
    void academicWeekAndRedundantWeekdayDoNotBreakExplicitDeadlines() {
        List<TaskDraft> tasks = drafts(
                "反馈截止时间：十六周 周五（12月25日）中午12:00。"
                        + "活动负责人核实错漏名单及积分数，"
                        + "在系统中补报错漏积分名单（缺谁报谁、缺多少报多少），"
                        + "重复上报视为虚假上报，作弊行为！\n"
                        + "截止时间：十六周 周五（12月25日）下午5:30。\n"
                        + "如课外积分有问题，请务必在截止时间前联系活动负责人或组织者核对。");

        assertEquals(List.of(
                task("反馈", LocalDate.of(2026, 12, 25), LocalTime.of(12, 0)),
                task("联系活动负责人或组织者核对",
                        LocalDate.of(2026, 12, 25), LocalTime.of(17, 30))), tasks);
    }

    @Test
    void noticeSplitsThreeJoinedActionsAndKeepsLeadingDeadline() {
        List<TaskDraft> tasks = drafts("请于明天下午五点前提交报告，并上传附件并填写表格。");
        assertEquals(List.of(
                task("提交报告", LocalDate.of(2026, 11, 12), LocalTime.of(17, 0)),
                task("上传附件", LocalDate.of(2026, 11, 12), LocalTime.of(17, 0)),
                task("填写表格", LocalDate.of(2026, 11, 12), LocalTime.of(17, 0))), tasks);
    }

    @Test
    void noticeDoesNotGuessAmbiguousDeadline() {
        List<TaskDraft> tasks = drafts(
                "提交实验报告。\n截止：明天或后天。\n周五或下周一提交登记表。提交链接：https://example.test");
        assertEquals(2, tasks.size());
        assertReviewDraft("提交实验报告（截止:明天或后天）", tasks.get(0));
        assertReviewDraft("周五或下周一提交登记表", tasks.get(1));
    }

    static Stream<Arguments> reviewEntries() {
        return Stream.of(
                arguments("提交报告 明天下午5点后"),
                arguments("2026-12-18 17:30:45前提交报告"),
                arguments("明天下午5点20提交报告"));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("reviewEntries")
    void noticeKeepsOriginalTextWhenDeadlineNeedsReview(String entry) {
        List<TaskDraft> tasks = drafts(entry);
        assertEquals(1, tasks.size());
        assertReviewDraft(entry, tasks.get(0));
    }

    @Test
    void parseDeadlineAcceptsCommonExpressionsAndUsesEndOfDayForDateOnly() {
        TaskDraft timed = parser().parseDeadline("明天下午5点");
        assertEquals("", timed.getTitle());
        assertEquals(LocalDate.of(2026, 11, 12), timed.getDueOn());
        assertEquals(LocalTime.of(17, 0), timed.getDueTime());

        TaskDraft dateOnly = parser().parseDeadline("2026-12-30");
        assertEquals(LocalDate.of(2026, 12, 30), dateOnly.getDueOn());
        assertNull(dateOnly.getDueTime());
        assertEquals(java.time.LocalDateTime.of(2026, 12, 30, 23, 59), dateOnly.getDueAt());

        assertEquals(LocalDate.of(2026, 11, 13), parser().parseDeadline("周五").getDueOn());
    }

    @Test
    void parseDeadlineRejectsMissingDateOrAmbiguity() {
        ValidationException noDate = assertThrows(ValidationException.class,
                () -> parser().parseDeadline("下午5点"));
        assertTrue(noDate.getMessage().contains("补充截止日期"));

        ValidationException ambiguous = assertThrows(ValidationException.class,
                () -> parser().parseDeadline("明天或后天"));
        assertTrue(ambiguous.getMessage().contains("多个可能的截止时间"));

        assertThrows(ValidationException.class, () -> parser().parseDeadline("   "));
    }

    @Test
    void relativeDateCrossesYearBoundary() {
        MessageParser provider = new MessageParser(LocalDate.of(2026, 12, 31));
        assertEquals(task("交表", LocalDate.of(2027, 1, 1), LocalTime.of(8, 0)),
                provider.parseTask("明天早上八点交表"));
    }

    @Test
    void noticeDateAloneCreatesADraftWithoutRequiringAnActionWord() {
        assertEquals(List.of(task("说明会举行", LocalDate.of(2026, 11, 13))),
                drafts("温馨提示：说明会周五举行。下周一 18:00。\n谢谢。"));
        assertEquals(List.of(task("系统更新", LocalDate.of(2026, 12, 25))),
                drafts("请留意：系统12月25日更新。"));
    }

    // ── 作业公告 ────────────────────────────────────────────────────────────

    static Stream<Arguments> assignmentNotices() {
        return Stream.of(
                arguments("同学们，第三次理论课作业已在钉钉群发布，截止时间是12月8号凌晨0点整",
                        task("第三次理论课作业", LocalDate.of(2026, 12, 8), LocalTime.of(0, 0))),
                arguments("同学们好！\n第三次理论课作业已经发布到课程群。\n12月8号零点整截止。",
                        task("第三次理论课作业", LocalDate.of(2026, 12, 8), LocalTime.of(0, 0))),
                arguments("各位同学好：第三次理论课作业已发布，DDL：12月8日凌晨12点整。",
                        task("第三次理论课作业", LocalDate.of(2026, 12, 8), LocalTime.of(0, 0))),
                arguments("实验报告已在班级群发布，截止时间为12月8日晚上8点整",
                        task("实验报告", LocalDate.of(2026, 12, 8), LocalTime.of(20, 0))),
                arguments("第三次理论课作业已布置。\n12月8号0点整。\n详见课程群公告。",
                        task("第三次理论课作业", LocalDate.of(2026, 12, 8), LocalTime.of(0, 0))),
                arguments("第三次理论课作业已发布", task("第三次理论课作业")),
                arguments("明天8点整理资料",
                        task("整理资料", LocalDate.of(2026, 11, 12), LocalTime.of(8, 0))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("assignmentNotices")
    void bothParsersRecognizeAssignmentNoticesAndExactHours(
            String entry, TaskDraft expected) {
        MessageParser provider = parser();
        assertEquals(List.of(expected), provider.parseMessage(entry));
        assertEquals(expected, provider.parseTask(entry));
    }

    @Test
    void publishedAssignmentKeepsAnAmbiguousDeadlineForReview() {
        String entry = "第三次理论课作业已发布，截止时间是12月8号0点整或12月9号0点整";
        ValidationException error = assertThrows(ValidationException.class,
                () -> parser().parseTask(entry));
        assertTrue(error.getMessage().contains("多个可能的截止时间"));
        List<TaskDraft> tasks = drafts(entry);
        assertEquals(1, tasks.size());
        assertReviewDraft("第三次理论课作业（截止时间是12月8号0点整或12月9号0点整）",
                tasks.get(0));
    }

    @Test
    void generalPublicationMetadataDoesNotCreateDrafts() {
        assertEquals(List.of(), drafts(
                "同学们，第三次理论课作业的答案已在钉钉群发布，成绩也已经发布。课程通知已在群里发布。"));
    }

    @Test
    void multiplePublishedAssignmentsRequireTheNotificationImport() {
        String entry = "理论课作业已发布，截止时间是12月8日。习题已布置，截止时间是12月9日。";
        assertEquals(List.of(
                task("理论课作业", LocalDate.of(2026, 12, 8)),
                task("习题", LocalDate.of(2026, 12, 9))), drafts(entry));
        ValidationException error = assertThrows(ValidationException.class,
                () -> parser().parseTask(entry));
        assertTrue(error.getMessage().contains("消息导入"));
    }

    // ── 日程类表达 ──────────────────────────────────────────────────────────

    static Stream<Arguments> scheduledEvents() {
        LocalDate nov14 = LocalDate.of(2026, 11, 14);
        return Stream.of(
                arguments("明天8点 我有pre",
                        task("pre", nov14, LocalTime.of(8, 0))),
                arguments("明天8点，我有pre",
                        task("pre", nov14, LocalTime.of(8, 0))),
                arguments("我有pre，明天8点",
                        task("pre", nov14, LocalTime.of(8, 0))),
                arguments("明天8点\n我有pre",
                        task("pre", nov14, LocalTime.of(8, 0))),
                arguments("我明天8点有pre",
                        task("pre", nov14, LocalTime.of(8, 0))),
                arguments("明天下午8点我们有课程汇报",
                        task("课程汇报", nov14, LocalTime.of(20, 0))),
                arguments("明天８：３０有组会",
                        task("组会", nov14, LocalTime.of(8, 30))),
                arguments("2021年11月14日8：00我有pre",
                        task("pre", LocalDate.of(2021, 11, 14), LocalTime.of(8, 0))),
                arguments("下下周五九点 毛概pre",
                        task("毛概pre", LocalDate.of(2026, 11, 27), LocalTime.of(9, 0))),
                arguments("下下个星期五上午九点半，我有毛概pre",
                        task("毛概pre", LocalDate.of(2026, 11, 27), LocalTime.of(9, 30))),
                arguments("下下周五九点前提交报告",
                        task("提交报告", LocalDate.of(2026, 11, 27), LocalTime.of(9, 0))),
                arguments("下周五九点 毛概pre",
                        task("毛概pre", LocalDate.of(2026, 11, 20), LocalTime.of(9, 0))));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource("scheduledEvents")
    void bothParsersNormalizeScheduledEvents(String entry, TaskDraft expected) {
        MessageParser provider = new MessageParser(LocalDate.of(2026, 11, 13));
        assertEquals(List.of(expected), provider.parseMessage(entry));
        assertEquals(expected, provider.parseTask(entry));
    }

    @Test
    void noticeDoesNotApplyTheEventTimeToTheNextTask() {
        assertEquals(List.of(
                task("pre", LocalDate.of(2026, 11, 12), LocalTime.of(8, 0)),
                task("提交报告")),
                drafts("明天8点，我有pre。请提交报告。"));
        assertEquals(List.of(), drafts("明天8点我没有pre。明天9点有通知。"));
        assertEquals(List.of(task("提交报告")), drafts("明天8点，我没有pre。请提交报告。"));
        assertEquals(task("整理明天组会"), parser().parseTask("整理明天组会"));
        assertEquals(task("整理下下周五的会议纪要"),
                parser().parseTask("整理下下周五的会议纪要"));
    }

    @Test
    void twoScheduledEventsRequireTheNotificationImport() {
        String entry = "明天8点我有pre，后天10点我有答辩";
        ValidationException error = assertThrows(ValidationException.class,
                () -> parser().parseTask(entry));
        assertTrue(error.getMessage().contains("消息导入"));
        assertEquals(List.of(
                task("pre", LocalDate.of(2026, 11, 12), LocalTime.of(8, 0)),
                task("答辩", LocalDate.of(2026, 11, 13), LocalTime.of(10, 0))), drafts(entry));
    }

    @ParameterizedTest
    @MethodSource("alternativeEventTimes")
    void alternativeEventTimesRequireConfirmation(String entry) {
        ValidationException error = assertThrows(ValidationException.class,
                () -> parser().parseTask(entry));
        assertTrue(error.getMessage().contains("多个可能的截止时间"));
        List<TaskDraft> tasks = drafts(entry);
        assertEquals(1, tasks.size());
        assertReviewDraft(entry, tasks.get(0));
    }

    static Stream<String> alternativeEventTimes() {
        return Stream.of("明天8点或9点我有pre", "我明天8点到9点有pre");
    }

    @ParameterizedTest
    @MethodSource("incompleteEventTimes")
    void incompleteEventTimeIsNotSilentlyShortened(String entry) {
        ValidationException error = assertThrows(ValidationException.class,
                () -> parser().parseTask(entry));
        assertTrue(error.getMessage().contains("截止时间无效"));
        List<TaskDraft> tasks = drafts(entry);
        assertEquals(1, tasks.size());
        assertReviewDraft(entry, tasks.get(0));
    }

    static Stream<String> incompleteEventTimes() {
        return Stream.of("明天8点30我有pre", "我明天8点30有pre");
    }
}

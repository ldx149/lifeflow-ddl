package com.lifeflow.parser;

import com.lifeflow.common.ValidationException;

import java.time.LocalDate;
import java.time.LocalTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * 本地任务草稿解析器。
 *
 * <p>负责从一段中文口语或通知文本中识别任务标题与本地截止时间，全程在本机完成，
 * 不访问网络、不调用模型。支持：</p>
 * <ul>
 *   <li>快速添加：一句话解析出一条任务；</li>
 *   <li>消息导入：整段通知拆分为多条待确认草稿，支持共享截止时间、列表、分段；</li>
 *   <li>常见日期表达：ISO 日期、中文年月日、今天/明天/后天、周/星期/礼拜；</li>
 *   <li>常见时刻：HH:mm、X点半、X点Y分、上午/下午/晚上等时段；</li>
 *   <li>歧义校验：多个截止时间、无效时间、缺少日期等给出明确中文提示。</li>
 * </ul>
 *
 * <p>解析规则以独立正则常量和短语处理方法组织，便于维护和扩展。</p>
 */
public final class MessageParser {

    // ── 消息提示────────────────────────────────────
    private static final String INVALID = "截止时间无效，请检查日期和时刻。";
    private static final String AMBIGUOUS = "有多个可能的截止时间，请只保留一个。";
    private static final String NO_DATE = "请补充截止日期，例如「明天下午5点」。";
    private static final String UNCLEAR = "无法识别截止时间，请写明日期，例如「明天」或「2026-12-18 17:30」。";

    // ── 正则标志：显式启用 Unicode 字符类，保证中文文本的匹配语义一致 ─────
    private static final int FLAGS = Pattern.UNICODE_CHARACTER_CLASS;
    private static final int CI = FLAGS | Pattern.CASE_INSENSITIVE;
    private static final int MULTILINE = FLAGS | Pattern.MULTILINE;

    // ── 基础片段 ───────────────────────────────────────────────────────────
    private static final String NUMBER = "(?:[0-9]{1,2}|[〇零一二两三四五六七八九十]{1,3})";
    private static final String ON_THE_HOUR =
            "整(?=$|[^\\w]|之前|以前|前|之后|以后|后|左右|截止|到期|或|还是|到|至|与)";
    private static final String CLOCK =
            "(?:(?<period>凌晨|早上|上午|中午|下午|傍晚|晚上|晚间|夜里|早|晚)\\s*)?"
                    + "(?<hour>" + NUMBER + ")\\s*(?::(?<minute>[0-9]{1,2})(?![0-9])"
                    + "|[点时](?:\\s*(?:(?<half>半)|(?<chineseMinute>" + NUMBER + ")\\s*分|"
                    + ON_THE_HOUR + "))?)";
    private static final String DATE =
            "(?<![0-9])(?:"
                    + "(?<iso>[0-9]{4}[-/.][0-9]{1,2}[-/.][0-9]{1,2})(?![0-9])"
                    + "|(?:(?<year>[0-9]{4})\\s*年\\s*)?(?<month>" + NUMBER + ")\\s*月\\s*"
                    + "(?<day>" + NUMBER + ")(?:\\s*[日号]|(?![0-9]))"
                    + "|(?<relative>今天|今日|今早|今晚|明天|明日|明早|明晚|大后天|后天)"
                    + "|(?<!下)(?<!下个)(?:(?<week>下下|下|本|这)个?)?"
                    + "(?:周|星期|礼拜)(?<weekday>[一二三四五六日天])"
                    + ")";

    private static final Pattern DEADLINE = Pattern.compile(
            DATE + "(?:[ \\t]*(?:T(?=[0-9]))?" + CLOCK + ")?", FLAGS);
    private static final Pattern CHAT_TIMESTAMP = Pattern.compile(
            "^[ \\t]*[0-9]{4}[-/.][0-9]{1,2}[-/.][0-9]{1,2}[ T][0-9]{1,2}:[0-9]{2}"
                    + "(?::[0-9]{2})?[ \\t]*\\r?$", MULTILINE);
    private static final Pattern CLOCK_ONLY = Pattern.compile(CLOCK, FLAGS);

    // ── 截止时间标签（截止 / DDL / deadline / due 等）───────────────────────
    private static final String ENGLISH_TAG =
            "(?<![A-Za-z0-9_])(?:DDL|deadline|due(?:\\s+on)?)(?![A-Za-z0-9_])";
    private static final String TAG = "(?:" + ENGLISH_TAG + "|截止(?:日期|时间)?|最晚|最迟|截至)";
    private static final Pattern TAG_END = Pattern.compile(
            TAG + "\\s*(?:为|是|到|至|定在)?\\s*[:：]?\\s*$", CI);
    private static final Pattern EXPLICIT_TAG = Pattern.compile(
            ENGLISH_TAG + "|" + TAG + "\\s*(?:[:：]|(?:为|是|到|至|定在)\\s*|待定|\\d)", CI);
    private static final Pattern TAG_START = Pattern.compile("^(?:" + TAG + ")", CI);
    private static final Pattern AT_END = Pattern.compile("(?:请\\s*)?[在于]\\s*$");
    private static final Pattern BEFORE_START = Pattern.compile("^\\s*(?:之前|以前|前)(?![的些])");
    private static final Pattern AFTER_START = Pattern.compile("^\\s*(?:之后|以后|左右|后)(?![的些])");
    private static final Pattern FOLLOWING_TAG = Pattern.compile(
            "^\\s*(?:截止|到期)\\s*(?:[:：]\\s*|(?=$|[，,。！？；;!?）)]))");
    private static final String RANGE = "(?:或(?:者)?|还是|与|到|至|[-~～–])";
    private static final Pattern RANGE_BETWEEN = Pattern.compile(
            "^\\s*(?:[,，]\\s*)?" + RANGE + "\\s*$");
    private static final Pattern RANGE_AT_END = Pattern.compile(RANGE + "\\s*$");
    private static final Pattern CLOCK_RANGE_SEPARATOR = Pattern.compile(
            "^\\s*(?:[,，]\\s*)?" + RANGE + "\\s*");
    private static final Pattern SHORT_RANGE = Pattern.compile(
            "^\\s*" + RANGE + "\\s*" + NUMBER + "\\s*[日号]");
    private static final Pattern UNSUPPORTED_CLOCK_SUFFIX = Pattern.compile(
            "^(?::[0-9]+(?:\\.[0-9]+)?|[秒刻]|[+\\-][0-9]{1,4}(?::[0-9]{1,2})?"
                    + "(?![0-9:/.-])|[ \\t]*(?:Z|UTC|GMT)\\b)", CI);
    private static final Pattern BARE_MINUTE = Pattern.compile("^" + NUMBER + "(?:[秒刻])?");
    private static final Pattern UNCLEAR_DAY = Pattern.compile(
            "(?:本月底|月底|月末|年底|下月初|下个月|这几天|近日|下周)\\s*(?:之前|前)");
    private static final Pattern DEADLINE_WITHOUT_DATE = Pattern.compile(
            "^(?:(?:提交|报名|交表|缴费)\\s*)?(?:截止|最晚|最迟|截至)(?:日期|时间)?$");
    private static final Pattern UNCERTAIN_PREFIX = Pattern.compile(
            "^(?:(?:之前|以前|前|之后|以后|左右|后|" + RANGE + ")\\s*)+");

    // ── 通知文本结构 ───────────────────────────────────────────────────────
    private static final String NUMBERED_BULLET = "\\(?[0-9一二三四五六七八九十]+(?:[)、）]|\\.(?![0-9]))";
    private static final Pattern BULLET = Pattern.compile(
            "^\\s*(?:[-*•·]\\s*|" + NUMBERED_BULLET + "\\s*)");
    private static final String JOINED_ACTION = "(?:提交|交|填写|完成|缴费|上传|报名|发|打印|准备|于|在|请)";
    private static final String JOINER = "(?:并且|以及|同时|并(?=\\s*" + JOINED_ACTION + "))";
    private static final Pattern PARTS = Pattern.compile(
            "\\r?\\n|[。！？；;!?]|\\.(?=\\s|$)(?<![0-9]\\.)"
                    + "|(?:[，]|(?<![0-9]),|,(?![0-9]))(?!\\s*(?:或(?:者)?|还是|" + JOINER + "))"
                    + "|\\s+(?=" + NUMBERED_BULLET + ")", FLAGS);
    private static final Pattern NOTICE_PREFIX = Pattern.compile(
            "^\\s*(?:通知(?:如下)?|公告|温馨提示|提醒(?:如下)?|"
                    + "请留意|请注意)\\s*[:：]\\s*");
    private static final Pattern BRACKETED_HEADING = Pattern.compile(
            "^\\s*【[^】\\r\\n]{1,40}】\\s*(?=\\S)");
    private static final Pattern SALUTATION = Pattern.compile(
            "^(?:同学们|各位同学|大家)(?:好)?(?:[\\s，,、:：！!。]+|$)");
    private static final Pattern CLEAN_PREFIX = Pattern.compile(
            "^(?:(?:各位(?:同学|组员|成员)?|大家|全体(?:同学|成员)|"
                    + "请(?:大家|各位(?:同学|组员|成员)?|同学们|全体(?:同学|成员)?)?|"
                    + "务必|记得|别忘了|需要|还需|须|麻烦(?:大家)?|然后|另外|另请|接着|同时|并且|并|以及)\\s*)+");
    private static final Pattern NEGATIVE = Pattern.compile(
            "^(?:不要|无需|不用|禁止|不得|勿|免于|不必|暂停)");
    private static final Pattern DISPOSAL_ACTION = Pattern.compile(
            "^(?:把|将)(.+?)(提交|上交|补交|发(?:送)?|上传|打印|交|填写|填|带上|完成|带|修改|更新)(.*)$");
    private static final Pattern ACTOR_ACTION = Pattern.compile(
            "^(?:家长|负责人|老师|组长|班委)(?:签字|签名|确认|审核|提交|填写)");
    private static final Pattern PUBLISHED_ASSIGNMENT = Pattern.compile(
            "([^，,。！？!?；;\\n]*?(?:作业|习题|练习题?|实验报告|课程报告))"
                    + "\\s*(?:现已|已经|已)\\s*(?:在[^，,。！？!?；;\\n]+?)?(?:发布|布置)"
                    + "(?:了)?(?:\\s*(?:到|至|在)[^，,。！？!?；;\\n]+)?");
    private static final Pattern ACTION = Pattern.compile(
            "^(?:提交|上交|交付|交给|交|补交|递交|填报|填写|填|报名(?!表|费|材料|资格|信息)|登记|注册|预约|"
                    + "完成|做|写|撰写|整理|制作|修改|确认|复核|审核|校对|核对|复习|阅读|"
                    + "准备|上传|下载|发送|转发|发给|发|回复|答复|反馈|打印|复印|扫描|签字|"
                    + "签名|签到|签收|领取|收集|取|参加|出席|开会|开组会|集合|到场|联系|"
                    + "通知|报送|缴纳|缴费|支付|付款|购买|买|预订|带上|带|携带|检查|更新|"
                    + "返还|归还|归档|办理|处理|安装|测试|部署|备份|复测|"
                    + "(?:submit|upload|send|complete|finish|pay|buy|bring|call|register|review|print)\\b)",
            CI);
    private static final String EVENT_SUBJECT = "(?:我(?:们)?|大家|你(?:们)?)";
    private static final Pattern EVENT_PREFIX = Pattern.compile(
            "^(?:" + EVENT_SUBJECT + "\\s*)?有\\s*");
    private static final Pattern EVENT_NAME = Pattern.compile(
            "(?:[\\u4e00-\\u9fff]{0,24}\\s*)?"
                    + "(?:pre|presentation|汇报|答辩|考试|测验|面试|组会|班会|会议|讲座|上课)", CI);
    private static final Pattern EVENT_CANCELLED = Pattern.compile(
            "取消|延期|推迟|改期|停课|不参加|不开|没有|不用|无需");
    private static final Pattern METADATA = Pattern.compile(
            "^(?:通知(?:如下|正文|[:：])|公告|温馨提示|提醒事项|联系方式|"
                    + "(?:报名|提交|下载|缴费|通知|注册|参加|上传|发放|反馈|付款|签到|领取)"
                    + "(?:链接|方式|说明|入口|要求|流程|须知|通知|时间|地址|对象|地点|已结束|已截止|已完成)|"
                    + "时间[:：]|地点[:：]|链接[:：]|https?://)");
    private static final Pattern END_ACTION = Pattern.compile(
            "^(.{2,30}?)(补交|提交|上交|上传|报送|回复|填写|完成)$");
    private static final Pattern SHARED_BEFORE = Pattern.compile("以下|下列|如下");
    private static final Pattern SHARED_AFTER = Pattern.compile(
            "以上|上述|统一|一律|均(?:需|在|于|为)|全部|都(?:要|在|需)");
    private static final Pattern SECTION_TITLE = Pattern.compile(
            "^(?:完成|办理|处理|提交|上传|准备|携带|填写|上交|安排)?"
                    + "(?:(?:以下|下列|上述|以上)(?:[一二两三四五六七八九十0-9]+(?:项|件|条)?)?"
                    + "(?:事项|事|任务|材料|资料|文件|内容|工作|要求)?(?:如下|统一|全部|一律)?"
                    + "|如下|统一|全部|一律)$");
    private static final Pattern SECTION_VERB = Pattern.compile(
            "^(提交|上传|准备|携带|填写|上交)(?:以下|下列)");
    private static final Pattern NEW_SECTION = Pattern.compile(
            "^\\s*(?:另外|另请|另有|其他事项|补充通知)");
    private static final Pattern CONJUNCTION = Pattern.compile(
            "(?:[，,]\\s*)?" + JOINER + "\\s*");
    private static final Pattern EMPTY_PARENS = Pattern.compile("(?<=[(（])\\s*(?=[)）])");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");
    private static final Pattern RELATIVE_DEADLINE_PREFIX = Pattern.compile(
            "^\\s*(?:在|于)?\\s*(?:该|这个)?(?:截止时间|截止日期|DDL)"
                    + "\\s*(?:之前|以前|前)\\s*",
            CI);
    private static final Pattern FALLBACK_EVENT_TIME = Pattern.compile(
            DATE + "\\s*(?:[（(](?:周|星期|礼拜)[一二三四五六日天][）)])?\\s*" + CLOCK,
            FLAGS);
    private static final Pattern FALLBACK_ASSIGNMENT_SUBJECT = Pattern.compile(
            "(?<subject>(?:[\\u4e00-\\u9fffA-Za-z0-9]{1,16}课的?)?"
                    + "(?:第(?:" + NUMBER + ")次\\s*)?"
                    + "(?:作业|实验报告|课程报告|课程设计|实验任务|习题)"
                    + "(?:\\s*[（(][^）)]{1,50}[）)])?)",
            FLAGS);
    private static final String EVENT_KEYWORD =
            "(?:音乐会|演出|活动|讲座|比赛|会议|大会|晚会|典礼|展览|培训|"
                    + "答辩|汇报|宣讲会|说明会)";
    private static final Pattern QUOTED_EVENT_SUBJECT = Pattern.compile(
            "[“\"]([^”\"]{1,50})[”\"]\\s*((?:交流|主题|系列)?"
                    + EVENT_KEYWORD + ")", FLAGS);
    private static final Pattern EVENT_SUBJECT_NOTICE = Pattern.compile(
            "([^，,。！？!?；;\\r\\n]{1,70}?" + EVENT_KEYWORD + ")", FLAGS);
    private static final Pattern FALLBACK_CHAT_PREFIX = Pattern.compile(
            "^\\s*(?:@(?:所有人|全体成员|全体同学)(?=[\\s，,：:]|[\\u4e00-\\u9fff])"
                    + "|@[^\\s，,。！？!?；;]{1,20}\\s+)?"
                    + "(?:(?:各位)?(?:同学们|同学|大家)(?:好)?"
                    + "[\\s，,、:：！!。]*)?", FLAGS);
    private static final Pattern ASSIGNMENT_ENDING = Pattern.compile(
            "(?:如上|如下|见群|见附件|请查看|自行查看).*$", FLAGS);
    private static final Pattern ASSIGNMENT_REQUIREMENT = Pattern.compile(
            "(?:如上|如下|完成|提交|上传|填写|上交|查看文件|自行查看|"
                    + "截止|链接为|要求)", FLAGS);
    private static final Pattern FALLBACK_REMINDER_PREFIX = Pattern.compile(
            "^(?:提醒|提示|注意事项?|请大家注意)\\s*[:：]?\\s*", FLAGS);
    private static final Pattern FALLBACK_EXPLICIT_DEADLINE = Pattern.compile(
            "(?<prefix>[^\\r\\n。！？!?；;]{1,100}?)\\s*"
                    + "(?<tag>" + TAG + ")\\s*"
                    + "(?:(?:为|是|到|至|定在|[:：])\\s*)?"
                    + DEADLINE.pattern(),
            CI);
    private static final Pattern REGISTRATION_ACTIVITY = Pattern.compile(
            "[“\"](?<name>[^”\"\\r\\n]{2,40})[”\"]\\s*"
                    + "(?<type>(?:社会实践|志愿服务|主题|系列)?(?:活动|项目|计划|比赛))",
            FLAGS);
    private static final Pattern REGISTRATION_DEADLINE = Pattern.compile(
            "(?:报名|申报|参与)\\s*截止(?:日期|时间)?\\s*"
                    + "(?:为|是|到|至|[:：])?\\s*"
                    + "(?<registrationDeadline>" + DEADLINE.pattern() + ")",
            FLAGS);
    private static final Pattern WEB_LINK = Pattern.compile(
            "https?://[^\\s<>\"，,。；;）)\\]】]+", CI);
    private static final String TASK_FIELD_LABEL =
            "(?:工作内容|服务内容|志愿工作内容|活动内容|任务内容|作业内容|"
                    + "实验内容|实践内容|待办事项|办理事项|提交内容|需要完成|"
                    + "工作事项|主要任务|服务事项)";
    private static final Pattern TASK_FIELD = Pattern.compile(
            "^(?:" + TASK_FIELD_LABEL + ")$", FLAGS);
    private static final Pattern DEADLINE_FIELD = Pattern.compile(
            "^(?:(?:报名|申报|提交|上传|作业|任务|活动|最终)?"
                    + "截止(?:日期|时间)?|DDL|deadline)$",
            CI);
    private static final Pattern EVENT_TIME_FIELD = Pattern.compile(
            "^(?:活动时间|工作时间|服务时间|活动日期|工作日期|服务日期|"
                    + "举行时间|开始时间|会议时间|考试时间|答辩时间|比赛时间|集合时间)$",
            FLAGS);
    private static final Pattern STRUCTURED_FIELD_LINE = Pattern.compile(
            "(?m)^\\s*([^:\\r\\n]{2,18})\\s*[:：]\\s*([^\\r\\n]+?)\\s*$",
            FLAGS);
    private static final Pattern RELATIVE_DATE_NOTE = Pattern.compile(
            "[（(](?:今天|今日|明天|明日|后天|大后天|"
                    + "(?:本|这|下)?(?:周|星期|礼拜)[一二三四五六日天])[）)]",
            FLAGS);
    private static final Pattern TIME_RANGE = Pattern.compile(
            "([0-9]{1,2}:[0-9]{2})\\s*[-~～–至到]\\s*[0-9]{1,2}:[0-9]{2}",
            FLAGS);
    private static final Pattern QUOTED_EVENT_TITLE = Pattern.compile(
            "[「『“\"](?<name>[^」』”\"\\r\\n]{2,40})[」』”\"]\\s*"
                    + "(?<detail>[^\\r\\n，,。！!？?]{1,35}?"
                    + "(?:活动|比赛|讲座|会议|培训|演出|实践|项目|晚会|典礼|展览))",
            FLAGS);
    private static final Pattern EVENT_SIGNUP = Pattern.compile(
            "报名入口|立即报名|报名链接|扫码报名|报名方式|参与报名|活动报名",
            FLAGS);
    private static final Pattern EVENT_NAME_FIELD = Pattern.compile(
            "^(?:活动名称|活动主题|讲座主题|比赛名称|项目名称)$", FLAGS);
    private static final Pattern SENTENCE_BREAK = Pattern.compile(
            "\\r?\\n|(?<=[。！？!?])", FLAGS);
    private static final Pattern DEADLINE_MARKER = Pattern.compile(TAG, CI);
    private static final Pattern REFERENTIAL_DEADLINE = Pattern.compile(
            "(?:平台|系统|网站|课程|作业|任务|实验|活动)"
                    + "(?:上|内|中)?(?:统一|最终)?\\s*截止",
            FLAGS);
    private static final Pattern ACTION_IN_SENTENCE = Pattern.compile(
            "(?:提交|上交|交付|补交|递交|填报|填写|报名|登记|注册|预约|"
                    + "完成|做|写|撰写|整理|制作|修改|复习|阅读|准备|上传|"
                    + "下载|发送|转发|打印|扫描|签字|领取|参加|联系|缴纳|缴费|"
                    + "购买|预订|携带|检查|更新|办理|处理|安装|测试|部署|备份)",
            FLAGS);
    private static final Pattern ACADEMIC_WEEK_SUFFIX = Pattern.compile(
            "(?:第)?(?:" + NUMBER + ")周\\s*(?=(?:周|星期|礼拜)[一二三四五六日天])",
            FLAGS);
    private static final Pattern WEEKDAY_WITH_PAREN_DATE = Pattern.compile(
            "(?:周|星期|礼拜)[一二三四五六日天]\\s*[（(]\\s*"
                    + "(" + DATE + ")"
                    + "\\s*[）)]",
            FLAGS);

    private static final String DIGITS = "〇一二三四五六七八九";
    private static final Map<String, Integer> RELATIVE_DAYS = Map.ofEntries(
            Map.entry("今天", 0),
            Map.entry("今日", 0),
            Map.entry("今早", 0),
            Map.entry("今晚", 0),
            Map.entry("明天", 1),
            Map.entry("明日", 1),
            Map.entry("明早", 1),
            Map.entry("明晚", 1),
            Map.entry("后天", 2),
            Map.entry("大后天", 3));
    private static final String TRIM = " \t\n，,。.!！?？:：;；、-—";
    private static final Set<String> EARLY_PERIODS = Set.of("凌晨", "早上", "早", "上午");
    private static final Set<String> PM_PERIODS = Set.of("下午", "傍晚", "晚上", "晚间", "晚", "夜里");

    private final LocalDate today;

    public MessageParser() {
        this(null);
    }

    /** @param today 仅用于测试，可固定“今天”；为 null 时使用系统日期 */
    public MessageParser(LocalDate today) {
        this.today = today;
    }

    // ── 对外入口 ───────────────────────────────────────────────────────────

    /**
     * 解析一条单任务输入。
     *
     * @throws ValidationException 无法确定唯一截止时间、存在非任务语句、标题为空等
     */
    public TaskDraft parseTask(String text) {
        if (text == null || text.isBlank()) {
            throw new ValidationException("任务标题不能为空");
        }
        LocalDate day = resolveToday();
        String normalized = normalizeAcademicCalendarText(normalizeWidth(text).strip());
        String notice = CHAT_TIMESTAMP.matcher(normalized).replaceAll("");
        List<Part> parts = noticeParts(notice, day);
        List<Phrase> candidates = new ArrayList<>();
        for (Part part : parts) {
            if (isNoticeTask(part.phrase(), false)) {
                candidates.add(part.phrase());
            }
        }
        if (candidates.size() > 1) {
            throw new ValidationException("一次只能解析一项任务，多项任务请使用消息导入。");
        }
        if (!candidates.isEmpty()
                && PUBLISHED_ASSIGNMENT.matcher(candidates.get(0).title()).matches()) {
            List<Phrase> drafts = resolveNoticeParts(parts);
            if (drafts.size() == 1) {
                Phrase draft = drafts.get(0);
                String issue = !draft.issue().isEmpty()
                        ? draft.issue()
                        : phrase(notice, day, true).issue();
                if (!issue.isEmpty()) {
                    throw new ValidationException(issue);
                }
                return draft.draft();
            }
        }
        Phrase phrase = phrase(normalized, day, true);
        if (!phrase.issue().isEmpty()) {
            throw new ValidationException(phrase.issue());
        }
        if (phrase.title().isEmpty()) {
            throw new ValidationException("任务标题不能为空");
        }
        return phrase.draft();
    }

    /**
     * 解析单独的截止时间表达，例如“明天下午5点”“2026-12-30 17:00”“周五”。
     *
     * <p>只做日期/时刻解析，不要求输入中包含任务标题；无法识别或存在歧义时抛出
     * {@link ValidationException}。返回草稿的标题为空，日期和时刻见
     * {@link TaskDraft#getDueOn()}、{@link TaskDraft#getDueTime()}。</p>
     */
    public TaskDraft parseDeadline(String expression) {
        if (expression == null || expression.isBlank()) {
            throw new ValidationException("请填写截止时间");
        }
        Phrase phrase = phrase(
                normalizeAcademicCalendarText(normalizeWidth(expression).strip()),
                resolveToday(),
                true);
        if (!phrase.issue().isEmpty()) {
            throw new ValidationException(phrase.issue());
        }
        if (phrase.dueOn() == null) {
            throw new ValidationException("无法识别截止时间，请写明日期，例如「明天」或「2026-12-18 17:30」。");
        }
        return new TaskDraft("", phrase.dueOn(), phrase.dueTime());
    }

    /**
     * 从整段通知中提取待确认的任务草稿。
     */
    public List<TaskDraft> parseMessage(String message) {
        if (message == null || message.isBlank()) {
            return List.of();
        }
        LocalDate day = resolveToday();
        // 单独一行的时间戳可能只是聊天消息的时间元数据，先去掉。
        String text = normalizeAcademicCalendarText(
                CHAT_TIMESTAMP.matcher(normalizeWidth(message)).replaceAll(""));
        List<TaskDraft> registration = registrationNoticeDraft(text, day);
        if (!registration.isEmpty()) {
            return registration;
        }
        List<TaskDraft> structured = structuredNoticeDraft(text, day);
        if (!structured.isEmpty()) {
            return structured;
        }
        List<TaskDraft> event = eventAnnouncementDraft(text, day);
        if (!event.isEmpty()) {
            return event;
        }
        List<TaskDraft> deadlineReference = explicitDeadlineReferenceDraft(text, day);
        if (!deadlineReference.isEmpty()) {
            return deadlineReference;
        }
        List<Phrase> drafts = resolveNoticeParts(noticeParts(text, day));
        List<TaskDraft> tasks = new ArrayList<>(drafts.size());
        for (Phrase draft : drafts) {
            TaskDraft task = draft.draft();
            if (!isLowQualityDraft(task)) {
                tasks.add(task);
            }
        }
        if (tasks.isEmpty()) {
            TaskDraft fallback = fallbackNoticeDraft(text, day);
            if (fallback != null) {
                return List.of(fallback);
            }
        }
        return tasks;
    }

    private static List<TaskDraft> registrationNoticeDraft(String text, LocalDate today) {
        Matcher deadlineMatcher = REGISTRATION_DEADLINE.matcher(text);
        if (!deadlineMatcher.find()) {
            return List.of();
        }
        Matcher activityMatcher = REGISTRATION_ACTIVITY.matcher(text);
        if (!activityMatcher.find()) {
            return List.of();
        }
        Phrase deadline = phrase(
                deadlineMatcher.group("registrationDeadline"), today, true, true);
        if (deadline.dueOn() == null || !deadline.issue().isEmpty()) {
            return List.of();
        }

        String name = stripChars(activityMatcher.group("name"), TRIM + "“”\"").strip();
        String type = activityMatcher.group("type").strip();
        if (name.isEmpty() || type.isEmpty()) {
            return List.of();
        }

        String title = "报名“" + name + "”" + type;
        String description = "";
        Matcher linkMatcher = WEB_LINK.matcher(text);
        if (linkMatcher.find()) {
            description = "报名链接：" + linkMatcher.group();
        }
        TaskDraft draft = new TaskDraft(title, deadline.dueOn(), deadline.dueTime());
        draft.setDescription(description);
        return List.of(draft);
    }

    private static List<TaskDraft> structuredNoticeDraft(String text, LocalDate today) {
        List<Field> fields = structuredFields(text);
        List<Field> taskFields = fields.stream()
                .filter(field -> TASK_FIELD.matcher(field.label()).matches())
                .toList();
        if (taskFields.isEmpty()) {
            return List.of();
        }

        Phrase deadline = structuredNoticeDeadline(fields, text, today);
        String description = structuredNoticeDescription(fields, text);
        List<TaskDraft> drafts = new ArrayList<TaskDraft>();
        for (Field field : taskFields) {
            for (String title : splitStructuredTasks(field.value())) {
                TaskDraft draft = new TaskDraft(
                        title,
                        deadline == null ? null : deadline.dueOn(),
                        deadline == null ? null : deadline.dueTime());
                draft.setDescription(description);
                drafts.add(draft);
            }
        }
        return List.copyOf(drafts);
    }

    private static List<Field> structuredFields(String text) {
        List<Field> fields = new ArrayList<Field>();
        Matcher matcher = STRUCTURED_FIELD_LINE.matcher(text);
        while (matcher.find()) {
            String label = matcher.group(1).strip()
                    .replaceAll("[（(][^）)]*[）)]", "")
                    .replaceAll("^[^\\p{L}\\p{N}]+", "")
                    .replaceAll("\\s+", "");
            String value = stripLineContinuation(matcher.group(2));
            if (!label.isEmpty() && !value.isEmpty()) {
                fields.add(new Field(label, value));
            }
        }
        return fields;
    }

    private static List<TaskDraft> eventAnnouncementDraft(
            String text, LocalDate today) {
        if (!EVENT_SIGNUP.matcher(text).find()
                || !WEB_LINK.matcher(text).find()) {
            return List.of();
        }
        List<Field> fields = structuredFields(text);
        Phrase eventTime = null;
        for (Field field : fields) {
            if (EVENT_TIME_FIELD.matcher(field.label()).matches()) {
                eventTime = parseStructuredDeadline(field.value(), today);
                if (eventTime != null) {
                    break;
                }
            }
        }
        if (eventTime == null) {
            return List.of();
        }
        String eventTitle = eventTitle(text, fields);
        if (eventTitle == null) {
            return List.of();
        }

        TaskDraft draft = new TaskDraft(
                "报名" + eventTitle,
                eventTime.dueOn(),
                eventTime.dueTime());
        draft.setDescription(structuredNoticeDescription(fields, text));
        return List.of(draft);
    }

    private static String eventTitle(String text, List<Field> fields) {
        for (Field field : fields) {
            if (EVENT_NAME_FIELD.matcher(field.label()).matches()) {
                String title = stripChars(field.value(), TRIM + "「」『』“”\"").strip();
                if (!title.isEmpty()) {
                    return "「" + title + "」";
                }
            }
        }
        Matcher matcher = QUOTED_EVENT_TITLE.matcher(text);
        if (matcher.find()) {
            String name = stripLineContinuation(matcher.group("name"));
            String detail = stripLineContinuation(matcher.group("detail"));
            if (!name.isEmpty() && !detail.isEmpty()) {
                return "「" + name + "」" + detail;
            }
        }
        return null;
    }

    private static List<TaskDraft> explicitDeadlineReferenceDraft(
            String text, LocalDate today) {
        List<String> sentences = new ArrayList<String>();
        for (String raw : SENTENCE_BREAK.split(text)) {
            String sentence = stripLineContinuation(raw);
            if (!sentence.isEmpty()) {
                sentences.add(sentence);
            }
        }

        for (int index = 0; index < sentences.size(); index++) {
            String deadlineSentence = sentences.get(index);
            if (!REFERENTIAL_DEADLINE.matcher(deadlineSentence).find()) {
                continue;
            }
            Matcher marker = DEADLINE_MARKER.matcher(deadlineSentence);
            if (!marker.find()) {
                continue;
            }
            int markerStart = marker.start();
            Matcher sameSentenceAction =
                    ACTION_IN_SENTENCE.matcher(deadlineSentence);
            boolean actionBeforeMarker = false;
            while (sameSentenceAction.find()) {
                if (sameSentenceAction.start() < markerStart) {
                    actionBeforeMarker = true;
                    break;
                }
            }
            if (actionBeforeMarker) {
                continue;
            }

            Phrase deadline = deadlineFromReferenceSentence(deadlineSentence, today);
            if (deadline == null) {
                continue;
            }
            for (int previousIndex = index - 1; previousIndex >= 0; previousIndex--) {
                String actionSentence = sentences.get(previousIndex);
                String title = actionTitleFromSentence(actionSentence);
                if (title == null) {
                    continue;
                }
                StringBuilder description = new StringBuilder();
                Matcher link = WEB_LINK.matcher(actionSentence);
                if (link.find()) {
                    description.append("相关链接：").append(link.group());
                }
                if (!description.isEmpty()) {
                    description.append('\n');
                }
                description.append(deadlineSentence);
                TaskDraft draft = new TaskDraft(
                        title, deadline.dueOn(), deadline.dueTime());
                draft.setDescription(description.toString());
                return List.of(draft);
            }
        }
        return List.of();
    }

    private static Phrase deadlineFromReferenceSentence(
            String sentence, LocalDate today) {
        Matcher marker = DEADLINE_MARKER.matcher(sentence);
        if (!marker.find()) {
            return null;
        }
        String deadlineText = sentence.substring(marker.start());
        Phrase parsed = phrase(deadlineText, today, true, true);
        if (!parsed.issue().isEmpty() || parsed.dueOn() == null) {
            return null;
        }
        if (parsed.dueTime() != null) {
            return parsed;
        }
        Matcher clock = CLOCK_ONLY.matcher(deadlineText);
        while (clock.find()) {
            Phrase withTime = phrase(
                    parsed.dueOn() + " " + clock.group(), today, true, true);
            if (withTime.issue().isEmpty()
                    && parsed.dueOn().equals(withTime.dueOn())
                    && withTime.dueTime() != null) {
                return withTime;
            }
        }
        return parsed;
    }

    private static String actionTitleFromSentence(String sentence) {
        Matcher action = ACTION_IN_SENTENCE.matcher(sentence);
        if (!action.find()) {
            return null;
        }
        String title = sentence.substring(action.start());
        title = WEB_LINK.matcher(title).replaceAll("");
        title = title.replaceAll("[（(]\\s*[）)]", "");
        title = cleanTitle(title);
        title = stripChars(title, TRIM).strip();
        if (title.isEmpty() || title.length() > 120) {
            return null;
        }
        return title;
    }

    private static Phrase structuredNoticeDeadline(
            List<Field> fields, String text, LocalDate today) {
        for (Field field : fields) {
            if (DEADLINE_FIELD.matcher(field.label()).matches()) {
                Phrase parsed = parseStructuredDeadline(field.value(), today);
                if (parsed != null) {
                    return parsed;
                }
            }
        }
        for (Field field : fields) {
            if (EVENT_TIME_FIELD.matcher(field.label()).matches()) {
                Phrase parsed = parseStructuredDeadline(field.value(), today);
                if (parsed != null) {
                    return parsed;
                }
            }
        }

        Set<Deadline> deadlines = new LinkedHashSet<Deadline>();
        Matcher matches = DEADLINE.matcher(text);
        while (matches.find()) {
            Phrase parsed = phrase(matches.group(), today, true, true);
            if (parsed.issue().isEmpty() && parsed.dueOn() != null) {
                deadlines.add(new Deadline(parsed.dueOn(), parsed.dueTime()));
            }
        }
        if (deadlines.size() != 1) {
            return null;
        }
        Deadline deadline = deadlines.iterator().next();
        return new Phrase("", deadline.dueOn(), deadline.dueTime(), "", "");
    }

    private static Phrase parseStructuredDeadline(String value, LocalDate today) {
        String expression = stripLineContinuation(value);
        expression = RELATIVE_DATE_NOTE.matcher(expression).replaceAll("");
        expression = TIME_RANGE.matcher(expression).replaceAll("$1");
        Phrase parsed = phrase(expression, today, true, true);
        return parsed.issue().isEmpty() && parsed.dueOn() != null ? parsed : null;
    }

    private static String structuredNoticeDescription(List<Field> fields, String text) {
        List<String> details = new ArrayList<String>();
        for (Field field : fields) {
            if (!TASK_FIELD.matcher(field.label()).matches()) {
                details.add(field.label() + "：" + field.value());
            }
        }
        Matcher link = WEB_LINK.matcher(text);
        if (link.find() && details.stream().noneMatch(line -> line.contains(link.group()))) {
            details.add("链接：" + link.group());
        }
        return String.join("\n", details);
    }

    private static List<String> splitStructuredTasks(String value) {
        List<String> titles = new ArrayList<String>();
        for (String raw : stripLineContinuation(value).split("[；;]")) {
            String title = BULLET.matcher(raw.strip()).replaceFirst("");
            title = stripChars(title, TRIM).strip();
            if (title.isEmpty() || title.length() > 120
                    || title.matches("(?:无|暂无|没有|待定|见附件|详见.*)")) {
                continue;
            }
            titles.add(title);
        }
        return titles;
    }

    private static String stripLineContinuation(String value) {
        String cleaned = value == null ? "" : value.strip();
        while (cleaned.endsWith("\\")) {
            cleaned = cleaned.substring(0, cleaned.length() - 1).strip();
        }
        return cleaned;
    }

    private LocalDate resolveToday() {
        return today != null ? today : LocalDate.now();
    }

    // ── 通知分段与合并 ─────────────────────────────────────────────────────

    private static List<Part> noticeParts(String text, LocalDate today) {
        List<Part> parts = new ArrayList<>();
        for (String segment : PARTS.split(text)) {
            if (segment.strip().isEmpty()) {
                continue;
            }
            Phrase inherited = null;
            while (true) {
                boolean split = false;
                Matcher connectors = CONJUNCTION.matcher(segment);
                while (connectors.find()) {
                    String first = segment.substring(0, connectors.start());
                    String rest = segment.substring(connectors.end());
                    Phrase left = phrase(first, today, false, true);
                    if (!(isNoticeTask(left, false)
                            && isNoticeTask(phrase(rest, today, false, true), false))) {
                        continue;
                    }
                    if (left.dueOn() != null && left.issue().isEmpty()) {
                        // A limit before the first verb can apply to the joined instructions.
                        Matcher leading = DEADLINE.matcher(first);
                        if (leading.find()
                                && matchAtStart(BEFORE_START, first.substring(leading.end())) != null) {
                            inherited = left;
                        }
                    } else if (left.issue().isEmpty() && inherited != null) {
                        left = left.withDeadline(inherited.dueOn(), inherited.dueTime());
                    }
                    parts.add(new Part(first, left));
                    segment = rest;
                    split = true;
                    break;
                }
                if (split) {
                    continue;
                }
                Phrase phrase = phrase(segment, today, false, true);
                if (phrase.issue().isEmpty() && phrase.dueOn() == null && inherited != null) {
                    phrase = phrase.withDeadline(inherited.dueOn(), inherited.dueTime());
                }
                parts.add(new Part(segment, phrase));
                break;
            }
        }
        return parts;
    }

    private static List<Phrase> resolveNoticeParts(List<Part> parts) {
        List<Phrase> drafts = new ArrayList<>();
        List<Integer> waiting = new ArrayList<>();
        Phrase pending = null;
        Phrase shared = null;
        String sectionVerb = "";
        boolean sectionList = false;
        boolean sectionBullets = false;
        for (Part part : parts) {
            String raw = part.raw();
            Phrase phrase = part.phrase();
            if (phrase.title().isEmpty() && phrase.dueOn() == null && phrase.issue().isEmpty()) {
                continue;
            }
            boolean bullet = BULLET.matcher(raw).lookingAt();
            if (NEW_SECTION.matcher(raw).lookingAt()
                    || (sectionBullets && !bullet && isNoticeTask(phrase, false))) {
                shared = null;
                waiting.clear();
                sectionVerb = "";
                sectionList = false;
                sectionBullets = false;
            }
            if (sectionList && bullet) {
                sectionBullets = true;
            }
            boolean sharedBefore = SHARED_BEFORE.matcher(raw).find();
            boolean sharedAfter = SHARED_AFTER.matcher(raw).find();
            boolean isHeader = SECTION_TITLE.matcher(phrase.title()).matches();
            boolean isDeadline = phrase.title().isEmpty()
                    || (!phrase.issue().isEmpty()
                        && (TAG_START.matcher(phrase.original()).lookingAt() || sharedAfter));
            if (isHeader || isDeadline) {
                if (isHeader && sharedBefore) {
                    shared = phrase.dueOn() != null ? phrase : null;
                    pending = null;
                    waiting.clear();
                    sectionList = true;
                    sectionBullets = false;
                    Matcher verb = SECTION_VERB.matcher(phrase.title());
                    sectionVerb = verb.lookingAt() ? verb.group(1) : "";
                } else if (waiting.size() == 1
                        || (!waiting.isEmpty() && (sharedAfter || sectionList))) {
                    for (int index : waiting) {
                        Phrase draft = drafts.get(index);
                        if (phrase.dueOn() != null) {
                            drafts.set(index, draft.withDeadline(phrase.dueOn(), phrase.dueTime()));
                        } else if (!phrase.issue().isEmpty()) {
                            drafts.set(index, draft.withIssue(phrase.issue(),
                                    draft.draft().getTitle() + "（" + phrase.original() + "）"));
                        }
                    }
                    waiting.clear();
                } else if (waiting.isEmpty() && phrase.dueOn() != null) {
                    if (sharedAfter) {
                        shared = phrase;
                    } else {
                        pending = phrase;
                    }
                }
                continue;
            }

            if (METADATA.matcher(phrase.title()).lookingAt()) {
                pending = null;
                continue;
            }
            if (!isNoticeTask(phrase, pending != null || shared != null)) {
                if (!(!sectionVerb.isEmpty() && bullet && phrase.issue().isEmpty())) {
                    if (NEGATIVE.matcher(phrase.title()).lookingAt()
                            || EVENT_CANCELLED.matcher(phrase.title()).find()) {
                        pending = null;
                    }
                    continue;
                }
                phrase = phrase.withTitle(sectionVerb + phrase.title());
            }

            if (phrase.issue().isEmpty() && phrase.dueOn() == null) {
                Phrase deadline = pending != null ? pending : shared;
                if (deadline != null) {
                    phrase = phrase.withDeadline(deadline.dueOn(), deadline.dueTime());
                }
            }
            pending = null;
            if (phrase.dueOn() == null && phrase.issue().isEmpty()) {
                waiting.add(drafts.size());
            } else {
                waiting.clear();
            }
            drafts.add(phrase);
        }
        return drafts;
    }

    // ── 单条短语解析 ───────────────────────────────────────────────────────

    private static Phrase phrase(String text, LocalDate today, boolean quick) {
        return phrase(text, today, quick, false);
    }

    private static Phrase phrase(String text, LocalDate today,
            boolean quick, boolean acceptAnyDate) {
        text = normalizeAcademicCalendarText(text.strip());
        text = BULLET.matcher(text).replaceAll("");
        text = NOTICE_PREFIX.matcher(text).replaceAll("");
        text = BRACKETED_HEADING.matcher(text).replaceAll("");
        String originalTitle = cleanTitle(text);
        if (NEGATIVE.matcher(originalTitle).lookingAt()) {
            return new Phrase(originalTitle);
        }
        if (DEADLINE_WITHOUT_DATE.matcher(originalTitle).matches()) {
            return new Phrase("", null, null, UNCLEAR, originalTitle);
        }

        List<Span> spans = new ArrayList<>();
        Set<Deadline> deadlines = new LinkedHashSet<>();
        String issue = "";
        Matcher match = DEADLINE.matcher(text);
        while (match.find()) {
            String matchedText = match.group();
            String before = text.substring(0, match.start());
            String after = text.substring(match.end());
            Matcher unsupportedClock = unsupportedClockSuffix(matchedText, after);
            int clockEnd = unsupportedClock != null ? unsupportedClock.end() : 0;
            after = after.substring(clockEnd);
            boolean clockRange = false;
            if (match.group("hour") != null) {
                Matcher separator = matchAtStart(CLOCK_RANGE_SEPARATOR, after);
                if (separator != null) {
                    Matcher otherClock = matchAt(CLOCK_ONLY, after, separator.end());
                    if (otherClock != null) {
                        clockRange = true;
                        clockEnd += otherClock.end();
                        after = after.substring(otherClock.end());
                    }
                }
            }
            Matcher tag = find(TAG_END, before);
            if (tag != null && tag.start() > 0
                    && !EXPLICIT_TAG.matcher(tag.group()).find()
                    && (stripChars(tag.group(), TRIM).equals("截止日期")
                        || stripChars(tag.group(), TRIM).equals("截止时间"))
                    && TRIM.indexOf(before.charAt(tag.start() - 1)) < 0) {
                tag = null;
            }
            Matcher at = find(AT_END, before);
            Matcher beforeLimit = matchAtStart(BEFORE_START, after);
            Matcher afterLimit = matchAtStart(AFTER_START, after);
            Matcher followingTag = matchAtStart(FOLLOWING_TAG, after);
            Matcher suffix = beforeLimit != null ? beforeLimit
                    : followingTag != null ? followingTag : afterLimit;
            int suffixEnd = suffix != null ? suffix.end() : 0;
            boolean leading = cleanTitle(before).isEmpty();
            boolean trailing = stripChars(after.substring(suffixEnd), TRIM).isEmpty();
            String eventBefore = cleanTitle(before);
            String eventAfter = cleanTitle(after.substring(suffixEnd));
            boolean scheduledEvent = (trailing && eventTitle(eventBefore) != null)
                    || (EVENT_SUBJECT_PATTERN.matcher(eventBefore).matches()
                        && eventAfter.startsWith("有")
                        && eventTitle(eventBefore + eventAfter) != null);
            boolean alternative = !spans.isEmpty() && rangeBetweenMatches(
                    text, spans.get(spans.size() - 1).end(), match.start());
            boolean prefixHasRange = tag == null
                    && DEADLINE.matcher(before).find()
                    && RANGE_AT_END.matcher(before).find();
            boolean trailingAction = trailing && (quick
                    || isAction(eventBefore)
                    || PUBLISHED_ASSIGNMENT.matcher(eventBefore).matches());
            if (!(tag != null || at != null || beforeLimit != null || followingTag != null
                    || leading || scheduledEvent || alternative || trailingAction
                    || acceptAnyDate)) {
                continue;
            }

            if (unsupportedClock != null) {
                issue = INVALID;
            } else if (clockRange || alternative || prefixHasRange
                    || matchAtStart(SHORT_RANGE, after) != null) {
                issue = AMBIGUOUS;
            } else if (afterLimit != null) {
                issue = UNCLEAR;
            }
            try {
                deadlines.add(new Deadline(dayFrom(match, today), timeFrom(match)));
            } catch (RuntimeException error) {
                issue = INVALID;
            }
            Matcher prefix = tag != null ? tag : at;
            int start = prefix != null ? prefix.start() : match.start();
            spans.add(new Span(start, match.end() + clockEnd + suffixEnd));
        }

        List<String> titleParts = new ArrayList<>();
        int offset = 0;
        for (Span span : spans) {
            titleParts.add(text.substring(offset, span.start()));
            offset = span.end();
        }
        titleParts.add(text.substring(offset));
        String title = cleanTitle(joinTitleParts(titleParts));
        if (deadlines.size() > 1) {
            issue = AMBIGUOUS;
        }
        if (EXPLICIT_TAG.matcher(title).find() || UNCLEAR_DAY.matcher(title).find()) {
            if (issue.isEmpty()) {
                issue = UNCLEAR;
            }
        }
        if (spans.isEmpty() && hasExplicitTime(text)) {
            issue = NO_DATE;
        }
        if (!issue.isEmpty()) {
            Matcher clock = matchAtStart(CLOCK_ONLY, title);
            if (clock != null) {
                title = stripChars(title.substring(clock.end()), TRIM);
            }
            title = cleanTitle(UNCERTAIN_PREFIX.matcher(title).replaceAll(""));
            return new Phrase(title, null, null, issue, originalTitle);
        }
        if (!deadlines.isEmpty()) {
            Deadline deadline = deadlines.iterator().next();
            return new Phrase(
                    title, deadline.dueOn(), deadline.dueTime(), "", originalTitle);
        }
        return new Phrase(title);
    }

    private static boolean isLowQualityDraft(TaskDraft draft) {
        if (draft == null || draft.getTitle() == null || draft.getTitle().isBlank()) {
            return true;
        }
        String title = draft.getTitle().strip();
        if (title.matches("^(?:联系电话|联系人|联系方式|工作地点|活动地点|"
                + "报名方式|志愿者人数|志愿者保障).*")) {
            return true;
        }
        Matcher action = ACTION.matcher(title);
        if (action.lookingAt()) {
            String remainder = title.substring(action.end()).strip();
            if (remainder.isEmpty()) {
                return draft.getDueAt() == null;
            }
            if (remainder.endsWith("已经")
                    || remainder.startsWith("同学")
                    || remainder.startsWith("大家")
                    || remainder.startsWith("自行")
                    || remainder.startsWith("注意")
                    || remainder.startsWith("按时")
                    || remainder.startsWith("温馨提示")) {
                return true;
            }
        }
        return title.matches("(?:注意按时|按时完成|请按时|互相转告|有?通知)");
    }

    private static TaskDraft fallbackNoticeDraft(String message, LocalDate today) {
        TaskDraft explicitDeadline = fallbackExplicitDeadlineDraft(message, today);
        if (explicitDeadline != null) {
            return explicitDeadline;
        }
        String cleaned = cleanFallbackText(message);
        if (cleaned.isEmpty()) {
            return null;
        }
        String title = ASSIGNMENT_REQUIREMENT.matcher(cleaned).find()
                ? fallbackAssignmentSubject(cleaned)
                : null;
        if (title == null) {
            title = fallbackEventSubject(cleaned);
        }
        if (title == null) {
            return null;
        }
        Deadline deadline = fallbackDeadline(cleaned, today);
        String safeTitle = title.length() <= 120 ? title : title.substring(0, 117) + "...";
        return new TaskDraft(
                safeTitle,
                deadline == null ? null : deadline.dueOn(),
                deadline == null ? null : deadline.dueTime());
    }

    private static TaskDraft fallbackExplicitDeadlineDraft(String message, LocalDate today) {
        Matcher matcher = FALLBACK_EXPLICIT_DEADLINE.matcher(normalizeWidth(message));
        while (matcher.find()) {
            String title = FALLBACK_REMINDER_PREFIX.matcher(
                    matcher.group("prefix").strip()).replaceFirst("");
            title = cleanTitle(title);
            if (title.length() < 2) {
                continue;
            }
            try {
                Deadline deadline = new Deadline(dayFrom(matcher, today), timeFrom(matcher));
                return new TaskDraft(
                        title.length() <= 120 ? title : title.substring(0, 117) + "...",
                        deadline.dueOn(),
                        deadline.dueTime());
            } catch (RuntimeException ignored) {
                // Continue searching for another valid explicit deadline.
            }
        }
        return null;
    }

    private static String cleanFallbackText(String message) {
        String cleaned = normalizeWidth(message).strip();
        cleaned = FALLBACK_CHAT_PREFIX.matcher(cleaned).replaceFirst("");
        cleaned = NOTICE_PREFIX.matcher(cleaned).replaceFirst("");
        return cleaned.strip();
    }

    private static String fallbackAssignmentSubject(String text) {
        Matcher matcher = FALLBACK_ASSIGNMENT_SUBJECT.matcher(text);
        String best = null;
        int bestScore = Integer.MIN_VALUE;
        while (matcher.find()) {
            String candidate = cleanTitle(matcher.group("subject"));
            if (candidate.isBlank()) {
                continue;
            }
            int score = candidate.length();
            if (candidate.contains("第")) {
                score += 50;
            }
            if (candidate.indexOf('（') >= 0 || candidate.indexOf('(') >= 0) {
                score += 20;
            }
            if (score > bestScore) {
                best = candidate;
                bestScore = score;
            }
        }
        return best;
    }

    private static String fallbackEventSubject(String text) {
        Matcher quoted = QUOTED_EVENT_SUBJECT.matcher(text);
        if (quoted.find()) {
            return "“" + quoted.group(1).strip() + "”" + quoted.group(2).strip();
        }
        Matcher candidateMatcher = EVENT_SUBJECT_NOTICE.matcher(text);
        if (!candidateMatcher.find()) {
            return null;
        }
        String candidate = candidateMatcher.group(1).strip();
        for (String marker : List.of(
                "主办的", "举行的", "举办的", "组织的", "开展的", "召开的", "安排的")) {
            int markerIndex = candidate.lastIndexOf(marker);
            if (markerIndex >= 0) {
                candidate = candidate.substring(markerIndex + marker.length());
            }
        }
        candidate = cleanTitle(candidate);
        return candidate.isBlank() ? null : candidate;
    }

    private static Deadline fallbackDeadline(String text, LocalDate today) {
        Matcher timed = FALLBACK_EVENT_TIME.matcher(text);
        if (timed.find()) {
            try {
                return new Deadline(dayFrom(timed, today), timeFrom(timed));
            } catch (RuntimeException ignored) {
                // Continue with a date-only fallback.
            }
        }
        Matcher dated = DEADLINE.matcher(text);
        while (dated.find()) {
            try {
                return new Deadline(dayFrom(dated, today), null);
            } catch (RuntimeException ignored) {
                // Skip invalid candidate dates.
            }
        }
        return null;
    }

    private static final Pattern EVENT_SUBJECT_PATTERN = Pattern.compile(EVENT_SUBJECT);

    // ── 日期与时刻换算 ─────────────────────────────────────────────────────

    private static LocalDate dayFrom(Matcher match, LocalDate today) {
        String iso = match.group("iso");
        if (iso != null) {
            String[] parts = iso.split("[-/.]");
            return LocalDate.of(
                    Integer.parseInt(parts[0]),
                    Integer.parseInt(parts[1]),
                    Integer.parseInt(parts[2]));
        }
        String month = match.group("month");
        if (month != null) {
            String year = match.group("year");
            return LocalDate.of(
                    Integer.parseInt(year != null ? year : String.valueOf(today.getYear())),
                    number(month),
                    number(match.group("day")));
        }
        String relative = match.group("relative");
        if (relative != null) {
            return today.plusDays(RELATIVE_DAYS.get(relative));
        }
        String weekdayText = match.group("weekday").replace('天', '日');
        int weekday = "一二三四五六日".indexOf(weekdayText);
        String week = match.group("week");
        // 周一映射为 0，便于按周计算日期。
        int todayIndex = today.getDayOfWeek().getValue() - 1;
        if (week == null) {
            return today.plusDays(Math.floorMod(weekday - todayIndex, 7));
        }
        LocalDate weekStart = today.minusDays(todayIndex);
        int weeks = 0;
        for (int i = 0; i < week.length(); i++) {
            if (week.charAt(i) == '下') {
                weeks++;
            }
        }
        return weekStart.plusDays(weekday).plusWeeks(weeks);
    }

    private static LocalTime timeFrom(Matcher match) {
        String hourText = match.group("hour");
        if (hourText == null) {
            return null;
        }
        int hour = number(hourText);
        String half = match.group("half");
        String minuteText = match.group("minute");
        String chineseMinute = match.group("chineseMinute");
        String minuteSource = minuteText != null ? minuteText
                : chineseMinute != null ? chineseMinute : "0";
        int minute = half != null ? 30 : number(minuteSource);
        String period = match.group("period");
        if (period == null) {
            String relative = "";
            try {
                relative = match.group("relative");
            } catch (IllegalArgumentException ignored) {
                // 非 DEADLINE 模式（如 _CLOCK_ONLY）没有 relative 分组。
            }
            if (relative == null) {
                relative = "";
            }
            if (relative.endsWith("晚")) {
                period = "晚上";
            } else if (relative.endsWith("早")) {
                period = "上午";
            } else {
                period = "";
            }
        }
        if (EARLY_PERIODS.contains(period) && hour > 12) {
            throw new IllegalArgumentException("Inconsistent clock period");
        }
        boolean isPm = PM_PERIODS.contains(period);
        if ((isPm && 1 <= hour && hour < 12)
                || ("中午".equals(period) && 1 <= hour && hour <= 2)) {
            hour += 12;
        } else if ("凌晨".equals(period) && hour == 12) {
            hour = 0;
        }
        return LocalTime.of(hour, minute);
    }

    private static int number(String value) {
        if (value.chars().allMatch(ch -> ch < 128)) {
            return Integer.parseInt(value);
        }
        String normalized = value.replace("零", "〇").replace("两", "二");
        if (normalized.contains("十")) {
            int index = normalized.indexOf('十');
            String tens = normalized.substring(0, index);
            String units = normalized.substring(index + 1);
            int tensValue = tens.isEmpty() ? 1 : DIGITS.indexOf(tens.charAt(0));
            int unitsValue = units.isEmpty() ? 0 : DIGITS.indexOf(units.charAt(0));
            if (tensValue < 0 || unitsValue < 0) {
                throw new IllegalArgumentException("无法识别的数字: " + value);
            }
            return tensValue * 10 + unitsValue;
        }
        StringBuilder digits = new StringBuilder();
        for (int i = 0; i < normalized.length(); i++) {
            int index = DIGITS.indexOf(normalized.charAt(i));
            if (index < 0) {
                throw new IllegalArgumentException("无法识别的数字: " + value);
            }
            digits.append(index);
        }
        return Integer.parseInt(digits.toString());
    }

    // ── 标题清理与动作判断 ─────────────────────────────────────────────────

    private static String joinTitleParts(List<String> parts) {
        StringBuilder joined = new StringBuilder();
        char previous = 0;
        for (String part : parts) {
            String value = stripChars(part == null ? "" : part, TRIM);
            if (value.isEmpty()) {
                continue;
            }
            char first = value.charAt(0);
            if (joined.length() > 0
                    && previous < 128 && first < 128
                    && Character.isLetterOrDigit(previous)
                    && Character.isLetterOrDigit(first)) {
                joined.append(' ');
            }
            joined.append(value);
            previous = value.charAt(value.length() - 1);
        }
        return joined.toString();
    }

    private static String cleanTitle(String text) {
        text = stripChars(text, TRIM);
        text = EMPTY_PARENS.matcher(text).replaceAll("");
        text = text.replace("()", "").replace("（）", "");
        text = WHITESPACE.matcher(BULLET.matcher(text).replaceAll("")).replaceAll(" ");
        text = stripChars(text, TRIM);
        text = SALUTATION.matcher(text).replaceAll("");
        text = stripChars(CLEAN_PREFIX.matcher(text).replaceAll(""), TRIM);
        text = RELATIVE_DEADLINE_PREFIX.matcher(text).replaceFirst("");
        text = stripChars(text, TRIM);
        Matcher disposal = DISPOSAL_ACTION.matcher(text);
        if (disposal.matches()) {
            return disposal.group(2) + stripChars(disposal.group(1), TRIM) + disposal.group(3);
        }
        if (!ACTION.matcher(text).lookingAt()) {
            Matcher endAction = END_ACTION.matcher(text);
            if (endAction.matches()) {
                return endAction.group(2) + stripChars(endAction.group(1), TRIM);
            }
        }
        return text;
    }

    private static boolean isAction(String title) {
        return (ACTION.matcher(title).lookingAt() || ACTOR_ACTION.matcher(title).lookingAt())
                && !METADATA.matcher(title).lookingAt()
                && !SECTION_TITLE.matcher(title).matches();
    }

    private static String eventTitle(String title) {
        if (NEGATIVE.matcher(title).lookingAt() || EVENT_CANCELLED.matcher(title).find()) {
            return null;
        }
        String name = EVENT_PREFIX.matcher(title).replaceAll("");
        return EVENT_NAME.matcher(name).matches() ? name : null;
    }

    private static boolean isNoticeTask(Phrase phrase, boolean hasContextDeadline) {
        if (NEGATIVE.matcher(phrase.title()).lookingAt()
                || EVENT_CANCELLED.matcher(phrase.title()).find()) {
            return false;
        }
        if (isAction(phrase.title())
                || PUBLISHED_ASSIGNMENT.matcher(phrase.title()).matches()) {
            return true;
        }
        if (phrase.dueOn() != null && !phrase.title().isBlank()) {
            return true;
        }
        String name = eventTitle(phrase.title());
        return name != null
                && (hasContextDeadline
                    || phrase.dueOn() != null
                    || !phrase.issue().isEmpty()
                    || !name.equals(phrase.title()));
    }

    private static boolean hasExplicitTime(String text) {
        Matcher clock = CLOCK_ONLY.matcher(text);
        while (clock.find()) {
            String before = text.substring(0, clock.start());
            String after = text.substring(clock.end());
            if (stripChars(before, TRIM).isEmpty()
                    || stripChars(after, TRIM).isEmpty()
                    || matchAtStart(BEFORE_START, after) != null
                    || AT_END.matcher(before).find()) {
                return true;
            }
        }
        return false;
    }

    private static Matcher unsupportedClockSuffix(String matchedText, String after) {
        Matcher unsupported = matchAtStart(UNSUPPORTED_CLOCK_SUFFIX, after);
        if (unsupported != null || !(matchedText.endsWith("点") || matchedText.endsWith("时"))) {
            return unsupported;
        }
        Matcher bareMinute = matchAtStart(BARE_MINUTE, after);
        if (bareMinute != null) {
            String rest = after.substring(bareMinute.end());
            String restTitle = cleanTitle(rest);
            if (stripChars(rest, TRIM).isEmpty()
                    || matchAtStart(BEFORE_START, rest) != null
                    || matchAtStart(AFTER_START, rest) != null
                    || isAction(restTitle)
                    || eventTitle(restTitle) != null) {
                return bareMinute;
            }
        }
        return null;
    }

    private static boolean rangeBetweenMatches(String text, int from, int to) {
        String between = to >= from ? text.substring(from, to) : "";
        return RANGE_BETWEEN.matcher(between).matches();
    }

    // ── 小工具 ─────────────────────────────────────────────────────────────

    private static String normalizeAcademicCalendarText(String text) {
        if (text == null || text.isEmpty()) {
            return text == null ? "" : text;
        }
        String withoutWeek = ACADEMIC_WEEK_SUFFIX.matcher(text).replaceAll("");
        Matcher match = WEEKDAY_WITH_PAREN_DATE.matcher(withoutWeek);
        StringBuilder normalized = new StringBuilder(withoutWeek.length());
        while (match.find()) {
            match.appendReplacement(
                    normalized, Matcher.quoteReplacement(match.group(1).strip()));
        }
        match.appendTail(normalized);
        return normalized.toString();
    }

    private static String normalizeWidth(String text) {
        StringBuilder builder = new StringBuilder(text.length());
        for (int i = 0; i < text.length(); i++) {
            char ch = text.charAt(i);
            if (ch >= '０' && ch <= '９') {
                ch = (char) (ch - '０' + '0');
            } else if (ch == '：') {
                ch = ':';
            } else if (ch == '－') {
                ch = '-';
            } else if (ch == '　') {
                ch = ' ';
            }
            builder.append(ch);
        }
        return builder.toString();
    }

    private static String stripChars(String text, String chars) {
        int start = 0;
        int end = text.length();
        while (start < end && chars.indexOf(text.charAt(start)) >= 0) {
            start++;
        }
        while (end > start && chars.indexOf(text.charAt(end - 1)) >= 0) {
            end--;
        }
        return text.substring(start, end);
    }

    private static Matcher matchAtStart(Pattern pattern, String text) {
        return matchAt(pattern, text, 0);
    }

    private static Matcher matchAt(Pattern pattern, String text, int start) {
        Matcher matcher = pattern.matcher(text);
        matcher.region(start, text.length());
        return matcher.lookingAt() ? matcher : null;
    }

    private static Matcher find(Pattern pattern, String text) {
        Matcher matcher = pattern.matcher(text);
        return matcher.find() ? matcher : null;
    }

    // ── 内部数据结构 ───────────────────────────────────────────────────────

    private record Deadline(LocalDate dueOn, LocalTime dueTime) {
    }

    private record Span(int start, int end) {
    }

    private record Field(String label, String value) {
    }

    private record Part(String raw, Phrase phrase) {
    }

    private record Phrase(String title, LocalDate dueOn, LocalTime dueTime,
                          String issue, String original) {

        Phrase(String title) {
            this(title, null, null, "", "");
        }

        TaskDraft draft() {
            String title = this.title;
            Matcher assignment = PUBLISHED_ASSIGNMENT.matcher(title);
            if (assignment.matches()) {
                title = assignment.group(1);
            } else if (dueOn != null) {
                String event = eventTitle(title);
                if (event != null) {
                    title = event;
                }
            }
            TaskDraft draft = new TaskDraft(issue.isEmpty() ? title : original, dueOn, dueTime);
            draft.setWarning(issue);
            return draft;
        }

        Phrase withTitle(String newTitle) {
            return new Phrase(newTitle, dueOn, dueTime, issue, original);
        }

        Phrase withDeadline(LocalDate newDueOn, LocalTime newDueTime) {
            return new Phrase(title, newDueOn, newDueTime, issue, original);
        }

        Phrase withIssue(String newIssue, String newOriginal) {
            return new Phrase(title, dueOn, dueTime, newIssue, newOriginal);
        }
    }
}

# LifeFlow DDL

LifeFlow DDL 是一个面向课程小组的 Java 截止日期与协作任务管理系统。

当前仓库已完成项目基础工程、成员 1 的数据层、成员 2 的 Swing 桌面界面及其第二轮通知导入、负责人进度和 CSV 覆盖确认、成员 3 的解析、消息导入与本机 HTTP 通知接口，以及成员 4 的提醒、统计、备份恢复与导出模块。

## 技术栈

- Java 17
- Maven Wrapper
- SQLite JDBC
- JUnit 5
- JDBC 事务
- PBKDF2-SHA256 密码哈希
- JDK HttpServer / HttpClient（本机通知接口）

## 当前已完成

- Maven 项目结构和依赖。
- 五张核心数据库表：
  - `users`
  - `courses`
  - `tasks`
  - `incoming_messages`
  - `reminders`
- `AbstractEntity` 和用户、课程、任务、消息、提醒模型。
- Repository 接口及五个 JDBC 实现。
- SQLite 数据库初始化和事务回滚。
- 本地多账号注册、用户名登录和 PBKDF2-SHA256 密码哈希。
- 每个账号使用独立 SQLite 数据库，账号之间默认数据隔离。
- 支持通过账号选择列表进行本机免密登录。
- 课程创建、查询和状态维护。
- 任务新增、修改、查询、完成、恢复和删除。
- 相同未完成任务的重复校验。
- 通知内容哈希查询。
- 提醒到期查询和发送状态更新。
- 演示用户、课程、任务和提醒初始化。
- 成员 2 的 Swing 桌面界面：
  - 登录与退出登录。
  - 任务列表、状态/负责人筛选和关键词搜索。
  - 新建、编辑、完成、恢复和删除任务。
  - DDL 不要求固定格式，可直接输入“明天下午5点”“周五18:00”“2026/12/30”等表达；无法识别的原文也可保存到描述。
  - 新建任务只处理单条任务；复制大段通知时使用主界面的“导入通知”完成解析、预览并生成一条待完成事项。
  - 全部任务、待完成、已完成、已逾期统计卡片。
  - 双击编辑、Enter 编辑、Delete 删除、Ctrl+N 新建、F5 刷新等快捷键。
  - 界面逻辑单元测试。
- 中文日期/时刻解析：支持 ISO 日期、中文年月日、今天/明天/后天、周/星期/礼拜、HH:mm、X 点半、上午/下午/晚上等表达。
- 通知解析与任务草稿：解析多个候选主题后在导入阶段合并为一条事项，采用最早 DDL，并把完整原文保存在描述中。
- 通知内容哈希与消息导入：在一个事务中写入来源消息和任务，只跳过当前仍存在的未完成任务；已删除或已完成任务不阻止再次导入。
- 本机 HTTP 通知接口：只监听 `127.0.0.1` 的 `POST /api/notifications`，接收 UTF-8 通知文本，复用消息导入和未完成任务去重并记录 `http` 来源，返回 JSON 结果和明确的状态码。
- 成员 4 的提醒、统计与导出：
  - 提醒创建、查询、取消和到期认领；已完成任务的到期提醒自动取消。
  - 主界面“提醒”入口；后台调度线程每 30 秒检查，并在到期时切换到 Swing 事件线程弹窗。
  - 统计概览：全部/待完成/已完成/已逾期/今日到期/7天内到期/完成率/未设置截止，并可按状态、优先级和负责人查看明细。
  - 主界面“统计”和“导出”入口；任务列表和统计快照可导出为带 BOM 的 UTF-8 CSV。
- 成员 2 第二轮界面完善：
  - 任务界面新增“导入通知”入口，支持粘贴通知、预览一条待确认事项、编辑标题、DDL 和完整原文描述。
  - 导入结果展示成功数量、已创建任务、当前仍存在而被跳过的任务和错误信息；删除已有任务后可以重新导入同一通知。
  - 统计窗口新增“负责人进度”页签，显示每位负责人的总任务、待完成、已完成、逾期和完成率。
  - 任务 CSV 与统计 CSV 在最终文件已存在时一定会先询问是否覆盖。
- 数据层、界面逻辑、解析器、消息导入、本机 HTTP 接口、提醒、统计、备份恢复和导出的自动化测试。

## 开发环境

需要 JDK 17 或更高版本。项目不需要预先安装 Maven，可直接使用 Maven Wrapper。

Windows：

```bat
mvnw.cmd test
```

Linux 或 macOS：

```bash
./mvnw test
```

预期结果：

```text
Tests run: 147, Failures: 0, Errors: 0, Skipped: 0
BUILD SUCCESS
```

启动 Swing 桌面界面：

```bat
mvnw.cmd compile exec:java
```

Linux 或 macOS：

```bash
./mvnw compile exec:java
```

首次启动会创建 `demo-admin / Admin123` 和 `demo-member / Member123` 两个演示账号。
也可以在登录窗口注册新的本地普通成员账号，或在“免密登录”中选择本机账号。
界面固定使用 100% Swing 缩放，避免 Windows 高 DPI 环境下窗口内容被二次放大。

## 数据库

每个账号使用独立数据库，默认位置为：

```text
%USERPROFILE%\.lifeflow\profiles\<用户名>.db
```

注册账号时同时创建对应的数据库文件。登录哪个账号，就只会加载该账号的课程、任务、
消息来源、提醒、统计和备份数据。旧版本共享数据库首次升级时会备份到 `demo-admin`
对应的账号数据库中，原文件不会被删除。

数据库结构位于：

```text
db/schema.sql
```

程序调用 `Database.initialize()` 时自动创建目录、数据库和表。

## 数据层入口

其他成员应通过 `com.lifeflow.DataLayer` 获取数据库和服务：

```java
DataLayer layer = DataLayer.openDefault();
layer.createDemoDataIfEmpty();

ServiceResult<User> login =
        layer.authService().login("demo-admin", "Admin123");

List<Task> tasks = layer.taskService().listTasks();
```

界面和业务模块不应直接编写 SQL。所有持久化操作通过 Repository 和 Service 完成。

## 成员 3 模块：解析与消息导入

`DataLayer` 已经装配了成员 3 的模块：

```java
MessageParser parser = layer.messageParser();
List<TaskDraft> drafts = parser.parseMessage(noticeText);
```

`MessageParser` 也提供 `parseDeadline(expression)`，可以只解析一个截止时间表达（例如“明天下午5点”“2026-12-30 17:00”），返回草稿的日期和时刻字段。

`TaskDraft` 保存解析出的标题、截止日期和可选时刻。只输入日期时，`getDueAt()` 默认使用当天 23:59。若一条通知存在多个可能的截止时间等歧义，草稿会带有 `getWarning()`，并设置 `needsReview() == true`。

消息导入服务：

```java
NotificationImportService importService = layer.notificationImportService();
ImportOptions options = ImportOptions.defaults()
        .withCourseId(courseId)
        .withAssigneeId(userId)
        .withPriority(TaskPriority.HIGH);

ServiceResult<ImportResult> imported =
        importService.importMessage(noticeText, options);
```

需要先预览并人工修正时：

```java
List<TaskDraft> drafts = importService.preview(noticeText);
// 修改需要核对的草稿：设置标题、截止日期/时刻，并清除 warning
ServiceResult<ImportResult> imported =
        importService.importDrafts(noticeText, drafts, options);
```

导入规则：

- 通知内容先统一换行、去掉首尾空白，再计算 SHA-256；相同内容会复用来源记录，但不会仅因为以前出现过就阻止再次导入。
- 带核对提示的草稿不会被自动导入，需要先预览修改；`importDrafts` 也会拒绝仍带提示的草稿。
- 当前仍存在的未完成任务会被跳过，并在 `ImportResult.getWarnings()` 中说明；任务删除或完成后，同一通知可以再次创建任务。至少成功写入一条新任务时才会创建或复用来源消息。
- 导入任务的 `source_type` 取自 `ImportOptions` 的 `MessageSource`，默认是 `text_import`。
- 课程、负责人可以留空；留空时不关联，指定时会在事务中校验存在性。

### 本机 HTTP 通知接口（第二轮）

成员 3 新增 `com.lifeflow.notification.NotificationHttpServer`。它使用 JDK 自带的 `HttpServer`，只绑定 IPv4 回环地址 `127.0.0.1`，不部署外部服务器，也不引入 Spring Boot、Tomcat 或额外的 JSON 依赖。接口把收到的 UTF-8 通知原文交给 `NotificationImportService`，并以 `MessageSource.HTTP` 导入：来源消息的 `source` 和新建任务的 `source_type` 都是 `http`，课程和负责人留空，优先级使用默认的 `medium`。

本机通知接口和提醒调度器属于当前登录账号的数据会话。登录成功后启动，退出登录时关闭，
因此接口只会把通知写入当前账号自己的数据库：

```java
ApplicationRuntime runtime = ApplicationRuntime.start(
        layer,
        new SwingReminderNotifier());
System.out.println(runtime.notificationHttpServer().getEndpoint());
// 程序退出时
runtime.close();
```

- 默认端口是 `NotificationHttpServer.DEFAULT_PORT`（8765）；可在 IDE 的运行参数中通过 `-Dlifeflow.http.port=端口号` 修改。
- 端口被占用或无法绑定时，登录窗口会显示账号数据服务启动失败信息。
- `start()`、`stop()`、`close()` 线程安全且可以重复调用；`stop()` 后原监听端口立即关闭，之后可以再次 `start()`。
- `stop()` 会终止单个后台工作线程；接口关闭后再连接原端口会失败。请求由该工作线程串行导入，避免并发写 SQLite 的锁冲突。
- 传入端口 `0` 可让系统分配空闲端口，适合测试；启动后通过 `getPort()`、`getEndpoint()` 或 `getAddress()` 获取实际地址。

接口契约：

- 方法与路径：仅 `POST /api/notifications`。
- 请求体：直接发送通知原文（不是 JSON 包装），按 UTF-8 严格解码；上限 64 KiB。
- 请求头：推荐 `Content-Type: text/plain; charset=utf-8`；缺少 `Content-Type` 时按 UTF-8 文本处理，其他媒体类型或非 UTF-8 字符集返回 415。
- 响应：`Content-Type: application/json; charset=utf-8`。

本地调用示例（先按上面的代码启动接口；`notice.txt` 需保存为无 BOM 的 UTF-8 文件）：

```powershell
curl.exe -i -X POST "http://127.0.0.1:8765/api/notifications" `
  -H "Content-Type: text/plain; charset=utf-8" `
  --data-binary "@notice.txt"
```

也可以直接在 PowerShell 中发送 UTF-8 字节：

```powershell
$body = [System.Text.Encoding]::UTF8.GetBytes(
    "请提交实验报告。`n截止时间为 2026 年 12 月 30 日下午 5 点。")
Invoke-RestMethod -Uri "http://127.0.0.1:8765/api/notifications" `
  -Method Post -ContentType "text/plain; charset=utf-8" -Body $body
```

成功导入返回 `201 Created`，`importedCount` 是本次新建的任务数：

```json
{
  "ok": true,
  "messageId": 1,
  "source": "http",
  "importedCount": 1,
  "createdTasks": [
    {
      "id": 1,
      "title": "提交实验报告",
      "dueAt": "2026-12-30T17:00",
      "priority": "medium",
      "status": "pending",
      "sourceType": "http"
    }
  ],
  "warnings": []
}
```

`createdTasks[].dueAt` 在通知没有截止时间时为 `null`。同一通知里如果只有部分任务因已存在而被跳过，仍返回 201 和实际新建的任务，`importedCount` 只统计新建任务，被跳过的任务写入 `warnings`，例如 `任务已存在，已跳过：提交实验报告`。

失败时返回统一结构，`error` 是稳定的错误代码，`message` 是可直接展示的中文说明：

```json
{
  "ok": false,
  "error": "no_new_tasks",
  "message": "没有可导入的新任务（任务均已存在）"
}
```

| 状态码 | `error` | 含义 |
| --- | --- | --- |
| 201 | — | 成功导入至少一条新任务 |
| 400 | `empty_notification` | 请求体为空或只有空白 |
| 400 | `invalid_utf8` | 请求体不是合法的 UTF-8 |
| 404 | `not_found` | 路径不是 `/api/notifications` |
| 405 | `method_not_allowed` | 方法不是 POST，响应带 `Allow: POST` |
| 409 | `no_new_tasks` | 解析出的任务当前仍全部存在，没有新任务可写入 |
| 413 | `payload_too_large` | 请求体超过 64 KiB |
| 415 | `unsupported_media_type` | 媒体类型不是 `text/plain` 或字符集不是 UTF-8 |
| 422 | `invalid_notification` | 无法解析出任务、存在歧义或导入校验失败，`message` 给出具体原因 |
| 500 | `internal_error` | 处理请求时发生未预期异常 |

接口只绑定 `127.0.0.1`，不监听 `0.0.0.0` 或局域网地址，其他电脑不能访问。对应的 `HttpClient` 端到端测试位于 `src/test/java/com/lifeflow/notification/NotificationHttpServerTest.java`，覆盖正常导入、重复请求、部分重复、非法输入、错误方法、仅回环监听、重复启停、停止后拒绝连接和并发重复请求。

## 成员 4 模块：提醒、统计、备份与导出

`DataLayer` 已经装配了提醒、统计、备份恢复和导出服务：

```java
ReminderService reminders = layer.reminderService();
ServiceResult<Reminder> created = reminders.createReminder(
        taskId, LocalDateTime.of(2026, 12, 30, 16, 0));
List<Reminder> remindersForTask = reminders.listReminders(taskId);
reminders.cancelReminder(created.getValue().getId());
List<DueReminder> due = reminders.claimDue(LocalDateTime.now());

TaskStatistics statistics = layer.statisticsService().snapshot();
layer.exportService().exportTasks(
        Path.of("lifeflow-tasks.csv"), layer.taskService().listTasks());
layer.exportService().exportStatistics(
        Path.of("lifeflow-statistics.csv"), statistics);

layer.backupService().backup(Path.of("lifeflow-backup.db"));
layer.backupService().restore(Path.of("lifeflow-backup.db"), true);
```

主界面上的三个入口：

- 选中任务后点击“提醒”，可以查看、新增或取消该任务的提醒。程序启动约 3 秒后进行第一次后台检查，之后每 30 秒检查一次；只对未完成任务的到期提醒弹窗，已完成任务的到期提醒会被自动取消。
- 点击“统计”打开统计概览，展示全部、待完成、已完成、已逾期、今日到期、7 天内到期、完成率和未设置截止时间，并列出按状态、优先级、负责人和具体任务查看的明细。
- 点击“导出”把主界面当前筛选结果导出为任务 CSV；“统计”窗口中的“导出统计 CSV”导出当前统计快照。

提醒与导出约束：

- 提醒只能设置在待完成任务上，同一任务同一时间不能重复设置。
- 数据库备份与恢复目前提供 `BackupService` 接口。恢复会替换当前数据库，调用 `restore(..., true)` 前必须由用户明确确认；恢复期间应关闭其他会写数据库的程序组件。
- 导出任务 CSV 包含任务 ID、标题、描述、课程、负责人、截止时间、优先级、状态、来源、创建时间和完成时间。
- CSV 使用 UTF-8 编码并带 BOM，字段内的逗号、引号和换行会按 CSV 规则转义。
- 导出仅写入用户选择的文件，不会修改数据库。

## 成员 2 模块：通知导入与负责人进度

主界面工具栏的“导入通知”（Ctrl+I）打开导入窗口：

1. 粘贴或输入通知原文；点击“粘贴并解析”会读取剪贴板，并把整段内容合并成一条待确认事项。
2. 手动输入时可点击“解析预览”；带提示的草稿会在“核对提示”列标为“待核对”。
3. 双击单元格修改标题、截止日期和时刻，选中后点击“标记已核对”清除提示。
4. 导入任务默认不关联课程，不再要求或自动猜测课程。
5. 检查默认负责人和优先级后点击“确认导入”。

最终生成的这一条事项会把完整通知原文写入“描述”，方便在预览表格或任务编辑窗口中查看、修改；多行描述框会根据内容自动增高，人工修改后的描述会在导入时保留。导入完成后，结果区域会显示成功数量、已创建任务、当前仍存在而被跳过的任务及原因。删除已有任务后可以重新导入同一通知；导入成功后主界面会自动刷新任务列表、统计卡片和筛选结果。

打开已有账号数据库时，系统会为以前由通知导入、描述仍为空且能在十秒内匹配到来源通知的任务补回原通知文本；已有非空描述不会被覆盖。

课程表和旧任务的课程信息暂时保留，用于兼容已有数据库；当前界面已移除课程筛选、任务课程列、统计课程分类、新建任务课程选择、导入自动匹配和课程管理入口。

解析器会优先保留明确的作业、实验报告、申报项目等主题，过滤“提交”“完成注意按时”等碎片；对于分字段通知，会读取“工作内容、主要任务、活动名称”等字段，并忽略联系电话、地点、人数、保障和报名方式等元数据。导入通知时，任何可识别的日期或时刻都会优先作为 DDL 候选，不要求出现“提交、截止”等动作词。支持“十六周 周五（12月25日）”等教学周与明确日期混写；带“DDL、截止时间、deadline”等显式标记的通知会直接从前文提取任务名称；活动通知会生成完整草稿并尽量提取开始时间。

统计窗口的“负责人进度”页签展示每位负责人的总任务、待完成、已完成、逾期和完成率；导出任务 CSV 或统计 CSV 时，只要最终文件已经存在，就会先询问是否覆盖。

## 演示数据

管理员：

```text
用户名：demo-admin
密码：Admin123
```

普通成员：

```text
用户名：demo-member
密码：Member123
```

演示数据包括两门课程、两项任务和一条提醒。

## 目录结构

```text
db/
  schema.sql
docs/screenshots/  界面预览截图
src/main/java/com/lifeflow/
  ApplicationRuntime.java 提醒调度与本机 HTTP 接口的程序生命周期
  backup/       SQLite 数据库备份与恢复
  common/       业务异常和泛型结果
  model/        实体与枚举
  database/     SQLite 连接、初始化和事务
  dao/          Repository 接口与 JDBC 实现
  export/       任务与统计 CSV 导出
  parser/       任务草稿模型与中文日期/通知解析
  notification/ 消息哈希、通知导入服务与本机 HTTP 接口
  reminder/     提醒服务与到期认领
  statistics/   任务统计快照
  service/      登录、课程和任务业务服务
  ui/           Swing 界面、登录、任务表单、通知导入、提醒与统计
  DataLayer.java 模块装配入口
src/test/java/com/lifeflow/
  ApplicationRuntimeTest.java
  backup/BackupServiceTest.java
  MemberOneIntegrationTest.java
  MemberFourIntegrationTest.java
  ui/DraftEntryTest.java
  ui/UiSupportTest.java
  MemberThreeIntegrationTest.java
  notification/MessageHashTest.java
  notification/NotificationHttpServerTest.java
  parser/MessageParserTest.java
  parser/TaskDraftTest.java
```

## 界面预览

| 登录 | 主界面 |
| --- | --- |
| ![登录](docs/screenshots/login.png) | ![主界面](docs/screenshots/main.png) |
| **新建任务** | **导入通知** |
| ![新建任务](docs/screenshots/task-dialog.png) | ![导入通知](docs/screenshots/import-notification.png) |
| **导入结果** | **统计概览（负责人进度）** |
| ![导入结果](docs/screenshots/import-result.png) | ![统计概览](docs/screenshots/statistics.png) |
| **任务提醒** | |
| ![任务提醒](docs/screenshots/reminder.png) | |

## 模块边界

成员 1 负责数据库、模型、DAO、登录和任务持久化。

其他成员：

- 成员 2 已完成基于 Service 接口的 Swing 页面，并在第二轮补充通知导入、负责人进度和 CSV 覆盖确认。
- 成员 3 已完成 `parser/`、`notification/` 的解析、消息导入和本机 HTTP 通知接口。
- 成员 4 已完成 `reminder/`、`statistics/`、`backup/`、`export/` 的提醒、统计、备份恢复和导出。

修改数据库字段时，应先更新 `db/schema.sql`、模型、Repository 和测试。

## Git 建议

```text
main                         稳定可运行版本
feature/ui                   Swing 界面
feature/deadline-parser      日期与通知解析
feature/reminder-statistics  提醒、统计和导出
```

第一轮成员分工已经完成。第二轮与第一轮相同，由四名成员各自创建自己的分支、各自提交
自己的 PR，共四个成员 PR；每名成员一次完成自己名下的全部后续事项。四名成员的第二轮
PR 全部验收后再进入最终交付。成员任务、提交要求和后续返工记录统一写在
[最终提交与返工说明](docs/final-submission.md)中。

每个功能分支合并前至少运行：

```bat
mvnw.cmd test
```

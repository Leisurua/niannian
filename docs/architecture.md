# 系统架构与数据流

念念的 Android 与 Windows 客户端共享家庭关系、授权和业务记录。FastAPI 处理在线请求，worker 消费持久任务。两者使用同一套 Python 业务服务，部署时可分别启动。

```mermaid
flowchart TB
    A[Android 老人端与家属端] -->|REST / WebSocket| API[FastAPI]
    W[Windows 双端] -->|REST / WebSocket| API
    API --> S[家庭、授权与业务服务]
    S --> DB[(PostgreSQL + pgvector)]
    S --> F[(私有对象存储)]
    DB -->|待处理任务| Q[后台 worker]
    Q --> S
    S -->|按配置和授权调用| M[模型与通知服务]
    G[可选 GPU worker] -->|领取形象制作任务| DB
    G --> F
```

## 从一次操作看各端如何协作

### 长辈问「上次去公园带了什么」

手机将语音转成文字，通过已认证的 WebSocket 发送。后端校验当前家庭和记忆授权，只检索仍可用的内容。调用模型前、回复发布前都要复核依赖。老人端取得结果后播放声音，数字人的口型跟随实际播放状态。详细流程见 [AI 与会话](ai.md)。

### 家属设置提醒，长辈稍后完成

家属端保存提醒规则，服务端按时区和日期管理每次执行。老人端缓存获准的提醒，离线反馈暂存于本机。恢复连接后按同一次执行同步，服务端进行幂等检查。家属端刷新时读取实际反馈，不能因提醒时间已过就推断长辈已经完成。

### 长辈求助，家人确认

屏幕按钮、明确语音和已配对的 BLE 按键共用求助接口。后端校验联系人和授权，记录关注事件并派发通知。家属端在鉴权后打开详情并提交处理结果，长辈端读取事件进度。通知渠道只负责传送，家属的确认与解决需要本人操作。

## 进程和依赖

| 位置 | 当前职责 |
| --- | --- |
| `backend/app/main.py`、`__main__.py` | API 路由、脱敏错误、请求编号；Windows 兼容的启动入口 |
| `backend/app/modules/auth`、`family`、`consent` | 登录会话、家庭与成员、分项授权及撤回 |
| `backend/app/modules/account` | 本人 ZIP 导出、账户删除回执、worker 文件清理、备份期限和供应商副本核验 |
| `backend/app/modules/avatar` | 本人照片制作授权、千问/豆包立绘、抠图构图、THA3 任务、预览确认和资源清理 |
| `backend/app/modules/memory` | 候选/确认、照片、检索、索引失效与清理 |
| `backend/app/modules/conversation`、`voice` | 在线对话、声音选择、受控摘要与主动邀请 |
| `backend/app/modules/weather`、`report` | 城市天气查询、授权统计与周报聚合 |
| `backend/app/modules/reminder` | 周期/时区、执行记录、在线与离线反馈 |
| `backend/app/modules/safety`、`signal`、`notification` | 确定性规则、关注事件、授权通知与偏好 |
| `backend/app/modules/device`、`message`、`audit` | 设备注册与登录绑定、持久化家庭文字留言及回执；安全与幂等元数据审计 |
| `backend/app/platform` | 配置、数据库、公共授权、分页、S3 与 task/outbox |
| `backend/app/ai`、`integrations` | 编排和供应商无关 DTO；默认 Mock，文字 LLM 可配置 OpenAI 兼容服务 |
| `backend/app/worker` | 调度、租约、重试、索引/摘要/通知/清理任务 |

路由只处理通信和输入；服务/查询检查家庭、成员、主体、角色、授权和资源状态。跨领域调用公开服务，不能依赖其他领域的私有模型或仓储。没有实现的业务不设空模块。

## 客户端和交互

Android 采用 Kotlin、Compose、ViewModel/StateFlow。只保留 `app-elder`、`app-family`、`shared` 三个 Gradle 模块。共享库按 `data`、`core` 和各 `feature` 分包，网络、登录刷新和业务 Gateway 共用；老人端拥有本地提醒调度，家属端声明后台收件与通知权限。

| 客户端 | 当前界面/交互 |
| --- | --- |
| Android 老人端 | 个人账号注册与登录、输入家庭配对码并确认入家、授权/撤回、家庭记忆与照片、提醒反馈、语音/文字对话及回顾、基础 2D 数字人与播放状态联动、主动邀请设置确认；家庭留言、回复和已读 |
| Android 家属端 | 个人账号注册与登录、建家与分享配对码、成员权限、记忆录入和确认、提醒管理、获准摘要、主动邀请设置提议、应用内通知及已读/偏好、关注事件确认/人工联系记录/误报/解决与历史、本人联系人和逐人授权；家庭留言收发与回执 |
| Windows 家属端 | 家人声音录制、代录与本人授权发布；登录、建家/列表和邀请、设备注册、留言收发与回执、自动刷新、令牌续期及退出 |
| Windows 老人端 | 文字 AI 聊天、音色选择、云端音频播放及语音授权；登录、接受邀请/选择家庭、设备注册、大字留言与快捷回复、自动接收、令牌续期及退出 |

### Android 共享状态

- **会话与形象**。首页和设置共用 `ConversationPanel`。`ConversationModel` 根据收音、等待和实际播音驱动柿子形象。照片形象由 `AvatarGenerationModel` 跟踪任务，本人预览确认后由 `AvatarPack` 校验，`AvatarStorage` 加密保存，`AvatarModel` 复核肖像授权。详见 [THA3 接入](deployment.md#tha3-自定义陪伴形象)。
- **首页与留言**。家属端按所选长辈读取获准内容。切换家庭、转入后台或授权变化时清除敏感展示，返回后重新核对。首页和留言页共用 `MessageModel`，避免重复注册和轮询。
- **通知与进度**。`NotificationModel` 同步处理历史。家属端通过 JobScheduler 定期补拉，系统通知只携带最小路由信息，点击后重新鉴权。需要及时送达时可配置[外部通知](deployment.md#外部关注通知默认关闭)。

### Windows 与跨端通信

Windows 用 Tk 和标准库 HTTP；`windows/src/niannian_desktop` 共用登录状态、错误解析、分页、服务器地址设置和工作线程队列。工作线程不读取 Tk 变量，结果在 UI 线程消费。可选 API 以运行服务器 `/openapi.json` 检测，不能用测试服务器的接口宣称主后端已支持。

家庭留言由 REST 前台轮询同步，不依赖 Mock 推送或 worker。发送时按当前家庭角色确定接收成员并持久化；回执按成员共享，同一成员换设备仍可补拉。客户端接收内容后确认 RECEIVED，用户点击确认后才标记 READ。不同于 AI 会话，家人主动发送的留言正文保存在数据库；访问和留存边界见 [security](security.md)。

## 已采用的重要决定

- 两个原生 Android 应用，共享必要代码；不引入跨端框架或多余 Gradle 模块。
- Python 3.12、FastAPI、Pydantic v2、异步 SQLAlchemy 2、psycopg、Alembic；保持模块化单体，API 和 worker 分进程。
- PostgreSQL 是事实源，pgvector 与业务数据共享家庭/授权边界，不另建向量服务。表和迁移见 [database](database.md)。
- 二进制照片使用私有 S3/MinIO。上传短期签名；下载签名指向每次鉴权的 API 代理，不能绕过撤权。
- AI 通过 DTO、能力和固定错误边界接入，业务不使用供应商 SDK 类型。模型只提建议/候选，确定性代码决定权限和副作用，见 [ai](ai.md)。
- APScheduler + PostgreSQL task/outbox，保留幂等键、租约、有限重试和死信，不增加消息队列。

老人端设备化能力包括受管 kiosk、本地语音与人员接近唤醒，以及经配对的 ESP32-C3 按钮。唤醒和设备权限由客户端处理，BLE 按键复用后端主动求助服务。设备要求、配对和恢复入口见部署说明。

## 后台任务和状态一致性

worker 每 15 秒运行维护周期，同进程最多一维护周期，合并迟到触发；每周期最多处理 20 个任务。同一 worker 另有每轮间隔 1 秒的轻量通知派发循环，只领取 `NOTIFICATION_DISPATCH`，不等待记忆索引或全量维护；依赖失败后间隔退至 15 秒。两个循环共用 outbox 租约和幂等规则。task/outbox 的唯一业务键去重，30 秒租约可回收，单任务 20 秒上限，最多 5 次尝试，指数退避最高 300 秒，耗尽进入 DEAD。

照片生成由同一后端的 `--avatar` worker 顺序处理，每 5 秒续租并复验授权。图像请求与本地处理各有独立超时；每任务只尝试一次，避免未知结果或进程重启自动重复付费请求。生成完成保持 READY，只有本人确认后才 ACTIVE；失败和取消复用现有文件清理任务。

API 和 worker 共享事务/领域规则。索引、摘要和通知写回须复验源记录、版本、当前授权和租约；撤回/删除先不可读，再异步清理，旧任务不能恢复内容。通知与事件同事务入队，Mock SENT 不能解释为真实送达。

业务服务、WSS 与后台派发都独立校验权限。权限、缓存、保留期和删除边界只在 [security](security.md) 完整维护。

关注通知复用现有 outbox/worker：Mock 保持可演示；显式启用时使用 ntfy HTTPS 推送及 Twilio SMS/Voice，详情见 [部署](deployment.md)。联系人、通知和事件处理均由确定性代码检查权限与授权。

后端 `weather` 提供 Open-Meteo 城市搜索和公共城市编号天气查询，Windows 双端复用共享面板；Android 保留现有直连天气客户端。`report` 提供授权指标采集、日期范围统计和实时固定模板周报，复用家庭、提醒和关注权限；最小轮次指标持久化，报告每次读取重新聚合。Android 双端有周报入口和本人统计开关，Windows 双端通过共享 API 读取。统计口径见 [ai](ai.md)。

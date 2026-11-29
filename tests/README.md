# 测试

后端单元测试在 `backend/tests/unit`，数据库/API/worker 测试在 `backend/tests/integration`；`tests/security` 检查脱敏与源文件隐私，Windows 测试在 `windows/tests`，Android 测试在 `android/shared/src/test`。

使用 `python scripts/verify.py test <测试路径>` 或 `windows`、`android <Gradle任务>` 选择关联范围。登录鉴权、家庭隔离、撤权、照片访问、提醒幂等和通知租约/重试检查继续保留。

集成测试统一使用 `TEST_DATABASE_URL`：显式配置 PostgreSQL/psycopg、数据库名以 `_test` 结尾、不带连接查询参数。测试会清空该库；先在该测试库执行 `alembic upgrade head`，再运行：

```powershell
python scripts/verify.py integration backend/tests/integration/test_auth_family_consent.py
python scripts/verify.py integration backend/tests/integration/test_photos.py
python scripts/verify.py integration backend/tests/integration/test_notifications.py
```

照片测试默认使用明确标记的 Mock 对象存储。真实 MinIO 检查 `test_photo_storage.py` 另需 `TEST_STORAGE_CONFIG` 指向本地 JSON：`endpoint` 为 `http://127.0.0.1:59003`，`bucket` 为独立的 `niannian-test`，以及测试专用 `access_key`、`secret_key`。凭据文件不得提交；没有这些依赖时真实存储检查会跳过，不能视为通过。

APK 隐私检查按需执行：构建两个 Demo Debug APK 后设置 `NIANNIAN_REQUIRE_APKS=1`，运行 `python -m unittest discover -s tests/security -p test_artifact_scan.py`。不要求全部变体，不在每次 Python 测试中扫描旧 APK 或整个 Git 历史。

## Android 核心业务实机验证（2026-10-20）

使用 Android 12 / MIUI 真机、老人端与家属端独立 Demo Debug 测试包，连接本地 API、worker、PostgreSQL 和真实 MinIO；账户、记忆及图片均为虚构测试数据，原有应用与数据保留。

- 登录与家庭：双端 Demo 登录、家属创建家庭、生成长辈邀请、长辈核对并确认加入；加入家庭不会自动开启数据授权。
- 提醒闭环：家属端创建一次性喝水提醒，长辈端读取并反馈完成，家属端查看反馈；三条测试提醒最终各只有一条已完成执行记录，重复同步未产生重复记录。
- 离线与重启：移除 USB API 转发模拟断网，长辈端保存完成反馈；结束进程并在断网状态重启后记录仍在，恢复转发后成功同步到服务端。
- 本机通知：测试应用后台运行被系统禁止时，闹钟进入阻止队列；经用户授权放行该独立测试包后，在家属端前台、长辈端后台时观察到真实提醒通知，点击可进入长辈端并完成反馈。
- 家庭记忆：通过 API 预置待确认候选，家属端在获得授权后读取、人工确认并从已确认列表打开；候选不会自动进入默认事实列表。
- 私有照片：合成图片经真实 MinIO 上传、确认及鉴权下载；家属端系统文件选择器上传和照片显示通过。
- 授权与隔离：以测试长辈身份通过 API 授予、撤回家庭记忆授权；未授权家属及非家庭成员读取记忆、申请照片下载均返回 404；撤回后旧照片链接失效，家属端刷新清除已加载内容。

实机发现并修复 Android 12 对带 `+00:00` 时间戳的解析兼容问题，恢复提醒缓存更新及完成反馈同步；本机提醒改为按实际待提醒时间与缓存到期时间调度，避免每分钟后台轮询。共享模块 87 项单元测试通过，双端 Demo Debug 构建成功。

本轮未验证真实 LLM/ASR/TTS、真实语音或跨 Android 版本兼容；当前对话仍为 Mock。后台通知依赖系统权限和非精确闹钟，不保证准点送达；运行要求见 [部署说明](../docs/deployment.md#android)。截图、设备标识、本机配置、令牌和调试日志不随本次提交上传。

## Android 语音实机验证（2026-10-22）

Android 12 / MIUI 真机使用独立 Demo Debug 包及虚构账号连接本地 dev 后端，原有应用和数据保留。真实 DeepSeek 文字连续对话通过；系统中文 TTS、重播、慢速朗读和播放中停止通过，用户已确认扬声器声音正常。拒绝麦克风时仍可打字；本人 VOICE 授权确认、播放中通过 API 撤权停止已验证。修复首页聊天未挂接设备语音、自用授权漏掉 VOICE，以及清理会话后家庭绑定未恢复的问题。

ASR 的麦克风权限和系统服务已启动，但本机小米引擎报 `connect failed ret=-13`，本轮未取得有效识别结果，不能宣称语音输入全链路通过。应用提示不可用并保留文字入口；系统语音服务的数据处理边界见 [安全说明](../docs/security.md)。Android 共享测试 105 项、后端会话/LLM 单元测试 113 项及独立测试库会话集成测试 8 项通过，双端测试 APK 构建成功。

## Android 局域网与真实模型验证（2026-10-26）

使用当前本地代码、Android 12 / MIUI 真机和独立 LAN Debug 包，保留已有应用与数据。手机与电脑通过同一 Wi-Fi 联机，USB 仅用于安装和操作设备；测试时 ADB reverse 列表为空，服务端 TCP 对端确认为手机 Wi-Fi IP。双端通过设置中的私有 IPv4 服务地址登录并读取家庭信息，长辈端 WebSocket 收发成功。

后端使用本机受保护配置的 `deepseek-flash`，手机显示真实 AI 模式；连续两轮计算与指代追问分别返回 43 和 86，上下文连续。密钥仅由后端加载，未写入 APK、源码或调试日志。本轮不包含真实 ASR、TTS 或照片上传验收。Android 共享测试 105 项通过，双端 APK 构建、源码隐私检查及两个 LAN APK 的隐私扫描通过。局域网运行步骤见 [部署说明](../docs/deployment.md#android)。

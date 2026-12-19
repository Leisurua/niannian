# 测试方法与验证记录

[项目首页](../README.md) · [现场演示步骤](../docs/roadmap.md#真实陪伴主线) · [环境配置](../docs/deployment.md)

## 本地回归范围

2026 年 12 月 19 日，期末整理前的本地检查使用 Windows、Python 3.12 和 JDK 21。以下结果只对应所列范围。

| 检查 | 结果 | 验证边界 |
| --- | --- | --- |
| 后端单元、Windows 客户端、隐私与双端 APK 扫描 | 609 项通过，1 条警告 | 未运行 PostgreSQL 集成套件 |
| Android 共享模块 | 196 项通过，无跳过 | JVM 单元测试 |
| Android Demo Debug 构建 | 老人端与家属端均成功 | 老人端另加中文模型重新构建，核对模型文件与许可证。未在手机上验收该包 |

未将历史集成测试、模拟器或真机结果叠加到上述数字。现场演示以实际连接的服务、设备和账号为准。

## 以前在哪些环境验证过

| 环境 | 已观察到的结果 | 解释结果时需注意 |
| --- | --- | --- |
| Android 12 / MIUI 真机，2026 年 10 月 | 家庭配对、私有照片、提醒及屏幕求助处理。局域网下真实 DeepSeek 连续两轮文字对话，系统朗读、重播和停止 | 早期小米系统识别曾连接失败，拒绝权限时仍可打字。不同日期的测试使用不同包 |
| Pixel 7 模拟器，2026 年 11 月 | 断网重启后提交提醒反馈，联网重复同步仍只有一条完成记录。另验证周报、小游戏、账户管理、桌面恢复与虚拟 BLE 外设 | 模拟器不验证实际麦克风、平板开机行为或实体按键 |
| Windows、WSL2 和隔离服务，2026 年 12 月 1 日 | 后端集成 247 项通过，使用 PostgreSQL、真实 MinIO 和本地 BGE。另验证 Windows 成员管理、HTTPS/WSS 两轮模型对话和隧道断线恢复 | 当时使用虚构数据与本机服务。目标公网部署需另核对 |
| Android 真机，2026 年 12 月 | 真实语音对话、打断、重播、照片形象制作。另有 Android 17 的提醒稍后与语音完成、默认口型、近距离触发、离线唤醒、Windows 留言已读和私有 ntfy 锁屏送达记录 | 定期后台收件曾被系统冻结。实际电话接通、指定平板、实体 BLE 按钮和真实家人录音仍无完整验收结论 |

## 复现本地检查

在[已配置的 Python 环境](../docs/deployment.md#本地后端)中，从仓库根目录使用 PowerShell。先构建 APK，再运行要求 APK 存在的隐私检查。

```powershell
python scripts/verify.py android :shared:testDebugUnitTest :app-elder:assembleDemoDebug :app-family:assembleDemoDebug
$env:NIANNIAN_REQUIRE_APKS = "1"
python scripts/verify.py test backend/tests/unit windows/tests tests/security
Remove-Item Env:NIANNIAN_REQUIRE_APKS
```

- 仅检查 Windows 时使用 `python scripts/verify.py windows`。仅修改一个模块时，可给 `test` 传入对应文件路径。
- 默认构建不会自动下载中文模型。验证本机转写和离线唤醒前，按[离线待机与提醒](../docs/deployment.md#离线待机与提醒)传入模型目录。
- 真机演示请使用虚构家庭，分别观察两端界面和服务端结果。尤其要区分设备收到通知、家人主动确认和实际解决。

## 数据库与真实依赖

**集成测试会清空指定测试库。** 只使用独立、可丢弃的 PostgreSQL/pgvector 数据库。不要指向课程演示库、开发库或留有家庭资料的数据库。

1. 在专用终端配置 `TEST_DATABASE_URL`。驱动使用 `postgresql+psycopg`，库名以 `_test` 结尾，URL 不含查询参数。
2. 确认目标库后，将该终端的 `DATABASE_URL` 指向同一个测试库。在 `backend/` 下执行 `python -m alembic upgrade head`，随后返回仓库根目录。
3. 选择需要的集成范围。验证完整套件时传入 `backend/tests/integration`。

```powershell
python scripts/verify.py integration backend/tests/integration/test_auth_family_consent.py
python scripts/verify.py integration backend/tests/integration/test_photos.py
python scripts/verify.py integration backend/tests/integration/test_notifications.py
python scripts/verify.py integration backend/tests/integration/test_messages.py
```

| 额外依赖 | 如何启用 | 重点核对 |
| --- | --- | --- |
| 真实 MinIO | `TEST_STORAGE_CONFIG` 指向本机私有 JSON，包含 `endpoint`、`bucket`、`access_key`、`secret_key`。使用 `http://127.0.0.1:59003` 和独立桶 `niannian-test` | `test_photo_storage.py` 的上传、鉴权访问、撤权和删除 |
| 本地 BGE | `TEST_EMBEDDING_MODEL_PATH` 指向[已下载的模型](../docs/deployment.md#本地家庭记忆语义检索) | `test_semantic_memory.py` 的同义提问、无匹配、索引重建、推理中撤权与家庭隔离 |

未提供相应依赖时，真实存储或语义检索用例可能跳过。记录结果时单独注明跳过范围，凭证和测试家庭资料不进入仓库。

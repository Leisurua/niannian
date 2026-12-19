# 运行与部署

从仓库根目录开始。首次演示建议选 **USB 双端联调**，先打通账号、家庭、提醒和留言。需要使用真实模型时，再切换到开发环境。

| 目标 | 服务端配置 | 客户端与限制 |
| --- | --- | --- |
| USB 双端联调 | `APP_ENV=test`、`AUTH_MODE=password`、`PROVIDER_MODE=mock` | [Android QA 包](#android)，两个虚构个人账号。回环端口 18193，聊天使用 Mock |
| 体验演示账号 API | `APP_ENV=demo`、`AUTH_MODE=demo` | 通过本机 `/docs` 体验内置身份，默认端口 8000 |
| 接入真实模型 | `APP_ENV=dev`、显式配置 [LLM](#真实-llm-文字联调) | 个人账号模式需 HTTPS，参见[无线家庭配对](#无线家庭配对)。密钥只放服务端 |
| 多设备长期联机 | [Linux 服务端](#linux-服务端) | [Android](#android) 和 [Windows](#windows) 使用同一服务地址 |

**按需配置** · [语义检索](#本地家庭记忆语义检索) · [照片形象](#tha3-自定义陪伴形象) · [离线语音](#离线待机与提醒) · [家人音色](#家人音色联调) · [外部通知](#外部关注通知默认关闭) · [故障排查](#常见问题与开发检查) · [账户运维](#账户生命周期运维)

## 本地后端

### 1. 准备运行环境

需要 CPython 3.12 和 Docker Compose v2。Android 构建另需 JDK 17 或 21、SDK 35 和 Build Tools 35.0.0。以下为 Windows PowerShell 命令。

先确认本机 5432、9000、9001 端口可用。已有开发数据时，请使用独立的 Compose 项目名和空数据卷，避免对旧家庭库执行迁移。下例使用 `niannian-final`，后续管理容器时沿用该项目名。

```powershell
python -m venv .venv
.\.venv\Scripts\Activate.ps1
python -m pip install -r backend/requirements.lock -r requirements-ci.txt
docker compose -p niannian-final -f infra/docker-compose.yml up -d
docker compose -p niannian-final -f infra/docker-compose.yml ps -a
```

### 2. 配置本地连接

确认 PostgreSQL 和 MinIO 就绪，初始化桶的任务正常退出。按 [.env.example](../.env.example) 创建根目录 `.env`，填入本机配置：

```dotenv
DATABASE_URL=postgresql+psycopg://nianian:nianian-dev-only@127.0.0.1:5432/nianian
PUBLIC_BASE_URL=http://127.0.0.1:8000
S3_ENDPOINT=http://127.0.0.1:9000
S3_BUCKET=nianian-private
S3_ACCESS_KEY=minioadmin
S3_SECRET_KEY=nianian-dev-only
```

另用 `python -c "import secrets; print(secrets.token_hex(32))"` 生成本机值，写为 `.env` 中的 AUTH_SIGNING_KEY。该文件不提交。API 与 worker 使用相同签名密钥、APP_ENV 和数据库/存储配置。上述数据库与存储默认凭据只用于本机演示。

### 3. 启动 API 和后台任务

下面以 USB 双端联调为例。两个终端都从仓库根目录开始，使用同一个虚拟环境、数据库和签名密钥。先在终端一执行迁移并启动 API。

```powershell
.\.venv\Scripts\Activate.ps1
$env:APP_ENV = "test"
$env:AUTH_MODE = "password"
$env:PUBLIC_BASE_URL = "http://127.0.0.1:18193"
cd backend
python -m alembic upgrade head
python -m app --port 18193
```

在终端二启动 worker。它负责索引、摘要、通知派发和清理任务。

```powershell
.\.venv\Scripts\Activate.ps1
$env:APP_ENV = "test"
$env:AUTH_MODE = "password"
$env:PUBLIC_BASE_URL = "http://127.0.0.1:18193"
cd backend
python -m app.worker.main --serve
```

### 4. 确认服务就绪

打开 [就绪检查](http://127.0.0.1:18193/health/ready) 和 [交互式接口](http://127.0.0.1:18193/docs)。就绪后继续 [Android 安装与配对](#android)。

| 现象 | 先检查什么 |
| --- | --- |
| `/health/live` 正常，`/health/ready` 返回 503 | 数据库、迁移版本、私有存储和 worker 心跳。worker 刚启动时等待首轮心跳 |
| 就绪但任务显示 degraded | 检查 `task_outbox` 的 DEAD、重试和积压数量。`/metrics` 提供无用户及路径标签的指标 |
| 手机连接失败 | 核对 USB 反向转发、手机保存的地址和 API 实际端口。双端应连接同一环境 |
| 能访问接口但无法登录 | 检查登录方式。个人账号和演示账号不能混用 |

需要演示内置身份时，在两个终端统一改为 `APP_ENV=demo`、`AUTH_MODE=demo`，把上述端口和地址统一改为 8000。内置标识有 `demo-child`、`demo-elder`、`demo-caregiver` 和 `demo-other`。家庭关系与授权仍需通过业务接口创建。

容器内可执行 `python -m app.worker.main --healthcheck` 检查心跳，`--once` 可执行一次维护周期。

APP_ENV 从进程环境选择 dev/test/demo，应用读取 `backend/config/<环境>.env`，再加载忽略提交的根 `.env`；环境变量优先。demo 要求 demo_data=true 且 provider_mode=mock、Embedding 为 Mock；test 禁止真实外部 LLM，但允许显式启用本地 Embedding 做离线验证。填入供应商密钥不会自动启用真实 AI。

## 真实 LLM 文字联调

请只使用虚构资料和独立数据库。先完成迁移并配置签名密钥，在 API 和 worker 两个终端中统一切换到 `APP_ENV=dev`，确认 `DEMO_DATA=false`。从 USB 测试环境切换时，注意终端里的 `AUTH_MODE` 和 `PUBLIC_BASE_URL` 依然有效。

- **使用个人账号**。保留 `AUTH_MODE=password`，按[无线家庭配对](#无线家庭配对)配置 HTTPS 公共地址，手机也要改为相应的受信任地址。开发环境的个人账号模式不接受 HTTP 回环地址。
- **仅验证模型接口**。可用 `AUTH_MODE=demo` 和本地回环地址，使用虚构演示身份验证请求与回复。

将下列聊天配置加入根目录 `.env`。返回 test 或 demo 环境前，要移除真实模型配置或显式设置 `LLM_PROVIDER=mock`。

```dotenv
PROVIDER_MODE=mock
LLM_PROVIDER=openai_compatible
LLM_BASE_URL=https://api.deepseek.com
LLM_MODEL=deepseek-flash
LLM_THINKING=disabled
LLM_API_KEY=替换为本机密钥
LLM_TIMEOUT_SECONDS=20
```

示例沿用项目联调时的模型标识，请按实际服务账号可用的模型填写。URL 是 API 基址，程序自动追加 `/chat/completions`。`LLM_THINKING=disabled` 会发送 `thinking: {"type":"disabled"}`，关闭默认深度思考以减少日常聊天等待；回复保持 JSON 模式。[官方模型说明](https://api-docs.deepseek.com/quick_start/pricing/)、[请求参数](https://api-docs.deepseek.com/api/create-chat-completion/)。

密钥仅放在后端忽略提交的 `.env` 或环境变量，不能放进 Android。保存后重启 API/worker，使缓存的配置重新加载；配置缺项时拒绝启动，不静默回退到 Mock。切换其他兼容供应商时修改 URL/模型，并移除不受其支持的 `LLM_THINKING`；保持 HTTPS、Bearer 鉴权及 `response_format={"type":"json_object"}` 支持。

`LLM_PROVIDER` 只控制聊天；登录方式由 `AUTH_MODE` 选择，Embedding、语音和推送不会随 LLM 升级。demo/test 环境禁止真实 LLM。当前已用隔离 PostgreSQL 库的虚构账户验证登录、家庭关系、WebSocket 两轮真实回复、上下文衔接和结束会话，不持久化逐字稿；这不代表 Android 真机或正式部署验收。真实敏感数据使用前仍需确认供应商留存与训练策略。

Linux Compose 从忽略提交的 `infra/linux/.env` 读取同一组 LLM 配置。保存后执行当前部署模式对应的部署脚本，使 API 和 worker 重新加载配置。

自定义启动器设置的环境变量优先于 `.env`。若已配置 DeepSeek 但连接后仍显示 Mock，请检查启动器是否写死 `LLM_PROVIDER=mock`，移除该覆盖后重启 API 和 worker。

Android 老人端用个人账号登录并加入家庭，点击“开始聊天”，输入文字后发送。连接后的聊天卡片显示“AI 对话”或“Mock 演示”；成功回复后可继续第二轮，停止会取消等待，失败可重新编辑上一条。断线不会自动重发，重连后需重新说明话题；回顾仍需单独授权。

含 Vosk 中文模型的老人端在本机转写，普通包使用设备的中文识别服务。回复使用系统 TTS，无须配置后端 ASR/TTS 密钥。在“用于我与念念的交流”中允许语音处理，再点“点击说话”并允许麦克风。看到“您说，我在听”后开始说话，说完等自动识别或点“说完了”，转写自动提交现有 LLM，回复显示并朗读。“停止”取消当前识别、请求或播放。“打断并说话”停播后开始新输入。支持“再说一遍”“说慢一点”“关闭朗读”，音量使用手机音量键。识别、朗读或权限不可用时保留文字入口，数据边界见 [安全说明](security.md)。真实语音对话、打断和重播的真机验收见 [路线图](roadmap.md#真实陪伴主线)，设备引擎兼容性按目标机型核查。

## 在线主动陪伴

家属在“主动陪伴与会话回顾”读取当前设置，提出时间窗、每日上限（0 关闭，最多 3 次）和免打扰；长辈读取并确认同一设置版本后生效。API 与 worker 都须运行，长辈保持聊天连接，距最近互动或上次邀请至少 30 分钟才可触发。离开聊天页、断网或进入后台不会自动开启新会话。

Android 与 Windows 静默显示邀请。点击“聊一会儿”后调用当前配置的模型，朗读沿用本人 VOICE 授权及现有开关；未授权或关闭朗读时继续展示文字。“暂时不聊”结束本次邀请，“今天少打扰我”暂停当日主动邀请，必要提醒仍独立工作。邀请不自动开启麦克风；后续说话仍点击语音入口。邀请 5 分钟内有效，设置变化或重复点击会拒绝，仍可直接发起普通交流。该流程不要求额外供应商或新增数据库迁移。

Windows 连接状态显示服务端报告的真实聊天或 Mock 模式，回答下方显示服务端提供的来源。Android 和 Windows 的聊天输入均可用“刚才聊了什么”查看本次获准回顾。

## 本地家庭记忆语义检索

使用 [BGE 中文模型](https://huggingface.co/BAAI/bge-small-zh-v1.5)和 FastEmbed CPU 推理，无需 API 密钥。先在项目根目录安装依赖并下载固定版本的公开 ONNX 权重和分词器（约 100 MB）；此命令只下载公共模型，不上传项目数据：

```powershell
.\.venv\Scripts\python.exe -m pip install -r backend/requirements.lock
$env:PYTHONPATH = "backend"
.\.venv\Scripts\python.exe -m app.integrations.embedding --download artifacts/embedding/bge-small-zh-v1.5
```

根 `.env` 设置 `EMBEDDING_PROVIDER=local`、`EMBEDDING_MODEL_PATH=模型目录的绝对路径`，重启 API 和 worker。两者必须读取相同文件；运行时 `local_files_only=True`，不下载、不外发输入。模型缺失、超时或非法向量会失败，不回退为 Mock；会话沿用无可用记忆兜底，索引任务按现有 outbox 重试/DEAD 处理。可设置 `EMBEDDING_THREADS=2`、`EMBEDDING_TIMEOUT_SECONDS=8`（上限 10 秒）、`EMBEDDING_MIN_RELEVANCE=0.5`。默认演示配置仍为 Mock，`LLM_PROVIDER` 与向量模式独立。

启用本地 Embedding 后，新获准统计轮次自动使用同一个 BGE 模型识别周报主题，无需另开服务。周报保留固定主题标签，按不同会话合并；原文与向量不落库。报告会分别显示语义、规则和推理失败回退的轮数，历史数据不会补录；分类前后均检查本人互动统计授权。

首次启用后，worker 每 15 秒扫描一批最多 100 条源记忆，自动补建获准的当前模型索引；未补建完成的旧 Mock 向量不参与新检索。每轮最多执行 20 项后台任务，大库需要多个周期；可用 `python -m app.worker.main --once` 执行一次。只读查询不改变记忆确认状态，也不会自动为老人授权；必须有本人对自己的相应 scope 显式授权。

Linux Compose 在 `infra/linux/.env` 增加 `APP_ENV=dev`、`EMBEDDING_PROVIDER=local`、`PRELOAD_EMBEDDING_MODEL=true`，再执行现有部署脚本重建镜像；构建时下载模型，API/worker 共同读取镜像中的 `/srv/niannian/models/bge-small-zh-v1.5`，运行时可离线。模型文件不进入 Git，更新后必须重启进程。

真实模型验证设置 `TEST_EMBEDDING_MODEL_PATH` 为本地目录，并沿用独立 `TEST_DATABASE_URL` 执行 `python scripts/verify.py integration backend/tests/integration/test_semantic_memory.py`。该测试覆盖三种医院陪同问法、无匹配、旧索引重建、查询/索引推理中撤权以及会话重播失效；不设置模型目录时明确跳过。

## THA3 自定义陪伴形象

手机流程为“选择照片 → 查看处理服务并授权 → 千问/豆包生成动漫立绘 → 服务端抠图、定位脸部并整理尺寸 → GPU THA3 → 下载四态预览 → 确认启用”。默认关闭，未配置时继续使用默认柿子或离线导入；只有 `APP_ENV=dev` 启用真实图像调用。生成模块由同一后端运行，API 不加载 PyTorch；GPU 依赖安装到独立环境。已使用 [THA3 官方项目](https://github.com/pkhungurn/talking-head-anime-3-demo)提交 `8946939ec7b417f443d7b0e3fcd97384313fcdb8`、Python 3.12、PyTorch 2.9.1+cu128 和 RTX 5060 Laptop 完成真实推理，源码和权重放在忽略提交的 `artifacts/` 中。

Windows 从项目根目录准备独立环境（其他显卡应选择匹配的 PyTorch 构建）：

```powershell
git clone https://github.com/pkhungurn/talking-head-anime-3-demo.git artifacts/tha3-runtime/upstream
git -C artifacts/tha3-runtime/upstream checkout 8946939ec7b417f443d7b0e3fcd97384313fcdb8
.\.venv\Scripts\python.exe -m venv --without-pip artifacts/tha3-runtime/venv
.\.venv\Scripts\python.exe -m pip --python artifacts/tha3-runtime/venv/Scripts/python.exe install torch==2.9.1 --index-url https://download.pytorch.org/whl/cu128
.\.venv\Scripts\python.exe -m pip --python artifacts/tha3-runtime/venv/Scripts/python.exe install numpy Pillow scipy matplotlib 'rembg[cpu]==2.0.86' 'opencv-python-headless>=4.12,<5'
```

从[上游官方模型链接](https://www.dropbox.com/s/y7b8jl4n2euv8xe/talking-head-anime-3-models.zip?dl=1)下载压缩包，将其中 `separable_float/` 的 `eyebrow_decomposer.pt`、`eyebrow_morphing_combiner.pt`、`face_morpher.pt`、`two_algo_face_body_rotator.pt`、`editor.pt` 放到 `artifacts/tha3-runtime/models/separable_float/`。仅使用可信权重。

照片预处理另需 [lbpcascade_animeface](https://github.com/nagadomi/lbpcascade_animeface) 的 MIT XML 模型和 [rembg](https://github.com/danielgatis/rembg) 的 u2netp。安装时下载，实际任务不自动下载模型；OpenCV 5 已移除 CascadeClassifier，本实现使用 4.x。项目根目录执行：

```powershell
New-Item -ItemType Directory -Force artifacts/tha3-runtime/preprocess
Invoke-WebRequest https://raw.githubusercontent.com/nagadomi/lbpcascade_animeface/master/lbpcascade_animeface.xml -OutFile artifacts/tha3-runtime/preprocess/lbpcascade_animeface.xml
$env:U2NET_HOME = (Resolve-Path artifacts/tha3-runtime/preprocess).Path
.\artifacts\tha3-runtime\venv\Scripts\python.exe -c "from rembg import new_session; new_session('u2netp', providers=['CPUExecutionProvider'])"
```

根 `.env` 中配置服务和模型，密钥只放服务端。以下两个供应商选择其一，地址须与密钥地域一致；千问也可使用控制台的业务空间专属 HTTPS 域名，并保留 `/api/v1` 后缀。模型须已为当前账户开通，参见[千问图像编辑参数](https://help.aliyun.com/zh/model-studio/qwen-image-edit-api)及[豆包图像接口](https://docs.volcengine.com/docs/ark/image-generation-api?lang=zh)。

```dotenv
AVATAR_GENERATION_ENABLED=true
AVATAR_IMAGE_PROVIDER=doubao
AVATAR_IMAGE_BASE_URL=https://ark.cn-beijing.volces.com/api/v3
AVATAR_IMAGE_MODEL=doubao-seedream-5-0-pro-260628
AVATAR_IMAGE_API_KEY=替换为本机密钥
# 千问替代配置：
# AVATAR_IMAGE_PROVIDER=qwen
# AVATAR_IMAGE_BASE_URL=https://dashscope.aliyuncs.com/api/v1
# AVATAR_IMAGE_MODEL=qwen-image-2.0-pro
AVATAR_IMAGE_TIMEOUT=300
AVATAR_RENDER_TIMEOUT=300
```

当前选用 `doubao-seedream-5-0-pro-260628`，调用 `/images/generations`，上传照片为 Base64 Data URI，请求正方形 `1024x1024` JPEG、`response_format=b64_json`。服务端抠图后整理为 THA3 输入，保留透明背景。任务保留内容审核、访问权限、配额、供应商异常及连接中断的错误码；不保存供应商返回的原始错误文本。参数见 [Seedream 5.0 pro 官方说明](https://docs.volcengine.com/docs/ark/seedream-5-0-pro?lang=zh)。本地未填密钥时保持 `AVATAR_GENERATION_ENABLED=false`；填入方舟 API Key 后改为 true，并重启相关服务。不要复用聊天 LLM 的密钥，也不要把密钥发到聊天中。

2026-10-27 已用[公开 Grace Hopper 肖像](https://commons.wikimedia.org/wiki/File:Grace_Hopper.jpg)完成一次真实豆包图生图（约 85 秒），再抠图并以 GPU THA3 生成四态包；原图为 James S. Davis 摄、美国海军公开作品，结果为 AI 改编测试素材，不随 APK 分发。动漫检测未找到人脸时，回退到 OpenCV 正面检测和局部对比度校正。可把 [OpenCV 的 YuNet 权重](https://huggingface.co/opencv/opencv_zoo/blob/d4938dfc9d4ec5d098bfa33e98b3f3345a236586/models/face_detection_yunet/face_detection_yunet_2023mar.onnx)下载到同一 `preprocess/` 目录，文件名为 `face_detection_yunet_2023mar.onnx`，SHA-256 为 `8f2383e4dd3cfbb4553ea8718107fc0423210dc964f9f4280604804ed2552fa4`。YuNet 在前面的检测均无结果时本机运行。多人、无脸、定位和抠图失败使用不同错误码。手机照片制作的验收范围见 [路线图](roadmap.md#真实陪伴主线)。

API 和两个 worker 使用相同数据库、私有存储、签名密钥和图像配置。还需将 `.env.example` 中五个路径项设为 GPU 主机的绝对路径，分别指向 `venv/Scripts/python.exe`、`upstream/`、`models/separable_float/`、`preprocess/lbpcascade_animeface.xml`、`preprocess/`。u2netp 支持位于该目录下的 `u2netp.onnx` 或 `models/u2netp/u2netp.onnx`。保存后重启 API/worker，并执行迁移。

```powershell
# 已激活后端环境；从 backend/ 运行两个独立终端，均设置 APP_ENV=dev
python -m app.worker.main --serve          # 普通任务与文件清理
python -m app.worker.main --avatar --serve # 单 GPU 顺序处理照片任务
```

GPU worker 使用同一份后端源码与业务规则，通过配置的独立 Python 执行抠图和推理。Linux 的 Python 路径改为 `venv/bin/python`。如果 API 主机和 GPU 主机分离，在 API 主机设置 `AVATAR_WORKER_EXTERNAL=true`，并让两台主机使用相同的图像供应商、URL 和模型。图像 API 密钥和渲染路径只配在运行 `--avatar` 的 GPU 主机上。GPU 主机可以通过仅监听回环地址的 SSH 隧道访问云端私有数据库和存储，手机仍通过原 HTTPS 地址连接。没有运行 `--avatar` 时制作任务保持等待。生成请求不自动重试，处理失败后由本人取消并重选；未确认任务 24 小时到期。服务端清理和外部副本边界见 [安全说明](security.md#tha3-本机形象)。

Windows GPU 主机可通过 [渲染启动脚本](../infra/windows/start-avatar-worker.ps1) 将云端私有 PostgreSQL 和对象存储转发至本机回环地址。脚本使用已验证的 SSH 主机密钥，在隧道断开时重连。启动前在渲染进程环境中配置 `DATABASE_URL` 和 `S3_ENDPOINT` 指向本机转发端口，保留相应的凭据和上面的图像渲染配置。SSH 私钥和凭据由主机管理。

```powershell
.\infra\windows\start-avatar-worker.ps1 -SshTarget 'renderer@example.com' `
    -IdentityFile $identityPath -KnownHostsFile $knownHostsPath `
    -PythonPath $workerPython -BackendDirectory .\backend -LogDirectory $logDirectory
```

默认将本机 `25432`、`29000` 分别转发到云端回环的 `5432`、`9000`。可按实际端口设置 `-RemoteDatabasePort` 和 `-RemoteStoragePort`，本机端口有冲突时也可覆盖本机默认值。将预载入配置的启动入口交给 Windows 计划任务，在登录时启动，并设置每五分钟无限重复、错过运行时尽快启动和运行中忽略新实例。主机关机、休眠或无法连网期间，新制作请求在云端排队。

准备一张 512×512 的透明背景 RGBA PNG 动漫立绘；角色正面直立，头部按上游规范位于图片上半部中央的 128×128 区域，手不要遮挡脸部。脚本检查尺寸与透明背景，但不能自动判断立绘布局或人物还原质量。使用自己的立绘生成新角色包：

```powershell
.\artifacts\tha3-runtime\venv\Scripts\python.exe scripts/build_tha3_avatar.py `
  --tha3-root artifacts/tha3-runtime/upstream `
  --model-dir artifacts/tha3-runtime/models/separable_float `
  --image artifacts/my-character.png `
  --output artifacts/my-avatar.zip `
  --art-credit "立绘作者、来源和使用许可" `
  --preview artifacts/my-avatar-preview.png
```

默认使用 CUDA，可显式指定 `--device cpu`（速度较慢）。已有 ZIP 不会被覆盖；推理失败删除本次未完成的输出。预览从左到右为待机、倾听、思考、说话。资源包保留模型及立绘归属说明，格式为 `niannian-tha3-v1`；限四种状态、固定 256 像素图块/4 列、每种最多 16 帧，压缩包和解压读取总量均不超过 24MiB。

老人端：照片制作服务可用时，聊天页下方“陪伴形象 → 用照片制作形象”可拍摄或从相册选取清晰单人照片，查看处理服务和照片后点击“同意并开始制作”。代码会检查或申请本人 PORTRAIT 授权，再上传；系统相机和照片选择器会暂停当前聊天，回来后可重新进入查看进度。完成后切换待机、倾听、思考、说话四态检查，点击“确认并启用这个形象”才替换聊天/首页形象。切后台或断网清除照片与未确认预览，回前台查询进度，不重发生成请求。可取消任务并删除服务端资源。

已有 ZIP 文件可通过同一面板的“导入角色包（ZIP）”打开系统文件选择器，须先在“家庭与授权设置 → 用于我与念念的交流”允许“数字人形象”。“删除本机形象并恢复默认”仅删除手机副本，服务端资源使用任务取消按钮删除。授权与本机副本处理见 [安全说明](security.md#tha3-本机形象)。

THA3 代码为 MIT，模型权重为 CC BY 4.0；上游示例角色有各自许可，其中 Lambda 角色为 CC BY-NC 4.0。本地验证用 Lambda，示例包仅作非商业评估，不随 APK 分发；正式部署换用有权使用的立绘，并填写对应的归属及许可。详情见[上游素材说明](https://github.com/pkhungurn/talking-head-anime-3-demo/blob/main/data/images/README.md)。真实模型已生成角色包，本机角色包导入的 Android 文件选择器和 Keystore 仍需指定真机验证。

## Android

**QA 真机 USB 联调**。在电脑上使用已迁移的独立测试库，启动监听 `127.0.0.1:18193` 的后端，配置 `APP_ENV=test`、`AUTH_MODE=password`、`PROVIDER_MODE=mock` 和独立的签名密钥。此环境只验证联机流程，真实模型需另用开发环境。连接一台已授权 USB 调试的手机，在 `android/` 运行：

```powershell
adb reverse tcp:18193 tcp:18193
.\gradlew.bat "-PniannianDebugApiOrigin=http://127.0.0.1:18193" :app-elder:installQaDebug :app-family:installQaDebug
```

QA 双端包名以 `.test` 结尾，可与 Demo 包共存。两端分别用「新用户注册」建立不同的虚构个人账号，然后配对。若此前保存过其他服务地址，先退出登录，在登录页右上角「连接设置 → 本机连接 → 保存连接设置」恢复打包时配置的回环地址。拔插 USB 后需重新转发，结束联调时执行 `adb reverse --remove tcp:18193`。Release 仅使用构建时配置的 HTTPS 地址。

老人端从「今日」进入「聊聊」。可在聊天页点击麦克风说话，或切换键盘输入。语音用法、求助和数据处理说明可从聊天页的「使用说明」打开。设备实际开始播音后才动嘴，待播时也可点停止。如需复核语音体验，可尝试慢语停顿、电视背景音和首包前停止。用同一普通中文声音对比 `1.0` 倍与 `0.9` 倍朗读，听感和关键信息复述均改善后再调整默认语速。

家属端在“家人关注事件”中确认关注、人工记录已联系、标记误报或解决。误报可以直接关闭待确认事件；解决需先确认关注。详情展示处理时间线，误报/解决立即取消待发通知，已发布记录保留至原期限。当前家庭创建者或同时有 `SIGNAL_READ`、`SIGNAL_WRITE` 的子女、照护人、紧急联系人可以处理，仍需长辈的 `NOTIFICATION_TO_FAMILY` 授权，身体不适另需 `HEALTH_MEDICATION`。

家属端从「家庭 → 后台通知设置」开启本机通知，Android 13 及以上需允许系统通知，并在对应长辈的通知偏好保留“应用内”。应用使用系统 JobScheduler 持久任务，关闭界面或进程回收后仍可联网补拉；重启手机后任务由系统恢复，登录凭证继续加密保存。前台每 30 秒同步，后台任务最短周期 15 分钟，实际执行会受 Doze、网络和厂商省电策略影响，不能作为即时或紧急送达保证，参见 [Android 调度接口](https://developer.android.com/reference/android/app/job/JobInfo.Builder#setPeriodic(long))。系统“强行停止”后需重新打开应用；禁用本机通知或退出登录会取消任务及通知。此功能无需 ntfy 或 Twilio 配置。

通知栏仅显示通用 AI 提示，关注识别方式按各事件标注为规则、语义线索或 Mock。点击可冷启动或复用家属界面，先核对接收账号并经 API 重新验证授权，再直接进入对应事件处理；读取只标记已读，处理必须由家属明确提交。断网、撤权、渠道关闭、免打扰或事件已处理时，下次同步会移除旧提示，已知旧提示不会反复响铃。老人首页“家人的处理进度”在前台每 30 秒同步本人事件状态，点击可查看谁在何时确认关注、人工记录联系、误报或解决；处理记录由家属人工提交。部署时先执行迁移，再升级 API、worker 和两个 APK。主动求助接口接受屏幕按钮、明确语音和 [BLE 实体按钮](#esp32-c3-实体求助按钮) 来源。

老人端首页“请家人尽快联系我”调用 `POST /v1/signal-events/help-requests`，复用同一通知/处理状态。请求按幂等键只创建一次；老人能看到待通知、家人已确认、已联系、已解决、误报或通知失败。按钮不会自动呼叫急救服务；无已授权接收人或所有通知渠道失败时保留明确失败原因，并提示改用电话或当面联系。

双方在家庭设置的“我的联系方式与紧急联系”登记本人号码（E.164，如带 +86 国家区号），可单独允许号码分享、登记为紧急联系人或删除。号码加密保存；退出/移除成员时删除。长辈可在此处逐人授予或撤回关注通知、健康信息授权。管理员可邀请紧急联系人并授予处理权限。事件中的拨号、短信入口使用获准分享的号码。拨号前重新核对事件及联系人，打开系统电话后由用户确认拨打。返回念念后可选择「已接通」「未接通」「未拨打」或「无法确认」，最近一次结果在对应事件中回显。系统拨号接口不返回通话结果，本机记录由用户确认，家属联系进度仍由家属另行提交。 号码为本人声明，尚未做运营商验证。 [Android 系统拨号接口](https://developer.android.com/reference/android/content/Intent#ACTION_DIAL)

### 专用平板 kiosk

老人端默认按普通应用运行。仅在专用平板，由维护人员在 Android 允许配置设备所有者的状态下安装 APK，使用已授权的 ADB 连接进行配置。以下使用 Demo 应用包名。保留维护终端连接，然后在老人端「我的 → 设备与免手持设置 → 专用平板模式」确认启用。

```sh
adb shell dpm set-device-owner org.example.niannian.elder.demo/org.example.niannian.elder.TabletAdminReceiver
```

启用后，系统在重启并解锁后将念念作为默认桌面进入，界面只锁定此应用。设备未配置所有者时界面提示并保留普通运行。维护人员可退出锁定并清除念念桌面设置；该命令只恢复普通运行模式，保留设备所有者与应用数据。恢复入口要求调用者具备系统 `DUMP` 权限。

```sh
adb shell am broadcast -a org.example.niannian.elder.EXIT_TABLET_MODE -n org.example.niannian.elder.demo/org.example.niannian.elder.TabletRecoveryReceiver
```

配置原则见 [Android 专用设备](https://developer.android.com/work/dpc/dedicated-devices/cookbook#home-app) 与 [单应用锁定](https://developer.android.com/work/dpc/dedicated-devices/lock-task-mode)。

### 离线待机与提醒

在老人端「家庭与授权设置 → 打开念念待机页」点击唤醒，或明确开启本机语音待机后说“你好，小念”。麦克风仅在前台待机页工作，唤醒、退出和切到后台后停止。可以选择唤醒后朗读到期提醒，或在唤醒页手动朗读。播报仅取当前本人有效缓存的标题，依照静默时段和已有反馈过滤，并使用设备已安装的离线中文声音。设备没有合适声音时可查看文字提醒，在线模型不可用时界面保留离线提示。

启用语音唤醒和本机中文聊天转写的老人端需要在构建时提供 [Vosk 中文轻量模型](https://alphacephei.com/vosk/models)。下载 `vosk-model-small-cn-0.22.zip`，SHA-256 为 `3af8b0e7e0f835ae9d414ce5df580237a3cfb08d586c9fbbb0f7ff29ad5b14ba`。解压后的目录命名为 `wake-cn`，内含原始模型目录、Apache-2.0 许可证和内容为 `vosk-small-cn-0.22-3af8b0e7` 的 `uuid` 文件。构建时将其父目录传给 `-PniannianWakeAssets`。普通包缺少模型时，聊天使用系统识别，待机页保留点击唤醒和离线朗读入口。

慢语断句对照使用同一份中文模型构建两次 `:app-elder:assembleDemoDebug`，每次构建后分别保存 APK。对照包使用默认配置，候选包另加 `-PniannianVoiceLongEndpoint=true`，仅延长 Vosk 聊天听写的断句等待。恢复设备实测后，在同一台手机用同一组虚构短句、慢语和句中停顿语句对比两包。记录整句保留率和从实际说完到出现转写的时间，再决定默认设置。

前置摄像头的接近唤醒默认关闭。进入待机页后，本人可单独开启并授予 Android 摄像头权限。支持 Camera2 简单人脸检测的前置摄像头连续检测到近距离人脸约 1.2 秒后恢复正常亮度，唤醒或离开待机页即关闭摄像头。只判断框大小与置信度，画面缓冲即取即丢。设备不支持、被占用或拒绝权限时可点击唤醒。 [Android Camera2 检测模式](https://developer.android.com/reference/android/hardware/camera2/CameraMetadata#STATISTICS_FACE_DETECT_MODE_SIMPLE)

### ESP32-C3 实体求助按钮

将常开大按键的两端接到 ESP32-C3-DevKitM-1 的 GPIO4 与 GND。固件使用 GPIO4 内部上拉，由 USB 给开发板供电。构建并按需烧录 [PlatformIO 项目](../firmware/esp32c3_help_button/platformio.ini)。 [开发板引脚说明](https://docs.espressif.com/projects/esp-dev-kits/en/latest/esp32c3/esp32-c3-devkitm-1/user_guide.html)

```sh
pio run -d firmware/esp32c3_help_button
pio run -d firmware/esp32c3_help_button -t upload
pio device monitor -b 115200
```

演示交付中的 `niannian-esp32c3-help.bin` 是 ESP32-C3 合并镜像，烧录起始地址为 `0x0`。使用电量功能需要重新构建和烧录当前固件。

电池测量适用于带独立保护、充电和稳压模块的 4.2 V 单节锂电池。将电池正极通过 100 kΩ 电阻接到 GPIO0，再由 GPIO0 经 100 kΩ 电阻接电池负极和开发板共地。在 GPIO0 与 GND 之间接 100 nF 电容以稳定采样。电池经稳压模块给开发板供电，GPIO0 仅用作分压采样。仅用 USB 供电演示时，将 GPIO0 经分压下臂接地，界面显示电量不可用。 [ESP32-C3 ADC 说明](https://docs.espressif.com/projects/esp-idf/en/v4.4/esp32c3/api-reference/peripherals/adc.html)

在未连接时长按大按键 4 秒打开 60 秒配对窗口。Android 12 或更新版本上，先登录并选择家庭，再在老人端「我的 → 设备与免手持设置 → 蓝牙求助按钮」搜索。选择与串口地址尾号一致的按钮，并在系统对话框输入串口显示的一次配对码。建议在启用 kiosk 前完成配对。固件仅接受当前通过配对授权的平板。更换平板时，先关闭旧平板的按钮连接，再重新开启物理配对窗口。Android 应用绑定与老人账号、家庭关联。

服务 UUID 为 `a969ba54-806f-4d1b-b763-640c13563949`，事件特征为 `a969ba55-806f-4d1b-b763-640c13563949`。特征经配对认证后发送 GATT indication，载荷为一个协议版本字节 `01` 后接 16 字节大端 UUID v4。Android 以前台连接接收事件，以该 UUID 作为现有求助接口的幂等键。断连会尝试重连，断网时可在结果提示中用同一请求重试。同一服务的电量特征 `a969ba56-806f-4d1b-b763-640c13563949` 可在认证配对后读取。固件每 10 秒更新估算值，单字节 0–100 表示百分比，`FF` 表示电量不可用。Android 在连上按钮后和前台连接期间每分钟读取，在设备设置显示电量，降至 20% 或以下时提醒充电。旧固件仍可求助，电量显示为不可用。求助与通知结果以服务端记录为准。

### 外部关注通知（默认关闭）

API 和 worker 同时配置 `CONTACT_ENCRYPTION_KEY`（用 `python -c "from cryptography.fernet import Fernet; print(Fernet.generate_key().decode())"` 生成并仅保存到本地 `.env`），才能保存号码/推送主题。升级数据库后可使用联系人功能，无须开启外发。密钥丢失会导致已存号码无法解密；不要使用登录签名密钥替代。

外发需显式设置 `APP_ENV=dev`、`NOTIFICATION_EXTERNAL_ENABLED=true`。ntfy 推送设置 `NOTIFICATION_PUSH_PROVIDER=ntfy`、`NTFY_BASE_URL`（HTTPS 私有服务）、`PUSH_API_KEY`；私有 CA 可设置 `NTFY_CA_FILE`，始终验证 TLS。接收者在联系人设置保存管理员分配给本人的主题，点击“打开 ntfy 订阅”，用本人只读账号登录并开启即时投递与系统通知，再在对应长辈的通知偏好开启 PUSH。主题须配置访问控制。此实现通过 ntfy 客户端接收后台推送，念念 APK 尚未内置厂商推送 SDK。[ntfy 官方发送接口](https://docs.ntfy.sh/publish/)、[手机即时投递与订阅](https://docs.ntfy.sh/subscribe/phone/)。

服务端有独立的秒级通知派发循环，沿用当前授权、免打扰、租约和失败处理。普通关注线索可使用 IN_APP/PUSH；SMS/PHONE 仍限于既定风险/身体不适策略。ntfy 提示点击后通过 `niannian-family://notification/<notification-id>/<recipient-id>` 打开家属端，再核验账号和服务端授权后显示事件；链接不含令牌，不自动处理事件。Android 的 15 分钟定期收件用于补拉，不是及时推送的等待周期。系统省电、断网和关闭 ntfy 仍可能影响送达，不能承诺紧急通信。

小米澎湃 OS 上若应用内收件正常、锁屏补拉失败，检查对应家属端的「后台自启动」和 Android 电池优化豁免。ADB 排查时，在 `dumpsys jobscheduler` 中定位任务 `7301`，并检查 `AutoStartManagerService` 的 `Reject service` 或调度器的 `Restricted due to: frozen`。两项设置放行后，本机锁屏强制执行任务已收到系统通知。收件已开启时，家属端进入前台会补登记丢失的任务。 [小米后台自启动设置](https://www.mi.com/uk/support/faq/details/KA-507608/)

#### Windows 免费私有 ntfy

Windows 子女端可在「连接与登录」使用个人账号，地址需为 HTTPS 或本机回环。在「家庭与设备」选择家庭和受邀角色，生成单次邀请码。Android 长辈端与家属端均可输入邀请码、预览家庭与角色，再由本人确认加入。Windows「家庭成员」可刷新名册、修改角色及确认撤销资格。家庭切换或退出时清除已显示的成员。成员版本冲突时刷新后再操作。

[官方 Windows 版](https://docs.ntfy.sh/install/#windows)可直接自托管，无需购买云推送套餐。项目提供 `infra/ntfy/setup_windows.py`：下载固定版本并核对 SHA256，创建 HTTPS 证书、默认拒绝的主题权限、后端只写账号和一个手机只读账号，写入本地 `.env`，不覆盖已有联系人加密密钥。例如在项目根目录运行（地址替换为电脑当前局域网 IPv4）：

```powershell
.\.venv\Scripts\python.exe infra/ntfy/setup_windows.py --host 192.168.1.10 --port 8443
```

账号、主题和配置保存在被 Git 忽略且限制本机访问的 `artifacts/ntfy-runtime/private/`。手机连接信息为 `phone-connection.json`。在 ntfy 的“设置 → 高级 → 管理证书”中，为订阅地址导入公开服务器证书 `artifacts/ntfy-runtime/niannian-ntfy-server.crt`，再按连接信息添加只读账号和订阅。ntfy Android 会核对服务器证书指纹，重新运行配置脚本后需在手机上更新证书。后端通过 `NTFY_CA_FILE` 验证 CA `niannian-ntfy-ca.crt`，发布密钥也仅由后端使用。不同收件人须配置各自的主题和只读账号。

本机启动入口为 `infra/ntfy/start_windows.ps1`，停止入口为 `infra/ntfy/stop_windows.ps1`。配置完成后可在管理员终端运行 `infra/ntfy/install_service.ps1`，安装为自动启动的 `NianNianNtfy` Windows 服务，使用 LocalService 和专属服务 SID，只获 ntfy 程序读取与私有数据目录权限；此时启停/重新配置也需管理员终端。本次本机已安装该服务，独立于开发会话运行。需要手机同网连接时运行 `infra/ntfy/allow_lan.ps1 -ServerIp <电脑地址> -Port 8443`，规则仅允许本地子网访问这个程序/端口。电脑需保持开机；IP 改变时先停止，再用新地址运行配置脚本，根 CA 与账号保留，手机同步修改服务地址。此方案不提供跨网公网地址。后端 API/worker 重启后读取新 `.env`。

2026-10-28 本地私有实例已完成真实 HTTPS 发布/订阅、点击路由及匿名/越权拒绝验证；当时没有连接的 Android 手机，锁屏即时投递及 App 点击仍待指定真机验证。

短信和自动语音电话配置 `TWILIO_ACCOUNT_SID`、`TWILIO_AUTH_TOKEN`、`TWILIO_FROM_NUMBER`。如需接收状态回调，将公网 HTTPS 回执地址配置为 `TWILIO_STATUS_CALLBACK_URL=https://<API 域名>/v1/notification-webhooks/twilio`。回执地址必须恰好使用该路径，不能含用户信息、查询串或片段。未配置回调时继续通过状态轮询获取回执。接收者登记本人号码并在对应长辈通知偏好中主动开启 SMS/PHONE，遵守免打扰；服务商账号、号码、地区发送权限与费用由部署方配置。发送内容仅为“念念 AI 提醒，请到应用查看授权详情”，不外发逐字稿、健康线索、家庭名称或事件标识。语音为 AI 自动播报，不是接通长辈本人。[短信 API](https://www.twilio.com/docs/messaging/api/message-resource)、[语音 API](https://www.twilio.com/docs/voice/api/call-resource)。

`GET /v1/notification-capabilities` 返回实际配置状态；外发关闭、缺少配置或接收地址会保留明确失败记录，不回退为成功。供应商受理仅标记 SENT。Twilio 会向上述固定地址回调；服务端按原始表单和配置地址验证签名、账号和消息/通话 SID，再只更新完全匹配的已持久化尝试。worker 查询仍作为回调缺失时的补偿。短信 delivered 才记送达，电话 busy/no-answer/failed 显示失败，completed 仅表示呼叫结束（可能是语音信箱），不会自动确认、联系或解决事件。

ntfy 接受发布仍只标记 SENT；Android 从 ntfy 深链接成功打开通知时，以当前登录收件人身份提交幂等送达确认，服务端复验成员、来源授权和 PUSH/ntfy 尝试后才标记 DELIVERED。本机定时补拉产生的 IN_APP 通知不提交该确认，所以不会把“服务器可读取”误记为外部推送送达。该确认表示链接已到达应用并被打开，不表示用户已读或事件已处理。

外部发送超时、丢失回包或进程在发送中崩溃时标记 DELIVERY_UNKNOWN 并停止自动重发，避免重复呼叫；需人工核实。Mock 推送仍仅为模拟，不证明设备送达。ntfy 本地真实服务验证见上节；Twilio 真实号码、供应商回调和 Android 锁屏实机送达仍需部署方凭真实账号与指定设备验收。

`android/local.properties` 配置本机 `sdk.dir`，不要提交。两个应用共享 `shared`；日常只构建所改应用或一个 Demo 变体：

```bash
cd android
./gradlew :shared:testDebugUnitTest
./gradlew :app-elder:assembleDemoDebug :app-family:assembleDemoDebug
```

Windows 使用 `gradlew.bat`；按需运行 `:shared:lintDebug`。APK 位于各 `app-*/build/outputs/apk/demo/debug/`。dev、qa、demo 的应用 ID 和原有 Room 数据库身份保持不变，不要求全部变体构建。

双端首页“选择城市”接入 [Open-Meteo 城市搜索](https://open-meteo.com/en/docs/geocoding-api)与[天气接口](https://open-meteo.com/en/docs)，需设备可访问 `geocoding-api.open-meteo.com`、`api.open-meteo.com` 的 HTTPS。首次无默认城市；手动选择按本机账户/家庭/长辈分别保存，可清除，不表示长辈实时位置。页面显示城市、摄氏温度、天气、数据时间和来源，前台每 15 分钟刷新，可手动重试；退后台隐藏天气，恢复前台重新获取，超过 3 小时的数据不展示。使用公共非商业接口，商用部署需按服务方条款配置。

老人语音生活查询共用当前会话的识别与朗读。先在首页选择天气城市，再进入聊天问“今天会下雨吗”“今天几号”“今天有什么安排”。旧版本保存的城市缺少公共编号时重新选择一次；不自动按定位或城市名猜测。天气对话由后端访问上述 Open-Meteo 域名取得当天预报，需服务器也能出站 HTTPS。无城市或网络失败有明确反馈，日期和提醒查询不依赖 LLM 可用。提醒查询后可报告完成、跳过或稍后处理，保存成功会报出结果并刷新本机提醒。具体说法和默认延后时间见 [AI 说明](ai.md#会话回顾与主动邀请)。

首页动态与留言页共用真实文字消息；“看到啦”提交已读回执，收到消息不自动算已读。照片通过“分享照片到家庭记忆”进入已有上传/授权流程。原声留言和视频通话仍无服务端能力：界面明确标注未接入，不模拟播放、拨通或家人回话。

Android 双端由构建配置使用同一个账号服务，登录页只填写账号和密码。未指定服务地址的 Debug 包访问 `http://127.0.0.1:8000`，可用 `adb reverse tcp:8000 tcp:8000` 连接本机个人账号测试服务。照片上传直接访问 S3_PUBLIC_ENDPOINT，下载通过 PUBLIC_BASE_URL 表示的 API，这些地址也需从设备可达。

### 无线家庭配对

两端分别登录个人账号。子女端打开「家庭配对与授权设置」，创建家庭并生成 8 位字母数字邀请码。老人端输入或粘贴邀请码，核对邀请人和家庭后确认。邀请码最长有效十分钟，供一位受邀者使用。加入后，长辈可按需另行授权。

在独立的服务端数据库和私有存储上按 [Linux HTTPS 部署](#linux-服务端)配置两端都可访问的 HTTPS 域名。在 `infra/linux/.env` 设置 `APP_ENV=dev`、`DEMO_DATA=false`、`AUTH_MODE=password`，再运行 `deploy-tls.sh`。当前个人账号使用账号名和密码，尚未提供自助找回。

在 `android/` 运行 `gradlew.bat -PniannianApiOrigin=https://你的服务域名 :app-elder:assembleDevRelease :app-family:assembleDevRelease`，按发布渠道要求签名后分发。跨网络配对时，两端安装包都必须配置同一个可访问的 HTTPS 服务。

局域网调试可使用 `gradlew.bat -PniannianDebugApiOrigin=http://192.168.1.20:8000 :app-elder:assembleDemoDebug :app-family:assembleDemoDebug`，把示例地址替换为手机可访问的服务地址，并使用虚构测试账号。Debug 包的 HTTP 连接仅允许回环和私有 IPv4，服务地址在构建时指定。通过 USB 调试时可用 `adb reverse tcp:8000 tcp:8000` 和默认的 `http://127.0.0.1:8000`。

长辈端按下一条未提示提醒（含稍后提醒）、免打扰结束或缓存到期时间注册本机闹钟，不进行每分钟后台轮询。当前使用非精确闹钟，Android/OEM 省电和频率限制仍可能造成延迟，不保证准点送达。实机需开启此应用的系统通知并允许后台运行；禁止后台运行时，MIUI 等系统可直接阻止闹钟。服务端生成执行记录不代表手机已收到通知。

## Windows

需要带 Tk 的 CPython 3.12。在已激活环境、仓库根目录：

```powershell
python -m pip install -e windows
niannian-family-client
niannian-elder-demo
```

也可执行 `windows/run.ps1 -Client family` 或 `-Client elder`。两端设置只保存服务器地址；令牌在内存中。选择家庭后点击注册/启用本机，即可与连接同一后端、加入同一家庭的 Android 或 Windows 家人收发文字留言。默认每 3 秒刷新，可关闭自动刷新；令牌过期自动轮换续期。退出登录或关闭窗口会停止轮询，等待正在执行的请求结束后撤销当前会话并清空界面；断网退出会明确提示服务端撤销未确认。

升级前从 `backend/` 执行 `python -m alembic upgrade head`，再重启 API，迁移头为 `20261024_interaction_stats`。Android 双端登录并选择已确认加入的家庭后，留言卡片自动注册设备，在前台每 3 秒同步；进入后台停止轮询并清空已加载留言，返回前台重新补拉。Windows 的设备能力检测用于提示旧版后端缺少接口。

首次联调：家属建家并生成邀请 → 长辈接受并确认加入 → Windows 注册本机/Android 打开留言卡片 → 家属发文字 → 长辈收到并点击“我已读完这条” → 回复 → 家属查看回执。接收方暂未注册或离线时仍保存给该成员，稍后可补收；回执表示这个成员的客户端已接收或本人已确认，不表示所有设备均在线。留言发送失败后用原内容重试，客户端复用幂等键；不会自动重复发送。当前没有后台消息推送。

需要 exe 时在当前环境安装 pyinstaller，再运行 `windows/build.ps1 -Client family` 或 `-Client elder`，输出在 `windows/dist/`。打包不是每次编辑的前置条件。

### Windows ECS 私有内测

在专用 Windows Server x64 实例安装 [Microsoft Visual C++ v14 运行库](https://learn.microsoft.com/en-us/cpp/windows/latest-supported-vc-redist)。内测 ZIP 包含 `runtime/python.zip`（解压后含 `tools/python.exe` 的 CPython 3.12 包）、`runtime/pgsql/`（含 pgvector 的 PostgreSQL Windows 运行目录）、`runtime/minio.exe` 和 `source.tar.gz`（含当前版本的 `niannian/backend/`）。

在实例的管理员 PowerShell 运行 `infra/windows/install-private-test.ps1 -Bundle <内测 ZIP 路径>`。网络较慢时可通过 `-OfflineDependencies` 提供与锁文件一致的 Windows CPython 3.12 依赖 ZIP，ZIP 根目录为 Python 包文件。脚本以 LocalService 运行开机任务，首次启动生成独立凭证和数据库，开启测试个人账号。服务和日志位于 `C:\ProgramData\NiannianTest`。API、数据库和私有存储均绑定回环地址。

维护端通过 SSH 将本地回环端口转发到实例的 `127.0.0.1:18000`，再查 `/health/ready` 并使用虚构账号验证家庭配对。公网发布参见下方 Linux HTTPS 部署。

## Linux 服务端

主机准备 Docker Engine、Compose v2、curl、openssl 或 od；用户需有 Docker 权限。在仓库根目录：

```bash
bash infra/linux/deploy.sh --host <局域网IP或DNS>
```

首次生成权限 600 的 `infra/linux/.env` 和随机本机凭据，构建后端及固定版本 MinIO/mc，先迁移，再启动 API、worker、PostgreSQL/pgvector 和私有桶。更新时再次运行脚本即可；已有 `.env` 不覆盖，换地址时编辑 NIANNIAN_HOST。

默认 API 为 8000、S3 为 9000；PostgreSQL 不映射主机端口，MinIO 控制台 9001 只绑定回环。端口可在该 `.env` 修改。首次部署现在同时生成联系人数据专用 Fernet 密钥；升级旧 `.env` 时需按“外部关注通知”一节补充 `CONTACT_ENCRYPTION_KEY`。

Windows 与 Android 共用后端时使用 HTTPS/WSS。准备覆盖目标主机名的 PEM 完整证书链和未加密私钥，然后运行：

```bash
bash infra/linux/deploy-tls.sh \
  --host api.example.test \
  --certificate /absolute/path/fullchain.pem \
  --private-key /absolute/path/private.key
```

TLS 部署将原始 API/MinIO 端口限制到 Linux 回环，通过 nginx 暴露 `https://主机:443`、`wss://主机:443` 和照片端点 `https://主机:9443`；脚本会核对证书主机名、证书/私钥是否匹配、HTTPS 健康接口及私有桶 403。Android 和 Windows 均填写同一个 HTTPS API 地址，照片预签名地址由服务端自动返回 9443 端点。自签或私有 CA 证书只有在指定平板和 Windows 已信任该 CA 后才可使用；不要关闭 Android 证书验证或放开任意局域网明文 HTTP。

TLS 首次部署可直接运行 `deploy-tls.sh`。脚本先验证证书有效期、主机名和信任链，再生成私有配置并启动服务。公开 CA 使用系统信任。私有 CA 使用 `--ca-certificate /绝对路径/trusted-ca.pem`，自签证书可直接沿用 `--certificate`。更新已有 TLS 部署时继续执行 `deploy-tls.sh`。

网关通过 Docker 内部 DNS 重新解析 API 和 MinIO 地址。探针等待 HTTPS 就绪，再检查 WSS 路由和私有存储端点。

### 阿里云 ECS 公网部署

小规模跨网试用选择阿里云 ECS 中国香港地域、Ubuntu 24.04 LTS 和公网 IPv4，从 2 vCPU、4 GiB 起步。创建前核对控制台的可用规格、每小时费用、试用剩余额度和公网流量。个人版试用按额度抵扣，超出后按量计费。中国香港节点无需办理工信部 ICP 备案，中国内地试用实例不满足阿里云的备案条件。[ECS 试用规则](https://help.aliyun.com/zh/ecs/user-guide/ecs-free-trial) · [备案服务器检查](https://help.aliyun.com/zh/icp-filing/basic-icp-service/user-guide/icp-filing-server-access-information-check)

在中国香港地域导入本机的 RSA SSH 公钥，并在创建实例时绑定。安全组和主机防火墙允许公网访问 80（证书签发与续期）、443（应用）和 9443（照片）。SSH 的 22 端口仅允许维护端地址访问，PostgreSQL 和 MinIO 管理端口保留在实例内部。[SSH 密钥对](https://help.aliyun.com/zh/ecs/user-guide/instance-logon-credential-management) · [安全组](https://help.aliyun.com/zh/ecs/user-guide/start-using-security-groups)

在实例安装 [Docker Engine 和 Compose 插件](https://docs.docker.com/engine/install/ubuntu/)以及支持 IP 地址的 [Certbot 5.4 或以上](https://letsencrypt.org/2026/03/11/shorter-certs-certbot/)。在专用实例上保留 80 端口给 Certbot 的 standalone 模式。将项目部署目录放到 `/opt/niannian`，由 root 管理。以下命令中的 `PUBLIC_IPV4` 替换为该云主机的公网 IPv4。

```bash
cd /opt/niannian
sudo bash infra/linux/deploy.sh --host PUBLIC_IPV4 --init-only
sudoedit infra/linux/.env
# 设定 APP_ENV=dev、DEMO_DATA=false、AUTH_MODE=password 后保存。
sudo certbot certonly --standalone --preferred-profile shortlived \
  --cert-name niannian --ip-address PUBLIC_IPV4
sudo bash infra/linux/deploy-tls.sh --host PUBLIC_IPV4 --certbot-name niannian
sudo certbot reconfigure --cert-name niannian \
  --deploy-hook 'bash /opt/niannian/infra/linux/deploy-tls.sh --host PUBLIC_IPV4 --certbot-name niannian --renew-certificate'
sudo certbot renew --cert-name niannian --dry-run --run-deploy-hooks
```

确认 Certbot 安装方式自带的续期任务正在运行。每次续期后只重建 HTTPS 网关，加载新证书并重新检查 API、WSS 和私有存储。双端发布包的 `niannianApiOrigin` 使用 `https://PUBLIC_IPV4`，从不同网络验证两端注册、生成配对码、确认入家和照片上传后再分发。

```bash
docker compose --env-file infra/linux/.env -f infra/linux/docker-compose.yml ps
docker compose --env-file infra/linux/.env -f infra/linux/docker-compose.yml logs -f api worker
# 停止服务但保留数据库/照片卷：
docker compose --env-file infra/linux/.env -f infra/linux/docker-compose.yml down
```

不要给已有数据随意执行 `down --volumes`。按需用 `bash infra/linux/smoke.sh` 检查部署状态；构建 MinIO 需要访问上游，首次构建耗时取决于网络和 CPU。

## 常见问题与开发检查

- 登录不可用：检查 APP_ENV、Mock/Demo 配置和签名密钥；API 与 worker 必须使用同一配置。
- 文字正常而照片失败：检查 S3_ENDPOINT、客户端可达的 S3_PUBLIC_ENDPOINT、私有桶凭据及 PUBLIC_BASE_URL。
- 索引/摘要/通知不更新：检查 `/health/ready` 的 worker、tasks 组件和 task_outbox；失败会重试或进入 DEAD。
- Linux API 未启动：先查看 migrate、api 日志；Android 连不上时先核对 HTTPS/回环限制和端口可达性。

开发验证统一用 `scripts/verify.py`，只运行关联范围；测试库及真实 MinIO 参数见 [测试说明](../tests/README.md)。没有执行的真机、供应商或部署检查如实写未验证，不新建多份报告。


## 天气与周报启用

升级时在 `backend/` 执行 `python -m alembic upgrade head` 并重启 API/worker；新表仅在独立测试库验证，部署数据库仍需执行迁移。天气后端使用 [Open-Meteo 城市目录](https://open-meteo.com/en/docs/geocoding-api)和[天气服务](https://open-meteo.com/en/docs)，无需密钥，服务主机须能访问两个供应商 HTTPS 域名。Windows 双端“天气与周报”中搜索并手动选择城市，失败或超过三小时的数据不展示。Android 现有天气入口不变。公共接口的非商业使用要求仍适用。

统计默认关闭。在 Android 老人端“家庭设置”开启本人“互动统计与周报”，如需家属阅读，再单独向家庭创建者授予同项授权；非创建者还需要 REPORT_READ。实际文字或设备语音转写完成后积累记录，开启前历史不会补录。家属首页“统计周报”选择长辈、星期一及查看理由，老人端设置区可打开“我的周报”并删除本人记录；Windows 先选择家庭，再读取长辈列表、选择周和理由后生成。

报告无需定时任务或外部 LLM，查询时生成；现有 worker 负责到期清理。空报告会说明原因；提醒/关注提示还需各自授权。限定主题分类与统计口径见 [ai](ai.md)，不以空记录推断健康状态。真实设备上的周报布局与完整操作仍需真机验证。

## 家人音色联调

Android 家属端在「家庭 → 家人声音与陪伴形象 → 家人声音」录入、试听和管理音色。老人端在「我的 → 陪伴形象与声音 → 管理我的声音」处理本人的录音、授权、试听发布和撤回，也可在「聊聊」打开「陪伴声音」试听和选择家人音色。Windows 老人端在对话窗口的「管理我的声音」页处理本人录音。若页面提示服务未开启，检查设备连接的后端环境与音色配置。

没有配置百炼凭据时，在项目根目录的本机终端运行 `.\.venv\Scripts\python.exe scripts/configure_family_voice.py`，按提示输入北京地域业务空间 ID 和 API Key（隐藏输入）。脚本先查询音色列表验证鉴权，成功后才保存本机 `.env` 并开启 FAMILY_VOICE_ENABLED；失败不修改配置。`--check` 仅检查已有配置。不要通过聊天、命令行参数或 Git 提交密钥。配置后以 APP_ENV=dev 重启 API 和普通 worker。此检查只验证音色管理鉴权，不代表合成模型权限与真实音色效果已通过验收。获取凭据见[百炼官方说明](https://help.aliyun.com/zh/model-studio/get-api-key/)。

沿用 API、普通 worker、PostgreSQL 和私有 S3 存储。部署前执行 Alembic 迁移。在实际运行环境设置 `APP_ENV=dev`、`FAMILY_VOICE_ENABLED=true`、`FAMILY_VOICE_WORKSPACE_ID`（百炼北京业务空间）和 `FAMILY_VOICE_API_KEY`。使用 Linux Compose 时写入服务器的 `infra/linux/.env`，重新运行部署脚本，API 和 worker 会收到相同配置。客户端不配置密钥，模型固定 `cosyvoice-v3.5-flash`。换业务空间前，先使用原空间配置撤回并清理旧音色，再重新制作。

自定义启动脚本设置的环境变量优先于 `.env`。如果 `.env` 已开启音色服务，手机仍提示未配置，请检查启动脚本是否覆盖了 `FAMILY_VOICE_ENABLED`，并用实际启动配置核对 API 和 worker 后再重试原录音。

家属双端录制 24 kHz、16-bit 单声道 WAV（10—60 秒，建议 15—20 秒），本人批准后由普通 worker 制作；READY 后本人试听并启用。老人同意云端文本处理且已有 VOICE 自授权后选择使用。Android 沿用当前会话的识别路径；Windows 本次使用文字输入，sounddevice 负责录放音、websockets 负责会话连接，系统普通声音不可用则保留文字。Windows 使用 requirements/pyproject 中声明的依赖后重新打包，验证 PortAudio DLL 随包提供。

百炼公开示例可用于验证音色创建、合成与删除。真实家庭场景验收由两位知情测试者在目标设备完成录入、代录确认、试听启用、双端选择、打断和撤回。

## 账户生命周期运维

升级 API/worker 前，在 `backend/` 运行 `python -m alembic upgrade head`，随后重启二者。当前迁移版本见 [数据库说明](database.md)。账户接口与凭证找回方式见 [OpenAPI](openapi.yaml)。

Android 在老人端「我的」或家属端「家庭」打开「数据与注销」。Windows 在老人端侧栏或子女端「连接与登录」打开「本人数据管理 / 删除回执」。本人登录后选择 ZIP 保存位置，界面显示生成和下载状态。删除前先保存独立查询凭证，再确认删除；提交后本机清除登录与私有缓存。退出后可在欢迎页从「查询账户删除进度」打开保存的 JSON 凭证并核对原服务器，查询服务端清理、备份及各供应商状态。导出 ZIP 和查询凭证由本人保管，请保存到只有本人可访问的位置。

Android 删除确认时可开启「完成后通知这台设备」，也可打开原有凭证后选择「完成后提醒我」。念念前台约每分钟检查一次。退出登录、离开界面或重启设备后，由 Android 在有网时安排后台检查，周期设为 15 分钟，系统可能延迟。全部核验后，有通知权限时发系统通知，打开念念也会显示完成提示。Windows 在运行期间和下次启动时自动检查已登记的凭证，全部核验后弹窗。请保留凭证文件，移动文件后可重新打开并选择「完成后提醒我」。

可配置 `BACKUP_RETENTION_DAYS=30`、`AUDIT_RETENTION_DAYS=90`、`TASK_RETENTION_DAYS=7`、`ACCOUNT_EXPORT_MAX_BYTES=104857600`。`BACKUP_DIRECTORY` 默认为空；只有显式指定的私有目录会启用自动备份期限清理。备份文件须命名为 `niannian-backup-YYYYMMDDTHHMMSSZ.dump`、`.sql.gz`、`.tar.gz` 或 `.zip`，时间为备份快照的 UTC 时间，不因复制而改写；写入完成后才使用该名称。清理不递归、不跟随符号链接/目录联接、不删除其他文件；目录必须仅由可信运维账号写入。此功能不自动创建备份。

Linux Compose 的 `BACKUP_DIRECTORY` 是容器内路径；启用时需通过本地 Compose override 为 worker 挂载对应私有备份目录并授予删除权限，不能只填写主机路径。默认不挂载备份，也不启用自动目录清理；可以先用下面的运维 CLI 在备份所在主机预览和清理。

```sh
# 在 backend/ 执行；先预览，--apply 才物理删除指定目录里的到期备份
python -m app.modules.account.admin prune-backups --directory /srv/niannian/backups
python -m app.modules.account.admin prune-backups --directory /srv/niannian/backups --apply
python -m app.modules.account.admin pending
# 核实全部备份/供应商副本后，用真实报告/工单文件的摘要确认对应范围
python -m app.modules.account.admin confirm-copy <deletion-id> backup --operator <operator-ref> --evidence-file <verified-report>
python -m app.modules.account.admin confirm-copy <deletion-id> provider --provider <exact-provider-from-pending> --operator <operator-ref> --evidence-file <verified-report>
```

确认命令只能在有数据库访问权限的运维环境执行，无公网管理员绕过接口。应核查服务账号、发送时间范围、供应商备份/日志及合同留存；没有完成凭据时保持待处理。升级前的 LEGACY_UNVERIFIED 必须核查历史供应商，而不是直接按当前 Mock 设置确认；若核实从未外发，也需对应库存/配置核验记录。设备系统语音服务无法核实时保留待处理。命令只保存操作人引用与证据的摘要，不保存报告中的个人正文。备份清理成功、期限到期、供应商受理工单、单条 API 记录消失均不能替代全范围核验。

`confirm-copy` 必须提供非空的操作人引用和证据文件。运维人员负责核验证据覆盖范围。

MinIO/S3 服务身份另需对象版本枚举和删除权限；账号文件清理失败会重试，回执保持未完成。云快照、异地复制和非管理目录备份必须另行配置相同或更短期限并核验。恢复旧备份前须停止 API/worker 外部访问，保存并比对当前删除记录，在恢复库重新执行已删除账户的清理和文件删除，再合并现有回执/供应商核验记录，确认已删除账户仍不可登录后才能开放；当前未提供自动跨备份重放工具，不能直接把旧快照当作可上线恢复结果。完整边界仅在 [security](security.md#账户级生命周期) 维护。

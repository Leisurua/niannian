# 念念 · NianNian

**给长辈一个能聊家常的 AI，也给家人一个能及时回应的地方。**

| 长辈端 · 今日安排 | 柿子小念 · 陪伴对话 | 家属端 · 今日守护 |
| :---: | :---: | :---: |
| [![长辈首页，查看下一项提醒或与小念说话](docs/images/app/elder-home.png)](docs/images/app/elder-home.png) | [![小念讲述早餐铺的故事，支持说话和打字](docs/images/app/ai-chat.png)](docs/images/app/ai-chat.png) | [![家属首页，查看长辈的安排和关注事件](docs/images/app/family-home.png)](docs/images/app/family-home.png) |

<p align="center"><sub>Android 双端实机截图 · 使用虚构家庭数据 · 点击图片查看原图</sub></p>

长辈问「上次去公园带了什么？」时，念念可以根据本人允许使用的家庭记忆回答。说「请家人尽快联系我」时，长辈能看到求助有没有发出、家人有没有确认。家属可以安排提醒、留下文字消息，也可以在获得授权后查看一周的互动情况。

念念是一个面向家庭的 AI 陪伴课程项目。Android 老人端和家属端是主要使用入口，Windows 客户端可参与家庭通信。各端共用一套 FastAPI 后端。念念会说明自己的 AI 身份，求助功能不会自动呼叫急救服务。

[期末演示与完成范围](docs/roadmap.md) · [实机录屏剧本与分工](docs/demo-video.md) · [本地运行](docs/deployment.md#本地后端) · [系统架构](docs/architecture.md) · [产品需求](nian-nian-requirements-design.md)

## 从长辈和家人两侧看念念

| 场景 | 长辈能做什么 | 家人能做什么 |
| --- | --- | --- |
| 聊家常 | 用语音或文字提问，打断、重听回答，看数字人随播音变化 | 整理家庭故事和照片，供确认和授权后使用 |
| 记住安排 | 查看今天的事，完成、稍后处理或说明跳过原因 | 设置提醒，查看这一次的实际反馈 |
| 保持联系 | 发求助、看处理进度，收发文字留言 | 确认关注、记录联系结果、标记解决，查看留言回执 |
| 回顾一周 | 决定是否参与统计，随时管理授权 | 查看获准的互动时段、常聊主题和提醒反馈 |

| 把喝水提醒推迟半小时 | 和小念玩「看图找一样」 | 留言约好周六包饺子 |
| :---: | :---: | :---: |
| [![今日提醒，选择三十分钟后再次提醒](docs/images/app/reminder.png)](docs/images/app/reminder.png) | [![配对游戏，选中相同的雨伞后显示答对提示](docs/images/app/matching.png)](docs/images/app/matching.png) | [![家人留言，母女商量周六谁买菜、谁擀皮](docs/images/app/messages.png)](docs/images/app/messages.png) |

**建议从一条提醒开始演示。** 家属设置「晚饭后给花浇水」，长辈选择稍后提醒，再完成这件事。回到家属端刷新，核对同一次提醒的反馈。完整流程见[演示顺序](docs/roadmap.md#真实陪伴主线)。

## 选择运行方式

| 想体验什么 | 从这里开始 |
| --- | --- |
| 在一台手机上切换两个角色 | [启动本地依赖和后端](docs/deployment.md#本地后端)，按 [Android USB 联调](docs/deployment.md#android)配置个人账号测试环境 |
| 体验真实模型和中文语音 | [开发环境接入 LLM](docs/deployment.md#真实-llm-文字联调) · [离线中文模型](docs/deployment.md#离线待机与提醒) |
| 把电脑作为家庭成员接入 | [Windows 客户端](docs/deployment.md#windows) |
| 让多台设备连接同一台服务器 | [Linux 部署](docs/deployment.md#linux-服务端) · [无线配对](docs/deployment.md#无线家庭配对) |

默认聊天使用 Mock。设备能朗读、数字人能动嘴，都不能证明已调用真实模型。演示请使用虚构家庭和独立数据库。

## 代码与文档

| 工作方向 | 代码入口 | 设计与约定 |
| --- | --- | --- |
| 家庭、授权和日常业务 | [后端模块](backend/app/modules/) · [后台任务](backend/app/worker/) | [接口](docs/openapi.yaml) · [数据库](docs/database.md) · [隐私与撤回](docs/security.md) |
| 对话、记忆和语音 | [AI 编排](backend/app/ai/) · [服务接入](backend/app/integrations/) | [一轮对话如何完成](docs/ai.md) |
| Android 与设备 | [双端及共享模块](android/) · [按钮固件](firmware/) | [客户端结构](docs/architecture.md#客户端和交互) |
| 桌面端与部署 | [Windows](windows/) · [部署配置](infra/) | [运行手册](docs/deployment.md) |

[测试方法与验证记录](tests/README.md) · [团队分工与开发准则](AGENTS.md)

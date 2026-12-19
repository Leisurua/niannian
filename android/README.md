# 念念 Android 双端

[USB 安装与配对](../docs/deployment.md#android) · [演示流程](../docs/roadmap.md#真实陪伴主线) · [离线语音](../docs/deployment.md#离线待机与提醒)

老人端和家属端是两个独立应用，可以安装在同一台手机上。首次演示时，家属先建家并生成邀请，长辈使用自己的账号核对并加入。家庭成员关系生效后，再由长辈逐项选择授权。

| 模块 | 主要职责 |
| --- | --- |
| [app-elder](app-elder/src/main/) | 长辈首页、语音、提醒调度、待机唤醒、平板模式及蓝牙求助 |
| [app-family](app-family/src/main/) | 家属入口、后台收件、通知路由与家庭管理 |
| [shared](shared/src/main/java/org/example/niannian/) | Compose 界面、会话和业务状态、网络请求、鉴权与错误处理 |

调试时优先核对两个应用保存的服务地址和当前家庭。设备朗读依赖手机语音能力，真实模型由后端启用。更换包或重插 USB 后，检查反向转发和登录状态。构建及单元测试命令见[测试说明](../tests/README.md)。

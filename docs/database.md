# 当前数据库设计

PostgreSQL/pgvector 是唯一事实库，异步 SQLAlchemy 模型注册于 [platform/models.py](../backend/app/platform/models.py)。业务/平台表见下文，Alembic 自带的 alembic_version 不计入。没有 conversation_message、weekly_report、emergency_contact 等规划表；周报按需聚合，不保存易过期的报告副本。

## 从业务操作定位数据

| 想核对的问题 | 从哪里查 |
| --- | --- |
| 家人为什么看不到一条记忆？ | 先看成员关系和分项授权，再核对记忆主体、确认状态、删除状态和索引版本 |
| 同一提醒是否反馈了两次？ | 区分提醒规则与当次执行，按执行记录和幂等键核对 |
| 通知发出后谁处理了？ | 分开查看关注事件、通知尝试与家属处理记录 |
| 家庭消息是否已读？ | 从留言找到接收成员对应的投递记录，区分接收与已读 |
| 后台任务为何没有完成？ | 检查任务状态、租约、下一次重试与 worker 心跳 |

[字段字典](#字段字典) · [迁移与生命周期](#迁移和生命周期) · [权限规则](security.md) · [运行运维](deployment.md)

## 关系和约定

- User 通过 FamilyMember 加入 Family；Consent 连接家庭、主体和指定 grantee。角色属于家庭关系，不属于全局用户身份。
- Memory → MemoryChunk → MemoryEmbedding；FileAsset 关联主体、家庭和 Memory。向量/文件读取仍检查源资源和当前授权，不独立授予访问权。
- Reminder → ReminderExecution；Conversation → SignalEvent → Notification → NotificationAttempt。
- ProactivePreference / DailyCounter、NotificationPreference 按家庭、主体或收件人隔离；Task 使用业务键和资源版本协作。
- 主键通常 UUIDv7，计数/共同设置使用复合主键；时间为带时区时间戳，调度另保存本地日期、时间、IANA 时区。FamilyMember 的公开 version 根据 updated_at 计算，不是独立列。
- 外键和 CHECK/唯一约束保护结构；家庭/Consent/状态授权由服务查询执行，不能只依靠外键或 UI。

## 字段字典

下列是当前模型字段，不复制 API DTO。PK 为主键，NULL 表示可空；默认值区分数据库 SQL 与应用创建时赋值。未列默认值不代表 API 可省略。完整 SQL 与建表顺序以 [Alembic 迁移](../backend/alembic/versions/) 为准。

### user

身份、个人账号凭证与可访问状态。模型：[User](../backend/app/modules/auth/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `global_status` | `VARCHAR(16)` | NOT NULL | SQL: ACTIVE |
| `display_name` | `VARCHAR(120)` | NOT NULL | — |
| `username` | `VARCHAR(32)` | NULL / UNIQUE | 个人账号名，统一为小写 |
| `password_hash` | `TEXT` | NULL | 带随机盐及工作因子的密码摘要 |
| `phone_ciphertext` | `TEXT` | NULL | — |
| `phone_hash` | `CHAR(64)` | NULL | — |
| `phone_last4` | `CHAR(4)` | NULL | — |
| `accessibility_settings` | `JSONB` | NOT NULL | SQL: {} |
| `timezone` | `VARCHAR(64)` | NOT NULL | SQL: Asia/Shanghai |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `deleted_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |

约束与索引：

- CHECK `global_status IN ('ACTIVE','SUSPENDED','DELETED')`
- CHECK `jsonb_typeof(accessibility_settings) = 'object'`
- CHECK `length(display_name) > 0`
- CHECK `(username IS NULL) = (password_hash IS NULL)`
- UNIQUE `phone_hash`

### family

家庭边界与创建者。 模型：[Family](../backend/app/modules/family/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `name` | `VARCHAR(120)` | NOT NULL | — |
| `created_by_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `status` | `VARCHAR(16)` | NOT NULL | SQL: ACTIVE |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `deleted_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |

约束与索引：

- CHECK `length(name) > 0`
- CHECK `status IN ('ACTIVE','SUSPENDED','DELETED')`

### audit_log

安全、敏感访问和幂等元数据；业务追加，不存正文。 模型：[AuditLog](../backend/app/modules/audit/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `actor_user_id` | `UUID` | NULL | → user.id，ON DELETE SET NULL |
| `family_id` | `UUID` | NULL | → family.id，ON DELETE SET NULL |
| `action` | `VARCHAR(64)` | NOT NULL | — |
| `target_type` | `VARCHAR(48)` | NOT NULL | — |
| `target_id` | `UUID` | NULL | — |
| `reason` | `VARCHAR(240)` | NULL | — |
| `request_id` | `VARCHAR(96)` | NULL | — |
| `result` | `VARCHAR(16)` | NOT NULL | SQL: SUCCEEDED |
| `metadata_redacted` | `JSONB` | NOT NULL | SQL: {} |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `jsonb_typeof(metadata_redacted) = 'object'`
- CHECK `result IN ('SUCCEEDED','FAILED','DENIED')`
- INDEX `ix_audit_actor_created` (audit_log.actor_user_id, audit_log.created_at)

### family_member

家庭内角色、状态和细粒度权限。 模型：[FamilyMember](../backend/app/modules/family/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `family_id` | `UUID` | NOT NULL | → family.id，ON DELETE RESTRICT |
| `user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `role` | `VARCHAR(32)` | NOT NULL | — |
| `status` | `VARCHAR(16)` | NOT NULL | SQL: PENDING |
| `permission_codes` | `JSONB` | NOT NULL | SQL: {} |
| `invited_by_user_id` | `UUID` | NULL | → user.id，ON DELETE SET NULL |
| `joined_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `left_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `jsonb_typeof(permission_codes) = 'object'`
- CHECK `role IN ('ELDER','CHILD','CAREGIVER','EMERGENCY_CONTACT')`
- CHECK `status IN ('PENDING','ACTIVE','REVOKED','LEFT')`
- INDEX `ix_member_family_status` (family_member.family_id, family_member.status)
- UNIQUE INDEX `uq_member_current` (family_member.family_id, family_member.user_id) WHERE `status IN ('PENDING','ACTIVE')`

### family_invitation

一次邀请的摘要、目标角色、次数和期限。 模型：[FamilyInvitation](../backend/app/modules/family/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `family_id` | `UUID` | NOT NULL | → family.id，ON DELETE RESTRICT |
| `created_by_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `token_hash` | `CHAR(64)` | NOT NULL | — |
| `target_role` | `VARCHAR(32)` | NOT NULL | — |
| `expires_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | — |
| `max_usage` | `INTEGER` | NOT NULL | SQL: 1 |
| `used_count` | `INTEGER` | NOT NULL | SQL: 0 |
| `used_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `status` | `VARCHAR(16)` | NOT NULL | SQL: ACTIVE |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `expires_at > created_at`
- CHECK `max_usage > 0 AND used_count >= 0 AND used_count <= max_usage`
- CHECK `status IN ('ACTIVE','USED','REVOKED','EXPIRED')`
- CHECK `target_role IN ('ELDER','CHILD','CAREGIVER','EMERGENCY_CONTACT')`
- UNIQUE `token_hash`

### consent

按主体/grantee/scope 追加的授权历史，以最新记录判定有效性。 模型：[Consent](../backend/app/modules/consent/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `family_id` | `UUID` | NOT NULL | → family.id，ON DELETE RESTRICT |
| `subject_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `grantor_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `grantee_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `scope` | `VARCHAR(40)` | NOT NULL | — |
| `status` | `VARCHAR(16)` | NOT NULL | SQL: GRANTED |
| `version` | `INTEGER` | NOT NULL | SQL: 1 |
| `source` | `VARCHAR(24)` | NOT NULL | SQL: SETTINGS |
| `granted_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `revoked_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `expires_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `replaced_by_id` | `UUID` | NULL | → consent.id，ON DELETE SET NULL |
| `audit_log_id` | `UUID` | NULL | → audit_log.id，ON DELETE SET NULL |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `scope IN ('VOICE','PORTRAIT','FAMILY_MEMORY','HEALTH_MEDICATION','CONVERSATION_SUMMARY','CAMERA_PROXIMITY','NOTIFICATION_TO_FAMILY')`
- CHECK `source IN ('ONBOARDING','SETTINGS','IMPORT')`
- CHECK `status <> 'GRANTED' OR granted_at IS NOT NULL`
- CHECK `status <> 'REVOKED' OR revoked_at IS NOT NULL`
- CHECK `status IN ('GRANTED','REVOKED','EXPIRED')`
- CHECK `version > 0`
- INDEX `ix_consent_granted` (consent.family_id, consent.subject_user_id, consent.grantee_user_id, consent.scope) WHERE `status = 'GRANTED'`

### device_binding

登录设备绑定及公开注册/列表；注册将当前会话关联到设备和选定家庭，留言访问更新最后活动时间。ACTIVE 表示绑定有效，不代表在线。 模型：[DeviceBinding](../backend/app/modules/device/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `device_id_hash` | `CHAR(64)` | NOT NULL | — |
| `owner_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `family_id` | `UUID` | NULL（兼容旧绑定） | → family.id，ON DELETE RESTRICT；公开注册必填 |
| `client_kind` | `VARCHAR(24)` | NULL（兼容旧绑定） | ELDER_MOBILE / FAMILY_MOBILE |
| `device_type` | `VARCHAR(32)` | NOT NULL | — |
| `app_version` | `VARCHAR(64)` | NOT NULL | — |
| `os_version` | `VARCHAR(64)` | NOT NULL | — |
| `kiosk_status` | `VARCHAR(24)` | NOT NULL | SQL: UNKNOWN |
| `wakeword_status` | `VARCHAR(24)` | NOT NULL | SQL: UNKNOWN |
| `ble_status` | `VARCHAR(24)` | NOT NULL | SQL: DISCONNECTED |
| `camera_permission` | `VARCHAR(16)` | NOT NULL | SQL: UNKNOWN |
| `phone_permission` | `VARCHAR(16)` | NOT NULL | SQL: UNKNOWN |
| `capabilities` | `JSONB` | NOT NULL | SQL: {} |
| `status` | `VARCHAR(16)` | NOT NULL | SQL: ACTIVE |
| `last_seen_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `last_state_change_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `ble_status IN ('DISCONNECTED','CONNECTING','CONNECTED','LOW_BATTERY','ERROR')`
- CHECK `camera_permission IN ('UNKNOWN','GRANTED','DENIED')`
- CHECK `device_type IN ('ANDROID_TABLET','ANDROID_PHONE','OTHER')`
- CHECK `client_kind IN ('ELDER_MOBILE','FAMILY_MOBILE')`
- CHECK `jsonb_typeof(capabilities) = 'object'`
- CHECK `kiosk_status IN ('UNKNOWN','ACTIVE','CONFIG_ERROR','DISABLED')`
- CHECK `phone_permission IN ('UNKNOWN','GRANTED','DENIED')`
- CHECK `status IN ('ACTIVE','UNBOUND','LOST','DISABLED')`
- CHECK `wakeword_status IN ('UNKNOWN','READY','DISABLED','ERROR')`
- INDEX `ix_device_owner_seen` (device_binding.owner_user_id, device_binding.last_seen_at)
- UNIQUE `device_id_hash`

### device_session

用户登录会话和刷新令牌摘要；退出/复用可撤销。 模型：[DeviceSession](../backend/app/modules/auth/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `device_binding_id` | `UUID` | NULL | → device_binding.id，ON DELETE SET NULL |
| `refresh_token_hash` | `CHAR(64)` | NOT NULL | — |
| `issued_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `expires_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | — |
| `revoked_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `logout_reason` | `VARCHAR(32)` | NULL | — |
| `last_seen_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `ip_hash` | `CHAR(64)` | NULL | — |
| `user_agent_hash` | `CHAR(64)` | NULL | — |

约束与索引：

- CHECK `expires_at > issued_at`
- UNIQUE `refresh_token_hash`

### family_message

人工家庭文字留言，独立于 AI 会话，不保存 AI 逐字稿。模型：[FamilyMessage](../backend/app/modules/message/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `sequence` | `BIGINT` | NOT NULL，UNIQUE | 数据库 IDENTITY；升序分页 |
| `family_id` | `UUID` | NOT NULL | → family.id，ON DELETE RESTRICT |
| `sender_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `destination_role` | `VARCHAR(16)` | NOT NULL | ELDER / CHILD / CAREGIVER |
| `priority` | `VARCHAR(16)` | NOT NULL | NORMAL / IMPORTANT |
| `text` | `TEXT` | NOT NULL | 1～2000 字符 |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

CHECK 限制角色、优先级和正文长度；`ix_message_family_sequence` 索引 `(family_id, sequence)`。发送与收件成员快照同事务写入，复用现有审计哈希实现默认 24 小时的发送幂等；家庭行锁保证同家庭提交顺序与序号一致。

### message_delivery

发送时每位接收成员一行，不依赖其设备是否在线或已注册。模型：[MessageDelivery](../backend/app/modules/message/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `message_id` | `UUID` | NOT NULL | → family_message.id，ON DELETE CASCADE |
| `recipient_member_id` | `UUID` | NOT NULL | → family_member.id，ON DELETE RESTRICT；公开 DTO 返回该成员的 user_id |
| `received_at` | `TIMESTAMP WITH TIME ZONE` | NULL | 首次客户端接收回执时间 |
| `read_at` | `TIMESTAMP WITH TIME ZONE` | NULL | 首次本人已读确认时间 |

UNIQUE `(message_id, recipient_member_id)`，索引 `(recipient_member_id, message_id)`；CHECK 已读时必须已有接收时间。公开状态由时间字段派生为 QUEUED / RECEIVED / READ，重复回执不覆盖首次时间、不降级状态。收件资格绑定发送时的成员关系，撤销后不能继续拉取或写回执，重新入家也不恢复旧收件资格；留存与删除限制见 [security](security.md)。

### memory

版本化家庭记忆；候选不是事实，字段内容仍属于敏感数据。 模型：[Memory](../backend/app/modules/memory/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `family_id` | `UUID` | NOT NULL | → family.id，ON DELETE RESTRICT |
| `subject_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `source_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `type` | `VARCHAR(24)` | NOT NULL | — |
| `title` | `VARCHAR(240)` | NOT NULL | — |
| `content` | `TEXT` | NOT NULL | — |
| `source` | `VARCHAR(24)` | NOT NULL | — |
| `version` | `INTEGER` | NOT NULL | SQL: 1 |
| `attributes` | `JSONB` | NOT NULL | SQL: {} |
| `required_consent_scope` | `VARCHAR(40)` | NOT NULL | SQL: FAMILY_MEMORY |
| `verification_status` | `VARCHAR(16)` | NOT NULL | SQL: PENDING |
| `verified_by` | `UUID` | NULL | → user.id，ON DELETE SET NULL |
| `verified_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `visibility` | `VARCHAR(24)` | NOT NULL | SQL: AUTHORIZED_SCOPE |
| `expires_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `revoked_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `deleted_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `jsonb_typeof(attributes) = 'object'`
- CHECK `required_consent_scope IN ('VOICE','PORTRAIT','FAMILY_MEMORY','HEALTH_MEDICATION','CONVERSATION_SUMMARY','CAMERA_PROXIMITY','NOTIFICATION_TO_FAMILY')`
- CHECK `source IN ('FAMILY_MEMBER','USER','AI_CANDIDATE','IMPORT')`
- CHECK `type IN ('PERSON','RELATIONSHIP','EVENT','PLACE','PREFERENCE','TABOO','PHOTO')`
- CHECK `verification_status <> 'CONFIRMED' OR verified_at IS NOT NULL`
- CHECK `verification_status IN ('PENDING','CONFIRMED','REJECTED','REVOKED','DELETED')`
- CHECK `version > 0 AND length(title) > 0`
- CHECK `visibility IN ('OWNER_ONLY','AUTHORIZED_SCOPE','SPECIFIC_CONSENT')`
- INDEX `ix_memory_scope` (memory.family_id, memory.subject_user_id, memory.verification_status)

### file_asset

私有对象元数据；当前只提供关联记忆的照片流程。 模型：[FileAsset](../backend/app/modules/memory/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `owner_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `family_id` | `UUID` | NOT NULL | → family.id，ON DELETE RESTRICT |
| `memory_id` | `UUID` | NULL | → memory.id，ON DELETE SET NULL |
| `conversation_id` | `UUID` | NULL | → conversation.id，ON DELETE SET NULL |
| `object_key` | `VARCHAR(512)` | NOT NULL | — |
| `media_type` | `VARCHAR(24)` | NOT NULL | — |
| `mime_type` | `VARCHAR(120)` | NOT NULL | — |
| `size_bytes` | `BIGINT` | NOT NULL | — |
| `checksum` | `CHAR(64)` | NOT NULL | — |
| `status` | `VARCHAR(24)` | NOT NULL | SQL: PENDING_UPLOAD |
| `retention_until` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `deleted_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `media_type IN ('PHOTO','AUDIO','OTHER')`
- CHECK `size_bytes >= 0`
- CHECK `status IN ('PENDING_UPLOAD','AVAILABLE','QUARANTINED','DELETE_REQUESTED','DELETED','FAILED')`
- INDEX `ix_file_memory_status` (file_asset.memory_id, file_asset.status)
- UNIQUE `object_key`

### reminder

结构化周期/时区及当前版本；next_due_at 供 worker 调度。 模型：[Reminder](../backend/app/modules/reminder/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `family_id` | `UUID` | NOT NULL | → family.id，ON DELETE RESTRICT |
| `owner_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `created_by_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `type` | `VARCHAR(24)` | NOT NULL | — |
| `title` | `VARCHAR(240)` | NOT NULL | — |
| `content` | `TEXT` | NOT NULL | — |
| `schedule_time_local` | `TIME WITHOUT TIME ZONE` | NOT NULL | — |
| `timezone` | `VARCHAR(64)` | NOT NULL | — |
| `start_date` | `DATE` | NOT NULL | — |
| `end_date` | `DATE` | NULL | — |
| `recurrence_kind` | `VARCHAR(24)` | NOT NULL | SQL: ONCE |
| `recurrence_interval` | `INTEGER` | NOT NULL | SQL: 1 |
| `days_of_week` | `SMALLINT[]` | NOT NULL | SQL: {} |
| `quiet_hours_start` | `TIME WITHOUT TIME ZONE` | NULL | — |
| `quiet_hours_end` | `TIME WITHOUT TIME ZONE` | NULL | — |
| `quiet_hours_timezone` | `VARCHAR(64)` | NULL | — |
| `escalation_policy` | `JSONB` | NOT NULL | SQL: {} |
| `active` | `BOOLEAN` | NOT NULL | SQL: true |
| `version` | `INTEGER` | NOT NULL | SQL: 1 |
| `next_due_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `deleted_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |

约束与索引：

- CHECK `(quiet_hours_start IS NULL AND quiet_hours_end IS NULL AND quiet_hours_timezone IS NULL) OR (quiet_hours_start IS NOT NULL AND quiet_hours_end IS NOT NULL AND quiet_hours_timezone IS NOT NULL)`
- CHECK `days_of_week <@ ARRAY[0,1,2,3,4,5,6]::smallint[]`
- CHECK `end_date IS NULL OR end_date >= start_date`
- CHECK `jsonb_typeof(escalation_policy) = 'object'`
- CHECK `recurrence_interval > 0 AND version > 0`
- CHECK `recurrence_kind IN ('ONCE','DAILY','WEEKLY','INTERVAL')`
- CHECK `type IN ('CALENDAR','WEATHER','MEDICATION','WATER','CLOTHING','COMPANIONSHIP')`
- INDEX `ix_reminder_due` (reminder.owner_user_id, reminder.active, reminder.next_due_at)
- INDEX `ix_reminder_family_owner` (reminder.family_id, reminder.owner_user_id)

### reminder_execution

一次发生和反馈；occurrence_key 保证幂等，不等于真实服药或送达。 模型：[ReminderExecution](../backend/app/modules/reminder/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `reminder_id` | `UUID` | NOT NULL | → reminder.id，ON DELETE RESTRICT |
| `owner_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `occurrence_key` | `VARCHAR(96)` | NOT NULL | — |
| `scheduled_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | — |
| `local_date` | `DATE` | NOT NULL | — |
| `local_time` | `TIME WITHOUT TIME ZONE` | NOT NULL | — |
| `triggered_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `feedback_status` | `VARCHAR(20)` | NOT NULL | SQL: PENDING |
| `feedback_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `feedback_note` | `TEXT` | NULL | — |
| `source` | `VARCHAR(16)` | NOT NULL | SQL: ONLINE |
| `next_due_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `attempt_count` | `INTEGER` | NOT NULL | SQL: 0 |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `attempt_count >= 0`
- CHECK `feedback_status IN ('PENDING','DONE','LATER','SKIPPED','NO_RESPONSE')`
- CHECK `source IN ('ONLINE','OFFLINE')`
- INDEX `ix_execution_owner_time` (reminder_execution.owner_user_id, reminder_execution.scheduled_at, reminder_execution.feedback_status)
- UNIQUE `reminder_id, occurrence_key`

### conversation

本人文字会话、受控摘要与序号/租约元数据；没有持久逐字消息表。 模型：[Conversation](../backend/app/modules/conversation/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `owner_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `family_id` | `UUID` | NOT NULL | → family.id，ON DELETE RESTRICT |
| `device_binding_id` | `UUID` | NULL | → device_binding.id，ON DELETE SET NULL |
| `started_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `ended_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `status` | `VARCHAR(20)` | NOT NULL | SQL: ACTIVE |
| `summary_status` | `VARCHAR(20)` | NOT NULL | SQL: NOT_REQUESTED |
| `summary_text` | `TEXT` | NULL | — |
| `summary_version` | `INTEGER` | NOT NULL | SQL: 1 |
| `summary_retention_until` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `provider_metadata` | `JSONB` | NOT NULL | SQL: {} |
| `deleted_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `backend_state` | `VARCHAR(16)` | NOT NULL | SQL: IDLE |
| `input_mode` | `VARCHAR(24)` | NOT NULL | SQL: TEXT |
| `client_sequence` | `BIGINT` | NOT NULL | SQL: 0 |
| `server_sequence` | `BIGINT` | NOT NULL | SQL: 0 |

约束与索引：

- CHECK `backend_state IN ('IDLE','LISTENING','THINKING','SPEAKING','WARNING','OFFLINE','ERROR')`
- CHECK `client_sequence >= 0 AND server_sequence >= 0`
- CHECK `ended_at IS NULL OR ended_at >= started_at`
- CHECK `input_mode IN ('VOICE','TEXT','LOCAL_WAKEWORD')`
- CHECK `jsonb_typeof(provider_metadata) = 'object'`
- CHECK `status IN ('ACTIVE','COMPLETED','INTERRUPTED','FAILED','DELETED')`
- CHECK `summary_status IN ('NOT_REQUESTED','PENDING','READY','FAILED','DELETED')`
- CHECK `summary_version > 0`
- INDEX `ix_conversation_owner_started` (conversation.owner_user_id, conversation.started_at)

### memory_chunk

可失效的文本分块，由源记忆级联关联。 模型：[MemoryChunk](../backend/app/modules/memory/index_models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `memory_id` | `UUID` | NOT NULL | → memory.id，ON DELETE CASCADE |
| `ordinal` | `INTEGER` | NOT NULL | SQL: 0 |
| `content` | `TEXT` | NOT NULL | — |
| `content_hash` | `CHAR(64)` | NOT NULL | — |
| `status` | `VARCHAR(16)` | NOT NULL | SQL: ACTIVE |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `deleted_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |

约束与索引：

- CHECK `ordinal >= 0`
- CHECK `status IN ('ACTIVE','STALE','DELETED')`
- UNIQUE `memory_id, ordinal`

### memory_embedding

支持本地 BGE 的 512 维真实向量及演示用 8 维 Mock；provider/model/model_version/dimension 标识向量空间，metadata 保存源版本，不单独构成可读事实。模型：[MemoryEmbedding](../backend/app/modules/memory/index_models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `memory_chunk_id` | `UUID` | NOT NULL | → memory_chunk.id，ON DELETE CASCADE |
| `provider` | `VARCHAR(64)` | NOT NULL | — |
| `model` | `VARCHAR(128)` | NOT NULL | — |
| `model_version` | `VARCHAR(64)` | NOT NULL | — |
| `dimension` | `INTEGER` | NOT NULL | — |
| `embedding` | `VECTOR` | NULL | — |
| `status` | `VARCHAR(16)` | NOT NULL | SQL: PENDING |
| `metadata` | `JSONB` | NOT NULL | SQL: {} |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `invalidated_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |

约束与索引：

- CHECK `dimension > 0`
- CHECK `jsonb_typeof(metadata) = 'object'`
- CHECK `status <> 'ACTIVE' OR (embedding IS NOT NULL AND vector_dims(embedding) = dimension AND vector_norm(embedding) > 0)`
- CHECK `status IN ('PENDING','ACTIVE','STALE','DELETED','FAILED')`

### task_outbox

后台任务、唯一业务键、租约、重试和 DEAD。 模型：[Task](../backend/app/platform/tasks.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `family_id` | `UUID` | NOT NULL | → family.id，ON DELETE RESTRICT |
| `resource_id` | `UUID` | NOT NULL | — |
| `resource_version` | `INTEGER` | NOT NULL | — |
| `kind` | `VARCHAR(32)` | NOT NULL | — |
| `business_key` | `VARCHAR(200)` | NOT NULL | — |
| `status` | `VARCHAR(16)` | NOT NULL | SQL: PENDING |
| `attempts` | `INTEGER` | NOT NULL | SQL: 0 |
| `max_attempts` | `INTEGER` | NOT NULL | SQL: 5 |
| `available_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `lease_token` | `UUID` | NULL | — |
| `lease_until` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `last_error_code` | `VARCHAR(64)` | NULL | — |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `(status = 'RUNNING' AND lease_token IS NOT NULL AND lease_until IS NOT NULL) OR (status <> 'RUNNING' AND lease_token IS NULL AND lease_until IS NULL)`
- CHECK `attempts >= 0 AND max_attempts > 0 AND attempts <= max_attempts`
- CHECK `kind IN ('MEMORY_INDEX','MEMORY_CLEANUP','FILE_CLEANUP','CONVERSATION_SUMMARY','CONVERSATION_SUMMARY_CLEANUP','NOTIFICATION_DISPATCH','SIGNAL_CLEANUP','NOTIFICATION_CLEANUP')`
- CHECK `resource_version > 0`
- CHECK `status IN ('PENDING','RUNNING','RETRY','SUCCEEDED','DEAD')`
- INDEX `ix_task_lease` (task_outbox.status, task_outbox.lease_until)
- INDEX `ix_task_ready` (task_outbox.status, task_outbox.available_at)
- UNIQUE `business_key`

### proactive_preference

家属提议/老人确认的共同版本和本人暂停。 模型：[ProactivePreference](../backend/app/modules/conversation/proactive_models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `family_id` | `UUID` | PK | → family.id，ON DELETE RESTRICT |
| `owner_user_id` | `UUID` | PK | → user.id，ON DELETE RESTRICT |
| `timezone` | `VARCHAR(64)` | NOT NULL | — |
| `window_start` | `TIME WITHOUT TIME ZONE` | NOT NULL | — |
| `window_end` | `TIME WITHOUT TIME ZONE` | NOT NULL | — |
| `quiet_start` | `TIME WITHOUT TIME ZONE` | NULL | — |
| `quiet_end` | `TIME WITHOUT TIME ZONE` | NULL | — |
| `daily_cap` | `SMALLINT` | NOT NULL | SQL: 0 |
| `version` | `INTEGER` | NOT NULL | SQL: 1 |
| `proposed_by_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `confirmed_by_user_id` | `UUID` | NULL | → user.id，ON DELETE RESTRICT |
| `confirmed_version` | `INTEGER` | NULL | — |
| `paused_on` | `DATE` | NULL | — |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `(confirmed_by_user_id IS NULL AND confirmed_version IS NULL) OR (confirmed_by_user_id IS NOT NULL AND confirmed_version IS NOT NULL AND confirmed_by_user_id = owner_user_id AND confirmed_version = version)`
- CHECK `(quiet_start IS NULL) = (quiet_end IS NULL)`
- CHECK `daily_cap BETWEEN 0 AND 3`
- CHECK `version > 0`

### proactive_daily_counter

按家庭、主体和本地日期计算的使用额度。 模型：[ProactiveDailyCounter](../backend/app/modules/conversation/proactive_models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `family_id` | `UUID` | PK | → proactive_preference.family_id，ON DELETE CASCADE |
| `owner_user_id` | `UUID` | PK | → proactive_preference.owner_user_id，ON DELETE CASCADE |
| `local_date` | `DATE` | PK | — |
| `used_count` | `SMALLINT` | NOT NULL | SQL: 0 |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `used_count BETWEEN 0 AND 3`

### signal_event

主动求助复用本表，无新增迁移：`type=EMERGENCY`、`policy_version=explicit-help-1.0.0`、`trigger_category=EXPLICIT_HELP_BUTTON/EXPLICIT_HELP_VOICE`，`source_conversation_id=NULL`，来源核验为本人当前长辈成员资格。无授权联系人/无渠道使用 `NOTIFICATION_FAILED` 与固定 `rule_id` 说明；幂等键摘要复用审计表。去重、保留与读取边界见 [security](security.md#关注事件联系与外发)。

识别来源复用 `policy_version` 保存：`w7-mock-1.0.0` 为演示短语，`signals-rule-1.0.0` 为确定性规则，`signals-semantic-1.0.0` 为经原文校验的真实 LLM 语义线索。API 据此返回 `recognition_mode`，不新增字段或迁移。语义证据原文不落库，`source_message_id`、`evidence_hash` 仍为空。

受规则验证的有限非紧急事件，以及老人主动创建的求助事件；当前 source_message_id 留空，不创建伪持久化消息。 模型：[SignalEvent](../backend/app/modules/signal/models.py)。家属处理复用已有字段：确认 → ACKNOWLEDGED、人工记录已联系 → CONTACTED、标记误报 → FALSE_POSITIVE、确认解决 → RESOLVED；更新 `last_action_by` / `last_action_at`，解决时写 `resolved_at` / `resolution_code=FAMILY_CONFIRMED`。各次操作写入现有审计表，重复操作不改处理时间，保留期限不延长。事件动作复用既有字段；联系人与发送回执字段通过 `20261023_attention_contacts` 迁移增加。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `owner_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `family_id` | `UUID` | NOT NULL | → family.id，ON DELETE RESTRICT |
| `type` | `VARCHAR(32)` | NOT NULL | — |
| `severity` | `VARCHAR(8)` | NOT NULL | SQL: L1 |
| `source_conversation_id` | `UUID` | NULL | → conversation.id，ON DELETE SET NULL |
| `source_message_id` | `UUID` | NULL | — |
| `evidence_summary` | `TEXT` | NULL | — |
| `evidence_hash` | `VARCHAR(64)` | NULL | — |
| `confidence` | `NUMERIC(5, 4)` | NULL | — |
| `rule_id` | `VARCHAR(96)` | NULL | — |
| `rule_version` | `VARCHAR(64)` | NULL | — |
| `policy_version` | `VARCHAR(64)` | NOT NULL | — |
| `trigger_category` | `VARCHAR(64)` | NOT NULL | — |
| `consent_check_result` | `VARCHAR(16)` | NOT NULL | — |
| `status` | `VARCHAR(24)` | NOT NULL | SQL: DETECTED |
| `dedupe_key` | `VARCHAR(64)` | NULL | — |
| `duplicate_of_id` | `UUID` | NULL | → signal_event.id，ON DELETE SET NULL |
| `detected_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `validated_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `notified_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `last_action_by` | `UUID` | NULL | → user.id，ON DELETE SET NULL |
| `last_action_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `resolution_code` | `VARCHAR(32)` | NULL | — |
| `failure_code` | `VARCHAR(64)` | NULL | 无授权接收人或全部通知渠道失败 |
| `resolved_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `retention_until` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | — |
| `deleted_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |

约束与索引：

- CHECK `confidence BETWEEN 0 AND 1`
- CHECK `consent_check_result IN ('ALLOWED','DENIED','WITHHELD')`
- CHECK `retention_until >= detected_at`
- CHECK `severity IN ('L0','L1','L2','L3','L4')`
- CHECK `source_message_id IS NULL AND evidence_hash IS NULL`
- CHECK `status IN ('DETECTED','VALIDATED','NOTIFIED','ACKNOWLEDGED','CONTACTED','FALSE_POSITIVE','RESOLVED','WITHHELD','NOTIFICATION_FAILED')`
- CHECK `type IN ('PHYSICAL_DISCOMFORT','EMOTION_EXPRESSION','IMPORTANT_MEMORY','MISS_FAMILY','SCAM_RISK','EMERGENCY')`
- INDEX `ix_signal_dedupe` (signal_event.dedupe_key)
- INDEX `ix_signal_family_owner` (signal_event.family_id, signal_event.owner_user_id, signal_event.detected_at)

### notification

指定收件人的最小通知及派发/保留期限；SENT 不代表设备送达。 模型：[Notification](../backend/app/modules/notification/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `signal_event_id` | `UUID` | NULL | → signal_event.id，ON DELETE SET NULL |
| `reminder_execution_id` | `UUID` | NULL | → reminder_execution.id，ON DELETE SET NULL |
| `recipient_user_id` | `UUID` | NULL | → user.id，ON DELETE SET NULL |
| `recipient_contact_snapshot` | `JSONB` | NULL | — |
| `channel` | `VARCHAR(16)` | NOT NULL | — |
| `status` | `VARCHAR(20)` | NOT NULL | SQL: PENDING |
| `summary` | `TEXT` | NOT NULL | — |
| `policy_version` | `VARCHAR(64)` | NOT NULL | — |
| `provider` | `VARCHAR(64)` | NULL | — |
| `action` | `VARCHAR(24)` | NOT NULL | SQL: NONE |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `sent_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `delivered_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `read_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `action_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `error_code` | `VARCHAR(64)` | NULL | — |
| `dedupe_key` | `VARCHAR(64)` | NULL | — |
| `retention_until` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | — |
| `dispatch_deadline` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | — |
| `deleted_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |

约束与索引：

- CHECK `action IN ('NONE','ACKNOWLEDGED','CONTACTED','FALSE_POSITIVE')`
- CHECK `channel IN ('IN_APP','PUSH','SMS','PHONE')`
- CHECK `length(summary) <= 240`
- CHECK `retention_until >= created_at AND dispatch_deadline >= created_at`
- CHECK `status IN ('PENDING','QUEUED','SENT','DELIVERED','READ','FAILED','CANCELLED')`
- INDEX `ix_notification_recipient` (notification.recipient_user_id, notification.created_at)
- UNIQUE INDEX `ux_notification_active_dedupe` (notification.dedupe_key) WHERE `status <> 'CANCELLED' AND deleted_at IS NULL`

### notification_attempt

尝试号、固定错误和重试时间，不保存 Provider 私有正文。 模型：[NotificationAttempt](../backend/app/modules/notification/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `notification_id` | `UUID` | NOT NULL | → notification.id，ON DELETE CASCADE |
| `attempt_no` | `INTEGER` | NOT NULL | — |
| `provider` | `VARCHAR(64)` | NOT NULL | — |
| `status` | `VARCHAR(16)` | NOT NULL | SQL: STARTED |
| `started_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `finished_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |
| `provider_message_id` | `VARCHAR(160)` | NULL | — |
| `error_code` | `VARCHAR(64)` | NULL | — |
| `error_detail_redacted` | `TEXT` | NULL | — |
| `retry_at` | `TIMESTAMP WITH TIME ZONE` | NULL | — |

约束与索引：

- CHECK `attempt_no > 0`
- CHECK `status IN ('STARTED','SUCCEEDED','FAILED','RETRY_SCHEDULED')`
- UNIQUE `notification_id, attempt_no`

### notification_preference

收件人通知渠道/时区/免打扰，与老人主动邀请设置独立。 模型：[NotificationPreference](../backend/app/modules/notification/models.py)。

| 字段 | PostgreSQL 类型 | NULL / 键 | 默认或关联 |
| --- | --- | --- | --- |
| `id` | `UUID` | PK | 应用: uuid7() |
| `family_id` | `UUID` | NOT NULL | → family.id，ON DELETE RESTRICT |
| `owner_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `recipient_user_id` | `UUID` | NOT NULL | → user.id，ON DELETE RESTRICT |
| `channels` | `JSONB` | NOT NULL | — |
| `timezone` | `VARCHAR(64)` | NOT NULL | — |
| `quiet_hours_start` | `TIME WITHOUT TIME ZONE` | NULL | — |
| `quiet_hours_end` | `TIME WITHOUT TIME ZONE` | NULL | — |
| `version` | `INTEGER` | NOT NULL | SQL: 1 |
| `created_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |
| `updated_at` | `TIMESTAMP WITH TIME ZONE` | NOT NULL | SQL: now() |

约束与索引：

- CHECK `(quiet_hours_start IS NULL) = (quiet_hours_end IS NULL)`
- CHECK `jsonb_typeof(channels) = 'array' AND channels <@ '["IN_APP","PUSH"]'::jsonb`
- CHECK `version > 0`
- UNIQUE `family_id, owner_user_id, recipient_user_id`

## 迁移和生命周期

保留现有全部 Alembic 历史，当前迁移头为 `20261130_voice_capacity`。从 backend/ 运行 `python -m alembic upgrade head`；修改数据库时新增兼容迁移，不因为文档整理重写旧迁移或删除已有数据。普通功能修改不要求空库回退演练。

降级 `20261130_voice_capacity` 前，迁移会检查同一家庭内是否有成员拥有多个 ACTIVE 音色。如果存在，降级会中止，不修改已有音色或长辈选择。此时保留当前数据库结构，并使用与该结构兼容的后端版本修复，不要自动撤回音色以强行降级。

### service_heartbeat

每种长运行服务只保留当前实例的 `instance_id`、`started_at` 和 `last_seen_at`。普通 worker 每隔数秒 UPSERT `service=worker`；正常退出仅在实例仍为本人时删除，避免旧实例覆盖或删除新实例心跳。`/health/ready` 和容器 healthcheck 只公开状态与心跳年龄，不公开实例标识。

撤权/删除先隐藏，后台清理向量、对象和通知；已删除行、外部字节和副本的清理是不同步骤。账户删除/导出和保留期规则见 [security](security.md)，未覆盖的外部副本和端侧入口见 [roadmap](roadmap.md)。本人导出格式版本 2 还包含当前可用的声音档案元数据、本人私有样本/试听文件及声音偏好；不导出供应商音色句柄、工作空间、已撤回/删除/过期版本，也不声称包含未持久化的会话录音或逐字稿。

## 账户生命周期（20261025_account_lifecycle）

`account_deletion`：`id` UUID 主键、`user_id` 唯一外键、`receipt_hash` 唯一 SHA-256 摘要；`local_status` 限 PENDING/RETRY/ERASED，`requested_at`、`local_erased_at`、`retry_at`、`last_error_code` 记录本地处理；`backup_due_at`、`backup_confirmed_at`、`backup_evidence_hash` 记录备份期限和核验。不存导出文件或个人正文。worker 使用行锁及 SKIP LOCKED，每次只处理一个账户；进程失败释放锁，持久请求可重试。

`provider_copy`：`id` UUID 主键，`user_id` 外键，`(user_id, provider)` 唯一；保存 `first_possible_send_at`、`last_possible_send_at`、`confirmed_at`、`evidence_hash`；`resource_refs` JSONB 数组只保留供应商资源 ID、渠道、服务账号引用，用于删除办理，确认后清空。真实发送前提交可能副本记录，同一供应商后续使用更新最后时间并清除先前确认。迁移为所有现有用户插入 LEGACY_UNVERIFIED，要求运维核对升级前历史。删除状态由这些真实行汇总，不能靠期限或当前 provider 配置推断成功。存在删除/副本记录时迁移拒绝降级丢失记录。

本人正文、附件行、会话、凭证和关联审计/任务物理删除；`user` 保留无姓名占位供其他主体记录引用并防止 Demo 固定身份复活。占位、删除回执及核验摘要的保留边界见安全文档。

向量列实际为不限维度的 `VECTOR`，现有约束校验实际维度、非零向量和状态；本次无需数据库迁移。距离计算限定在已物化的当前获准子集，且只包含当前模型指纹、维度和源版本，避免混用 Mock/真实向量。worker 维护扫描按模型指纹补建索引，写回前重新检查授权和源版本；细节见 [AI](ai.md#授权-rag)。

### avatar_job

迁移 `20261026_avatar_jobs` 新增，模型为 `modules/avatar/models.py`。字段为 UUID 主键 `id`，家庭/本人外键 `family_id`、`owner_user_id`（RESTRICT），明确授权快照 `consent_id`、图像服务指纹 `provider_id`（64 字符），三个可空 FileAsset 外键 `source_id`、`pack_id`、`preview_id`（SET NULL），`status`、正整数 `version`、可空 `error_code`，以及带时区的 `created_at`、`updated_at`、可空 `expires_at`、`confirmed_at`、`deleted_at`。授权快照不使用外键，读取及每阶段写回复验当前授权。

CHECK 限制状态为 UPLOADING、QUEUED、STYLIZING、PREPARING、RENDERING、READY、ACTIVE、FAILED、CANCELLED。索引 `(family_id, owner_user_id, created_at)` 查询本人最近任务；部分唯一索引 `uq_avatar_active` 保证同家庭本人最多一个 ACTIVE。确认时取消旧形象；未确认 24 小时到期，确认后 expires_at 清空。

照片和输出复用 `file_asset`，`memory_id=NULL`，对象键为 `private/{family}/avatars/{job}/{source|pack|preview}`，清理和私有对象版本删除沿用 FILE_CLEANUP；生成后源照片先不可读再异步删除。任务种类新增 AVATAR_GENERATE，业务键复用现有唯一去重，max_attempts=1；只有专用 worker 领取，每 5 秒续租，过期任务进入 DEAD 并标记 WORKER_INTERRUPTED，不重发供应商请求。账户导出/删除包含本人仍可访问的角色任务和资源。隐私边界见 [security](security.md#tha3-本机形象)。

## 关注处理与联系人（20261023_attention_contacts）

`family_contact` 按 `(family_id,user_id)` 唯一保存本人联系方式：`phone_ciphertext`、`topic_ciphertext` 为 Fernet 密文，`share_phone`、`emergency` 默认 false，`version` 用于并发更新。本人删除或成员退出/撤销会删除记录。

`notification_preference.channels` 支持 IN_APP/PUSH/SMS/PHONE；`notification.provider_status` 保存供应商状态，发送资源 ID 仅存于 `notification_attempt.provider_message_id`。外部发送不自动重试，未知结果用 DELIVERY_UNKNOWN。事件处理历史复用审计动作（不记录号码），最近状态仍保存在 signal_event，误报同时写 resolved_at/resolution_code。


### interaction_metric

迁移 `20261024_interaction_stats` 新增，模型为 `modules/report/models.py`。主键 `(conversation_id, sequence)` 保证同一成功轮次只记录一次；字段 `family_id`、`owner_user_id`、`consent_id` 关联当前家庭、长辈和本人统计授权，`occurred_at` 是服务端完成时间，`duration_seconds` 为 0—300 秒，`emotions`、`topics` 是固定分类代码数组，`simulated` 标记 Mock，`retention_until` 用于到期过滤和 worker 清理。迁移 `20261101_report_semantics` 新增 `topic_method VARCHAR(16)`（RULE / LOCAL_SEMANTIC / RULE_FALLBACK，历史默认 RULE）和可空 `topic_model_version VARCHAR(64)`（本地模型指纹）。没有原文、摘要文本、自由主题或音频字段。 不保存本轮文本或语义向量，分类来源随原指标一起撤权删除及到期清理。索引为 `(family_id, owner_user_id, occurred_at)`。

同一迁移将 `INTERACTION_STATS` 加入 consent scope；已有授权不会自动开启统计。删除统计时更新 conversation.provider_metadata 中的 `stats_cleared_at`，阻止删除前已经在途的回复重新写回记录。保留期与访问条件见 [security](security.md)，统计口径见 [ai](ai.md)。

## 家人音色

voice_profile 保存每次制作版本、家庭/声音本人/录入者、样本哈希与私有对象键、本人批准时间、状态、供方工作空间/模型/音色句柄、到期和失败原因。`20261130_voice_capacity` 将原单人单音色的唯一索引改为按家庭查询 ACTIVE 音色的部分索引。服务在家庭行锁内限制每个家庭发布最多五个 ACTIVE 音色，同一成员可保留多个。迁移保留已有音色和选择，已有五个或更多时需撤回到少于五个才能发布新音色。voice_preference 以家庭和老人账号为键，保存音色选择及 cloud_tts_allowed。task_outbox 增加 VOICE_GENERATE、VOICE_CLEANUP；声音原文和会话合成音频不写数据库。

主动求助由 `20261101_elder_help_requests` 在线性迁移链中增加 `signal_event.failure_code`，前置为 `20261029_family_voices`。按钮事件不依赖会话，仍核对当前家庭成员、通知授权和原保留期；定期清理不能按“无会话来源”提前删除主动求助。

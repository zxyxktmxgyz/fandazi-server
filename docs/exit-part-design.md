# 加入 / 退出饭局 · 实现说明

> 接口：`POST /api/parties/{partyId}/members`（加入）、`DELETE /api/parties/{partyId}/members/me`（退出）
> 契约：Apifox v0.6.0
> **数据库基线：v2.1.1（TAPD wiki「第 2 周数据库设计」，2026-11-29，建表稿 `fandazi-all-v2.1.1.sql`）**
> 代码：`PartyMemberController` / `PartyExitController` → `PartyMemberService(Impl)` / `PartyExitService(Impl)` → `PartyMemberMapper`

---

## 0. v2.1.1 里跟这两个接口相关的四条硬规定

1. **当前成员 = `party.member_ids`（JSON 数组，含发起人，最多 6 人）**；
   `current_count` 必须等于 `JSON_LENGTH(member_ids)`，由 `chk_party_current_count` 强制。
2. **`user_party_record` 只存"参加过哪些饭局"的历史**，同人同局一行（`uk_user_party`），
   退出只写 `left_at`，不删行。
3. **迟退写 `user_profile.violation_records`**，元素结构被 `chk_profile_violations` 的
   JSON Schema 锁死：`additionalProperties: false`，**只允许 6 个字段**。
4. **"画像缺失或写入失败时整体回滚"**，不允许"退出成功但违规记录丢了"。

> 注意：第 1 条很关键——"当前成员"的权威源是 `member_ids`，不是 `user_party_record`。
> 这一点和我们早期按关系表理解的写法不同，已按 v2.1.1 改正。

---

## 1. 加入饭局（9 步）

| # | 做什么 | 关键动作 | 访问路径 |
|---|---|---|---|
| 1 | 登录 | 从 token 取 userId，取不到 401 | 无 SQL |
| 2 | 认证与账户 | `verify_status=2 && status=1`，否则 403 | `user` 主键 |
| 3 | 锁饭局 + 取一次时钟 | `SELECT * FROM party WHERE id=? FOR UPDATE` | `party` 主键 |
| 4 | 状态 | 已取消 409 / 已结束或到点 409 | 内存判断 |
| 5 | 是否已在局里 | 发起人 或 `member_ids` 已含本人 → 409 `ALREADY_JOINED` | **读 `member_ids`，不额外查库** |
| 6 | 名额 | `current_count >= max_count` → 409 `PARTY_FULL` | 内存判断 |
| 7 | 原子占位 | 一条 UPDATE：`current_count+1` + `JSON_ARRAY_APPEND(member_ids)` | `party` 主键 |
| 8 | 参加历史 | `INSERT ... ON DUPLICATE KEY UPDATE left_at=NULL, joined_at=NOW()` | `uk_user_party` |
| 9 | 满员落库 | 达到上限单独一条 UPDATE 置 `status=2` | `party` 主键 |

**第 5 步必须排在第 6 步前**：已加入的人遇到满员，应该收到 `ALREADY_JOINED` 而不是 `PARTY_FULL`。

**第 5 步直接读内存里的 `member_ids`，不查关系表**——加入是最热的路径（抢名额都走它），
少一次数据库往返就是少一次排队。

## 2. 退出饭局（9 步）

| # | 做什么 | 关键动作 | 访问路径 |
|---|---|---|---|
| 1 | 登录 | 无 token → 401 | 无 SQL |
| 2 | 认证与账户 | 锁外先做，一条主键查询挡掉非法请求 | `user` 主键 |
| 3 | 锁饭局 + 取一次时钟 | `FOR UPDATE` | `party` 主键 |
| 4 | 状态 | 已取消 409 / 已结束 409（不依赖定时任务是否跑过） | 内存判断 |
| 5 | 是否发起人 | `owner_id == userId` → **403 `OWNER_CANNOT_QUIT`** | 内存判断 |
| 6 | 是否当前成员 | **`member_ids` 不含本人 → 403 `NOT_PARTY_MEMBER`**（重复退出也走这里） | 内存判断 |
| 7 | 写退出时间 | `UPDATE user_party_record SET left_at=? WHERE ... AND left_at IS NULL` | `uk_user_party` |
| 8 | 从数组移除、重算人数 | `member_ids` 去掉本人，`current_count` 取数组长度 | `party` 主键 |
| 9 | 迟退记账 | 仅当构成迟退：锁 `user_profile` → 追加 JSON | `user_profile` 主键 |

**全程只走索引，没有一次全表扫描。**

第 7 步影响 0 行**不阻塞退出**（历史行可能缺失），只记告警——因为当前成员以第 6 步的数组为准。
第 8 步直接取数组长度，`current_count` 和 `JSON_LENGTH(member_ids)` 天然相等，
不会出现"减到 0"（发起人恒在数组里）。

## 3. 事务与锁

### 3.1 锁顺序（v2.1.1 第 5 节原文要求）

```
party  →  user_party_record  →  user_profile
```

> 「需要同时访问两者的事务统一先锁 party 行，再锁 user_profile 行；多饭局时按 ID 顺序锁。
> 仅修改口味或处理信用的路径只锁画像，不能反向再取 party 锁。」

**反向加锁会死锁。** 以后往这条链路加表，必须按这个顺序。

### 3.2 为什么用 `FOR UPDATE`

| 方案 | 优点 | 缺点 | 结论 |
|---|---|---|---|
| **`FOR UPDATE` 先锁再判（当前）** | 失败原因能精确区分（4 种 409 各返回不同码）；契约要求 | 有锁等待 | **采用** |
| 纯条件 UPDATE | 无显式锁等待 | 失败后还要再查一次才知道为什么，反而多一次往返 | 不用 |

单局最多 6 人，同一行并发窗口极短，锁等待可控。

### 3.3 持锁时间怎么压

**退出不是热点，加入才是。** 优化的目标不是"让退出更快"，而是"别让 party 行锁拖住正在抢名额的加入"。

三条措施：认证校验放锁外；锁内不做与 party 无关的查询；只有真构成迟退才碰 `user_profile`。

## 4. 迟退判定

**规则**：距开饭严格在 `(0, 60 分钟)` 内退出，记一次迟退；恰好 60 分钟不记。

| 距开饭 | 是否记录 |
|---|---|
| 61 分钟 | 不记 |
| 60 分 00 秒 | **不记**（边界） |
| 59 分 59 秒 | 记 |
| 30 秒 | **记**（还没开饭） |
| 已过开饭时间 | 第 4 步已拦成 `PARTY_FINISHED` |

> **边界陷阱**：早期版本用 `Duration.toMinutes()` 判 `> 0`，而它是向下取整——
> "距开饭 30 秒"会被算成 0 分钟，迟退就漏记了。现改用 `Duration` 精确比较。

## 5. 迟退记录结构（由 check 约束强制，不能自己加字段）

```json
{
  "event_key": "LATE_EXIT:123",
  "party_id": "123",
  "event_type": "LATE_EXIT",
  "occurred_at": "2026-11-29 12:10:00",
  "credit_change": 0,
  "credit_applied_at": null
}
```

| 字段 | 约束 |
|---|---|
| `event_key` | 必须匹配 `^LATE_EXIT:[1-9][0-9]{0,18}$`；同用户同饭局只记一次 |
| `party_id` | **十进制字符串**（不是数字）；与 `event_key` 保持一致 |
| `event_type` | 本周只有 `LATE_EXIT` |
| `occurred_at` | **`yyyy-MM-dd HH:mm:ss`，不带时区偏移**（和接口响应的 ISO 8601 完全不同） |
| `credit_change` | 本周恒 0 |
| `credit_applied_at` | 本周 `null`；第四周首次处理信用时写入，并同时更新 `credit_score` |

**`additionalProperties: false`** —— 多写一个字段不会被忽略，而是直接违反 CHECK、整条事务回滚。
想加"距开饭分钟数"之类方便第四周分级，**必须先改库的 JSON Schema**，不能先斩后奏。

## 6. 10 万用户量级测算

| 项 | 加入 | 退出 |
|---|---|---|
| 日活 | 20,000 | 20,000 |
| 人均每天次数 | 0.5 | 0.1 |
| 每日量 | 10,000 | 2,000 |
| 峰值 QPS（午饭集中 ×10） | **约 1~5** | **约 0.2~1** |

**结论：吞吐不是瓶颈。** 所以不做缓存、不做异步、不做读写分离——这些在这个量级纯属自找麻烦。

真正的瓶颈在别处：列表多表 join、热点饭局行写冲突、详情重复聚合。那是列表接口的事。

**性能预算**：加入 P99 < 50ms、退出 P99 < 30ms（6~8 次索引查询 + 2 次 UPDATE）。

## 7. 明确不做的优化

| 优化 | 为什么现在不做 | 什么时候做 |
|---|---|---|
| 把迟退记账拆到第二个事务 | 能省 1~3ms 锁时间，但违反 v2.1.1"失败一起回滚"，且要加补偿逻辑 | 退出 QPS 上百 |
| 缓存用户认证状态 | 主键查询已足够快，缓存失效复杂度更高 | 认证接口变高频 |
| 把 `violation_records` 拆成独立表 | 第二周只有迟退一种事件 | 第四周做信用分，或单用户超 200 条（已有告警） |
| 计数分桶 / 队列串行化 | 单局 6 人，热点有限 | 热点行锁等待 > 50ms |

> v2.1.1 自己也写了：「本版将违规集中在每用户的 JSON 数组中；数组大小随历史增长，
> **不能据此宣称已经支持十万并发**。」这条要如实跟老师讲，别把设计说成已经支撑十万并发。

## 8. 已知缺陷

**契约要求"账户正常的普通成员才可退出"，本实现严格照做。**
副作用：受限/封禁用户退不了局，会一直占着名额，只能等发起人取消。
我认为这条规则本身有缺陷（退出是释放资源），但验收对的是契约，先照做，缺陷留痕。
要改只需删掉 `PartyExitServiceImpl` 里检查 `ACCOUNT_NORMAL` 的三行。

**另外两处依赖别人先改好：**
1. 张润琪的 `sql/week2-party.sql` 与 v2.1.1 不一致（`member_ids` 是 VARCHAR 逗号串、
   发起时写标量 `5` 而不是数组 `[5]`），会导致他的发起接口直接违反 `chk_party_member_ids`。
   他改完之前，加入/退出没有合法的数据源。
2. 退出接口的路径与他 `PartyController` 里的 `quitParty` 冲突（Ambiguous mapping），
   需要他删掉或改调 `PartyExitService`。本地并存调试可加
   `fandazi.api.exit-base-path: /api/lab/parties`。

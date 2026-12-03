# 第 3 周 · 张润琪 · 发起/取消饭局 交付说明与测试证据

> 证据按周星宇 9.1 的格式记录：用例编号 | 代码 SHA | 环境 | 请求要点 | HTTP | 响应要点 | 必要 DB 核对 | 结论
> 代码 SHA：`de05dd8` + 本文件同次的 `fix(party)` 提交；环境：Windows 11 + JDK 24 + Spring Boot（profile=local）+ MySQL 8.0.45，库 `fandazi_v211`，端口 8081

## 1. 基线与范围

| 项 | 内容 |
| --- | --- |
| 分支 | `feature/zhangrunqi-party-api-v2` |
| 基点 | 郭锦旋 `4a5671a`（公共基座：Result / BizException / GlobalExceptionHandler / LoginInterceptor / JwtUtil / User / UserProfile / PermissionService） |
| 契约 | `openapi_20261203.json` → I09 `POST /api/parties`、I10 `POST /api/parties/{partyId}/cancel` |
| 库 | 官方 `v2.1.1-fixed.sql` + `v2.1.2-patch.sql`（MySQL 8.0.45 支持 JSON_SCHEMA_VALID 与多值索引，未用 MariaDB 兼容版） |
| 本人负责 | Z01 新库适配、Z02 接统一权限、Z03 取消语义、Z04 删除旧退出入口、Z05 提交证据 |

没有改动任何公共文件；本分支只在 `controller / service / mapper / entity / dto / vo` 下新增我自己的文件。

## 2. 改动清单

| 文件 | 作用 |
| --- | --- |
| `controller/PartyController.java` | 只暴露 2 个路由：`POST /api/parties`（201）、`POST /api/parties/{partyId}/cancel`（200）；**无 DELETE 退出路由**（Z04）；内置 `HttpMessageNotReadableException` 处理，保证坏 JSON 也返回契约结构的 400 |
| `service/PartyService.java` | 接口：`create` / `cancel` |
| `service/PartyServiceImpl.java` | 全部业务：字段校验 → 权限 → 资料完整性 → 食堂可用性 → 事务写 party + user_party_record；取消走 `SELECT ... FOR UPDATE` |
| `service/PartyCodes.java` | 业务码：`VALIDATION_FAILED / CANTEEN_NOT_FOUND / PARTY_NOT_FOUND / PARTY_CANCELLED / PARTY_FINISHED / PROFILE_INCOMPLETE`（不动公共 `ErrorCode`） |
| `dto/CreatePartyRequest.java` | 入参用 `JsonNode` 接原始 JSON，业务层自己判类型（避免 Jackson 强转异常丢掉字段名） |
| `dto/PartyFieldError.java` | 契约要求的 `{field, reason, message}` |
| `dto/PartyCreateOutcome.java` | 把"校验错误"从异常里拿出来，返回 `data + errors`，控制器拼 400 |
| `entity/Party.java` `entity/Canteen.java` `entity/UserPartyRecord.java` | 三张表映射 |
| `mapper/PartyMapper.java` `mapper/CanteenMapper.java` `mapper/UserPartyRecordMapper.java` | 数据访问，含 `selectByIdForUpdate` |
| `vo/PartyCreatedResult.java` `PartyOwnerView.java` `PartyMemberView.java` `PartyCancelResult.java` | I09/I10 响应体 |

删除项：旧实现的 `DELETE /api/parties/{partyId}/members/me`、`quitParty`、`PartyQuitResult` 全部不存在（Z04）。

## 3. Z01~Z05 落点

- **Z01 新库适配**：`member_ids` 写数值 JSON 数组 `[userId]`（`JSON_LENGTH=1`、含发起人）；`current_count` 与数组长度同事务写入；`window_name` 可空；`pay_type` 无默认值显式写；`taste_tags` 从 `user_profile` 读，不再依赖 `user_taste`；未读取 `user.credit_score`（本模块无任何 `credit_score` 引用）。
- **Z02 统一权限**：先 `PermissionService.requireEligible(userId)`（账户封禁/限制、认证未过 → 403 `PERMISSION_DENIED`），再查资料完整（昵称/学院/年级任一为空 → 403 `PROFILE_INCOMPLETE`）；取消只要求"认证通过 + 账户正常 + 是发起人"。
- **Z03 取消语义**：只写 `status=3` 与 `cancelled_at`，不动 `member_ids` / `current_count` / `user_party_record.left_at`；`memberCount` 返回取消前快照；重复取消 409 且不刷新时间；`FOR UPDATE` 锁行。
- **Z04 唯一退出入口**：本类无 DELETE 路由，实测 `DELETE /api/parties/1/members/me` → 404 `NOT_FOUND`。
- **Z05 证据**：本文件第 4、5 节。

## 4. 发起饭局 I09（A/B 组）

| 用例 | 请求要点 | HTTP | 响应 / DB |
| --- | --- | --- | --- |
| A1 正常发起 | canteenId="1"、capacity=4、stallName 带首尾空格、不传 remark | **201** | `OK` + `发布成功`，partyId=1、memberCount=1、stallName 已 trim、remark=""、owner.tasteTags=["SPICY","LIGHT"] |
| A2 五字段同错 | 过去时间 / "abc" / capacity=9 / "FREE" / 33 字窗口名 | 400 | 5 条 `{field,reason,message}`：NOT_FUTURE、INVALID_FORMAT、OUT_OF_RANGE、INVALID_ENUM、TOO_LONG |
| A3 空 body `{}` | — | 400 | 4 条 REQUIRED |
| A4 无 token | — | 401 | `UNAUTHORIZED`「未登录」 |
| A5 食堂不存在 | canteenId="9999" | 404 | `CANTEEN_NOT_FOUND` |
| A6 食堂停用 | canteenId="4"(enabled=0) | 404 | `CANTEEN_NOT_FOUND` |
| A7 canteenId 19 位溢出 | "9999999999999999999" | 404 | `CANTEEN_NOT_FOUND`（无 500） |
| A8 认证审核中 | userId=3(verify_status=1) | 403 | `PERMISSION_DENIED`「校园认证审核中」 |
| A9 资料未填 | userId=4（学院/年级空） | 403 | `PROFILE_INCOMPLETE` |
| A10 封禁 | userId=5(status=0) | 403 | 「账户已被封禁」 |
| A11 受限 | userId=6(status=2) | 403 | 「账户已被限制」 |
| B1 不传 stallName | capacity=2 | 201 | `stallName:null`，DB `window_name IS NULL` |
| B2 窗口名纯空白 | "   " | 201 | `stallName:null` |
| B3/B4 capacity=1 / 7 | — | 400 | OUT_OF_RANGE |
| B5 remark 256 字 | — | 400 | TOO_LONG |

A1 落库核对：

```
party: id=1 owner_id=1 meal_time=2026-12-10 12:00:00 canteen_id=1 window_name=三楼粤菜窗口
       max_count=4 current_count=1 member_ids=[1] pay_type=1 remark='' status=1 cancelled_at=NULL
user_party_record: user_id=1 party_id=1 joined_at=2026-12-03 09:48:32 left_at=NULL
JSON_TYPE(member_ids)=ARRAY, JSON_LENGTH(member_ids)=1  → 与 current_count 一致
```

## 5. 取消饭局 I10（B/C 组）

| 用例 | 请求 | HTTP | 响应 / DB |
| --- | --- | --- | --- |
| B1 非发起人 | userId=2 取消 party 1 | 403 | `PERMISSION_DENIED`「只有认证通过且账户正常的发起人可取消」 |
| B2 发起人 | userId=1 | **200** | `饭局已取消，成员历史已保留`、`{partyId:"1",status:"CANCELLED",memberCount:1}` |
| B3 重复取消 | 再取消 | 409 | `PARTY_CANCELLED`；`cancelled_at` 两次都是 `09:48:33`，未刷新 |
| B4 不存在 | 999999 | 404 | `PARTY_NOT_FOUND` |
| B5 partyId="abc" | — | 404 | `PARTY_NOT_FOUND`「饭局ID格式非法或不存在」 |
| B6 19 位溢出 | — | 404 | 同上，无 500 |
| B7 未认证 | userId=3 | 403 | 「校园认证审核中」 |
| C1 已过开餐时间 | meal_time 早于 now | 409 | `PARTY_FINISHED` |
| C2 两人局取消 | member_ids=[1,2]、current_count=2 | 200 | `memberCount:2`；取消后 `member_ids=[1,2]`、`current_count=2`、两条 `left_at` NULL |
| C3 并发取消（同一局两个请求同时打） | 2 个并发 POST /cancel | **200 + 409** | 恰好一个成功；库内 `status=3`、`cancelled_at` 单一值、成员与人数不变 |
| C4 旧退出路由 | `DELETE /api/parties/1/members/me` | 404 | 本分支无该路由 |

B2 之后库内：

```
party: id=1 status=3 cancelled_at=2026-12-03 09:48:33 current_count=1 member_ids=[1]
user_party_record: user_id=1 party_id=1 left_at=NULL   ← 历史保留，没有写成"已退出"
```

## 6. 协议层边界（D 组，本轮修掉的两处）

| 用例 | 请求 | HTTP | 响应 |
| --- | --- | --- | --- |
| D1 canteenId 传 JSON 数字 `1` | — | **400** | `INVALID_FORMAT`「canteenId 必须是十进制非零正整数字符串，不接受 JSON 数字」（契约 BigIntId 明确不接受 JSON 数字） |
| D2 capacity 传 `"abc"` | — | 400 | `[{field:"capacity",reason:"INVALID_FORMAT",message:"capacity 必须是 2~6 的整数"}]` |
| D3 capacity 传 `"4"` | — | 400 | 同上（契约 type=integer，字符串不再被宽转） |
| D4 JSON 语法错（`{"mealTime":`） | — | 400 | `[{field:"body",reason:"INVALID_FORMAT",message:"请求体必须是合法的 JSON 对象"}]` |
| D5 完全空 body | — | 400 | 4 条 REQUIRED |
| D6 多传未知字段 | `"foo":"bar"` | 201 | 忽略未知字段 |
| D7 mealTime 用 `Z` 偏移 | `2026-12-15T12:00:00Z` | 201 | 响应换算为 `2026-12-15T20:00:00+08:00` |
| D8 canteenId `"01"` | 前导 0 | 400 | INVALID_FORMAT |
| D9 paymentMethod `"aa"` | 小写 | 400 | INVALID_ENUM |
| D10 mealTime 传数字 | — | 400 | 「mealTime 必须是 ISO 8601 字符串，不接受 JSON 数字」 |
| D11 stallName 32 个 emoji | — | 201 | 按码点计长度，通过 |
| D12 stallName 33 个 emoji | — | 400 | TOO_LONG |
| D13 mealTime 等于当前时刻 | — | 400 | NOT_FUTURE（严格晚于） |
| D14 伪造 token | — | 401 | `UNAUTHORIZED`「登录已失效」 |
| D15 /cancel 末尾多斜杠 | — | 404 | `NOT_FOUND` |
| D16 partyId="0" / "-1" / "0001" | — | 404 | `PARTY_NOT_FOUND` |

## 7. 复跑方法

```powershell
mysql -u root -p fandazi_v211 < v2.1.1-fixed.sql
mysql -u root -p fandazi_v211 < v2.1.2-patch.sql    # 先剔掉文件开头的 USE fandazi;

# application-local.yml：库 fandazi_v211、端口 8081
$env:JAVA_HOME="C:\Program Files\Java\jdk-24"; .\mvnw.cmd spring-boot:run -Dspring-boot.run.profiles=local
curl "http://localhost:8081/api/dev/token?userId=1"
curl -X POST http://localhost:8081/api/parties -H "Authorization: Bearer $token" -H "Content-Type: application/json" `
  -d '{"mealTime":"2026-12-10T12:00:00+08:00","canteenId":"1","capacity":4,"paymentMethod":"AA","stallName":"三楼粤菜窗口"}'
curl -X POST http://localhost:8081/api/parties/1/cancel -H "Authorization: Bearer $token"
```

## 8. 仍需组内确认 / 待整合验证

1. **`PROFILE_INCOMPLETE` 与 `PERMISSION_DENIED` 的先后**：当前"账户/认证优先，资料其次"。周文档未写死顺序。
2. **`capacity` 严格按 integer**：传字符串 `"4"` 现在返回 400。若前端有传字符串的习惯，需要在契约层确认后放宽。
3. **`mealTime` 解析宽容度**：接受带偏移 ISO、不带偏移 ISO、`yyyy-MM-dd HH:mm:ss`；`Z` 偏移会换算到 +08:00。若要求只收带偏移格式，删掉后两个分支即可。
4. **Z05 的后半句"取消后蔡的列表/详情/历史仍一致"**：`GET /api/parties*` 属于蔡鑫模块，不在本分支，**本分支无法验证**；已在库层核对 `member_ids` / `current_count` / `left_at` 三项未被改动，跨模块一致性需在 `integration/week2` 合并后由周复验。
5. **Z04 的唯一路由**：本分支启动无 Ambiguous mapping；与周 `PartyExitController` 的合并结果仍需在整合分支确认。

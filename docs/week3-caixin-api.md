# 蔡鑫查询接口 · 第 3 周契约

> 基线：`openapi_20261203.json`（SHA256 `5684206a…34b0db3bc77`）
> 标准路径为准；旧 `/api/meals*` 仅作过渡兼容，验收不要调用。
> 所有接口都要 `Authorization: Bearer <token>`；成功 `code="OK"`，失败真实 HTTP 状态 + 字符串业务码。

## 1. `GET /api/parties` 浏览 / 筛选

参数（全部可选）：

| 参数 | 类型 | 规则 |
|---|---|---|
| `page` | int | 默认 1；0/负数/非整数 → 400；超页返回空 list |
| `pageSize` | int | 默认 20；<1 或非整数 → 400；>50 截断为 50 |
| `timeFilter` | enum | `TODAY_LUNCH` [11:00,14:00)、`TODAY_DINNER` [17:00,20:00)、`TOMORROW` 明天全天，按 Asia/Shanghai |
| `canteenId` | string | 十进制 BIGINT 字符串 |
| `tasteTags` | string[] | 重复传参；`SPICY/LIGHT/VEGETARIAN/HALAL`，最多 5 个，内部 OR |
| `onlyRecruiting` | boolean | true 仅有效报名中（status=1 且未开餐），默认 false |

筛选条件之间 AND；`total` 是过滤后、分页前的数量。

排序（先过滤排序再分页）：报名中 → 满员 → 终态；报名中/满员按 `mealTime` 升序、`id` 升序；已取消/已结束（含到点派生的 FINISHED）按 `mealTime` 降序、`id` 降序。

返回 `data`：`{page,pageSize,total,hasMore,list[]}`，list 项为 `PartySummary`：

```json
{
  "partyId": "1001",
  "status": "RECRUITING",
  "mealTime": "2030-01-02T12:00:00+08:00",
  "canteenName": "荔山餐厅",
  "stallName": "三楼粤菜",
  "memberCount": 2,
  "capacity": 4,
  "owner": { "userId": "1", "nickname": "郭锦旋", "tasteTags": ["LIGHT"] }
}
```

## 2. `GET /api/parties/{partyId}` 详情

`partyId` 必须是十进制字符串；格式非法或不存在 → 404 `PARTY_NOT_FOUND`。

`members` 严格来自 `party.member_ids` 数组顺序，已退出成员不在其中；取消/结束仍保留成员快照。`status=1/2` 但已过 `meal_time` 时响应为 `FINISHED`，不写库。

```json
{
  "partyId": "1001",
  "status": "RECRUITING",
  "mealTime": "2030-01-02T12:00:00+08:00",
  "canteenId": "1",
  "canteenName": "荔山餐厅",
  "stallName": "三楼粤菜",
  "paymentMethod": "AA",
  "remark": "",
  "capacity": 4,
  "memberCount": 2,
  "owner": { "userId": "1", "nickname": "郭锦旋", "tasteTags": ["LIGHT"] },
  "members": [
    { "userId": "1", "nickname": "郭锦旋", "role": "OWNER", "tasteTags": ["LIGHT"] },
    { "userId": "2", "nickname": "蔡鑫", "role": "MEMBER", "tasteTags": ["SPICY"] }
  ]
}
```

## 3. `GET /api/me/parties/created` 我发起的

参数：`page`、`pageSize`（默认 10，上限 50）。按 `owner_id` 查，含取消/结束历史；排除别人发起的局。

每项 = `PartySummary` + `canCancel`：发起人已认证（`verify_status=2`）、账号正常（`status=1`）、饭局有效（status 1/2 且未开餐）时为 true，终态恒 false。

## 4. `GET /api/me/parties/joined` 我加入的

数据源：`user_party_record` JOIN `party`，**排除 `owner_id=本人`**。

参数：`page`、`pageSize`（默认 10）、`includeHistory`（默认 `true`）。

- `includeHistory=true`：返回全部参加记录，退出/取消/结束都保留，`leftAt` 非空表示已退出
- `includeHistory=false`：只留 `left_at IS NULL`、本人仍在 `member_ids`、有效 status 1/2 且未开餐的局

每项 = `PartySummary` + `leftAt`（ISO 8601 带 `+08:00`，仍在局中为 null）。

## 5. 错误响应

| 场景 | HTTP | code |
|---|---|---|
| 无 token / 失效 | 401 | `UNAUTHORIZED` |
| page/pageSize/timeFilter/canteenId/tasteTags 非法 | 400 | `VALIDATION_FAILED`，`data.errors[]` 为 `{field,reason,message}` |
| partyId 格式非法或不存在 | 404 | `PARTY_NOT_FOUND` |

```json
{
  "code": "VALIDATION_FAILED",
  "message": "请求参数校验失败",
  "traceId": "…",
  "data": { "errors": [ { "field": "page", "reason": "OUT_OF_RANGE", "message": "page 必须大于等于 1" } ] }
}
```

## 6. curl 示例

```bash
TOKEN=$(curl -s "http://localhost:8080/api/dev/token?userId=2" | sed -E 's/.*"token":"([^"]+)".*/\1/')

# 列表：只看报名中 + 素食标签 + 今天午餐
curl -H "Authorization: Bearer $TOKEN" \
  "http://localhost:8080/api/parties?onlyRecruiting=true&tasteTags=VEGETARIAN&timeFilter=TODAY_LUNCH"

# 详情
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/parties/1"

# 我发起的 / 我加入的（含历史）
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/me/parties/created"
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/me/parties/joined"
curl -H "Authorization: Bearer $TOKEN" "http://localhost:8080/api/me/parties/joined?includeHistory=false"
```

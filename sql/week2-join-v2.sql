-- =====================================================================
-- 加入 / 退出饭局：与数据库 v2.1.1 的对齐说明
-- 更新：2026-12-02
--
-- ⚠ 本文件不含任何 ALTER / CREATE。
--    基线就是 TAPD wiki「第 2 周数据库设计」v2.1.1（2026-11-29）
--    对应的建表稿 fandazi-all-v2.1.1.sql，那份已经包含本功能需要的全部结构。
-- =====================================================================

-- =====================================================================
-- 一、为什么不再需要改库
-- =====================================================================
-- 之前我们写过一份 week2-join-v2.sql，里面这些 ALTER 现在全部作废，原因：
--
--   1) 加 UNIQUE KEY uk_user_party (user_id, party_id)
--      → v2.1.1 的 user_party_record 已经自带这行唯一键，再 ADD 会报"键已存在"。
--
--   2) party.member_ids 改为 JSON 类型
--      → v2.1.1 本来就是 member_ids JSON NOT NULL，还带三条 CHECK：
--        chk_party_member_ids   数组、1~6 个、元素唯一、元素为正整数
--        chk_party_owner_member 数组里必须含 owner_id
--        chk_party_current_count current_count 与 JSON_LENGTH(member_ids) 必须一致
--
--   3) 加索引 idx_status_meal / idx_canteen_status_meal / idx_owner_meal
--      → v2.1.1 已建 idx_status_time(status, meal_time)、idx_canteen(canteen_id)、
--        idx_owner(owner_id, created_at)，另有 idx_members 多值索引
--        ((CAST(member_ids AS UNSIGNED ARRAY)))。重复建没有意义。
--
--   4) 加 campus_email 唯一键
--      → v2.1.1 的 user.campus_email 仍是 NOT NULL DEFAULT ''，没有唯一键。
--        直接加会因大量空串重复而失败。这条属于"要不要改库"的决策，
--        不在本轮范围内，先记录在 _待同步给团队.md。
--
--   5) 加 party.owner_taste_mask 口味位图
--      → v2.1.1 明确不建 user_taste，口味进 user_profile.taste_tags(JSON)。
--        位图方案与官方口径冲突，只保留在 fandazi-join-lab 里作参考，不进正式版。
--
-- 结论：建库只执行官方的 fandazi-all-v2.1.1.sql 一份，别再叠加任何增量脚本。

-- =====================================================================
-- 二、张润琪的 sql/week2-party.sql 不能用来建库
-- =====================================================================
-- 那份和他的代码配套，但和 v2.1.1 有实质差异，混用会直接违反 CHECK：
--   · party.member_ids 写成 VARCHAR(255) 逗号串，且发起时写入标量 "5" 而不是数组 [5]
--     → 违反 chk_party_member_ids（要求数组类型）
--     → 也违反 chk_party_owner_member（JSON_CONTAINS 要求数组）
--   · user_party_record 缺 updated_at
--   · window_name 写成 VARCHAR(64) NOT NULL DEFAULT ''，v2.1.1 是 VARCHAR(32) NULL
--   · max_count 写成 INT DEFAULT 4，v2.1.1 是 TINYINT 且无默认值
-- 他那边需要按 v2.1.1 改，改完之前他的发起接口写不出合法数据，
-- 我们的加入/退出也就没有可测的数据源。

-- =====================================================================
-- 三、上传/联调前的自检（按顺序跑，都应返回正常）
-- =====================================================================

-- 3.1 表是否齐全（应有 8 张：user, user_profile, canteen, stall, dish, spin_log, party, user_party_record）
-- SELECT TABLE_NAME FROM information_schema.TABLES
--  WHERE TABLE_SCHEMA = 'fandazi' ORDER BY TABLE_NAME;

-- 3.2 关键列是否存在
-- SELECT TABLE_NAME, COLUMN_NAME, COLUMN_TYPE, IS_NULLABLE
--   FROM information_schema.COLUMNS
--  WHERE TABLE_SCHEMA = 'fandazi'
--    AND (   (TABLE_NAME='party'             AND COLUMN_NAME IN ('member_ids','current_count','max_count','status','cancelled_at'))
--         OR (TABLE_NAME='user_party_record' AND COLUMN_NAME IN ('joined_at','left_at','updated_at'))
--         OR (TABLE_NAME='user_profile'      AND COLUMN_NAME IN ('credit_score','violation_records','taste_tags')));

-- 3.3 唯一键和多值索引是否在
-- SELECT TABLE_NAME, INDEX_NAME, COLUMN_NAME, INDEX_TYPE
--   FROM information_schema.STATISTICS
--  WHERE TABLE_SCHEMA = 'fandazi' AND TABLE_NAME IN ('user_party_record','party')
--  ORDER BY TABLE_NAME, INDEX_NAME;

-- =====================================================================
-- 四、一致性对账（正常应该查不出结果）
-- =====================================================================

-- 4.1 current_count 与 member_ids 长度不一致（v2.1.1 有 CHECK 兜着，理论上不会有）
-- SELECT id, current_count, JSON_LENGTH(member_ids) AS in_array
--   FROM party
--  HAVING current_count <> in_array;

-- 4.2 "在席但成员数组里没有"，或"数组里有但历史显示已退出"
--     第一类说明 member_ids 被写坏；第二类说明退出时历史没同步
-- SELECT p.id, r.user_id
--   FROM party p
--   JOIN user_party_record r ON r.party_id = p.id AND r.left_at IS NULL
--  WHERE NOT JSON_CONTAINS(p.member_ids, CAST(r.user_id AS JSON));

-- 4.3 同一人同一局有多条历史（有 uk_user_party 兜着，理论上不会有）
-- SELECT user_id, party_id, COUNT(*) c
--   FROM user_party_record GROUP BY user_id, party_id HAVING c > 1;

-- 4.4 同人同局重复迟退（JSON 数组没有唯一键，只能靠应用层判重，这里事后核对）
-- SELECT p.user_id, jt.party_id, COUNT(*) c
--   FROM user_profile p,
--        JSON_TABLE(p.violation_records, '$[*]' COLUMNS (
--                   party_id VARCHAR(20) PATH '$.party_id',
--                   event_key VARCHAR(40) PATH '$.event_key')) AS jt
--  GROUP BY p.user_id, jt.party_id HAVING c > 1;

-- =====================================================================
-- 五、迟退记录的结构（由 chk_profile_violations 的 JSON Schema 强制）
-- =====================================================================
-- 只允许 6 个字段，additionalProperties = false，多一个字段整条写入就会失败：
--
-- {
--   "event_key": "LATE_EXIT:123",
--   "party_id": "123",                        ← 十进制字符串，不是数字
--   "event_type": "LATE_EXIT",
--   "occurred_at": "2026-11-29 12:10:00",     ← yyyy-MM-dd HH:mm:ss，不带时区偏移
--   "credit_change": 0,
--   "credit_applied_at": null
-- }
--
-- 注意：接口响应里的时间是 ISO 8601（2026-11-29T12:10:00+08:00），
--       库里这个字段是 "yyyy-MM-dd HH:mm:ss"，两者格式不同，不能混用。

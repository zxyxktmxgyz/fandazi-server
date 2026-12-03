package com.szu.fandazi.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.szu.fandazi.common.BizException;
import com.szu.fandazi.common.ErrorCode;
import org.springframework.http.HttpStatus;
import com.szu.fandazi.dto.JoinUserState;
import com.szu.fandazi.entity.Party;
import com.szu.fandazi.entity.UserProfile;
import com.szu.fandazi.mapper.PartyMemberMapper;
import com.szu.fandazi.vo.PartyExitResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 退出饭局。
 *
 * 基线：数据库设计 v2.1.1（TAPD wiki「第 2 周数据库设计」，2026-11-29），
 *      建表稿 fandazi-all-v2.1.1.sql。本类不改库结构，只按该版口径写入。
 *
 * 判定顺序：
 *   登录 → 认证与账户 → 饭局是否存在 → 状态（取消 / 结束）→ 是否发起人
 *   → 是否是有效成员 → 写退出时间 → 重算人数 → 迟退记账 → 返回
 *
 * ================== 与 v2.1.1 的关键约定 ==================
 *
 * 1. 成员是权威源里的"当前成员"，落在 party.member_ids（JSON 数组），
 *    current_count 必须等于 JSON_LENGTH(member_ids)，由 chk_party_current_count 强制。
 * 2. 参加历史在 user_party_record，同人同局只有一行（uk_user_party），
 *    退出只写 left_at 保留历史，不删行。
 * 3. 迟退记录写 user_profile.violation_records，元素结构与字段由
 *    chk_profile_violations 的 JSON Schema 强制：additionalProperties = false，
 *    只允许 6 个字段，多写一个字段整条 CHECK 就会失败、事务回滚。
 * 4. 「画像缺失或写入失败时整体回滚，不能只退出成功却丢失违规记录」（v2.1.1 第 5 节）。
 *    所以下面遇到画像异常一律抛异常回滚，绝不"跳过记账把退出做成功"。
 *
 * ================== 10 万用户下的设计取舍 ==================
 *
 * 【量级】DAU 2 万、人均每天退出 0.1 次 ≈ 2000 次/天，峰值约 1 QPS。
 *   退出接口的吞吐完全不是问题，不需要缓存、异步或队列。
 *   真正要防的是 party 行锁被占太久，拖慢正在"抢名额"的加入请求——
 *   加入才是热点（同一饭局的并发加入会被这把锁串行化）。
 *
 * 【结论】所有优化都指向"缩短 party 行锁持有时间"：
 *   1. 认证/账户校验放在锁外，一条主键查询就能挡掉非法请求；
 *   2. 锁内不做与 party 无关的查询；
 *   3. 只有真的构成迟退，才去碰 user_profile。
 *
 * 【为什么没把迟退记账拆到第二个事务】
 *   拆开能再省 1~3ms 锁时间，但引入"退出成功、记账失败"的补偿逻辑；
 *   而 v2.1.1 明确禁止这种半成功。1 QPS 下不值得，等退出 QPS 上百再拆。
 *
 * ================== 全局锁顺序约定 ==================
 *   party → user_party_record → user_profile
 *   v2.1.1 第 5 节原文：「需要同时访问两者的事务统一先锁 party 行，再锁 user_profile 行；
 *   多饭局时按 ID 顺序锁。仅修改口味或处理信用的路径只锁画像，不能反向再取 party 锁。」
 *   反向加锁会死锁。
 */
@Slf4j
@Service
public class PartyExitServiceImpl implements PartyExitService {

    /** party.status：1 报名中 2 已满员 3 已取消 4 已结束 */
    private static final int STATUS_RECRUITING = 1;
    private static final int STATUS_FULL = 2;
    private static final int STATUS_CANCELLED = 3;
    private static final int STATUS_FINISHED = 4;

    /** user.verify_status：只有 2（已通过）能操作 */
    private static final int VERIFY_APPROVED = 2;

    /**
     * user.status：1 正常 / 2 受限 / 0 封禁。
     *
     * 契约写的是"登录、认证通过、账户正常的普通成员才可退出"，这里严格校验。
     * 副作用：受限/封禁用户退不了局，会一直占着名额，只能等发起人取消。
     * 我认为这条规则本身有缺陷（退出是"释放资源"的动作），但验收对的是 Apifox 契约，
     * 先按契约执行，缺陷记录在 docs/exit-part-design.md。
     */
    private static final int ACCOUNT_NORMAL = 1;

    /** 迟退窗口：距开饭严格小于 60 分钟才记，恰好 60 分钟不记 */
    private static final Duration LATE_EXIT_WINDOW = Duration.ofHours(1);

    /**
     * v2.1.1 的 occurred_at 有格式约束：
     *   ^[0-9]{4}-[0-9]{2}-[0-9]{2} [0-9]{2}:[0-9]{2}:[0-9]{2}$
     * 也就是 "yyyy-MM-dd HH:mm:ss"，不带时区偏移。
     * 注意这和接口响应里的 ISO 8601（+08:00）不是一回事，两者不能混用。
     */
    private static final DateTimeFormatter VIOLATION_TIME_FORMAT =
            DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

    /**
     * violation_records 长度告警阈值。
     * 只告警、不裁剪——v2.1.1 第 3 节明确「禁止静默截断历史」。
     * 同时该节也承认：违规集中在 JSON 数组里，随历史增长，不能据此宣称支持十万并发。
     * 所以这里只是留一个观测点，真正的解法是第四周按压测评估拆明细表。
     */
    private static final int VIOLATION_WARN_THRESHOLD = 200;

    private static final ZoneId ZONE_SHANGHAI = ZoneId.of("Asia/Shanghai");

    @Autowired
    private PartyMemberMapper partyMemberMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PartyExitResult exitParty(Long userId, Long partyId) {
        if (userId == null) {
            throw new BizException(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, "请先登录");
        }

        // ---------- 1. 认证与账户（锁外，最便宜的先做） ----------
        JoinUserState state = partyMemberMapper.selectJoinUserState(userId);
        if (state == null) {
            throw new BizException(HttpStatus.FORBIDDEN, ErrorCode.PERMISSION_DENIED, "用户不存在，请重新登录");
        }
        if (!Integer.valueOf(VERIFY_APPROVED).equals(state.getVerifyStatus())) {
            throw new BizException(HttpStatus.FORBIDDEN, ErrorCode.PERMISSION_DENIED, "请先完成校园认证");
        }
        if (!Integer.valueOf(ACCOUNT_NORMAL).equals(state.getAccountStatus())) {
            throw new BizException(HttpStatus.FORBIDDEN, ErrorCode.PERMISSION_DENIED, "账户状态异常，暂时不能退出饭局");
        }

        // ---------- 2. 锁行 + 唯一一次时钟 ----------
        // FOR UPDATE 之后，同一饭局的并发退出/加入/取消会被串行化。
        // 后面所有时间判断共用这一个 serverNow，避免"前一步还合法、后一步已过期"。
        Party party = partyMemberMapper.selectPartyForUpdate(partyId);
        if (party == null) {
            throw new BizException(HttpStatus.NOT_FOUND, PartyCodes.PARTY_NOT_FOUND, "饭局不存在");
        }
        LocalDateTime serverNow = LocalDateTime.now(ZONE_SHANGHAI).truncatedTo(ChronoUnit.SECONDS);

        // ---------- 3. 状态 ----------
        if (Integer.valueOf(STATUS_CANCELLED).equals(party.getStatus())) {
            throw new BizException(HttpStatus.CONFLICT, PartyCodes.PARTY_CANCELLED, "饭局已取消");
        }
        // 已结束有两个来源：定时任务已把 status 改成 4，或任务没跑但时间已过。
        // 契约要求不能等任务跑完才关按钮，所以这里必须再用时钟判一次。
        if (Integer.valueOf(STATUS_FINISHED).equals(party.getStatus())
                || party.getMealTime() == null
                || !party.getMealTime().isAfter(serverNow)) {
            throw new BizException(HttpStatus.CONFLICT, PartyCodes.PARTY_FINISHED, "饭局已开始或结束");
        }

        // ---------- 4. 发起人不能退出 ----------
        if (userId.equals(party.getOwnerId())) {
            throw new BizException(HttpStatus.FORBIDDEN, MemberCodes.OWNER_CANNOT_QUIT, "发起人请使用取消饭局");
        }

        // ---------- 5. 必须是当前成员 ----------
        // v2.1.1 第 1 节：当前成员以 party.member_ids 为准（含发起人，最多 6 人）；
        // user_party_record 只保存"参加过哪些饭局"的历史，不再是当前成员表。
        // 以数组判断还有个附带好处：重复退出天然返回 403，不需要靠影响行数猜。
        List<Long> activeIds = new ArrayList<>(parseMemberIds(party.getMemberIds()));
        if (!activeIds.contains(userId)) {
            throw new BizException(HttpStatus.FORBIDDEN, MemberCodes.NOT_PARTY_MEMBER, "你已不在该饭局中");
        }

        // ---------- 6. 参加历史写 left_at（保留历史，不删行） ----------
        // 本轮基线明确："缺历史时成员、人数、历史、违规记录整体回滚"。
        // 所以影响 0 行不再只是告警，而是直接失败回滚。
        //
        // 为什么改（原先是"只告警、继续退出"）：
        // 继续退出会留下"成员已被移出数组、但历史里他还在席"的状态，
        // 之后查详情和查"我参加的"会给出互相矛盾的答案，而且没有任何日志能对上。
        // 代价是：如果历史行真的丢了，这个用户暂时退不出这个局——需要修数脚本处理。
        // 两害相权，宁可让一个人暂时退不出（可见、可修），也不要产生静默的不一致。
        int closed = partyMemberMapper.closeMemberRecord(userId, partyId, serverNow);
        if (closed != 1) {
            log.error("饭局 {} 用户 {} 的参加历史缺失或已标记退出，退出整体回滚", partyId, userId);
            throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "参加历史缺失，退出已回滚，请联系管理员");
        }

        // ---------- 7. 从数组移除本人，人数取数组长度 ----------
        // v2.1.1 给 party 加了 CHECK：current_count = JSON_LENGTH(member_ids)，
        // 所以这两个值必须一起写、且互相对得上。直接取移除后的数组长度，
        // 天然满足约束，也不存在"减到 0 人"（发起人恒在数组里）。
        activeIds.removeIf(id -> id.equals(userId));
        int newCount = activeIds.size();
        int capacity = party.getMaxCount() == null ? 0 : party.getMaxCount();

        // 满员状态下有人退出且还有空位 → 回到报名中
        int newStatus = party.getStatus();
        if (Integer.valueOf(STATUS_FULL).equals(party.getStatus()) && newCount < capacity) {
            newStatus = STATUS_RECRUITING;
        }
        partyMemberMapper.rewriteCounters(partyId, newCount, toJsonArray(activeIds), newStatus);

        // ---------- 8. 迟退判定与记账 ----------
        boolean lateExitRecorded = false;
        if (isLateExit(serverNow, party.getMealTime())) {
            lateExitRecorded = recordLateExit(userId, partyId, serverNow);
        }

        log.info("退出饭局成功 partyId={} userId={} memberCount={} status={} lateExit={}",
                partyId, userId, newCount, statusName(newStatus), lateExitRecorded);

        // ---------- 9. 返回 ----------
        PartyExitResult result = new PartyExitResult();
        result.setPartyId(String.valueOf(partyId));
        result.setStatus(statusName(newStatus));
        result.setMemberCount(newCount);
        result.setLateExitRecorded(lateExitRecorded);
        result.setCreditChange(0);
        result.setIsPenalized(false);
        return result;
    }

    // ===================== 迟退判定 =====================

    /**
     * 距开饭是否严格在 (0, 60分钟) 区间内。
     *
     * 用 Duration 直接比较，不用 Duration.toMinutes()：
     * toMinutes() 向下取整，"距开饭 30 秒"会被算成 0 分钟，被 "> 0" 判掉，迟退就漏记了。
     * 边界：剩 59:59.9 → 记；剩 60:00.0 → 不记（契约要求恰好 60 分钟不记）；
     *      剩 0:00.5 → 记（还没开饭）；已过开饭时间前面第 3 步已拦成 PARTY_FINISHED。
     */
    private boolean isLateExit(LocalDateTime serverNow, LocalDateTime mealTime) {
        if (mealTime == null) {
            return false;
        }
        Duration remaining = Duration.between(serverNow, mealTime);
        return !remaining.isNegative() && !remaining.isZero()
                && remaining.compareTo(LATE_EXIT_WINDOW) < 0;
    }

    // ===================== 违规记录 =====================

    /**
     * 记一次迟退，返回"本次是否首次追加"。
     *
     * 元素结构由 v2.1.1 的 chk_profile_violations 用 JSON Schema 锁死：
     *   additionalProperties = false，required 恰好 6 个，一个都不能多、不能少。
     *
     *   event_key         "LATE_EXIT:<partyId>"，必须匹配 ^LATE_EXIT:[1-9][0-9]{0,18}$
     *   party_id          **十进制字符串**，不是数字
     *   event_type        "LATE_EXIT"
     *   occurred_at       "yyyy-MM-dd HH:mm:ss"，**不带时区偏移**
     *   credit_change     本周恒 0
     *   credit_applied_at 本周 null；第四周首次处理信用时写入并同时更新 credit_score
     *
     * 注意：多写一个字段（比如想加 minutes_before_meal 方便第四周分级）不会被静默忽略，
     * 而是直接违反 CHECK、整个退出事务回滚。要加字段必须先改库的 JSON Schema。
     */
    private boolean recordLateExit(Long userId, Long partyId, LocalDateTime serverNow) {
        // 只有真的迟退才碰 user_profile，多一次行锁 + JSON 读改写都在这里。
        // 先锁行；没有（历史用户或注册时没建）再补一条，补完重锁。
        UserProfile profile = partyMemberMapper.lockProfile(userId);
        if (profile == null) {
            partyMemberMapper.ensureProfile(userId);
            profile = partyMemberMapper.lockProfile(userId);
            if (profile == null) {
                // v2.1.1：画像缺失要整体回滚，不能只退出成功却丢掉违规记录
                throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "用户画像缺失，已回滚");
            }
        }

        ArrayNode records = readViolationArray(profile.getViolationRecords(), userId);
        String eventKey = "LATE_EXIT:" + partyId;
        for (JsonNode node : records) {
            if (eventKey.equals(node.path("event_key").asText())) {
                log.info("用户 {} 饭局 {} 已有迟退记录，不重复写入", userId, partyId);
                return false;
            }
        }

        // 严格只写这 6 个字段
        ObjectNode record = objectMapper.createObjectNode();
        record.put("event_key", eventKey);
        record.put("party_id", String.valueOf(partyId));
        record.put("event_type", "LATE_EXIT");
        record.put("occurred_at", serverNow.format(VIOLATION_TIME_FORMAT));
        record.put("credit_change", 0);
        record.putNull("credit_applied_at");
        records.add(record);

        if (records.size() > VIOLATION_WARN_THRESHOLD) {
            log.warn("用户 {} 的 violation_records 已 {} 条（阈值 {}）。v2.1.1 已声明该结构随历史增长、"
                    + "不支持十万并发，第四周应按压测评估拆明细表", userId, records.size(), VIOLATION_WARN_THRESHOLD);
        }

        try {
            partyMemberMapper.updateViolationRecords(userId, objectMapper.writeValueAsString(records));
        } catch (JsonProcessingException e) {
            // 写入失败 → 整体回滚，与 v2.1.1 "失败一起回滚"一致
            throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "违规记录写入失败，已回滚");
        }
        return true;
    }

    /**
     * 解析 violation_records。
     * 不合法时抛异常回滚，绝不"重置成空数组再写回"——那会把用户已有的违规记录全抹掉。
     */
    private ArrayNode readViolationArray(String raw, Long userId) {
        if (raw == null || raw.isBlank()) {
            return objectMapper.createArrayNode();
        }
        try {
            JsonNode node = objectMapper.readTree(raw);
            if (node instanceof ArrayNode arrayNode) {
                return arrayNode;
            }
            log.error("用户 {} 的 violation_records 不是数组，回滚以免覆盖", userId);
            throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "违规记录数据异常，已回滚");
        } catch (JsonProcessingException e) {
            log.error("用户 {} 的 violation_records 不是合法 JSON，回滚以免覆盖", userId, e);
            throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "违规记录数据异常，已回滚");
        }
    }

    // ===================== 工具 =====================

    /**
     * 严格解析 party.member_ids（与加入侧同一套规则）。
     *
     * 非数组 / 非整数 / 越界 / 重复 一律失败回滚，不做"忽略坏元素继续算"。
     * 原因：MariaDB 上官方 DDL 的三条 JSON Schema CHECK 建不出来（JSON_SCHEMA_VALID 不存在），
     * 数据库不会兜底；宽松解析会把"标量 5"当成空数组，导致退出接口把在局的人判成"不是成员"。
     */
    private List<Long> parseMemberIds(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "成员数组为空，已回滚");
        }
        JsonNode node;
        try {
            node = objectMapper.readTree(raw);
        } catch (JsonProcessingException e) {
            log.error("party.member_ids 不是合法 JSON：{}", raw);
            throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "成员数组数据异常，已回滚");
        }
        if (!node.isArray()) {
            log.error("party.member_ids 不是数组：{}", raw);
            throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "成员数组数据异常，已回滚");
        }
        List<Long> ids = new ArrayList<>(node.size());
        Set<Long> seen = new HashSet<>();
        for (JsonNode n : node) {
            if (!n.isIntegralNumber() || !n.canConvertToLong()) {
                log.error("party.member_ids 含非整数元素：{}", raw);
                throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "成员数组数据异常，已回滚");
            }
            long value = n.asLong();
            if (value < 1) {
                log.error("party.member_ids 含非法 ID {}：{}", value, raw);
                throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "成员数组数据异常，已回滚");
            }
            if (!seen.add(value)) {
                log.error("party.member_ids 含重复 ID {}：{}", value, raw);
                throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "成员数组数据异常，已回滚");
            }
            ids.add(value);
        }
        return ids;
    }

    private String toJsonArray(List<Long> ids) {
        try {
            return objectMapper.writeValueAsString(ids);
        } catch (JsonProcessingException e) {
            throw new BizException(HttpStatus.INTERNAL_SERVER_ERROR, ErrorCode.INTERNAL_ERROR, "成员数组序列化失败");
        }
    }

    private String statusName(int status) {
        return switch (status) {
            case STATUS_RECRUITING -> "RECRUITING";
            case STATUS_FULL -> "FULL";
            case STATUS_CANCELLED -> "CANCELLED";
            case STATUS_FINISHED -> "FINISHED";
            default -> "UNKNOWN";
        };
    }
}

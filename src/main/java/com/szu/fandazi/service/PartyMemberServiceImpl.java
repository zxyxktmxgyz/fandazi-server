package com.szu.fandazi.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.szu.fandazi.common.BizException;
import com.szu.fandazi.common.ErrorCode;
import org.springframework.http.HttpStatus;
import com.szu.fandazi.dto.JoinUserState;
import com.szu.fandazi.entity.Party;
import com.szu.fandazi.mapper.PartyMemberMapper;
import com.szu.fandazi.vo.PartyJoinResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 加入饭局。
 *
 * 判定顺序（与契约 v0.6.0 的描述一致，不要调换）：
 *   1 登录 → 2 认证与账户 → 3 饭局是否存在 → 4 状态（取消 / 结束）
 *   → 5 是否已是成员（含发起人） → 6 名额 → 7 占位 → 8 写成员关系 → 9 满员落库
 *
 * 顺序为什么重要：错误码是前端写死的分支。
 * 如果一个"已满员且已取消"的饭局，用户应该看到"已取消"而不是"已满"，
 * 所以状态判断一定在名额判断之前。
 */
@Slf4j
@Service
public class PartyMemberServiceImpl implements PartyMemberService {

    /** party.status：1 报名中 2 已满员 3 已取消 4 已结束 */
    private static final int STATUS_RECRUITING = 1;
    private static final int STATUS_FULL = 2;
    private static final int STATUS_CANCELLED = 3;
    private static final int STATUS_FINISHED = 4;

    /** user.verify_status：只有 2（已通过）能加入 */
    private static final int VERIFY_APPROVED = 2;

    /** user.status：只有 1（正常）能加入 */
    private static final int ACCOUNT_NORMAL = 1;

    private static final ZoneId ZONE_SHANGHAI = ZoneId.of("Asia/Shanghai");
    private static final ZoneOffset OFFSET_SHANGHAI = ZoneOffset.ofHours(8);

    @Autowired
    private PartyMemberMapper partyMemberMapper;

    private final ObjectMapper objectMapper = new ObjectMapper();

    @Override
    @Transactional(rollbackFor = Exception.class)
    public PartyJoinResult joinParty(Long userId, Long partyId) {
        if (userId == null) {
            throw new BizException(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, "请先登录");
        }

        // ---------- 1. 账户 → 认证 → 资料 ----------
        // 一条主键查询就能挡掉大部分非法请求，放在锁外最前面，不必先占 party 行锁再拒绝。
        //
        // 三段顺序按"账户优先"，和 PermissionService.blockedReason 的优先级一致：
        // 一个账户被封、且资料也不全的用户，应该先看到"账户异常"，
        // 否则他补完资料依然进不去，会反复试。
        //
        // 资料完整性是本轮新增要求（契约总说明第 8 条）：未完善昵称/学院/年级不能加入。
        JoinUserState state = partyMemberMapper.selectJoinUserState(userId);
        if (state == null) {
            throw new BizException(HttpStatus.FORBIDDEN, ErrorCode.PERMISSION_DENIED, "用户不存在，请重新登录");
        }
        if (!Integer.valueOf(ACCOUNT_NORMAL).equals(state.getAccountStatus())) {
            throw new BizException(HttpStatus.FORBIDDEN, ErrorCode.PERMISSION_DENIED, "账户状态异常，暂时不能加入饭局");
        }
        if (!Integer.valueOf(VERIFY_APPROVED).equals(state.getVerifyStatus())) {
            throw new BizException(HttpStatus.FORBIDDEN, ErrorCode.PERMISSION_DENIED, "请先完成校园认证");
        }
        if (isBlank(state.getNickname()) || isBlank(state.getCollege()) || isBlank(state.getGrade())) {
            throw new BizException(HttpStatus.FORBIDDEN, PartyCodes.PROFILE_INCOMPLETE, "请先完善昵称、学院和年级");
        }

        // ---------- 2. 锁行 + 取一次服务端时钟 ----------
        // FOR UPDATE 之后，同一饭局的并发加入会被串行化，
        // 后面所有时间判断都用这一个 serverNow，不重复取时钟，
        // 否则一个请求里前后两秒可能跨过 meal_time 边界，出现"前一步还合法、后一步就过期"。
        Party party = partyMemberMapper.selectPartyForUpdate(partyId);
        if (party == null) {
            throw new BizException(HttpStatus.NOT_FOUND, PartyCodes.PARTY_NOT_FOUND, "饭局不存在");
        }
        LocalDateTime serverNow = LocalDateTime.now(ZONE_SHANGHAI).truncatedTo(ChronoUnit.SECONDS);

        // ---------- 3. 饭局状态 ----------
        if (Integer.valueOf(STATUS_CANCELLED).equals(party.getStatus())) {
            throw new BizException(HttpStatus.CONFLICT, PartyCodes.PARTY_CANCELLED, "饭局已取消");
        }
        // 已结束有两种来源：定时任务已经把 status 改成 4，或者任务还没跑但时间已过。
        // 契约要求"不能等任务跑完才关按钮"，所以这里必须再用时钟判一次。
        if (Integer.valueOf(STATUS_FINISHED).equals(party.getStatus())
                || party.getMealTime() == null
                || !party.getMealTime().isAfter(serverNow)) {
            throw new BizException(HttpStatus.CONFLICT, PartyCodes.PARTY_FINISHED, "饭局已开始或结束");
        }

        // ---------- 4. 是否已在局里 ----------
        // v2.1.1 第 1 节：当前成员以 party.member_ids 为准，user_party_record 只是历史。
        // 所以"是否已加入"必须看数组，不能看历史表——两者不一致时以数组为准。
        // 顺带的好处：这里省掉一次查询。加入是整个流程里最热的路径（抢名额都走它），
        // 少一次往返就是少一份锁等待。
        List<Long> activeIds = parseMemberIds(party.getMemberIds());
        if (userId.equals(party.getOwnerId())) {
            throw new BizException(HttpStatus.CONFLICT, MemberCodes.ALREADY_JOINED, "你是该饭局的发起人，已在成员中");
        }
        if (activeIds.contains(userId)) {
            throw new BizException(HttpStatus.CONFLICT, MemberCodes.ALREADY_JOINED, "你已经加入该饭局");
        }

        // ---------- 5. 名额 ----------
        int currentCount = party.getCurrentCount() == null ? 0 : party.getCurrentCount();
        int capacity = party.getMaxCount() == null ? 0 : party.getMaxCount();
        if (currentCount >= capacity) {
            throw new BizException(HttpStatus.CONFLICT, MemberCodes.PARTY_FULL, "饭局已满");
        }

        // ---------- 6. 原子占位 ----------
        // 上一步的检查在锁内已经够用，这里再执行一次带条件的 UPDATE 是"双保险"：
        // 万一将来有人去掉 FOR UPDATE，这条 UPDATE 自己仍然能防超员。
        // 影响行数不等于 1 就是没抢到，立刻抛异常让整个事务回滚。
        int occupied = partyMemberMapper.occupySeat(partyId, userId, serverNow);
        if (occupied != 1) {
            // 走到这里说明状态在锁内被改了（例如同时被取消），统一按"满员/不可加入"返回
            log.warn("占位失败 partyId={} userId={} affected={}", partyId, userId, occupied);
            throw new BizException(HttpStatus.CONFLICT, MemberCodes.PARTY_FULL, "饭局已满");
        }

        // ---------- 7. 写成员关系 ----------
        // 模型①：一行一人一局。首次加入是插入，退出后重新加入是"复活"，
        // 两者共用 ON DUPLICATE KEY UPDATE，幂等。
        partyMemberMapper.upsertMemberRecord(userId, partyId, serverNow);

        // ---------- 8. 满员落库 ----------
        // 满员必须是真落库的 status=2，不是算出来的：
        // 列表要按状态筛选和排序，派生值走不了索引。
        int newCount = currentCount + 1;
        boolean full = newCount >= capacity;
        if (full) {
            partyMemberMapper.markFullIfReached(partyId);
        }

        log.info("加入饭局成功 partyId={} userId={} memberCount={}/{} status={}",
                partyId, userId, newCount, capacity, full ? "FULL" : "RECRUITING");

        // ---------- 9. 组装返回 ----------
        PartyJoinResult result = new PartyJoinResult();
        result.setPartyId(String.valueOf(partyId));
        result.setStatus(full ? "FULL" : "RECRUITING");
        result.setMemberCount(newCount);
        result.setCapacity(capacity);
        result.setJoinedAt(OffsetDateTime.of(serverNow, OFFSET_SHANGHAI)
                .format(DateTimeFormatter.ISO_OFFSET_DATE_TIME));
        result.setRole("MEMBER");
        return result;
    }

    /**
     * 严格解析 party.member_ids。
     *
     * 契约要求它是"数值型 BIGINT 的 JSON 数组"。这里对任何不符合预期的形态直接失败回滚：
     *   · 不是合法 JSON
     *   · 不是数组（例如被人写成标量 "5" —— 张润琪的发起实现就是这种，v2.1.1 的
     *     chk_party_member_ids 会拦住，但 MariaDB 上那条 CHECK 根本不存在）
     *   · 元素不是整数 / 超出 BIGINT / 小于 1
     *   · 有重复元素
     *
     * 为什么必须严格：这台机器上的 XAMPP 是 MariaDB，官方 DDL 里三条 JSON Schema CHECK
     * 全部无法创建（JSON_SCHEMA_VALID 函数不存在）。也就是说**数据库不会兜底**，
     * 脏数据只能由应用层拦。宽松解析会把"标量 5"当成空数组，
     * 于是加入接口以为没人、退出接口以为不是成员，两个接口互相矛盾。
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

    private boolean isBlank(String text) {
        return text == null || text.isBlank();
    }
}

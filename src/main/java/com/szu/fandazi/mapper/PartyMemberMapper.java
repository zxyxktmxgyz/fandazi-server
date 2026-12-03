package com.szu.fandazi.mapper;

import com.szu.fandazi.dto.JoinUserState;
import com.szu.fandazi.entity.Party;
import com.szu.fandazi.entity.UserProfile;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;
import org.apache.ibatis.annotations.Update;

import java.time.LocalDateTime;

/**
 * "加入饭局"专用的 SQL 集合。
 *
 * 为什么不直接往张润琪的 PartyMapper / UserPartyRecordMapper 里加方法：
 * 那两个文件是他正在改的地盘，两个人往同一个接口里加方法，git 必冲突。
 * 这里独立一个 mapper，只碰 party 和 user_party_record 两张表，互不干扰。
 */
@Mapper
public interface PartyMemberMapper {

    /**
     * 读加入资格：认证状态 + 账户状态。
     * 只读三列，走主键，一次索引查找。
     */
    /**
     * 读加入资格：账户状态 + 认证状态 + 资料完整性。
     *
     * 只读 6 列、走主键，是整条链路最便宜的一次查询，
     * 所以放在锁外最前面：不合法请求在这里就被挡掉，不会先占住 party 行锁再拒绝。
     *
     * 资料完整性（昵称/学院/年级非空）是当前契约新增的要求：
     * 契约总说明第 8 条"首登资料强校验：未完善时不能发起/加入，返回 403 PROFILE_INCOMPLETE"。
     */
    @Select("SELECT id, verify_status AS verifyStatus, status AS accountStatus, "
            + "       nickname, college, grade "
            + "FROM `user` WHERE id = #{userId}")
    JoinUserState selectJoinUserState(@Param("userId") Long userId);

    /**
     * 悲观锁锁定饭局行。
     *
     * 为什么用 FOR UPDATE 而不是纯条件 UPDATE：
     * 契约要求"操作前按 ID 查询并锁定饭局行"，而且失败时要把原因区分清楚
     * （已取消 / 已结束 / 已满 / 已加入 对应不同的 409 错误码）。
     * 纯条件 UPDATE 失败后只知道自己失败了，还得再查一次才知道为什么，反而多一次往返。
     *
     * 锁的代价可控：一个饭局最多 6 个人，同一行的并发写窗口极短，
     * 真正的上限是同一饭局并发请求的串行化程度，而不是全局吞吐。
     * （这里原先写"同一用户对同一饭局限流 1 秒 1 次"，但代码里没有实现限流，已删除该表述。）
     */
    @Select("SELECT * FROM party WHERE id = #{partyId} FOR UPDATE")
    Party selectPartyForUpdate(@Param("partyId") Long partyId);

    /**
     * 占一个名额：人数 +1，同时把用户追加进 member_ids 数组。
     *
     * 这一条就是"防超员"的核心。WHERE 里三个条件：
     *   status = 1                只有报名中才能加入
     *   current_count < max_count 还有空位
     *   meal_time > serverNow     还没开饭
     * 影响 1 行 = 抢到；影响 0 行 = 没抢到，整个事务回滚。
     *
     * 时钟用后端的 serverNow 参数，不用 MySQL 的 NOW()，
     * 保证同一个请求里所有判断用的是同一个时刻（契约"锁定后取一次 serverNow"）。
     *
     * JSON_ARRAY_APPEND 的第三个参数直接传 #{userId}，
     * MySQL 会把它转成 JSON 数字追加，得到 [5, 7] 这种数组。
     */
    @Update("UPDATE party "
            + "SET current_count = current_count + 1, "
            + "    member_ids = JSON_ARRAY_APPEND(COALESCE(member_ids, JSON_ARRAY()), '$', #{userId}) "
            + "WHERE id = #{partyId} "
            + "  AND status = 1 "
            + "  AND current_count < max_count "
            + "  AND meal_time > #{serverNow}")
    int occupySeat(@Param("partyId") Long partyId,
                   @Param("userId") Long userId,
                   @Param("serverNow") LocalDateTime serverNow);

    /**
     * 满员落库为 status = 2。
     *
     * 单独一条而不是塞进上面那条 UPDATE 的 SET 里，原因是：
     * MySQL 的 SET 子句是左到右求值，后面的表达式会看到前面已经改过的新值。
     * 如果写成 "current_count = current_count + 1, status = IF(current_count + 1 >= max_count, 2, status)"，
     * 第二个 current_count 已经是新值了，会多加一变成"差一个人就满"就置满员。
     * 拆开写没有这个坑，而且我们在锁里，多一条语句没有额外并发代价。
     */
    @Update("UPDATE party SET status = 2 "
            + "WHERE id = #{partyId} AND status = 1 AND current_count >= max_count")
    int markFullIfReached(@Param("partyId") Long partyId);

    /**
     * 写成员关系，同时处理"退出后重新加入"。
     *
     * 模型①（一行一人一局 + 唯一键 uk_user_party）下，重新加入不能插新行，
     * 必须把这行"复活"：left_at 清空、joined_at 刷新成这一次的时间。
     *
     * ON DUPLICATE KEY UPDATE 让首次加入和重新加入共用一条 SQL，天然幂等：
     *   首次加入   → 插入新行
     *   已退出再来 → 命中唯一键，改成 left_at = NULL 并刷新 joined_at
     * 并发下也不会出现两行有效记录，因为唯一键在数据库层就挡住了。
     *
     * 注：MySQL 8.0.20 起 VALUES(col) 语法被标记为废弃，但 MariaDB/XAMPP 仍支持；
     *     将来换 MySQL 8.0.20+ 官方建议改成行别名写法（AS new）。
     */
    @Insert("INSERT INTO user_party_record (user_id, party_id, joined_at, left_at) "
            + "VALUES (#{userId}, #{partyId}, #{now}, NULL) "
            + "ON DUPLICATE KEY UPDATE left_at = NULL, joined_at = VALUES(joined_at)")
    int upsertMemberRecord(@Param("userId") Long userId,
                           @Param("partyId") Long partyId,
                           @Param("now") LocalDateTime now);

    /**
     * 当前还有效的成员数（left_at 为空）。
     * 只用于测试/巡检对账，正常业务路径不调用，避免每次加入都多算一次。
     */
    // ===================== 退出饭局 =====================

    /**
     * 把成员的 left_at 置为退出时间。
     *
     * v2.1.1：user_party_record 只存"参加过哪些饭局"的历史，退出不删行、只写 left_at。
     * 带 left_at IS NULL 条件是为了幂等：已退过的人再退影响 0 行。
     * 注意：影响 0 行 **不再** 等于"不是成员"——是否当前成员以 party.member_ids 为准，
     * 这里只负责历史，0 行只打告警，不阻塞退出。
     */
    @Update("UPDATE user_party_record SET left_at = #{leftAt} "
            + "WHERE user_id = #{userId} AND party_id = #{partyId} AND left_at IS NULL")
    int closeMemberRecord(@Param("userId") Long userId,
                          @Param("partyId") Long partyId,
                          @Param("leftAt") LocalDateTime leftAt);

    /**
     * 用权威源的结果回写冗余列。status 由上层算好传进来
     * （原来是已满员、退出后有空位就回 1，否则保持不动）。
     */
    @Update("UPDATE party SET current_count = #{currentCount}, "
            + "    member_ids = #{memberIds}, status = #{status} "
            + "WHERE id = #{partyId}")
    int rewriteCounters(@Param("partyId") Long partyId,
                        @Param("currentCount") Integer currentCount,
                        @Param("memberIds") String memberIds,
                        @Param("status") Integer status);

    // ===================== 用户画像（迟退记账用） =====================

    /**
     * 懒创建 user_profile。
     *
     * 新 ER 图里迟退事件只能记到 user_profile.violation_records，
     * 而没有 profile 行的用户（历史数据、或注册时没建）会让这条记录静默丢失。
     *
     * 不在注册时强插的原因：注册流程在郭锦旋手里，改它要跨人协调；
     * 历史用户强插要停机迁移。懒创建对老数据天然生效，
     * INSERT IGNORE 幂等且并发安全，代价只是第一次多一次 INSERT。
     */
    @Insert("INSERT IGNORE INTO user_profile (user_id) VALUES (#{userId})")
    int ensureProfile(@Param("userId") Long userId);

    /**
     * 锁住 profile 行后再读。
     * 防止同一用户并发退出两个饭局时，两个事务各自读到旧数组、各自写回，
     * 把对方刚写进去的那条覆盖掉（JSON 数组没有唯一键，这是唯一能保证不丢的手段）。
     */
    @Select("SELECT * FROM user_profile WHERE user_id = #{userId} FOR UPDATE")
    UserProfile lockProfile(@Param("userId") Long userId);

    @Update("UPDATE user_profile SET violation_records = #{records} WHERE user_id = #{userId}")
    int updateViolationRecords(@Param("userId") Long userId, @Param("records") String records);
}

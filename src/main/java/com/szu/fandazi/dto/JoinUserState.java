package com.szu.fandazi.dto;

import lombok.Data;

/**
 * 加入饭局前要读的账户状态，只取需要的列。
 *
 * 为什么单独一个类，不在 entity/User 上加字段：
 * 1. entity/User 是别人维护的，映射口径随公共层变；这条校验是高频路径，稳定优先；
 * 2. 只读 6 列，不做 SELECT *，避免后续加字段影响这个高频校验。
 *
 * 三类判断（按本轮基线）：
 *   账户异常  → 403 PERMISSION_DENIED
 *   未认证    → 403 PERMISSION_DENIED
 *   资料不全  → 403 PROFILE_INCOMPLETE
 * 顺序按"账户优先"，与 PermissionService.blockedReason 的优先级一致。
 */
@Data
public class JoinUserState {

    /** user.id */
    private Long id;

    /** user.verify_status：0 未认证 / 1 待审核 / 2 已通过 / 3 已驳回。只有 2 能加入 */
    private Integer verifyStatus;

    /** user.status：1 正常 / 2 受限 / 0 封禁。只有 1 能加入 */
    private Integer accountStatus;

    /** 昵称，资料完整性判断用 */
    private String nickname;

    /** 学院，资料完整性判断用 */
    private String college;

    /** 年级，资料完整性判断用 */
    private String grade;
}

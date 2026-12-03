package com.szu.fandazi.dto;

import lombok.Data;

/**
 * 加入饭局前要读的账户状态，只取三列。
 *
 * 为什么要单独一个类：
 * 1. entity/User 是张润琪按"旧库还没有 verify_status / status 列"写的，没有映射这两列；
 * 2. 新 ER 图里这两种状态是加入权限的唯一依据，必须精确读到；
 * 3. 只读三列，不做 SELECT *，避免以后字段变更影响这个高频校验。
 */
@Data
public class JoinUserState {

    /** user.id */
    private Long id;

    /** user.verify_status：0 未认证 / 1 待审核 / 2 已通过 / 3 已驳回。只有 2 能加入 */
    private Integer verifyStatus;

    /** user.status：1 正常 / 2 受限 / 0 封禁。只有 1 能加入 */
    private Integer accountStatus;
}

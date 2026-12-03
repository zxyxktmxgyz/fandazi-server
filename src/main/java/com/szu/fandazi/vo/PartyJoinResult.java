package com.szu.fandazi.vo;

import lombok.Data;

/**
 * 加入饭局的成功返回体。
 * 字段与 Apifox 契约 v0.6.0 的 PartyJoinResult 一一对应，六个字段全部必填，少一个前端就拿不到值。
 */
@Data
public class PartyJoinResult {

    /** 饭局ID，BIGINT 的十进制字符串，不返回 JSON 数字 */
    private String partyId;

    /** 加入后的饭局状态：RECRUITING / FULL。抢到最后一席时直接是 FULL */
    private String status;

    /** 加入后的当前人数，含发起人 */
    private Integer memberCount;

    /** 人数上限 */
    private Integer capacity;

    /** 本次加入时间，ISO 8601 带 +08:00 偏移 */
    private String joinedAt;

    /** 成员角色。加入接口只可能是 MEMBER；发起人会被 ALREADY_JOINED 拦掉，不会返回 OWNER */
    private String role;
}

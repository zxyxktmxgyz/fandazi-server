package com.szu.fandazi.vo;

import lombok.Data;

/**
 * 退出饭局的成功返回体。
 *
 * 为什么不复用张润琪已有的 PartyQuitResult：
 * 他那个只有 partyId / status / memberCount 三个字段，
 * 而契约 v0.6.0 的 PartyQuitResult 六个字段全部 required。
 * 少了 lateExitRecorded / creditChange / isPenalized，
 * 前端就没法做"已记录一次迟退、本轮未扣分"的提示。
 */
@Data
public class PartyExitResult {

    /** 饭局ID，BIGINT 的十进制字符串 */
    private String partyId;

    /** 退出后的饭局状态：RECRUITING / FULL / CANCELLED / FINISHED */
    private String status;

    /** 退出后的当前人数，含发起人，最小为 1（发起人恒在局里） */
    private Integer memberCount;

    /** 本次是否首次记录迟退事件。同一个人同一饭局只记一次 */
    private Boolean lateExitRecorded;

    /** 信用分变化值。第二周固定 0，第四周信用模块才可能非 0 */
    private Integer creditChange;

    /** 是否已执行信用处罚。第二周固定 false */
    private Boolean isPenalized;
}

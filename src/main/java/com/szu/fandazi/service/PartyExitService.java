package com.szu.fandazi.service;

import com.szu.fandazi.vo.PartyExitResult;

/**
 * 退出饭局。与加入同属"成员关系"这条线，由周星宇负责。
 *
 * 与张润琪既有 quitParty 的差别（已按契约校正）：
 *   1. 错误码用 NOT_PARTY_MEMBER / OWNER_CANNOT_QUIT，不再用 NOT_MEMBER / PERMISSION_DENIED；
 *   2. 返回体补齐 lateExitRecorded / creditChange / isPenalized 三个必填字段；
 *   3. 整条链路只取一次 serverNow，迟退边界不会因为跨秒摇摆；
 *   4. 人数以 user_party_record 为权威源重算，而不是 current_count - 1，
 *      不会出现"减到 0 人"和"误差累积"。
 */
public interface PartyExitService {

    /**
     * @param userId  当前登录用户，只能从 token 解析
     * @param partyId 饭局ID，已经过格式校验的正整数
     */
    PartyExitResult exitParty(Long userId, Long partyId);
}

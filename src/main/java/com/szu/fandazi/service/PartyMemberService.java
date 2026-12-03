package com.szu.fandazi.service;

import com.szu.fandazi.vo.PartyJoinResult;

/**
 * 成员关系相关业务：加入饭局。
 *
 * 单独一个接口，不并进张润琪的 PartyService（他那边是发起 / 取消 / 退出），
 * 目的是让"成员关系"这条线在自己的文件里闭环，多人协作时不互相覆盖。
 */
public interface PartyMemberService {

    /**
     * 加入饭局。
     *
     * @param userId  当前登录用户，只能从 token 解析，客户端不提交成员ID
     * @param partyId 饭局ID，已经过格式校验的正整数
     * @return 加入后的状态、人数、上限、加入时间、角色
     */
    PartyJoinResult joinParty(Long userId, Long partyId);
}

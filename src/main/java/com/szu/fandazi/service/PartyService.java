package com.szu.fandazi.service;

import com.szu.fandazi.dto.CreatePartyRequest;
import com.szu.fandazi.dto.PartyCreateOutcome;
import com.szu.fandazi.vo.PartyCancelResult;

public interface PartyService {

	/**
	 * 发起饭局。字段错误通过返回值的 errors 传出，权限/食堂类错误直接抛 BizException。
	 */
	PartyCreateOutcome createParty(Long userId, CreatePartyRequest request);

	/**
	 * 发起人取消饭局。只改 status=3 与 cancelled_at，不动成员、人数和参加历史。
	 */
	PartyCancelResult cancelParty(Long userId, Long partyId);
}

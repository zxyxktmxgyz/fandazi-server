package com.szu.fandazi.service;

import com.szu.fandazi.dto.MyCreatedPartyVO;
import com.szu.fandazi.dto.MyJoinedPartyVO;
import com.szu.fandazi.dto.PartyDetailVO;
import com.szu.fandazi.dto.PartyQuery;
import com.szu.fandazi.dto.PartySummaryVO;
import com.szu.fandazi.dto.PageData;

/** 蔡鑫：第 3 周饭局查询服务 */
public interface PartyQueryService {

	PageData<PartySummaryVO> list(PartyQuery query);

	PartyDetailVO detail(String partyId);

	PageData<MyCreatedPartyVO> created(PartyQuery query, Long userId);

	PageData<MyJoinedPartyVO> joined(PartyQuery query, Long userId);
}

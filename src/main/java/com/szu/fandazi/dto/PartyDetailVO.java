package com.szu.fandazi.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

import java.util.List;

/** PartyDetail：详情 = 列表公共字段 + canteenId/paymentMethod/remark/members */
@Data
@EqualsAndHashCode(callSuper = true)
public class PartyDetailVO extends PartySummaryVO {

	private String canteenId;
	/** AA / SEPARATE / OWNER_PAY */
	private String paymentMethod;
	/** 未填写归一化为空串，恒为字符串 */
	private String remark;
	private List<PartyMemberVO> members = List.of();
}

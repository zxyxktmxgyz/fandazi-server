package com.szu.fandazi.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

/** MyCreatedPartyItem = PartySummary + canCancel */
@Data
@EqualsAndHashCode(callSuper = true)
public class MyCreatedPartyVO extends PartySummaryVO {

	/** 发起人已认证、账号正常且饭局仍有效时为 true，终态恒 false */
	private boolean canCancel;
}

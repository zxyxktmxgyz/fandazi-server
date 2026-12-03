package com.szu.fandazi.vo;

import lombok.Data;

/**
 * 取消饭局返回，对齐契约 PartyCancelResult：partyId / status / memberCount。
 * memberCount 是取消前的成员数快照，取消不清零。
 */
@Data
public class PartyCancelResult {

	private String partyId;

	/** 固定 CANCELLED */
	private String status;

	private Integer memberCount;
}

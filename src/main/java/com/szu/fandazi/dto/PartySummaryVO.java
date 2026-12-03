package com.szu.fandazi.dto;

import lombok.Data;

/** PartySummary：列表公共字段，字段名与第 3 周契约逐项对齐 */
@Data
public class PartySummaryVO {

	/** BigIntId：十进制字符串 */
	private String partyId;
	/** RECRUITING / FULL / CANCELLED / FINISHED */
	private String status;
	/** ISO 8601，带 +08:00 */
	private String mealTime;
	private String canteenName;
	/** 未填为 null，键必须返回 */
	private String stallName;
	/** = party.current_count = member_ids 长度 */
	private Integer memberCount;
	private Integer capacity;
	private PartyOwnerVO owner;
}

package com.szu.fandazi.vo;

import lombok.Data;

import java.util.List;

/**
 * 发起饭局成功返回，字段与契约 PartyCreatedView 一一对应。
 */
@Data
public class PartyCreatedResult {

	/** BIGINT 主键的十进制字符串 */
	private String partyId;

	/** RECRUITING / FULL / CANCELLED / FINISHED */
	private String status;

	/** 创建成功恒为 1 */
	private Integer memberCount;

	private Integer capacity;

	/** ISO 8601，带 +08:00 */
	private String mealTime;

	private String canteenId;

	private String canteenName;

	/** 未填时为 null */
	private String stallName;

	/** AA / SEPARATE / OWNER_PAY */
	private String paymentMethod;

	private String remark;

	private PartyOwnerView owner;

	private List<PartyMemberView> members;
}

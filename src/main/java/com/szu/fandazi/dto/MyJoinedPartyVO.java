package com.szu.fandazi.dto;

import lombok.Data;
import lombok.EqualsAndHashCode;

/** MyJoinedPartyItem = PartySummary + leftAt；leftAt 非空表示已退出 */
@Data
@EqualsAndHashCode(callSuper = true)
public class MyJoinedPartyVO extends PartySummaryVO {

	/** ISO 8601 带 +08:00；仍在局中为 null */
	private String leftAt;
}

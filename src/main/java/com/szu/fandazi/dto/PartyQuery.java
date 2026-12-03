package com.szu.fandazi.dto;

import lombok.Data;

import java.util.List;

/**
 * 第 3 周查询参数。
 * page/pageSize 用 String 接收，便于对 0、负数、非整数统一返回 400，而不是静默修正。
 * 旧参数 pageNum/keyword/cancelled/status/startTime/endTime 已按新契约移除。
 */
@Data
public class PartyQuery {

	/** 页码，默认 1；公共列表默认 pageSize=20，我的饭局默认 10 */
	private String page;
	private String pageSize;

	/** TODAY_LUNCH / TODAY_DINNER / TOMORROW */
	private String timeFilter;

	/** 十进制字符串 BIGINT */
	private String canteenId;

	/** 重复 query 传多个，内部 OR；最多 5 个 */
	private List<String> tasteTags;

	/** true 仅有效报名中；公共列表默认 false */
	private String onlyRecruiting;

	/** 仅 /joined 使用，默认 true（包含参加历史） */
	private String includeHistory;
}

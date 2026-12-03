package com.szu.fandazi.query;

import java.util.List;

/** 校验并归一化后的查询条件 */
public record ValidatedQuery(
		int page,
		int pageSize,
		String timeFilter,
		Long canteenId,
		List<String> tasteTags,
		boolean onlyRecruiting,
		boolean includeHistory) {
}

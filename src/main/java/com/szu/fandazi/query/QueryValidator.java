package com.szu.fandazi.query;

import com.szu.fandazi.common.TasteTag;
import com.szu.fandazi.dto.FieldErrorItem;
import com.szu.fandazi.dto.PartyQuery;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/** 第 3 周分页与筛选参数校验：非法值一律 400，不静默修正 */
public final class QueryValidator {

	private static final Pattern BIGINT_ID = Pattern.compile("^[1-9][0-9]{0,18}$");
	private static final Set<String> TIME_FILTERS = Set.of("TODAY_LUNCH", "TODAY_DINNER", "TOMORROW");

	private QueryValidator() {
	}

	public static ValidatedQuery validate(PartyQuery query, int defaultPageSize) {
		List<FieldErrorItem> errors = new ArrayList<>();

		int page = parsePositiveInt(query.getPage(), "page", 1, errors);
		int pageSize = parsePositiveInt(query.getPageSize(), "pageSize", defaultPageSize, errors);
		if (pageSize > 50) {
			pageSize = 50;
		}

		String timeFilter = query.getTimeFilter();
		if (timeFilter != null && !timeFilter.isBlank()) {
			timeFilter = timeFilter.trim();
			if (!TIME_FILTERS.contains(timeFilter)) {
				errors.add(error("timeFilter", "INVALID_ENUM", "只允许 TODAY_LUNCH/TODAY_DINNER/TOMORROW"));
			}
		} else {
			timeFilter = null;
		}

		Long canteenId = null;
		String rawCanteenId = query.getCanteenId();
		if (rawCanteenId != null && !rawCanteenId.isBlank()) {
			String value = rawCanteenId.trim();
			if (!BIGINT_ID.matcher(value).matches()) {
				errors.add(error("canteenId", "INVALID_FORMAT", "canteenId 必须是十进制 BIGINT 字符串"));
			} else {
				try {
					canteenId = Long.valueOf(value);
				} catch (NumberFormatException e) {
					errors.add(error("canteenId", "OUT_OF_RANGE", "canteenId 超出 BIGINT 范围"));
				}
			}
		}

		List<String> tasteTags = List.of();
		List<String> rawTags = query.getTasteTags();
		if (rawTags != null && !rawTags.isEmpty()) {
			if (rawTags.size() > 5) {
				errors.add(error("tasteTags", "TOO_MANY", "最多 5 个口味标签"));
			}
			LinkedHashSet<String> unique = new LinkedHashSet<>();
			for (String tag : rawTags) {
				if (!TasteTag.isValid(tag)) {
					errors.add(error("tasteTags", "INVALID_ENUM", "只允许 SPICY/LIGHT/VEGETARIAN/HALAL"));
				} else {
					unique.add(tag);
				}
			}
			tasteTags = List.copyOf(unique);
		}

		boolean onlyRecruiting = parseBoolean(query.getOnlyRecruiting(), "onlyRecruiting", false, errors);
		boolean includeHistory = parseBoolean(query.getIncludeHistory(), "includeHistory", true, errors);

		if (!errors.isEmpty()) {
			throw new QueryValidationException(errors);
		}
		return new ValidatedQuery(page, pageSize, timeFilter, canteenId, tasteTags, onlyRecruiting, includeHistory);
	}

	public static long[] idRange(String rawId, String field, List<FieldErrorItem> errors) {
		if (rawId == null || !BIGINT_ID.matcher(rawId).matches()) {
			errors.add(error(field, "INVALID_FORMAT", "ID 必须是十进制 BIGINT 字符串"));
			return null;
		}
		try {
			return new long[]{Long.parseLong(rawId)};
		} catch (NumberFormatException e) {
			errors.add(error(field, "OUT_OF_RANGE", "ID 超出 BIGINT 范围"));
			return null;
		}
	}

	public static boolean isValidId(String rawId) {
		if (rawId == null || !BIGINT_ID.matcher(rawId).matches()) {
			return false;
		}
		try {
			Long.parseLong(rawId);
			return true;
		} catch (NumberFormatException e) {
			return false;
		}
	}

	private static int parsePositiveInt(String raw, String field, int defaultValue, List<FieldErrorItem> errors) {
		if (raw == null || raw.isBlank()) {
			return defaultValue;
		}
		String value = raw.trim();
		try {
			int parsed = Integer.parseInt(value);
			if (parsed < 1) {
				errors.add(error(field, "OUT_OF_RANGE", field + " 必须大于等于 1"));
				return defaultValue;
			}
			return parsed;
		} catch (NumberFormatException e) {
			errors.add(error(field, "INVALID_FORMAT", field + " 必须是整数"));
			return defaultValue;
		}
	}

	private static boolean parseBoolean(String raw, String field, boolean defaultValue, List<FieldErrorItem> errors) {
		if (raw == null || raw.isBlank()) {
			return defaultValue;
		}
		String value = raw.trim();
		if ("true".equalsIgnoreCase(value)) {
			return true;
		}
		if ("false".equalsIgnoreCase(value)) {
			return false;
		}
		errors.add(error(field, "INVALID_FORMAT", field + " 必须是 true 或 false"));
		return defaultValue;
	}

	private static FieldErrorItem error(String field, String reason, String message) {
		return new FieldErrorItem(field, reason, message);
	}
}

package com.szu.fandazi.query;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;

/**
 * party.member_ids 是数值 JSON 数组，且是当前成员的权威来源。
 * 本地 MariaDB 没有 JSON_SCHEMA_VALID CHECK，脏数据只能靠应用层拦：
 * 非数组 / 非整数 / 越界 / 重复一律视为非法，返回空列表并记录日志，绝不整体 500。
 */
@Slf4j
public final class PartyMemberIds {

	private static final ObjectMapper MAPPER = new ObjectMapper();

	private PartyMemberIds() {
	}

	public static List<Long> parse(String json, Long partyId) {
		if (json == null || json.isBlank()) {
			log.warn("party {} 的 member_ids 为空", partyId);
			return List.of();
		}
		try {
			JsonNode node = MAPPER.readTree(json);
			if (node == null || !node.isArray()) {
				log.warn("party {} 的 member_ids 不是数组: {}", partyId, json);
				return List.of();
			}
			LinkedHashSet<Long> ids = new LinkedHashSet<>();
			for (JsonNode element : node) {
				if (!element.isIntegralNumber() || !element.canConvertToLong()) {
					log.warn("party {} 的 member_ids 含非整数或越界值: {}", partyId, json);
					return List.of();
				}
				long id = element.asLong();
				if (id < 1 || !ids.add(id)) {
					log.warn("party {} 的 member_ids 含非法或重复 ID: {}", partyId, json);
					return List.of();
				}
			}
			if (ids.size() > 6) {
				log.warn("party {} 的 member_ids 超过 6 人: {}", partyId, json);
				return List.of();
			}
			return new ArrayList<>(ids);
		} catch (Exception e) {
			log.warn("party {} 的 member_ids 解析失败: {}", partyId, json, e);
			return List.of();
		}
	}

	public static boolean contains(String json, Long userId) {
		return userId != null && parse(json, null).contains(userId);
	}
}

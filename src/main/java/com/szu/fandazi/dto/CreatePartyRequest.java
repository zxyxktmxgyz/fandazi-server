package com.szu.fandazi.dto;

import com.fasterxml.jackson.databind.JsonNode;
import lombok.Data;

/**
 * 发起饭局请求体，字段名严格对齐契约 CreatePartyRequest。
 * 字段一律用 JsonNode 接原始 JSON，而不是 String/Integer：
 * Jackson 把 "abc" 绑到 Integer 会直接抛异常、被公共异常处理器退化成 {errors:{request:...}}，
 * 拿不到"哪个字段错了"。用 JsonNode 接住后由业务层逐个判类型，才能满足契约
 * "一次返回全部 {field,reason,message}"，也才能拒绝 canteenId 传 JSON 数字。
 */
@Data
public class CreatePartyRequest {

	/** ISO 8601 字符串，例如 2026-12-03T12:00:00+08:00 */
	private JsonNode mealTime;

	/** BIGINT 主键的十进制字符串，如 "1"；传 JSON 数字要拒绝 */
	private JsonNode canteenId;

	/** 选填，不传/null/空串/纯空白都视为未填，存 NULL */
	private JsonNode stallName;

	/** 整数，含发起人 2~6 */
	private JsonNode capacity;

	/** AA / SEPARATE / OWNER_PAY */
	private JsonNode paymentMethod;

	/** 备注，不传或 null 归一化为空串 */
	private JsonNode remark;
}

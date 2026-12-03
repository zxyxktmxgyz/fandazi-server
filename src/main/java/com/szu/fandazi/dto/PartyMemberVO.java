package com.szu.fandazi.dto;

import lombok.Data;

import java.util.List;

/** PartyMemberItem：严格按 party.member_ids 数组顺序生成 */
@Data
public class PartyMemberVO {

	private String userId;
	private String nickname;
	/** OWNER / MEMBER，由 user_id 与 owner_id 比较得出，不存库 */
	private String role;
	private List<String> tasteTags = List.of();
}

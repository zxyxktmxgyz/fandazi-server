package com.szu.fandazi.vo;

import lombok.Data;

import java.util.List;

/**
 * 当前成员，对齐契约 PartyMemberItem：userId / nickname / role / tasteTags。
 */
@Data
public class PartyMemberView {

	private String userId;

	private String nickname;

	/** 创建时唯一成员是发起人，role=OWNER */
	private String role;

	private List<String> tasteTags;
}

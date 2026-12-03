package com.szu.fandazi.vo;

import lombok.Data;

import java.util.List;

/**
 * 发起人信息，对齐契约 PartyOwner：userId / nickname / tasteTags。
 */
@Data
public class PartyOwnerView {

	private String userId;

	private String nickname;

	/** 来自 user_profile.taste_tags，没有标签返回空数组 */
	private List<String> tasteTags;
}

package com.szu.fandazi.dto;

import lombok.Data;

import java.util.List;

/** PartyOwner：发起人信息，tasteTags 来自 user_profile.taste_tags，没有标签返回 [] */
@Data
public class PartyOwnerVO {

	/** 十进制字符串 ID */
	private String userId;
	private String nickname;
	private List<String> tasteTags = List.of();
}

package com.szu.fandazi.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 参加饭局历史，一人一局一行（uk_user_party）。
 * 只做历史，不是"当前成员"的权威；当前成员看 party.member_ids。
 */
@Data
@TableName("user_party_record")
public class UserPartyRecord {

	@TableId(type = IdType.AUTO)
	private Long id;

	@TableField("user_id")
	private Long userId;

	@TableField("party_id")
	private Long partyId;

	/** 最近一次加入时间 */
	@TableField("joined_at")
	private LocalDateTime joinedAt;

	/** 最近退出时间，当前未退出为 NULL；取消饭局不改这里 */
	@TableField("left_at")
	private LocalDateTime leftAt;

	@TableField("updated_at")
	private LocalDateTime updatedAt;
}

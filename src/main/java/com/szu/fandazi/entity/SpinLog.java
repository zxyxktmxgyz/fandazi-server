package com.szu.fandazi.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 转盘成功记录。v2.1.1：spin_log(id, user_id, canteen_id, stall_id, dish_id, created_at)，
 * 只有 idx_user_time(user_id, created_at)——每日 15 次上限就是靠这个索引数出来的。
 */
@Data
@TableName("spin_log")
public class SpinLog {

	@TableId(type = IdType.AUTO)
	private Long id;

	@TableField("user_id")
	private Long userId;

	@TableField("canteen_id")
	private Long canteenId;

	@TableField("stall_id")
	private Long stallId;

	@TableField("dish_id")
	private Long dishId;

	@TableField("created_at")
	private LocalDateTime createdAt;
}

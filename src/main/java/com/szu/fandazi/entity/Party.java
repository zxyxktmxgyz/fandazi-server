package com.szu.fandazi.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

import java.time.LocalDateTime;

/**
 * 饭局表 v2.1.1。
 * member_ids 在库里是 JSON 数值数组（如 [5]），这里用 String 接收 JSON 文本，
 * 由业务层负责拼装与校验；不用 List 是为了让自定义 @Select 也能正常映射。
 */
@Data
@TableName("party")
public class Party {

	@TableId(type = IdType.AUTO)
	private Long id;

	@TableField("owner_id")
	private Long ownerId;

	@TableField("meal_time")
	private LocalDateTime mealTime;

	@TableField("canteen_id")
	private Long canteenId;

	/** 选填，未填为 NULL */
	@TableField("window_name")
	private String windowName;

	@TableField("max_count")
	private Integer maxCount;

	/** 必须等于 member_ids 数组长度 */
	@TableField("current_count")
	private Integer currentCount;

	/** JSON 数值数组文本，如 "[5]"；当前成员权威 */
	@TableField("member_ids")
	private String memberIds;

	/** 1 AA 2 各付各的 3 发起人先付 */
	@TableField("pay_type")
	private Integer payType;

	private String remark;

	/** 1 报名中 2 已满员 3 已取消 4 已结束 */
	private Integer status;

	@TableField("cancelled_at")
	private LocalDateTime cancelledAt;

	@TableField("created_at")
	private LocalDateTime createdAt;

	@TableField("updated_at")
	private LocalDateTime updatedAt;
}

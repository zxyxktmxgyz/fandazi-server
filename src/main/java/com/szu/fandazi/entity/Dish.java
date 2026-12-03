package com.szu.fandazi.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 菜品。v2.1.1：dish(id, stall_id, name, is_signature)。转盘只推荐 is_signature=1。 */
@Data
@TableName("dish")
public class Dish {

	@TableId(type = IdType.AUTO)
	private Long id;

	@TableField("stall_id")
	private Long stallId;

	private String name;

	/** 1 招牌菜 0 普通 */
	@TableField("is_signature")
	private Integer isSignature;
}

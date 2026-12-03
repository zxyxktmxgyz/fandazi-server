package com.szu.fandazi.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableField;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

/** 窗口。v2.1.1：stall(id, canteen_id, name)，只有 idx_canteen。 */
@Data
@TableName("stall")
public class Stall {

	@TableId(type = IdType.AUTO)
	private Long id;

	@TableField("canteen_id")
	private Long canteenId;

	private String name;
}

package com.szu.fandazi.entity;

import com.baomidou.mybatisplus.annotation.IdType;
import com.baomidou.mybatisplus.annotation.TableId;
import com.baomidou.mybatisplus.annotation.TableName;
import lombok.Data;

@Data
@TableName("canteen")
public class Canteen {

	@TableId(type = IdType.AUTO)
	private Long id;

	private String name;

	private String location;

	/** 1 启用 0 停用 */
	private Integer enabled;
}

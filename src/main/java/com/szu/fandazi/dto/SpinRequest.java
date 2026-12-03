package com.szu.fandazi.dto;

import jakarta.validation.constraints.Size;
import lombok.Data;

import java.util.List;

/**
 * 转盘请求。
 *
 * 契约：excludeCanteenIds 是"不想去的食堂 ID"，字符串数组，最多 100 个；
 * 不传表示不排除；不存在或已停用的 ID 会被忽略（不报错）。
 */
@Data
public class SpinRequest {

	@Size(max = 100, message = "最多排除 100 个食堂")
	private List<String> excludeCanteenIds;
}

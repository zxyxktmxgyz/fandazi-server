package com.szu.fandazi.vo;

import lombok.Data;

/**
 * 转盘结果。六个字段全部必填（契约 SpinResult），ID 一律十进制字符串。
 */
@Data
public class SpinResult {

	private String canteenId;

	private String canteenName;

	private String stallId;

	private String stallName;

	private String dishId;

	private String dishName;
}

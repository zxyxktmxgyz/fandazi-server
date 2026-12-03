package com.szu.fandazi.service;

/**
 * 发起/取消饭局用到的业务码，取自《第 3 周后端对齐要求》2.2 节。
 * 公共 ErrorCode 由郭锦旋维护，本模块专用的码放在这里，不去改公共文件。
 */
public final class PartyCodes {

	public static final String VALIDATION_FAILED = "VALIDATION_FAILED";
	public static final String UNAUTHORIZED = "UNAUTHORIZED";
	public static final String PERMISSION_DENIED = "PERMISSION_DENIED";
	public static final String PROFILE_INCOMPLETE = "PROFILE_INCOMPLETE";
	public static final String PARTY_NOT_FOUND = "PARTY_NOT_FOUND";
	public static final String CANTEEN_NOT_FOUND = "CANTEEN_NOT_FOUND";
	public static final String PARTY_CANCELLED = "PARTY_CANCELLED";
	public static final String PARTY_FINISHED = "PARTY_FINISHED";

	private PartyCodes() {
	}
}

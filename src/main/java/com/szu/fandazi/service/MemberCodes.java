package com.szu.fandazi.service;

/**
 * 加入 / 退出饭局专用的业务码。
 *
 * 公共通用码（UNAUTHORIZED / PERMISSION_DENIED / VALIDATION_FAILED / INTERNAL_ERROR）由郭锦旋在
 * {@code common.ErrorCode} 维护；发起/取消模块的码在 {@link PartyCodes}。
 * 这里是成员关系这条线独有的几个，单独放一个类，不去改公共文件。
 *
 * 取值来源：《第 3 周后端对齐要求》2.2 节错误码全集。
 */
public final class MemberCodes {

	/** 409：已在 member_ids 中（含发起人自己） */
	public static final String ALREADY_JOINED = "ALREADY_JOINED";

	/** 409：人数已满 */
	public static final String PARTY_FULL = "PARTY_FULL";

	/** 403：退出时已不在局中（含重复退出） */
	public static final String NOT_PARTY_MEMBER = "NOT_PARTY_MEMBER";

	/** 403：发起人想退出，应走取消 */
	public static final String OWNER_CANNOT_QUIT = "OWNER_CANNOT_QUIT";

	private MemberCodes() {
	}
}

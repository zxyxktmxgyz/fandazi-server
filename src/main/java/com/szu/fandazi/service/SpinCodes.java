package com.szu.fandazi.service;

/**
 * 转盘专用的业务码。
 *
 * 公共码走 {@code common.ErrorCode}，其它模块的码各自在 PartyCodes / MemberCodes。
 * 取值来源：契约 /api/spin 的 409 与 429 示例。
 */
public final class SpinCodes {

	/** 409：排除后没有任何可推荐的食堂/窗口/招牌菜 */
	public static final String SPIN_NO_CANDIDATE = "SPIN_NO_CANDIDATE";

	/** 429：当日成功次数已达上限 */
	public static final String SPIN_LIMIT_REACHED = "SPIN_LIMIT_REACHED";

	private SpinCodes() {
	}
}

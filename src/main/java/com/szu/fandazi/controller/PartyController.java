package com.szu.fandazi.controller;

import com.szu.fandazi.common.BizException;
import com.szu.fandazi.common.Result;
import com.szu.fandazi.common.UserContext;
import com.szu.fandazi.dto.CreatePartyRequest;
import com.szu.fandazi.dto.PartyCreateOutcome;
import com.szu.fandazi.dto.PartyFieldError;
import com.szu.fandazi.service.PartyCodes;
import com.szu.fandazi.service.PartyService;
import com.szu.fandazi.vo.PartyCancelResult;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * 张润琪负责：发起饭局、取消饭局。
 * 退出饭局只保留周星宇的 DELETE /api/parties/{partyId}/members/me 这一套，本类不再提供。
 */
@RestController
@RequestMapping("/api/parties")
@RequiredArgsConstructor
public class PartyController {

	/** BIGINT 十进制字符串：首位非 0，最多 19 位 */
	private static final Pattern BIGINT_ID = Pattern.compile("^[1-9][0-9]{0,18}$");

	private final PartyService partyService;

	/**
	 * 发起饭局 POST /api/parties
	 * 成功 201；字段错误 400（一次返回全部 errors）；食堂无效 404；权限/资料 403；未登录 401。
	 */
	@PostMapping
	public ResponseEntity<Result<Object>> createParty(
			@RequestBody(required = false) CreatePartyRequest request) {
		Long userId = currentUserId();
		PartyCreateOutcome outcome = partyService.createParty(userId, request);

		if (outcome.hasErrors()) {
			Result<Object> body = Result.fail(PartyCodes.VALIDATION_FAILED, "请检查填写内容",
					Map.of("errors", outcome.errors()));
			return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
		}

		Result<Object> body = Result.ok(outcome.data());
		body.setMessage("发布成功");
		return ResponseEntity.status(HttpStatus.CREATED).body(body);
	}

	/**
	 * 取消饭局 POST /api/parties/{partyId}/cancel
	 * 只有发起人可取消；只改 status=3 与 cancelled_at，成员与历史保留。
	 */
	@PostMapping("/{partyId}/cancel")
	public Result<PartyCancelResult> cancelParty(@PathVariable String partyId) {
		Long userId = currentUserId();
		PartyCancelResult result = partyService.cancelParty(userId, parsePartyId(partyId));
		Result<PartyCancelResult> body = Result.ok(result);
		body.setMessage("饭局已取消，成员历史已保留");
		return body;
	}

	/**
	 * 请求体不是合法 JSON（语法坏、顶层不是对象）时，公共处理器会退化成
	 * data.errors={"request":"..."}，不符合契约的 errors 数组结构。
	 * 这里在控制器内部兜住，统一成 data.errors=[{field,reason,message}]。
	 * 只作用于本控制器的两个路由，不影响其他模块。
	 */
	@ExceptionHandler(HttpMessageNotReadableException.class)
	public ResponseEntity<Result<Object>> handleUnreadableBody(HttpMessageNotReadableException ex) {
		Result<Object> body = Result.fail(PartyCodes.VALIDATION_FAILED, "请检查填写内容",
				Map.of("errors", List.of(new PartyFieldError("body", "INVALID_FORMAT", "请求体必须是合法的 JSON 对象"))));
		return ResponseEntity.status(HttpStatus.BAD_REQUEST).body(body);
	}

	private Long currentUserId() {
		Long userId = UserContext.get();
		if (userId == null) {
			throw BizException.unauthorized("未登录");
		}
		return userId;
	}

	/**
	 * path 上的 partyId 必须是 BIGINT 十进制串；格式非法或超范围一律按契约返回 404 PARTY_NOT_FOUND，
	 * 不能因为 Long.parseLong 溢出冒成 500。
	 */
	private Long parsePartyId(String partyId) {
		String value = partyId == null ? "" : partyId.trim();
		if (!BIGINT_ID.matcher(value).matches()) {
			throw new BizException(HttpStatus.NOT_FOUND, PartyCodes.PARTY_NOT_FOUND, "饭局ID格式非法或不存在");
		}
		try {
			return Long.valueOf(value);
		} catch (NumberFormatException overflow) {
			throw new BizException(HttpStatus.NOT_FOUND, PartyCodes.PARTY_NOT_FOUND, "饭局ID格式非法或不存在");
		}
	}
}

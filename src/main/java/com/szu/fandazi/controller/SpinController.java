package com.szu.fandazi.controller;

import com.szu.fandazi.common.BizException;
import com.szu.fandazi.common.ErrorCode;
import com.szu.fandazi.common.Result;
import com.szu.fandazi.common.UserContext;
import com.szu.fandazi.dto.SpinRequest;
import com.szu.fandazi.service.SpinService;
import com.szu.fandazi.vo.SpinResult;
import jakarta.validation.Valid;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * 随机转盘：POST /api/spin，成功 201。
 *
 * 仅需登录（LoginInterceptor 已覆盖 /api/**）；未认证用户也可以用，不校验认证与资料。
 */
@RestController
@RequestMapping("/api/spin")
public class SpinController {

	@Autowired
	private SpinService spinService;

	@PostMapping
	public ResponseEntity<Result<SpinResult>> spin(@Valid @RequestBody(required = false) SpinRequest request) {
		Long userId = UserContext.get();
		if (userId == null) {
			throw new BizException(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, "请先登录");
		}
		SpinResult result = spinService.spin(userId, request);
		return ResponseEntity.status(HttpStatus.CREATED).body(Result.ok("推荐成功", result));
	}
}

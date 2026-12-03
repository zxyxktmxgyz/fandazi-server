package com.szu.fandazi.query;

import com.szu.fandazi.common.Result;
import com.szu.fandazi.dto.QueryErrorData;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/**
 * 查询侧校验错误适配。
 * 郭锦旋的公共 GlobalExceptionHandler 目前把 ValidationErrorData.errors 定为 Map，
 * 而新契约要求 errors[]（field/reason/message）。这里只处理我自己抛的校验异常，
 * 不动任何公共文件；等公共基座补齐后可删除本类。
 */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice
public class QueryExceptionHandler {

	@ExceptionHandler(QueryValidationException.class)
	public ResponseEntity<Result<QueryErrorData>> handle(QueryValidationException e) {
		return ResponseEntity.badRequest()
				.body(Result.fail("VALIDATION_FAILED", "请求参数校验失败", new QueryErrorData(e.getErrors())));
	}
}

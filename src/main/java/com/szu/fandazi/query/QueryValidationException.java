package com.szu.fandazi.query;

import com.szu.fandazi.dto.FieldErrorItem;

import java.util.List;

/** 查询参数校验失败：一次带出全部字段错误 */
public class QueryValidationException extends RuntimeException {

	private final List<FieldErrorItem> errors;

	public QueryValidationException(List<FieldErrorItem> errors) {
		super("请求参数校验失败");
		this.errors = errors;
	}

	public List<FieldErrorItem> getErrors() {
		return errors;
	}
}

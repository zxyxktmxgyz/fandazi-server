package com.szu.fandazi.dto;

import com.szu.fandazi.vo.PartyCreatedResult;

import java.util.List;

/**
 * 发起饭局的业务结果：要么带数据成功，要么带一组字段错误。
 * 用"返回值"而不是抛异常来表达 400，是为了让控制器直接拼 data.errors[]，
 * 同时不改动公共的 GlobalExceptionHandler。
 */
public record PartyCreateOutcome(PartyCreatedResult data, List<PartyFieldError> errors) {

	public static PartyCreateOutcome ok(PartyCreatedResult data) {
		return new PartyCreateOutcome(data, List.of());
	}

	public static PartyCreateOutcome invalid(List<PartyFieldError> errors) {
		return new PartyCreateOutcome(null, List.copyOf(errors));
	}

	public boolean hasErrors() {
		return errors != null && !errors.isEmpty();
	}
}

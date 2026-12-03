package com.szu.fandazi.dto;

/**
 * 单个字段的校验错误，对齐契约 FieldError：field / reason / message 三个都必填。
 */
public record PartyFieldError(String field, String reason, String message) {
}

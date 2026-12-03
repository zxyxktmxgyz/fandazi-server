package com.szu.fandazi.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

import java.util.List;

/** 校验失败时 data.errors[]，与郭锦旋公共基座修复后的结构保持一致 */
@Data
@AllArgsConstructor
public class QueryErrorData {

	private List<FieldErrorItem> errors;
}

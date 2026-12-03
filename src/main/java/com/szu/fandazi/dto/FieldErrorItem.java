package com.szu.fandazi.dto;

import lombok.AllArgsConstructor;
import lombok.Data;

/** ValidationErrorData.errors[] 的单条：field / reason / message */
@Data
@AllArgsConstructor
public class FieldErrorItem {

	private String field;
	private String reason;
	private String message;
}

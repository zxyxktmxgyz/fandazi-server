package com.szu.fandazi.query;

import java.time.LocalDateTime;

/** 时间段筛选的闭开区间 [start, end) */
public record TimeWindow(LocalDateTime start, LocalDateTime end) {
}

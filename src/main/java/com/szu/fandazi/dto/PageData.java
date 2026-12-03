package com.szu.fandazi.dto;

import lombok.Data;

import java.util.List;

/** 第 3 周契约统一分页外壳：{page,pageSize,total,hasMore,list} */
@Data
public class PageData<T> {

	private int page;
	private int pageSize;
	private long total;
	private boolean hasMore;
	private List<T> list;

	public static <T> PageData<T> of(int page, int pageSize, long total, List<T> list) {
		PageData<T> data = new PageData<>();
		data.setPage(page);
		data.setPageSize(pageSize);
		data.setTotal(total);
		data.setHasMore((long) page * pageSize < total);
		data.setList(list);
		return data;
	}
}

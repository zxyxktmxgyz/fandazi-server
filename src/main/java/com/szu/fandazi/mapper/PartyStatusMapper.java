package com.szu.fandazi.mapper;

import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Update;

/**
 * 状态补偿任务专用。
 *
 * 单独一个 mapper，不去改别人的 PartyMapper：
 * 这条 SQL 只有定时任务会用，放一起容易被人误以为业务路径也在改状态。
 */
@Mapper
public interface PartyStatusMapper {

	/**
	 * 把已到开饭时间、但状态还停在 1/2 的饭局置为 4。
	 *
	 * 带 LIMIT 是为了别一次锁太多行：数据量大时一条 UPDATE 扫全表会长时间占锁，
	 * 干掉正在进行的加入/退出。任务里循环执行直到影响行数小于 limit。
	 *
	 * 走 idx_status_time(status, meal_time)：两个 status 值 + meal_time 范围，都是索引内的连续区间。
	 */
	@Update("UPDATE party SET status = 4 "
			+ "WHERE status IN (1, 2) AND meal_time <= NOW() "
			+ "LIMIT #{limit}")
	int finishExpired(@Param("limit") int limit);
}

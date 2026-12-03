package com.szu.fandazi.mapper;

import com.szu.fandazi.entity.Canteen;
import com.szu.fandazi.entity.Dish;
import com.szu.fandazi.entity.Stall;
import org.apache.ibatis.annotations.Insert;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 转盘用的查询。
 *
 * 为什么不复用 CanteenMapper：转盘要的是"有招牌菜的"食堂，条件是跨 stall/dish 的；
 * 和食堂字典接口（只查 enabled=1）不是一回事，混在一起以后改一处会伤另一处。
 */
@Mapper
public interface SpinMapper {

	/** 启用中的食堂，转盘的第一层候选 */
	@Select("SELECT id, name, enabled FROM canteen WHERE enabled = 1 ORDER BY id")
	List<Canteen> selectEnabledCanteens();

	/** 某个食堂下"至少有一个招牌菜"的窗口，走 dish.idx_stall */
	@Select("SELECT DISTINCT s.id, s.canteen_id, s.name FROM stall s "
			+ "JOIN dish d ON d.stall_id = s.id "
			+ "WHERE s.canteen_id = #{canteenId} AND d.is_signature = 1 "
			+ "ORDER BY s.id")
	List<Stall> selectStallsWithSignatureDish(@Param("canteenId") Long canteenId);

	/** 某个窗口的招牌菜 */
	@Select("SELECT id, stall_id, name, is_signature FROM dish "
			+ "WHERE stall_id = #{stallId} AND is_signature = 1 ORDER BY id")
	List<Dish> selectSignatureDishes(@Param("stallId") Long stallId);

	/**
	 * 锁用户行。
	 *
	 * 为什么必须锁：每日 15 次是"先数已用次数 → 再决定是否继续 → 最后写一条记录"。
	 * 不锁的话同一用户并发打 20 次会全部读到"还没到 15 次"，然后全部写成功。
	 * 锁的粒度是用户自己那一行，不影响别人。
	 */
	@Select("SELECT id FROM `user` WHERE id = #{userId} FOR UPDATE")
	Long lockUser(@Param("userId") Long userId);

	/** 指定时间段内该用户的成功次数（上海自然日，左闭右开） */
	@Select("SELECT COUNT(*) FROM spin_log "
			+ "WHERE user_id = #{userId} AND created_at >= #{dayStart} AND created_at < #{dayEnd}")
	int countSpin(@Param("userId") Long userId,
	              @Param("dayStart") LocalDateTime dayStart,
	              @Param("dayEnd") LocalDateTime dayEnd);

	@Insert("INSERT INTO spin_log (user_id, canteen_id, stall_id, dish_id, created_at) "
			+ "VALUES (#{userId}, #{canteenId}, #{stallId}, #{dishId}, #{createdAt})")
	int insertSpinLog(@Param("userId") Long userId,
	                  @Param("canteenId") Long canteenId,
	                  @Param("stallId") Long stallId,
	                  @Param("dishId") Long dishId,
	                  @Param("createdAt") LocalDateTime createdAt);
}

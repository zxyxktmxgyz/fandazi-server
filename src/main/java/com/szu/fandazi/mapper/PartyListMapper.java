package com.szu.fandazi.mapper;

import com.szu.fandazi.entity.Party;
import org.apache.ibatis.annotations.Mapper;
import org.apache.ibatis.annotations.Param;
import org.apache.ibatis.annotations.Select;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 公共列表（GET /api/parties）专用查询：把过滤、排序、分页、计数全部下推到数据库。
 *
 * 为什么要单独一个 mapper：
 * 原实现是 selectList 把符合条件的行全捞回 JVM，再在内存里 filter/sorted/subList，
 * EXPLAIN 显示 type=ALL、possible_keys=NULL（status 没进 WHERE，meal_time 单独没有索引）。
 * party 表一年累积到七十万行，那样写每次请求都是全表扫 + 全量传输。
 *
 * 这里把列表拆成两组，各自走自己的索引和排序方向：
 *   组 1 活跃：status = 1（或 1/2）AND meal_time > now  —— 走 idx_status_time，天然有序
 *   组 2 终态：meal_time >= since AND (status=3 OR status=4 OR 到点未落库的 1/2)
 *            —— since 是时间窗，把「全部历史」收窄成「最近 N 天」
 *
 * 时间窗是产品规则（默认 7 天，配置项 fandazi.party.list.terminal-window-days），
 * 只作用于公共列表；「我发起的/我加入的」仍按 user_id 查，各自保留全部历史。
 */
@Mapper
public interface PartyListMapper {

	// ==================== 组 1：活跃 ====================

	@Select("<script>"
			+ "SELECT COUNT(*) FROM party "
			+ "WHERE meal_time &gt; #{now} "
			+ "<choose><when test='onlyRecruiting'> AND status = 1 </when>"
			+ "<otherwise> AND status IN (1, 2) </otherwise></choose>"
			+ "<if test='canteenId != null'> AND canteen_id = #{canteenId} </if>"
			+ "<if test='mealFrom != null'> AND meal_time &gt;= #{mealFrom} </if>"
			+ "<if test='mealTo != null'> AND meal_time &lt; #{mealTo} </if>"
			+ "</script>")
	int countActive(@Param("now") LocalDateTime now,
	                @Param("onlyRecruiting") boolean onlyRecruiting,
	                @Param("canteenId") Long canteenId,
	                @Param("mealFrom") LocalDateTime mealFrom,
	                @Param("mealTo") LocalDateTime mealTo);

	/**
	 * ORDER BY status, meal_time, id 正好是 idx_status_time(status, meal_time) 的顺序：
	 * status 是等值条件时索引内连续，不需要 filesort。
	 */
	@Select("<script>"
			+ "SELECT id, owner_id, meal_time, canteen_id, window_name, max_count, current_count, status "
			+ "FROM party "
			+ "WHERE meal_time &gt; #{now} "
			+ "<choose><when test='onlyRecruiting'> AND status = 1 </when>"
			+ "<otherwise> AND status IN (1, 2) </otherwise></choose>"
			+ "<if test='canteenId != null'> AND canteen_id = #{canteenId} </if>"
			+ "<if test='mealFrom != null'> AND meal_time &gt;= #{mealFrom} </if>"
			+ "<if test='mealTo != null'> AND meal_time &lt; #{mealTo} </if>"
			+ "ORDER BY status, meal_time, id "
			+ "LIMIT #{limit} OFFSET #{offset}"
			+ "</script>")
	List<Party> pageActive(@Param("now") LocalDateTime now,
	                       @Param("onlyRecruiting") boolean onlyRecruiting,
	                       @Param("canteenId") Long canteenId,
	                       @Param("mealFrom") LocalDateTime mealFrom,
	                       @Param("mealTo") LocalDateTime mealTo,
	                       @Param("limit") int limit,
	                       @Param("offset") int offset);

	/** 兜底路径（带口味筛选）用：不加 LIMIT，但已被 meal_time > now 限定 */
	@Select("<script>"
			+ "SELECT id, owner_id, meal_time, canteen_id, window_name, max_count, current_count, status "
			+ "FROM party "
			+ "WHERE meal_time &gt; #{now} "
			+ "<choose><when test='onlyRecruiting'> AND status = 1 </when>"
			+ "<otherwise> AND status IN (1, 2) </otherwise></choose>"
			+ "<if test='canteenId != null'> AND canteen_id = #{canteenId} </if>"
			+ "<if test='mealFrom != null'> AND meal_time &gt;= #{mealFrom} </if>"
			+ "<if test='mealTo != null'> AND meal_time &lt; #{mealTo} </if>"
			+ "</script>")
	List<Party> selectAllActive(@Param("now") LocalDateTime now,
	                            @Param("onlyRecruiting") boolean onlyRecruiting,
	                            @Param("canteenId") Long canteenId,
	                            @Param("mealFrom") LocalDateTime mealFrom,
	                            @Param("mealTo") LocalDateTime mealTo);

	// ==================== 组 2：终态 ====================

	@Select("<script>"
			+ "SELECT COUNT(*) FROM party "
			+ "WHERE meal_time &gt;= #{since} "
			+ "  AND (status = 3 OR status = 4 OR (status IN (1, 2) AND meal_time &lt;= #{now})) "
			+ "<if test='canteenId != null'> AND canteen_id = #{canteenId} </if>"
			+ "<if test='mealFrom != null'> AND meal_time &gt;= #{mealFrom} </if>"
			+ "<if test='mealTo != null'> AND meal_time &lt; #{mealTo} </if>"
			+ "</script>")
	int countTerminal(@Param("now") LocalDateTime now,
	                  @Param("since") LocalDateTime since,
	                  @Param("canteenId") Long canteenId,
	                  @Param("mealFrom") LocalDateTime mealFrom,
	                  @Param("mealTo") LocalDateTime mealTo);

	/** 终态段按 meal_time 降序、id 降序 —— 契约要求「最后已取消/已结束」 */
	@Select("<script>"
			+ "SELECT id, owner_id, meal_time, canteen_id, window_name, max_count, current_count, status "
			+ "FROM party "
			+ "WHERE meal_time &gt;= #{since} "
			+ "  AND (status = 3 OR status = 4 OR (status IN (1, 2) AND meal_time &lt;= #{now})) "
			+ "<if test='canteenId != null'> AND canteen_id = #{canteenId} </if>"
			+ "<if test='mealFrom != null'> AND meal_time &gt;= #{mealFrom} </if>"
			+ "<if test='mealTo != null'> AND meal_time &lt; #{mealTo} </if>"
			+ "ORDER BY meal_time DESC, id DESC "
			+ "LIMIT #{limit} OFFSET #{offset}"
			+ "</script>")
	List<Party> pageTerminal(@Param("now") LocalDateTime now,
	                         @Param("since") LocalDateTime since,
	                         @Param("canteenId") Long canteenId,
	                         @Param("mealFrom") LocalDateTime mealFrom,
	                         @Param("mealTo") LocalDateTime mealTo,
	                         @Param("limit") int limit,
	                         @Param("offset") int offset);

	/** 兜底路径用：不加 LIMIT，但已被时间窗限定 */
	@Select("<script>"
			+ "SELECT id, owner_id, meal_time, canteen_id, window_name, max_count, current_count, status "
			+ "FROM party "
			+ "WHERE meal_time &gt;= #{since} "
			+ "  AND (status = 3 OR status = 4 OR (status IN (1, 2) AND meal_time &lt;= #{now})) "
			+ "<if test='canteenId != null'> AND canteen_id = #{canteenId} </if>"
			+ "<if test='mealFrom != null'> AND meal_time &gt;= #{mealFrom} </if>"
			+ "<if test='mealTo != null'> AND meal_time &lt; #{mealTo} </if>"
			+ "</script>")
	List<Party> selectAllTerminal(@Param("now") LocalDateTime now,
	                              @Param("since") LocalDateTime since,
	                              @Param("canteenId") Long canteenId,
	                              @Param("mealFrom") LocalDateTime mealFrom,
	                              @Param("mealTo") LocalDateTime mealTo);
}

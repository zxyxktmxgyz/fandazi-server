package com.szu.fandazi.service;

import com.szu.fandazi.common.BizException;
import com.szu.fandazi.common.ErrorCode;
import com.szu.fandazi.dto.SpinRequest;
import com.szu.fandazi.entity.Canteen;
import com.szu.fandazi.entity.Dish;
import com.szu.fandazi.entity.Stall;
import com.szu.fandazi.mapper.SpinMapper;
import com.szu.fandazi.vo.SpinResult;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadLocalRandom;

/**
 * 随机转盘实现。
 *
 * 每日 15 次的并发安全：先 FOR UPDATE 锁 user 行，再数次数，
 * 这样同一用户的并发请求会被串行化，不会出现"都以为还没到上限"然后全部写成功。
 * 锁的是自己那一行，不会影响其他用户。
 */
@Slf4j
@Service
public class SpinServiceImpl implements SpinService {

	/** 契约 2.2 / 执行清单 S03：上海自然日每用户最多成功 15 次 */
	private static final int DAILY_SUCCESS_LIMIT = 15;

	private static final ZoneId ZONE_SHANGHAI = ZoneId.of("Asia/Shanghai");

	@Autowired
	private SpinMapper spinMapper;

	@Override
	@Transactional(rollbackFor = Exception.class)
	public SpinResult spin(Long userId, SpinRequest request) {
		if (userId == null) {
			throw new BizException(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, "请先登录");
		}

		// 排除列表：非法格式直接忽略（契约要求"不存在或已停用的 ID 忽略"）
		Set<Long> excluded = parseExcluded(request == null ? null : request.getExcludeCanteenIds());

		// 锁用户行 → 数今日次数 → 判上限
		Long locked = spinMapper.lockUser(userId);
		if (locked == null) {
			throw new BizException(HttpStatus.FORBIDDEN, ErrorCode.PERMISSION_DENIED, "用户不存在，请重新登录");
		}
		LocalDateTime dayStart = LocalDate.now(ZONE_SHANGHAI).atStartOfDay();
		LocalDateTime dayEnd = dayStart.plusDays(1);
		int used = spinMapper.countSpin(userId, dayStart, dayEnd);
		if (used >= DAILY_SUCCESS_LIMIT) {
			throw new BizException(HttpStatus.TOO_MANY_REQUESTS, SpinCodes.SPIN_LIMIT_REACHED,
					"今日转盘次数已用完（每天最多 " + DAILY_SUCCESS_LIMIT + " 次）");
		}

		// 第一层：启用中的食堂，去掉被排除的
		List<Canteen> canteens = new ArrayList<>();
		for (Canteen canteen : spinMapper.selectEnabledCanteens()) {
			if (!excluded.contains(canteen.getId())) {
				canteens.add(canteen);
			}
		}
		if (canteens.isEmpty()) {
			throw new BizException(HttpStatus.CONFLICT, SpinCodes.SPIN_NO_CANDIDATE, "没有可推荐的食堂");
		}

		// 逐级均匀：只在"至少有一个招牌菜窗口"的食堂里均匀抽。
		// 先抽食堂、再抽窗口、再抽菜，每一层都是等概率 —— 这就是契约说的"逐级均匀"。
		ThreadLocalRandom random = ThreadLocalRandom.current();
		List<Canteen> eligibleCanteens = new ArrayList<>();
		for (Canteen canteen : canteens) {
			if (!spinMapper.selectStallsWithSignatureDish(canteen.getId()).isEmpty()) {
				eligibleCanteens.add(canteen);
			}
		}
		if (eligibleCanteens.isEmpty()) {
			throw new BizException(HttpStatus.CONFLICT, SpinCodes.SPIN_NO_CANDIDATE, "排除后没有可推荐的地点");
		}

		Canteen canteen = eligibleCanteens.get(random.nextInt(eligibleCanteens.size()));
		List<Stall> stalls = spinMapper.selectStallsWithSignatureDish(canteen.getId());
		Stall stall = stalls.get(random.nextInt(stalls.size()));
		List<Dish> dishes = spinMapper.selectSignatureDishes(stall.getId());
		if (dishes.isEmpty()) {
			// 上面已经用同样条件筛过窗口，走到这里说明数据在两次查询之间变了
			throw new BizException(HttpStatus.CONFLICT, SpinCodes.SPIN_NO_CANDIDATE, "没有可推荐的菜品");
		}
		Dish dish = dishes.get(random.nextInt(dishes.size()));

		LocalDateTime now = LocalDateTime.now(ZONE_SHANGHAI).truncatedTo(java.time.temporal.ChronoUnit.SECONDS);
		spinMapper.insertSpinLog(userId, canteen.getId(), stall.getId(), dish.getId(), now);

		log.info("转盘成功 userId={} canteen={} stall={} dish={} 今日第 {} 次",
				userId, canteen.getId(), stall.getId(), dish.getId(), used + 1);

		SpinResult result = new SpinResult();
		result.setCanteenId(String.valueOf(canteen.getId()));
		result.setCanteenName(canteen.getName());
		result.setStallId(String.valueOf(stall.getId()));
		result.setStallName(stall.getName());
		result.setDishId(String.valueOf(dish.getId()));
		result.setDishName(dish.getName());
		return result;
	}

	/** 把字符串 ID 转数字；不合法的一律忽略，不报错（契约要求忽略） */
	private Set<Long> parseExcluded(List<String> raw) {
		Set<Long> ids = new HashSet<>();
		if (raw == null) {
			return ids;
		}
		for (String text : raw) {
			if (text == null || text.isBlank()) {
				continue;
			}
			try {
				long value = Long.parseLong(text.trim());
				if (value > 0) {
					ids.add(value);
				}
			} catch (NumberFormatException ignored) {
				log.warn("转盘排除列表里有非数字 ID，已忽略: {}", text);
			}
		}
		return ids;
	}
}

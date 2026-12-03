package com.szu.fandazi.service;

import com.szu.fandazi.common.BizException;
import com.fasterxml.jackson.databind.JsonNode;
import com.szu.fandazi.dto.CreatePartyRequest;
import com.szu.fandazi.dto.PartyCreateOutcome;
import com.szu.fandazi.dto.PartyFieldError;
import com.szu.fandazi.entity.Canteen;
import com.szu.fandazi.entity.Party;
import com.szu.fandazi.entity.User;
import com.szu.fandazi.entity.UserPartyRecord;
import com.szu.fandazi.entity.UserProfile;
import com.szu.fandazi.mapper.CanteenMapper;
import com.szu.fandazi.mapper.PartyMapper;
import com.szu.fandazi.mapper.UserPartyRecordMapper;
import com.szu.fandazi.mapper.UserProfileMapper;
import com.szu.fandazi.vo.PartyCancelResult;
import com.szu.fandazi.vo.PartyCreatedResult;
import com.szu.fandazi.vo.PartyMemberView;
import com.szu.fandazi.vo.PartyOwnerView;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
public class PartyServiceImpl implements PartyService {

	private static final int STATUS_RECRUITING = 1;
	private static final int STATUS_FULL = 2;
	private static final int STATUS_CANCELLED = 3;
	private static final int STATUS_FINISHED = 4;

	private static final int MIN_CAPACITY = 2;
	private static final int MAX_CAPACITY = 6;
	private static final int MAX_STALL_NAME_LENGTH = 32;
	private static final int MAX_REMARK_LENGTH = 255;

	private static final ZoneId ZONE_SHANGHAI = ZoneId.of("Asia/Shanghai");
	private static final ZoneOffset OFFSET_SHANGHAI = ZoneOffset.ofHours(8);

	/** BIGINT 十进制字符串：首位非 0，最多 19 位 */
	private static final Pattern BIGINT_ID = Pattern.compile("^[1-9][0-9]{0,18}$");

	private final PartyMapper partyMapper;
	private final UserPartyRecordMapper userPartyRecordMapper;
	private final CanteenMapper canteenMapper;
	private final UserProfileMapper userProfileMapper;
	private final PermissionService permissionService;

	// ==================== 发起饭局 ====================

	@Override
	@Transactional(rollbackFor = Exception.class)
	public PartyCreateOutcome createParty(Long userId, CreatePartyRequest request) {
		// 1. 账户与认证：账户封禁/受限、未认证 → 403 PERMISSION_DENIED
		User owner = permissionService.requireEligible(userId);

		// 2. 资料完整：昵称/学院/年级任一为空 → 403 PROFILE_INCOMPLETE
		if (isBlank(owner.getNickname()) || isBlank(owner.getCollege()) || isBlank(owner.getGrade())) {
			throw new BizException(HttpStatus.FORBIDDEN, PartyCodes.PROFILE_INCOMPLETE,
					"请先完善昵称、学院、年级再发起饭局");
		}

		// 3. 字段校验：一次性收集全部错误，不遇错即返
		List<PartyFieldError> errors = new ArrayList<>();
		LocalDateTime mealTime = null;
		JsonNode mealTimeNode = request == null ? null : request.getMealTime();
		if (isAbsent(mealTimeNode)) {
			errors.add(new PartyFieldError("mealTime", "REQUIRED", "mealTime 不能为空"));
		} else if (!mealTimeNode.isTextual()) {
			errors.add(new PartyFieldError("mealTime", "INVALID_FORMAT",
					"mealTime 必须是 ISO 8601 字符串，不接受 JSON 数字"));
		} else if (mealTimeNode.asText().isBlank()) {
			errors.add(new PartyFieldError("mealTime", "REQUIRED", "mealTime 不能为空"));
		} else {
			mealTime = parseMealTime(mealTimeNode.asText());
			if (mealTime == null) {
				errors.add(new PartyFieldError("mealTime", "INVALID_FORMAT",
						"mealTime 需为 ISO 8601 时间，例如 2026-12-03T12:00:00+08:00"));
			} else if (!mealTime.isAfter(LocalDateTime.now(ZONE_SHANGHAI))) {
				errors.add(new PartyFieldError("mealTime", "NOT_FUTURE", "开餐时间必须晚于当前时间"));
			}
		}

		Long canteenId = null;
		boolean canteenOverflow = false;
		JsonNode canteenIdNode = request == null ? null : request.getCanteenId();
		if (isAbsent(canteenIdNode)) {
			errors.add(new PartyFieldError("canteenId", "REQUIRED", "canteenId 不能为空"));
		} else if (!canteenIdNode.isTextual()) {
			// 契约 BigIntId：不接受 JSON 数字，必须是十进制字符串
			errors.add(new PartyFieldError("canteenId", "INVALID_FORMAT",
					"canteenId 必须是十进制非零正整数字符串，不接受 JSON 数字"));
		} else if (!BIGINT_ID.matcher(canteenIdNode.asText().trim()).matches()) {
			errors.add(new PartyFieldError("canteenId", "INVALID_FORMAT",
					"canteenId 必须是十进制非零正整数串"));
		} else {
			try {
				canteenId = Long.valueOf(canteenIdNode.asText().trim());
			} catch (NumberFormatException overflow) {
				// 19 位但超过 BIGINT 上限：格式合法、库内必然不存在，按 CANTEEN_NOT_FOUND 处理
				canteenOverflow = true;
			}
		}

		Integer capacity = null;
		JsonNode capacityNode = request == null ? null : request.getCapacity();
		if (isAbsent(capacityNode)) {
			errors.add(new PartyFieldError("capacity", "REQUIRED", "capacity 不能为空"));
		} else if (!capacityNode.isIntegralNumber() || !capacityNode.canConvertToInt()) {
			// 契约 type=integer："4"、"abc"、1.5 都算类型错，不能靠 Jackson 宽转
			errors.add(new PartyFieldError("capacity", "INVALID_FORMAT", "capacity 必须是 2~6 的整数"));
		} else {
			capacity = capacityNode.asInt();
			if (capacity < MIN_CAPACITY || capacity > MAX_CAPACITY) {
				errors.add(new PartyFieldError("capacity", "OUT_OF_RANGE", "人数上限（含发起人）必须是 2~6"));
			}
		}

		Integer payType = null;
		JsonNode paymentNode = request == null ? null : request.getPaymentMethod();
		if (isAbsent(paymentNode)) {
			errors.add(new PartyFieldError("paymentMethod", "REQUIRED", "paymentMethod 不能为空"));
		} else if (!paymentNode.isTextual()) {
			errors.add(new PartyFieldError("paymentMethod", "INVALID_ENUM",
					"付款方式只允许 AA / SEPARATE / OWNER_PAY"));
		} else if (paymentNode.asText().isBlank()) {
			errors.add(new PartyFieldError("paymentMethod", "REQUIRED", "paymentMethod 不能为空"));
		} else {
			payType = toPayType(paymentNode.asText().trim());
			if (payType == null) {
				errors.add(new PartyFieldError("paymentMethod", "INVALID_ENUM",
						"付款方式只允许 AA / SEPARATE / OWNER_PAY"));
			}
		}

		String stallName = null;
		JsonNode stallNode = request == null ? null : request.getStallName();
		if (!isAbsent(stallNode)) {
			if (!stallNode.isTextual()) {
				errors.add(new PartyFieldError("stallName", "INVALID_FORMAT", "stallName 必须是字符串"));
			} else if (!stallNode.asText().isBlank()) {
				stallName = stallNode.asText().trim();
				if (codePointLength(stallName) > MAX_STALL_NAME_LENGTH) {
					errors.add(new PartyFieldError("stallName", "TOO_LONG", "窗口名最多 32 个字"));
				}
			}
		}

		String remark = "";
		JsonNode remarkNode = request == null ? null : request.getRemark();
		if (!isAbsent(remarkNode)) {
			if (!remarkNode.isTextual()) {
				errors.add(new PartyFieldError("remark", "INVALID_FORMAT", "remark 必须是字符串"));
			} else {
				remark = remarkNode.asText();
				if (codePointLength(remark) > MAX_REMARK_LENGTH) {
					errors.add(new PartyFieldError("remark", "TOO_LONG", "备注最多 255 个字"));
				}
			}
		}

		if (!errors.isEmpty()) {
			return PartyCreateOutcome.invalid(errors);
		}
		if (canteenOverflow) {
			throw new BizException(HttpStatus.NOT_FOUND, PartyCodes.CANTEEN_NOT_FOUND, "食堂不存在或已停用");
		}

		// 4. 食堂必须存在且 enabled=1
		Canteen canteen = canteenMapper.selectById(canteenId);
		if (canteen == null || !Integer.valueOf(1).equals(canteen.getEnabled())) {
			throw new BizException(HttpStatus.NOT_FOUND, PartyCodes.CANTEEN_NOT_FOUND, "食堂不存在或已停用");
		}

		// 5. 同一事务写 party 与发起人的参加历史
		LocalDateTime now = LocalDateTime.now(ZONE_SHANGHAI);
		Party party = new Party();
		party.setOwnerId(userId);
		party.setMealTime(mealTime);
		party.setCanteenId(canteenId);
		party.setWindowName(stallName);
		party.setMaxCount(capacity);
		party.setCurrentCount(1);
		party.setMemberIds(toMemberIdsJson(List.of(userId)));
		party.setPayType(payType);
		party.setRemark(remark);
		party.setStatus(STATUS_RECRUITING);
		partyMapper.insert(party);

		UserPartyRecord record = new UserPartyRecord();
		record.setUserId(userId);
		record.setPartyId(party.getId());
		record.setJoinedAt(now);
		record.setLeftAt(null);
		userPartyRecordMapper.insert(record);

		log.info("发起饭局成功 userId={} partyId={} mealTime={} capacity={}",
				userId, party.getId(), mealTime, capacity);

		// 6. 组装返回：owner / members 的口味读 user_profile.taste_tags
		List<String> tasteTags = loadTasteTags(userId);

		PartyOwnerView ownerView = new PartyOwnerView();
		ownerView.setUserId(String.valueOf(userId));
		ownerView.setNickname(owner.getNickname());
		ownerView.setTasteTags(tasteTags);

		PartyMemberView memberView = new PartyMemberView();
		memberView.setUserId(String.valueOf(userId));
		memberView.setNickname(owner.getNickname());
		memberView.setRole("OWNER");
		memberView.setTasteTags(tasteTags);

		PartyCreatedResult view = new PartyCreatedResult();
		view.setPartyId(String.valueOf(party.getId()));
		view.setStatus(statusName(party.getStatus()));
		view.setMemberCount(1);
		view.setCapacity(capacity);
		view.setMealTime(formatIso(mealTime));
		view.setCanteenId(String.valueOf(canteenId));
		view.setCanteenName(canteen.getName());
		view.setStallName(stallName);
		view.setPaymentMethod(payTypeName(payType));
		view.setRemark(remark);
		view.setOwner(ownerView);
		view.setMembers(List.of(memberView));
		return PartyCreateOutcome.ok(view);
	}

	// ==================== 取消饭局 ====================

	@Override
	@Transactional(rollbackFor = Exception.class)
	public PartyCancelResult cancelParty(Long userId, Long partyId) {
		// 1. 账户与认证：未认证/账户异常 → 403 PERMISSION_DENIED
		permissionService.requireEligible(userId);

		// 2. 锁行读取，避免并发取消/加入
		Party party = partyMapper.selectByIdForUpdate(partyId);
		if (party == null) {
			throw new BizException(HttpStatus.NOT_FOUND, PartyCodes.PARTY_NOT_FOUND, "饭局不存在或ID非法");
		}

		// 3. 状态冲突
		if (Integer.valueOf(STATUS_CANCELLED).equals(party.getStatus())) {
			throw new BizException(HttpStatus.CONFLICT, PartyCodes.PARTY_CANCELLED, "饭局已取消，请勿重复操作");
		}
		if (Integer.valueOf(STATUS_FINISHED).equals(party.getStatus()) || isMealTimePassed(party)) {
			throw new BizException(HttpStatus.CONFLICT, PartyCodes.PARTY_FINISHED, "饭局已结束，无法取消");
		}

		// 4. 仅发起人可取消
		if (party.getOwnerId() == null || !party.getOwnerId().equals(userId)) {
			throw new BizException(HttpStatus.FORBIDDEN, PartyCodes.PERMISSION_DENIED,
					"只有认证通过且账户正常的发起人可取消");
		}

		// 5. 只写 status=3 与 cancelled_at，不碰 member_ids/current_count/参加历史
		LocalDateTime cancelledAt = LocalDateTime.now(ZONE_SHANGHAI);
		Party patch = new Party();
		patch.setId(partyId);
		patch.setStatus(STATUS_CANCELLED);
		patch.setCancelledAt(cancelledAt);
		partyMapper.updateById(patch);

		log.info("取消饭局成功 userId={} partyId={} memberCount={}", userId, partyId, party.getCurrentCount());

		PartyCancelResult result = new PartyCancelResult();
		result.setPartyId(String.valueOf(partyId));
		result.setStatus("CANCELLED");
		result.setMemberCount(party.getCurrentCount());
		return result;
	}

	// ==================== 内部工具 ====================

	/**
	 * 解析 mealTime：优先带偏移的 ISO 8601（换算到东八区），再兼容不带偏移的本地时间。
	 */
	private LocalDateTime parseMealTime(String text) {
		String value = text.trim();
		try {
			return OffsetDateTime.parse(value).atZoneSameInstant(ZONE_SHANGHAI).toLocalDateTime();
		} catch (DateTimeParseException ignored) {
			// 继续尝试无偏移格式
		}
		try {
			return LocalDateTime.parse(value);
		} catch (DateTimeParseException ignored) {
			// 继续尝试空格分隔格式
		}
		for (String pattern : new String[]{"yyyy-MM-dd HH:mm:ss", "yyyy-MM-dd HH:mm"}) {
			try {
				return LocalDateTime.parse(value, DateTimeFormatter.ofPattern(pattern));
			} catch (DateTimeParseException ignored) {
				// 换下一种
			}
		}
		return null;
	}

	/** 付款方式枚举转 party.pay_type */
	private Integer toPayType(String paymentMethod) {
		return switch (paymentMethod) {
			case "AA" -> 1;
			case "SEPARATE" -> 2;
			case "OWNER_PAY" -> 3;
			default -> null;
		};
	}

	private String payTypeName(Integer payType) {
		if (payType == null) {
			return null;
		}
		return switch (payType) {
			case 1 -> "AA";
			case 2 -> "SEPARATE";
			case 3 -> "OWNER_PAY";
			default -> null;
		};
	}

	private String statusName(Integer status) {
		if (status == null) {
			return "UNKNOWN";
		}
		return switch (status) {
			case STATUS_RECRUITING -> "RECRUITING";
			case STATUS_FULL -> "FULL";
			case STATUS_CANCELLED -> "CANCELLED";
			case STATUS_FINISHED -> "FINISHED";
			default -> "UNKNOWN";
		};
	}

	/** 输出 ISO 8601 + 08:00，例如 2026-12-03T12:00:00+08:00 */
	private String formatIso(LocalDateTime time) {
		return OffsetDateTime.of(time, OFFSET_SHANGHAI).format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
	}

	/**
	 * 成员数组写成 JSON 数值数组文本，如 "[5]"。
	 * MySQL 8 的 CHECK 会校验类型/去重/人数，MariaDB 上没人拦，所以这里只由可信的 userId 生成。
	 */
	private String toMemberIdsJson(List<Long> ids) {
		StringBuilder sb = new StringBuilder("[");
		for (int i = 0; i < ids.size(); i++) {
			if (i > 0) {
				sb.append(',');
			}
			sb.append(ids.get(i));
		}
		return sb.append(']').toString();
	}

	/** 口味读 user_profile.taste_tags（JSON 数组），没有画像或没有标签都返回空数组 */
	private List<String> loadTasteTags(Long userId) {
		UserProfile profile = userProfileMapper.selectById(userId);
		if (profile == null || profile.getTasteTags() == null) {
			return List.of();
		}
		return List.copyOf(profile.getTasteTags());
	}

	private boolean isMealTimePassed(Party party) {
		return party.getMealTime() != null && LocalDateTime.now(ZONE_SHANGHAI).isAfter(party.getMealTime());
	}

	private boolean isBlank(String text) {
		return text == null || text.isBlank();
	}

	/** JSON 里"没有这个键"或"显式传 null"都算未填 */
	private boolean isAbsent(JsonNode node) {
		return node == null || node.isNull();
	}

	private int codePointLength(String text) {
		return text.codePointCount(0, text.length());
	}
}

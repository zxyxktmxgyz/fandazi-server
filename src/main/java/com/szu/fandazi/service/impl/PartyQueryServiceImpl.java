package com.szu.fandazi.service.impl;

import com.baomidou.mybatisplus.core.conditions.query.LambdaQueryWrapper;
import com.szu.fandazi.common.BizException;
import com.szu.fandazi.dto.MyCreatedPartyVO;
import com.szu.fandazi.dto.MyJoinedPartyVO;
import com.szu.fandazi.dto.PartyDetailVO;
import com.szu.fandazi.dto.PartyMemberVO;
import com.szu.fandazi.dto.PartyOwnerVO;
import com.szu.fandazi.dto.PartyQuery;
import com.szu.fandazi.dto.PartySummaryVO;
import com.szu.fandazi.dto.PageData;
import com.szu.fandazi.entity.Canteen;
import com.szu.fandazi.entity.Party;
import com.szu.fandazi.entity.User;
import com.szu.fandazi.entity.UserPartyRecord;
import com.szu.fandazi.entity.UserProfile;
import com.szu.fandazi.mapper.CanteenMapper;
import com.szu.fandazi.mapper.PartyListMapper;
import com.szu.fandazi.mapper.PartyMapper;
import com.szu.fandazi.mapper.UserMapper;
import com.szu.fandazi.mapper.UserPartyRecordMapper;
import com.szu.fandazi.mapper.UserProfileMapper;
import com.szu.fandazi.query.PartyMemberIds;
import com.szu.fandazi.query.QueryValidator;
import com.szu.fandazi.query.ValidatedQuery;
import com.szu.fandazi.service.PartyQueryService;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.BeanUtils;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 第 3 周查询实现：只读必要列、先过滤排序再分页、当前成员一律看 member_ids */
@Service
@RequiredArgsConstructor
public class PartyQueryServiceImpl implements PartyQueryService {

	private static final ZoneId ZONE_SHANGHAI = ZoneId.of("Asia/Shanghai");
	private static final ZoneOffset OFFSET_SHANGHAI = ZoneOffset.ofHours(8);
	private static final DateTimeFormatter OUTPUT_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd'T'HH:mm:ssXXX");

	/** 公共列表：报名中 → 满员 → 终态；组内活跃按时间/id 升序，终态按时间/id 降序 */
	private static final Comparator<Party> PARTY_ORDER = (a, b) -> {
		int ga = group(a);
		int gb = group(b);
		if (ga != gb) {
			return Integer.compare(ga, gb);
		}
		int direction = isTerminal(a) ? -1 : 1;
		int byTime = compareTime(a.getMealTime(), b.getMealTime());
		if (byTime != 0) {
			return byTime * direction;
		}
		return Long.compare(a.getId() == null ? 0L : a.getId(), b.getId() == null ? 0L : b.getId()) * direction;
	};

	private final PartyMapper partyMapper;
	private final PartyListMapper partyListMapper;

	/**
	 * 公共列表里"终态局"最多回溯多少天。
	 *
	 * 这是产品规则，不是技术参数：校园约饭没人会翻上周的饭局。
	 * 定成配置项，便于和组长确认后调整，也便于将来数据量上来时改成更小的值。
	 * 只作用于公共列表；"我发起的/我加入的"各自保留全部历史。
	 */
	@Value("${fandazi.party.list.terminal-window-days:7}")
	private int terminalWindowDays = 7;
	private final UserPartyRecordMapper userPartyRecordMapper;
	private final UserMapper userMapper;
	private final UserProfileMapper userProfileMapper;
	private final CanteenMapper canteenMapper;

	@Override
	public PageData<PartySummaryVO> list(PartyQuery query) {
		ValidatedQuery v = QueryValidator.validate(query, 20);

		LocalDateTime now = LocalDateTime.now(ZONE_SHANGHAI).withNano(0);
		LocalDateTime since = now.minusDays(Math.max(1, terminalWindowDays));
		LocalDateTime[] range = timeRange(v.timeFilter());
		LocalDateTime mealFrom = range[0];
		LocalDateTime mealTo = range[1];
		Long canteenId = v.canteenId();

		// 口味筛选无法进索引（JSON 数组），只能退回"受限内存过滤"。
		// 与旧实现的关键区别：候选集已经被 status / meal_time / 时间窗限定，不再是全表。
		if (v.tasteTags() != null && !v.tasteTags().isEmpty()) {
			List<Party> candidates = new ArrayList<>(partyListMapper.selectAllActive(
					now, v.onlyRecruiting(), canteenId, mealFrom, mealTo));
			if (!v.onlyRecruiting()) {
				candidates.addAll(partyListMapper.selectAllTerminal(now, since, canteenId, mealFrom, mealTo));
			}
			Map<Long, UserProfile> profiles = loadProfiles(ownerIds(candidates));
			List<Party> filtered = candidates.stream()
					.filter(p -> matchesTags(profiles.get(p.getOwnerId()), v.tasteTags()))
					.sorted(PARTY_ORDER)
					.toList();
			return PageData.of(v.page(), v.pageSize(), filtered.size(), enrichSummaries(slice(filtered, v)));
		}

		// 常规路径：计数与分页全部在数据库执行，JVM 只拿到当前页
		int activeTotal = partyListMapper.countActive(now, v.onlyRecruiting(), canteenId, mealFrom, mealTo);
		int terminalTotal = v.onlyRecruiting() ? 0
				: partyListMapper.countTerminal(now, since, canteenId, mealFrom, mealTo);
		int total = activeTotal + terminalTotal;

		int pageSize = v.pageSize();
		int offset = (v.page() - 1) * pageSize;
		List<Party> page = new ArrayList<>(pageSize);
		if (offset < activeTotal) {
			// 本页落在活跃段内：先取活跃段，不够再从终态段头部补
			int take = Math.min(pageSize, activeTotal - offset);
			page.addAll(partyListMapper.pageActive(
					now, v.onlyRecruiting(), canteenId, mealFrom, mealTo, take, offset));
			int remain = pageSize - take;
			if (remain > 0 && terminalTotal > 0) {
				page.addAll(partyListMapper.pageTerminal(
						now, since, canteenId, mealFrom, mealTo, remain, 0));
			}
		} else if (offset < total) {
			// 本页完全落在终态段内：offset 要减掉活跃段的总数
			page.addAll(partyListMapper.pageTerminal(
					now, since, canteenId, mealFrom, mealTo, pageSize, offset - activeTotal));
		}
		return PageData.of(v.page(), v.pageSize(), total, enrichSummaries(page));
	}

	@Override
	public PartyDetailVO detail(String partyId) {
		if (!QueryValidator.isValidId(partyId)) {
			throw notFound();
		}
		Party party = partyMapper.selectById(Long.valueOf(partyId));
		if (party == null) {
			throw notFound();
		}

		PartyDetailVO vo = new PartyDetailVO();
		BeanUtils.copyProperties(enrichSummaries(List.of(party)).get(0), vo);
		vo.setCanteenId(String.valueOf(party.getCanteenId()));
		vo.setPaymentMethod(paymentMethod(party.getPayType()));
		vo.setRemark(party.getRemark() == null ? "" : party.getRemark());

		List<Long> memberIds = PartyMemberIds.parse(party.getMemberIds(), party.getId());
		Map<Long, User> users = loadUsers(memberIds);
		Map<Long, UserProfile> profiles = loadProfiles(memberIds);
		List<PartyMemberVO> members = new ArrayList<>();
		for (Long id : memberIds) {
			PartyMemberVO member = new PartyMemberVO();
			member.setUserId(String.valueOf(id));
			User user = users.get(id);
			member.setNickname(user == null ? "" : user.getNickname());
			member.setRole(Objects.equals(id, party.getOwnerId()) ? "OWNER" : "MEMBER");
			UserProfile profile = profiles.get(id);
			member.setTasteTags(tasteTags(profile));
			members.add(member);
		}
		vo.setMembers(members);
		return vo;
	}

	@Override
	public PageData<MyCreatedPartyVO> created(PartyQuery query, Long userId) {
		ValidatedQuery v = QueryValidator.validate(query, 10);
		LambdaQueryWrapper<Party> wrapper = new LambdaQueryWrapper<Party>()
				.eq(Party::getOwnerId, userId)
				.select(Party::getId, Party::getOwnerId, Party::getMealTime, Party::getCanteenId,
						Party::getWindowName, Party::getMaxCount, Party::getCurrentCount, Party::getStatus);
		List<Party> all = partyMapper.selectList(wrapper);
		List<Party> sorted = all.stream().sorted(PARTY_ORDER).toList();
		List<Party> slice = slice(sorted, v);

		User me = userMapper.selectById(userId);
		boolean eligible = me != null
				&& Integer.valueOf(2).equals(me.getVerifyStatus())
				&& Integer.valueOf(1).equals(me.getStatus());
		OwnerContext context = loadContext(slice);
		List<MyCreatedPartyVO> vos = new ArrayList<>();
		for (Party party : slice) {
			MyCreatedPartyVO vo = new MyCreatedPartyVO();
			BeanUtils.copyProperties(toSummary(party, context), vo);
			vo.setCanCancel(eligible && isActive(party));
			vos.add(vo);
		}
		return PageData.of(v.page(), v.pageSize(), sorted.size(), vos);
	}

	@Override
	public PageData<MyJoinedPartyVO> joined(PartyQuery query, Long userId) {
		ValidatedQuery v = QueryValidator.validate(query, 10);
		List<UserPartyRecord> records = userPartyRecordMapper.selectList(
				new LambdaQueryWrapper<UserPartyRecord>()
						.eq(UserPartyRecord::getUserId, userId)
						.select(UserPartyRecord::getPartyId, UserPartyRecord::getLeftAt));
		if (records.isEmpty()) {
			return PageData.of(v.page(), v.pageSize(), 0, List.of());
		}

		Map<Long, LocalDateTime> leftAtByParty = new HashMap<>();
		for (UserPartyRecord record : records) {
			if (record.getPartyId() != null) {
				leftAtByParty.putIfAbsent(record.getPartyId(), record.getLeftAt());
			}
		}
		List<Party> parties = partyMapper.selectBatchIds(leftAtByParty.keySet()).stream()
				.filter(Objects::nonNull)
				.filter(p -> !Objects.equals(p.getOwnerId(), userId))
				.toList();

		List<JoinedRow> rows = parties.stream()
				.map(p -> new JoinedRow(p, leftAtByParty.get(p.getId())))
				.filter(row -> v.includeHistory() || isCurrent(row, userId))
				.sorted(joinedOrder(userId))
				.toList();
		List<JoinedRow> slice = slice(rows, v);
		OwnerContext context = loadContext(slice.stream().map(JoinedRow::party).toList());

		List<MyJoinedPartyVO> vos = new ArrayList<>();
		for (JoinedRow row : slice) {
			MyJoinedPartyVO vo = new MyJoinedPartyVO();
			BeanUtils.copyProperties(toSummary(row.party(), context), vo);
			vo.setLeftAt(formatTime(row.leftAt()));
			vos.add(vo);
		}
		return PageData.of(v.page(), v.pageSize(), rows.size(), vos);
	}

	// ---------------- 内部工具 ----------------

	private record JoinedRow(Party party, LocalDateTime leftAt) {
	}

	private record OwnerContext(Map<Long, User> users, Map<Long, UserProfile> profiles, Map<Long, Canteen> canteens) {
	}

	private OwnerContext loadContext(List<Party> parties) {
		List<Long> owners = ownerIds(parties);
		List<Long> canteenIds = parties.stream().map(Party::getCanteenId)
				.filter(Objects::nonNull).distinct().toList();
		Map<Long, Canteen> canteens = new HashMap<>();
		for (Canteen canteen : canteenMapper.selectBatchIds(canteenIds)) {
			canteens.put(canteen.getId(), canteen);
		}
		return new OwnerContext(loadUsers(owners), loadProfiles(owners), canteens);
	}

	private List<PartySummaryVO> enrichSummaries(List<Party> parties) {
		if (parties.isEmpty()) {
			return List.of();
		}
		OwnerContext context = loadContext(parties);
		List<PartySummaryVO> result = new ArrayList<>();
		for (Party party : parties) {
			result.add(toSummary(party, context));
		}
		return result;
	}

	private PartySummaryVO toSummary(Party party, OwnerContext context) {
		PartySummaryVO vo = new PartySummaryVO();
		vo.setPartyId(String.valueOf(party.getId()));
		vo.setStatus(effectiveStatus(party));
		vo.setMealTime(formatTime(party.getMealTime()));
		Canteen canteen = context.canteens().get(party.getCanteenId());
		vo.setCanteenName(canteen == null ? "" : canteen.getName());
		vo.setStallName(party.getWindowName());
		vo.setMemberCount(party.getCurrentCount());
		vo.setCapacity(party.getMaxCount());
		vo.setOwner(toOwner(party.getOwnerId(), context));
		return vo;
	}

	private PartyOwnerVO toOwner(Long ownerId, OwnerContext context) {
		PartyOwnerVO owner = new PartyOwnerVO();
		owner.setUserId(String.valueOf(ownerId));
		User user = context.users().get(ownerId);
		owner.setNickname(user == null ? "" : user.getNickname());
		owner.setTasteTags(tasteTags(context.profiles().get(ownerId)));
		return owner;
	}

	private List<String> tasteTags(UserProfile profile) {
		return profile == null || profile.getTasteTags() == null ? List.of() : profile.getTasteTags();
	}

	private Map<Long, User> loadUsers(List<Long> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		return userMapper.selectBatchIds(ids).stream()
				.filter(Objects::nonNull)
				.collect(Collectors.toMap(User::getId, Function.identity(), (a, b) -> a));
	}

	private Map<Long, UserProfile> loadProfiles(List<Long> ids) {
		if (ids.isEmpty()) {
			return Map.of();
		}
		return userProfileMapper.selectBatchIds(ids).stream()
				.filter(Objects::nonNull)
				.collect(Collectors.toMap(UserProfile::getUserId, Function.identity(), (a, b) -> a));
	}

	private List<Long> ownerIds(List<Party> parties) {
		return parties.stream().map(Party::getOwnerId).filter(Objects::nonNull).distinct().toList();
	}

	private boolean matchesTags(UserProfile profile, List<String> wanted) {
		if (wanted.isEmpty()) {
			return true;
		}
		List<String> actual = tasteTags(profile);
		return wanted.stream().anyMatch(actual::contains);
	}

	/**
	 * 把 timeFilter 换算成 meal_time 的 [from, to) 边界，供 SQL 下推使用。
	 * 不限时间段时返回 {null, null}，SQL 里对应的 <if> 会自动跳过。
	 */
	private LocalDateTime[] timeRange(String timeFilter) {
		if (timeFilter == null) {
			return new LocalDateTime[]{null, null};
		}
		LocalDate today = LocalDate.now(ZONE_SHANGHAI);
		return switch (timeFilter) {
			case "TODAY_LUNCH" -> new LocalDateTime[]{today.atTime(11, 0), today.atTime(14, 0)};
			case "TODAY_DINNER" -> new LocalDateTime[]{today.atTime(17, 0), today.atTime(20, 0)};
			case "TOMORROW" -> new LocalDateTime[]{today.plusDays(1).atStartOfDay(), today.plusDays(2).atStartOfDay()};
			// 已在 QueryValidator 拦掉，不会走到这里
			default -> new LocalDateTime[]{null, null};
		};
	}

	/** status=1/2 但已过 mealTime 时即时派生 FINISHED；status=3 永远是 CANCELLED */
	private static String effectiveStatus(Party party) {
		Integer status = party.getStatus();
		if (status == null) {
			return "RECRUITING";
		}
		if (status == 3) {
			return "CANCELLED";
		}
		if (status == 4) {
			return "FINISHED";
		}
		if (party.getMealTime() != null && !party.getMealTime().isAfter(LocalDateTime.now(ZONE_SHANGHAI))) {
			return "FINISHED";
		}
		return status == 2 ? "FULL" : "RECRUITING";
	}

	private static boolean isTerminal(Party party) {
		String status = effectiveStatus(party);
		return "CANCELLED".equals(status) || "FINISHED".equals(status);
	}

	private static boolean isActive(Party party) {
		return "RECRUITING".equals(effectiveStatus(party)) || "FULL".equals(effectiveStatus(party));
	}

	private boolean isCurrent(JoinedRow row, Long userId) {
		return row.leftAt() == null
				&& isActive(row.party())
				&& PartyMemberIds.contains(row.party().getMemberIds(), userId);
	}

	private Comparator<JoinedRow> joinedOrder(Long userId) {
		return (a, b) -> {
			boolean currentA = isCurrent(a, userId);
			boolean currentB = isCurrent(b, userId);
			if (currentA != currentB) {
				return currentA ? -1 : 1;
			}
			int direction = currentA ? 1 : -1;
			int byTime = compareTime(a.party().getMealTime(), b.party().getMealTime());
			if (byTime != 0) {
				return byTime * direction;
			}
			return Long.compare(a.party().getId(), b.party().getId()) * direction;
		};
	}

	private static int group(Party party) {
		String status = effectiveStatus(party);
		return "RECRUITING".equals(status) ? 0 : "FULL".equals(status) ? 1 : 2;
	}

	private static int compareTime(LocalDateTime a, LocalDateTime b) {
		if (a == null && b == null) {
			return 0;
		}
		if (a == null) {
			return 1;
		}
		if (b == null) {
			return -1;
		}
		return a.compareTo(b);
	}

	private static String paymentMethod(Integer payType) {
		if (payType == null) {
			return "";
		}
		return switch (payType) {
			case 1 -> "AA";
			case 2 -> "SEPARATE";
			case 3 -> "OWNER_PAY";
			default -> "";
		};
	}

	private static String formatTime(LocalDateTime time) {
		return time == null ? null : OffsetDateTime.of(time, OFFSET_SHANGHAI).format(OUTPUT_TIME);
	}

	private static <T> List<T> slice(List<T> source, ValidatedQuery v) {
		long from = Math.min((long) (v.page() - 1) * v.pageSize(), source.size());
		long to = Math.min(from + v.pageSize(), source.size());
		return new ArrayList<>(source.subList((int) from, (int) to));
	}

	private static BizException notFound() {
		return new BizException(HttpStatus.NOT_FOUND, "PARTY_NOT_FOUND", "饭局不存在或 ID 非法");
	}
}

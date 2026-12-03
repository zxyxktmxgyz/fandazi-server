package com.szu.fandazi;

import com.szu.fandazi.util.JwtUtil;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeFormatter;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** 第 3 周查询侧验收：直接走 HTTP，校验契约字段、分页、排序、状态派生与成员口径 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class PartyQueryWeek3Test {

	private static final DateTimeFormatter SQL_TIME = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss");

	@Autowired
	private MockMvc mvc;

	@Autowired
	private JwtUtil jwtUtil;

	@Autowired
	private JdbcTemplate jdbc;

	private String token(long userId) {
		return "Bearer " + jwtUtil.createToken(userId);
	}

	@Test
	void listReturnsContractFieldsAndPagination() throws Exception {
		mvc.perform(get("/api/parties").header("Authorization", token(2))
						.param("page", "1").param("pageSize", "3"))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.code").value("OK"))
				.andExpect(jsonPath("$.data.page").value(1))
				.andExpect(jsonPath("$.data.pageSize").value(3))
				.andExpect(jsonPath("$.data.total").value(9))
				.andExpect(jsonPath("$.data.hasMore").value(true))
				.andExpect(jsonPath("$.data.list.length()").value(3))
				.andExpect(jsonPath("$.data.list[0].partyId").value("1"))
				.andExpect(jsonPath("$.data.list[0].status").value("RECRUITING"))
				.andExpect(jsonPath("$.data.list[0].mealTime").value("2030-01-02T12:00:00+08:00"))
				.andExpect(jsonPath("$.data.list[0].canteenName").value("荔山餐厅"))
				.andExpect(jsonPath("$.data.list[0].stallName").value("三楼粤菜"))
				.andExpect(jsonPath("$.data.list[0].memberCount").value(2))
				.andExpect(jsonPath("$.data.list[0].capacity").value(4))
				.andExpect(jsonPath("$.data.list[0].owner.userId").value("1"))
				.andExpect(jsonPath("$.data.list[0].owner.nickname").value("郭锦旋"))
				.andExpect(jsonPath("$.data.list[0].owner.tasteTags[0]").value("LIGHT"));
	}

	@Test
	void sortingPutsActiveFirstAndTerminalLast() throws Exception {
		// pageSize=1 跨页看顺序：报名中(时间升序) → 满员 → 终态(时间降序)
		String[] expected = {"1", "5", "6", "7", "9", "2", "8", "3", "4"};
		for (int i = 0; i < expected.length; i++) {
			mvc.perform(get("/api/parties").header("Authorization", token(2))
							.param("page", String.valueOf(i + 1)).param("pageSize", "1"))
					.andExpect(status().isOk())
					.andExpect(jsonPath("$.data.list[0].partyId").value(expected[i]));
		}
	}

	@Test
	void filtersCombineWithAndAndTasteTagsInternallyOr() throws Exception {
		mvc.perform(get("/api/parties").header("Authorization", token(2)).param("onlyRecruiting", "true"))
				.andExpect(jsonPath("$.data.total").value(5));

		mvc.perform(get("/api/parties").header("Authorization", token(2))
						.param("onlyRecruiting", "true").param("canteenId", "1"))
				.andExpect(jsonPath("$.data.total").value(3));

		mvc.perform(get("/api/parties").header("Authorization", token(2))
						.param("tasteTags", "VEGETARIAN").param("tasteTags", "HALAL"))
				.andExpect(jsonPath("$.data.total").value(1));

		String todayNoon = LocalDate.now(ZoneId.of("Asia/Shanghai")).atTime(12, 0).format(SQL_TIME);
		jdbc.update("INSERT INTO party (owner_id, meal_time, canteen_id, max_count, current_count, member_ids, pay_type, status) "
						+ "VALUES (1, ?, 1, 4, 1, '[1]', 1, 1)", todayNoon);
		mvc.perform(get("/api/parties").header("Authorization", token(2)).param("timeFilter", "TODAY_LUNCH"))
				.andExpect(jsonPath("$.data.total").value(1));
	}

	@Test
	void derivedFinishedAndDetailReadsMemberIds() throws Exception {
		mvc.perform(get("/api/parties/4").header("Authorization", token(2)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.status").value("FINISHED"));

		mvc.perform(get("/api/parties/1").header("Authorization", token(2)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.canteenId").value("1"))
				.andExpect(jsonPath("$.data.paymentMethod").value("AA"))
				.andExpect(jsonPath("$.data.remark").value(""))
				.andExpect(jsonPath("$.data.members.length()").value(2))
				.andExpect(jsonPath("$.data.members[0].userId").value("1"))
				.andExpect(jsonPath("$.data.members[0].role").value("OWNER"))
				.andExpect(jsonPath("$.data.members[1].userId").value("2"))
				.andExpect(jsonPath("$.data.members[1].role").value("MEMBER"));

		// 已取消的局仍保留成员快照
		mvc.perform(get("/api/parties/3").header("Authorization", token(2)))
				.andExpect(jsonPath("$.data.status").value("CANCELLED"))
				.andExpect(jsonPath("$.data.members.length()").value(2));
	}

	@Test
	void dirtyMemberIdsAreSkippedNot500() throws Exception {
		jdbc.update("UPDATE party SET member_ids = ? WHERE id = 1", "5");
		mvc.perform(get("/api/parties/1").header("Authorization", token(2)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.members.length()").value(0));
	}

	@Test
	void invalidPartyIdReturns404() throws Exception {
		mvc.perform(get("/api/parties/abc").header("Authorization", token(2)))
				.andExpect(status().isNotFound())
				.andExpect(jsonPath("$.code").value("PARTY_NOT_FOUND"));
	}

	@Test
	void createdIncludesHistoryAndCanCancel() throws Exception {
		mvc.perform(get("/api/me/parties/created").header("Authorization", token(2)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.total").value(2))
				.andExpect(jsonPath("$.data.list[0].partyId").value("5"))
				.andExpect(jsonPath("$.data.list[0].canCancel").value(true))
				.andExpect(jsonPath("$.data.list[1].partyId").value("8"))
				.andExpect(jsonPath("$.data.list[1].status").value("CANCELLED"))
				.andExpect(jsonPath("$.data.list[1].canCancel").value(false));
	}

	@Test
	void joinedDefaultsToHistoryAndExcludesOwnParties() throws Exception {
		mvc.perform(get("/api/me/parties/joined").header("Authorization", token(2)))
				.andExpect(status().isOk())
				.andExpect(jsonPath("$.data.total").value(4))
				.andExpect(jsonPath("$.data.list[?(@.partyId == '9')].leftAt").value("2029-01-09T10:00:00+08:00"))
				.andExpect(jsonPath("$.data.list[?(@.partyId == '8')]").doesNotExist());

		mvc.perform(get("/api/me/parties/joined").header("Authorization", token(2))
						.param("includeHistory", "false"))
				.andExpect(jsonPath("$.data.total").value(1))
				.andExpect(jsonPath("$.data.list[0].partyId").value("1"))
				.andExpect(jsonPath("$.data.list[0].leftAt").doesNotExist());
	}

	@Test
	void invalidPaginationReturns400AndOversizeIsClamped() throws Exception {
		mvc.perform(get("/api/parties").header("Authorization", token(2)).param("page", "0"))
				.andExpect(status().isBadRequest())
				.andExpect(jsonPath("$.code").value("VALIDATION_FAILED"))
				.andExpect(jsonPath("$.data.errors[0].field").value("page"));

		mvc.perform(get("/api/parties").header("Authorization", token(2)).param("page", "abc"))
				.andExpect(status().isBadRequest());

		mvc.perform(get("/api/parties").header("Authorization", token(2)).param("pageSize", "51"))
				.andExpect(jsonPath("$.data.pageSize").value(50));

		mvc.perform(get("/api/parties").header("Authorization", token(2)).param("page", "99"))
				.andExpect(jsonPath("$.data.list.length()").value(0))
				.andExpect(jsonPath("$.data.total").value(9));
	}

	@Test
	void unauthorizedReturns401() throws Exception {
		mvc.perform(get("/api/parties"))
				.andExpect(status().isUnauthorized())
				.andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
	}
}

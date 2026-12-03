package com.szu.fandazi.controller;

import com.szu.fandazi.common.Result;
import com.szu.fandazi.common.UserContext;
import com.szu.fandazi.dto.MyCreatedPartyVO;
import com.szu.fandazi.dto.MyJoinedPartyVO;
import com.szu.fandazi.dto.PartyDetailVO;
import com.szu.fandazi.dto.PartyQuery;
import com.szu.fandazi.dto.PartySummaryVO;
import com.szu.fandazi.dto.PageData;
import com.szu.fandazi.service.PartyQueryService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

/** 蔡鑫：第 3 周查询接口。标准路径为准，旧 /api/meals* 暂留兼容。 */
@Tag(name = "饭局查询（蔡鑫）")
@RestController
@RequiredArgsConstructor
public class PartyQueryController {

	private final PartyQueryService partyQueryService;

	@Operation(summary = "浏览和筛选饭局")
	@GetMapping({"/api/parties", "/api/meals"})
	public Result<PageData<PartySummaryVO>> list(PartyQuery query) {
		return Result.ok(partyQueryService.list(query));
	}

	@Operation(summary = "查看饭局详情")
	@GetMapping({"/api/parties/{partyId}", "/api/meals/{partyId}"})
	public Result<PartyDetailVO> detail(@PathVariable String partyId) {
		return Result.ok(partyQueryService.detail(partyId));
	}

	@Operation(summary = "我发起的饭局")
	@GetMapping({"/api/me/parties/created", "/api/meals/mine"})
	public Result<PageData<MyCreatedPartyVO>> created(PartyQuery query) {
		return Result.ok(partyQueryService.created(query, UserContext.get()));
	}

	@Operation(summary = "我加入的饭局")
	@GetMapping({"/api/me/parties/joined", "/api/meals/joined"})
	public Result<PageData<MyJoinedPartyVO>> joined(PartyQuery query) {
		return Result.ok(partyQueryService.joined(query, UserContext.get()));
	}
}

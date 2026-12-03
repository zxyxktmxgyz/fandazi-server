package com.szu.fandazi.controller;

import com.szu.fandazi.common.BizException;
import com.szu.fandazi.common.ErrorCode;
import org.springframework.http.HttpStatus;
import com.szu.fandazi.common.Result;
import com.szu.fandazi.common.UserContext;
import com.szu.fandazi.service.MemberCodes;
import com.szu.fandazi.service.PartyCodes;
import com.szu.fandazi.service.PartyMemberService;
import com.szu.fandazi.vo.PartyJoinResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.regex.Pattern;

/**
 * 加入饭局：POST /api/parties/{partyId}/members
 *
 * 单独一个 controller，不并进张润琪的 PartyController。
 * 原因：他那边是发起 / 取消 / 退出，我这边是加入，
 * 两个人往同一个文件里加方法，每次 pull 都要解冲突。
 * 两个类都映射 /api/parties 前缀不会冲突，因为完整路径不同。
 */
@RestController
@RequestMapping("/api/parties")
public class PartyMemberController {

    /** 契约规定：BIGINT 的十进制字符串，1～9223372036854775807，不接受前缀和 JSON 数字 */
    private static final Pattern BIGINT_ID = Pattern.compile("^[1-9][0-9]{0,18}$");

    @Autowired
    private PartyMemberService partyMemberService;

    /**
     * 加入饭局。
     * 成功返回 HTTP 201（契约规定创建类操作用 201）。
     * 失败由 BizException 抛出，由 GlobalExceptionHandler 映射成真实的 4xx 状态码。
     */
    @PostMapping("/{partyId}/members")
    public ResponseEntity<Result<PartyJoinResult>> joinParty(@PathVariable("partyId") String partyId) {
        Long userId = requireUserId();
        Long id = parsePartyId(partyId);
        PartyJoinResult result = partyMemberService.joinParty(userId, id);
        return ResponseEntity.status(HttpStatus.CREATED).body(Result.ok("成功", result));
    }

    /**
     * 从 UserContext 取登录用户。
     * LoginInterceptor 已经保证 /api/** 走过了鉴权，这里再判一次是防御性写法，
     * 防止以后有人把某个路径加进 excludePathPatterns 却忘了这里的依赖。
     */
    private Long requireUserId() {
        Long userId = UserContext.get();
        if (userId == null) {
            throw new BizException(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, "请先登录");
        }
        return userId;
    }

    /**
     * 路径参数转 Long。
     *
     * 契约的失败矩阵写的是：饭局ID"格式非法或不存在"都返回 404 PARTY_NOT_FOUND，
     * 所以这里不能用 400，也不能让 NumberFormatException 冒成 500。
     * 注意 "9223372036854775808" 这种 19 位超范围的串，正则能过但 Long.valueOf 会溢出，
     * 所以 try/catch 必须留着。
     */
    private Long parsePartyId(String raw) {
        if (raw == null || !BIGINT_ID.matcher(raw.trim()).matches()) {
            throw new BizException(HttpStatus.NOT_FOUND, PartyCodes.PARTY_NOT_FOUND, "饭局ID格式非法或不存在");
        }
        try {
            return Long.valueOf(raw.trim());
        } catch (NumberFormatException overflow) {
            throw new BizException(HttpStatus.NOT_FOUND, PartyCodes.PARTY_NOT_FOUND, "饭局ID格式非法或不存在");
        }
    }
}

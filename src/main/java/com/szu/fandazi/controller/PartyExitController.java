package com.szu.fandazi.controller;

import com.szu.fandazi.common.BizException;
import com.szu.fandazi.common.ErrorCode;
import org.springframework.http.HttpStatus;
import com.szu.fandazi.common.Result;
import com.szu.fandazi.common.UserContext;
import com.szu.fandazi.service.MemberCodes;
import com.szu.fandazi.service.PartyCodes;
import com.szu.fandazi.service.MemberCodes;
import com.szu.fandazi.service.PartyExitService;
import com.szu.fandazi.vo.PartyExitResult;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.regex.Pattern;

/**
 * 退出饭局：DELETE /api/parties/{partyId}/members/me
 *
 * 【和张润琪的 PartyController 冲突怎么办】
 * 他在 PartyController 里也有一个 DELETE /api/parties/{partyId}/members/me。
 * Spring 不允许两个 handler 映射同一个"方法 + 路径"，同时存在会直接启动失败
 * （Ambiguous mapping，报 Duplicate mapping）。
 *
 * 所以路径做成了配置项，默认取契约路径 /api/parties：
 *   - 张润琪删掉他的 quitParty 之后：什么都不用配，默认就生效；
 *   - 想先并存调试：在 application-local.yml 里加一行
 *       fandazi.api.exit-base-path: /api/lab/parties
 *     路由就挪到 /api/lab 下，两个实现可以同时跑、对比结果。
 *
 * 无论走哪个前缀，都在 /api/** 之下，一样经过 LoginInterceptor 鉴权。
 */
@RestController
@RequestMapping("${fandazi.api.exit-base-path:/api/parties}")
public class PartyExitController {

    /** 契约规定：BIGINT 的十进制字符串，1～9223372036854775807，不接受前缀和 JSON 数字 */
    private static final Pattern BIGINT_ID = Pattern.compile("^[1-9][0-9]{0,18}$");

    @Autowired
    private PartyExitService partyExitService;

    @DeleteMapping("/{partyId}/members/me")
    public Result<PartyExitResult> exitParty(@PathVariable("partyId") String partyId) {
        Long userId = UserContext.get();
        if (userId == null) {
            throw new BizException(HttpStatus.UNAUTHORIZED, ErrorCode.UNAUTHORIZED, "请先登录");
        }
        return Result.ok("退出成功", partyExitService.exitParty(userId, parsePartyId(partyId)));
    }

    /**
     * 契约的失败矩阵：饭局ID"格式非法或不存在"都返回 404 PARTY_NOT_FOUND。
     * 所以不能用 400，也不能让 NumberFormatException 冒成 500。
     * 注意 "9223372036854775808" 这种 19 位超范围的串，正则能过但 Long.valueOf 会溢出。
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

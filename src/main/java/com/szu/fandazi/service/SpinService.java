package com.szu.fandazi.service;

import com.szu.fandazi.dto.SpinRequest;
import com.szu.fandazi.vo.SpinResult;

/**
 * 随机转盘。原分工未指派，本轮由周星宇接。
 *
 * 规则（契约 + 执行清单 S02/S03）：
 *   1. 仅需登录，未认证用户也可用（不校验 verify_status / 资料完整性）；
 *   2. 排除指定食堂，最多 100 个；不存在或已停用的 ID 忽略；
 *   3. 按 食堂 → 有招牌菜的窗口 → 招牌菜 逐级均匀随机，只推荐 dish.is_signature=1；
 *   4. 成功后写 spin_log；
 *   5. 上海自然日每用户最多成功 15 次，第 16 次 429 SPIN_LIMIT_REACHED；
 *   6. 无候选 409 SPIN_NO_CANDIDATE；失败不占次数。
 */
public interface SpinService {

	SpinResult spin(Long userId, SpinRequest request);
}

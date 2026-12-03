package com.szu.fandazi.task;

import com.szu.fandazi.mapper.PartyStatusMapper;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 饭局状态补偿任务：把已到开饭时间、但状态还停在 1/2 的饭局落库为 4（已结束）。
 *
 * ================== 为什么必须有它 ==================
 * 契约要求"后端定时任务每分钟把 status IN (1,2) 且 meal_time <= NOW() 的饭局置 4"。
 *
 * 只靠"读的时候派生 FINISHED"是不够的：
 *   · 数据库里 status 一直停在 1/2，按状态筛选的列表和统计会把早已结束的局算进去；
 *   · "我的饭局"历史里的状态和实际不符；
 *   · 将来做信用分结算、通知、报表，口径全错。
 *
 * 派生只能骗过页面，骗不过数据库。
 *
 * ================== 为什么要分批 ==================
 * 一条 UPDATE 全表扫会长时间持有行锁，把正在进行的加入/退出堵住。
 * 这里每批最多 500 行，循环到没有可更新为止；正常情况下每分钟只有几十行，
 * 一批就结束。真正积压时（比如服务停机一整天后重启）也能平滑追平。
 */
@Slf4j
@Component
public class PartyFinishScheduler {

	/** 每批最多更新多少行；别设太大，避免长时间持锁 */
	private static final int BATCH_SIZE = 500;

	/** 单次调度最多循环多少批，防止异常情况下占满线程 */
	private static final int MAX_BATCHES = 20;

	@Autowired
	private PartyStatusMapper partyStatusMapper;

	/**
	 * 每分钟第 0 秒执行。
	 *
	 * cron 用 6 位（秒 分 时 日 月 周），Spring 默认就是 6 位。
	 */
	@Scheduled(cron = "0 * * * * ?")
	public void finishExpiredParties() {
		int total = 0;
		for (int batch = 0; batch < MAX_BATCHES; batch++) {
			int affected = partyStatusMapper.finishExpired(BATCH_SIZE);
			total += affected;
			if (affected < BATCH_SIZE) {
				// 没装满一批，说明已经追平了
				break;
			}
		}
		if (total > 0) {
			log.info("状态补偿：本轮把 {} 个到点饭局置为已结束", total);
		}
	}
}

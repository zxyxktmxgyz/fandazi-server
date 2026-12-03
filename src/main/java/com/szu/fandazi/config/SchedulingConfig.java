package com.szu.fandazi.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * 打开定时任务支持。
 *
 * 为什么不加在 FandaziServerApplication 上：
 * 那是启动类，几个人的代码都可能往上加注解，冲突面大。
 * @EnableScheduling 放在任何 @Configuration 上都生效，隔离更安全。
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {
}

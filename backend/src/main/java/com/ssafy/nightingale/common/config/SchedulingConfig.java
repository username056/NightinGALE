package com.ssafy.nightingale.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** {@code @Scheduled} 작업을 켠다. 지금은 장치 연결 상태 확인({@code device.service.DeviceStatusMonitor})이 쓴다. */
@Configuration
@EnableScheduling
public class SchedulingConfig {}

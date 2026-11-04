package com.ssafy.nightingale.common.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/**
 * {@code @Scheduled} 작업을 켠다. 장치 연결 상태 확인({@code device.service.DeviceStatusMonitor}, 5초)과 위치
 * stale·unknown 판단({@code positioning.PositionStateMonitor}, 1초)이 쓴다. 둘 다 메모리·DB 만 보는 짧은 작업이라 스레드
 * 하나를 같이 쓴다. 외부 응답을 기다리는 주기 작업(EMR 명단 갱신)은 전용 스레드를 둔다.
 */
@Configuration
@EnableScheduling
public class SchedulingConfig {}

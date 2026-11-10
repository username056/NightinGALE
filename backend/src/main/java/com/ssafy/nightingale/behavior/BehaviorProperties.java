package com.ssafy.nightingale.behavior;

import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * application.yaml 의 {@code nightingale.behavior.*}. 이상행동 탐지(S15P31C101-453) 설정.
 *
 * @param enabled false 면 위치 이력을 쌓지 않고 02:00 판정도 돌지 않는다(테이블은 그대로). 개발용 API 로 넣은 하루 집계의 판정은 돈다
 * @param zone 하루 경계·날짜의 기준 시간대. 병원 시간대
 * @param dailyCron 하루 집계·판정 시각. 전날 00:00~24:00 을 집계한다
 * @param positionLogRetention 위치 이력({@code position_log}) 보관 기간. 집계가 끝난 원시값은 지운다
 * @param includeReplay 재생 도구가 넣은 위치({@code source = REPLAY})도 집계에 넣을지. 시연에서 시뮬레이터 궤적으로 이력을 만들 때 켠다
 * @param suddenDropK 급변 규칙(R1)의 k. 당일 값이 기준선 평균 − k·SD 아래면 변화. 기본 2.5(Skubic·Rantz 2015), 민감하게 보려면
 *     2.0, 둔하게 보려면 3.0
 * @param baselineDays 기준선 창(직전 며칠). 기본 14(Skubic·Rantz 2015 의 2주 창)
 * @param minBaselineDays 판정을 시작하는 최소 유효 일수. 기본 7(창의 절반). **시연에서만** 1 로 낮춰 둘째 날부터 판정한다. 판정 기준값(SD
 *     배수·0.05/0.10 m/s·0.8 m/s)은 바뀌지 않는다
 */
@ConfigurationProperties(prefix = "nightingale.behavior")
public record BehaviorProperties(
    @DefaultValue("true") boolean enabled,
    @DefaultValue("Asia/Seoul") ZoneId zone,
    @DefaultValue("0 0 2 * * *") String dailyCron,
    @DefaultValue("30d") Duration positionLogRetention,
    @DefaultValue("false") boolean includeReplay,
    @DefaultValue("2.5") double suddenDropK,
    @DefaultValue("14") int baselineDays,
    @DefaultValue("7") int minBaselineDays) {}

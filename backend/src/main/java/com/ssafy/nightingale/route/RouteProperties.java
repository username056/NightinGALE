package com.ssafy.nightingale.route;

import java.time.Duration;
import java.time.ZoneId;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code nightingale.route.*}. 경로 판정(평소 다니던 경로와 다른 이동을 GMS 로 판정) 설정. application.yaml 에는 없고 기본값은
 * 여기, 바꿀 때는 환경 변수({@code NIGHTINGALE_ROUTE_ENABLED} 등).
 *
 * <p>여기 값들은 임상 판정 기준이 아니다. 이동을 자르고(측정 처리) GMS 를 얼마나 부를지(운영) 정하는 값이다. "평소와 다른가"는 GMS 가 판단하고 결과는 AI
 * 추정으로 표시한다.
 *
 * @param enabled false 면 이동을 만들지도 판정하지도 않는다(조회 API 는 그대로)
 * @param zone 날짜·시간대(주간/야간)의 기준 시간대
 * @param cellSizeM 격자 칸 한 변(m). UWB 흔들림(약 0.3 m)이 "다른 길"로 잡히지 않게 1 m
 * @param historyDays 평소로 볼 기간(직전 며칠). 하루 지표의 기준선 창(14일)과 같게 둔다
 * @param minHistoryDays 평소 기록이 이 일수보다 적으면 판정하지 않는다(learning)
 * @param includeReplay 재생·시연 위치({@code source = REPLAY})도 이동으로 만들지. 시연 데이터 확인용이라 기본 켬
 * @param scanInterval 위치 이력을 다시 읽는 간격
 * @param judgeLookback 끝난 지 이 시간 안의 이동만 판정한다. 더 오래된 이동은 평소 기록으로만 쓴다
 * @param settle 마지막 위치에서 이만큼 지나야 이동이 끝난 것으로 본다(걷는 중인 이동을 자르지 않게)
 * @param gapSplit 위치 사이 간격이 이보다 길면 이동을 끊는다. 위치 이력은 움직일 때 1초, 멈추면 10초 간격이라 그 사이 값
 * @param minTripLengthM 이보다 짧은 이동은 버린다(제자리 흔들림)
 * @param minTripPoints 점이 이보다 적은 이동은 버린다
 * @param llmEnabled false 면 GMS 를 부르지 않는다(평소와 다른 이동은 skipped 로 남는다)
 * @param votes 한 이동에 GMS 를 부르는 횟수. 과반이 "다르다"여야 different. GMS 추론형 모델은 temperature 를 고정할 수 없어 여러 번
 *     묻는다
 * @param imageEnabled 지도 그림을 같이 보낼지. GMS 가 그림을 거절하면 그 뒤로는 글만 보낸다
 * @param similarTrips GMS 에 같이 주는 비슷한 과거 이동 수
 * @param maxJudgmentsPerScan 한 바퀴에 판정하는 이동 수 상한
 * @param maxLlmTripsPerDay 태그 하나에 하루 동안 GMS 로 판정하는 이동 수 상한(비용)
 */
@ConfigurationProperties(prefix = "nightingale.route")
public record RouteProperties(
    @DefaultValue("true") boolean enabled,
    @DefaultValue("Asia/Seoul") ZoneId zone,
    @DefaultValue("1.0") double cellSizeM,
    @DefaultValue("14") int historyDays,
    @DefaultValue("3") int minHistoryDays,
    @DefaultValue("true") boolean includeReplay,
    @DefaultValue("10s") Duration scanInterval,
    @DefaultValue("24h") Duration judgeLookback,
    @DefaultValue("15s") Duration settle,
    @DefaultValue("5s") Duration gapSplit,
    @DefaultValue("3.0") double minTripLengthM,
    @DefaultValue("4") int minTripPoints,
    @DefaultValue("true") boolean llmEnabled,
    @DefaultValue("3") int votes,
    @DefaultValue("true") boolean imageEnabled,
    @DefaultValue("5") int similarTrips,
    @DefaultValue("3") int maxJudgmentsPerScan,
    @DefaultValue("20") int maxLlmTripsPerDay) {}

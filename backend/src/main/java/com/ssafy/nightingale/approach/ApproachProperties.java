package com.ssafy.nightingale.approach;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * {@code nightingale.approach.*}. 위험 구역(관계자 외 출입 금지·비상계단) 접근·진입 경보 설정. application.yaml 에는 없고 기본값은
 * 여기, 바꿀 때는 환경 변수({@code NIGHTINGALE_APPROACH_ENABLED} 등).
 *
 * <p>접근 반경(m)은 여기 없다. 병동 배치의 관리자 설정값 {@code settings.approachRadiusM}(기본 3.0, S15P31C101-273)을 그대로
 * 쓴다. 여기 값들은 임상 판정 기준이 아니라 위치 지터·중복 경보를 다루는 운영 설정이다.
 *
 * @param enabled false 면 감시하지 않는다
 * @param restrictedZoneIds 위험 구역으로 볼 구역 ID. 공통 도면의 "관계자 외 출입 금지"는 {@code staff-only}
 * @param restrictedZoneKinds 위험 구역으로 볼 구역 종류. 비상계단은 {@code exit}
 * @param dwellSeconds 반경 안(접근)·구역 안(진입)에 이만큼 연속으로 있어야 경보. 위치 지터로 1초 스친 것을 거른다
 * @param rearmSeconds 반경(또는 구역)을 벗어난 뒤 이만큼 지나야 같은 태그에 다시 경보를 낸다. 문 앞을 서성여도 경보가 쏟아지지 않게. 11/10 실험실:
 *     120초였을 때 문과 병실을 2분 안에 오가면 전부 한 접근으로 묶여 경보가 한 번만 났다 → 30초
 * @param layoutCacheTtl 병동 배치를 다시 읽는 간격
 */
@ConfigurationProperties(prefix = "nightingale.approach")
public record ApproachProperties(
    @DefaultValue("true") boolean enabled,
    @DefaultValue("staff-only") List<String> restrictedZoneIds,
    @DefaultValue("exit") List<String> restrictedZoneKinds,
    @DefaultValue("2") int dwellSeconds,
    @DefaultValue("30") int rearmSeconds,
    @DefaultValue("60s") Duration layoutCacheTtl) {}

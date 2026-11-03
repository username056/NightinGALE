package com.ssafy.nightingale.emr.dto;

import com.ssafy.nightingale.emr.client.EmrPatient;
import java.time.Instant;

/**
 * 환자 한 명과 그 정보가 얼마나 최신인지. 환자 응답(API-07)이 {@code emrStale}·{@code emrFetchedAt} 을 붙일 때 쓴다.
 *
 * @param emrStale 마지막 명단을 쓰는 중이면 true
 * @param emrFetchedAt 이 정보를 EMR 에서 읽은 시각
 */
public record EmrPatientLookup(EmrPatient patient, boolean emrStale, Instant emrFetchedAt) {}

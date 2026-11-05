package com.ssafy.nightingale.charting.ai;

import lombok.Getter;

/**
 * FDAR 추출 전체 실패
 *
 * <ul>
 *   <li>부분 결과 없음. 호출자(#320)가 FDAR 전부 null 인 초안 저장
 *   <li>httpStatus: GMS 가 상태 코드로 답한 경우만. 로그용
 *   <li>메시지·원인에 발화 원문을 넣지 않음
 * </ul>
 */
@Getter
public class FdarExtractionException extends RuntimeException {

  private final FdarExtractionFailure failure;
  private final Integer httpStatus;

  public FdarExtractionException(
      FdarExtractionFailure failure, Integer httpStatus, Throwable cause) {
    super(failure.name() + (httpStatus == null ? "" : " (HTTP " + httpStatus + ")"), cause);
    this.failure = failure;
    this.httpStatus = httpStatus;
  }

  public FdarExtractionException(FdarExtractionFailure failure) {
    this(failure, null, null);
  }
}

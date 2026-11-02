package com.ssafy.nightingale.fall.dto;

import java.util.List;

/**
 * FD-01 응답. 요청의 태그 순서대로 하나씩.
 *
 * @param results 태그별 처리 결과
 */
public record SensorBatchResponse(List<TagAck> results) {

  /**
   * 태그 하나의 ACK. 게이트웨이는 상태와 상관없이 {@code ackSeq} 이하를 버퍼에서 지운다. 모르는 태그·잘못된 묶음은 다시 보내도 결과가 같아서다.
   *
   * @param status 처리 결과
   * @param inserted 새로 저장한 샘플 수
   * @param duplicates 이미 받은 샘플이라 건너뛴 수
   * @param ackSeq 받은 것으로 처리한 마지막 순번. 보통 요청의 마지막 샘플 순번, {@code TRUNCATED} 면 받은 앞부분의 마지막 순번
   */
  public record TagAck(
      String tagId, String bootId, Status status, int inserted, int duplicates, long ackSeq) {}

  public enum Status {
    /** 저장함. 전부 중복이어도 이 값 */
    STORED,
    /** 한 번에 받는 한도를 넘어 앞부분만 저장함. 나머지는 ackSeq 다음부터 다시 보낸다 */
    TRUNCATED,
    /** 등록되지 않은 태그. 저장하지 않음 */
    UNKNOWN_DEVICE,
    /** 순번이 오름차순이 아님. 저장하지 않음 */
    INVALID
  }
}

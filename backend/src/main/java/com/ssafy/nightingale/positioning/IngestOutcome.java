package com.ssafy.nightingale.positioning;

/** 위치 한 건을 받은 결과. 로그·테스트·재생 API 응답이 본다. */
public enum IngestOutcome {
  /** 메모리에 넣고 {@code position.updated} 로 보냈다 */
  PUBLISHED,

  /** 메모리에만 넣었다. 같은 태그를 보낸 지 얼마 안 돼 전송은 건너뛰었다 */
  STORED,

  /** 필수 필드가 없거나 좌표가 상태와 맞지 않아 버렸다 */
  DROPPED_MALFORMED,

  /** 환자 태그가 아니어서(간호사 폰) 버렸다 */
  DROPPED_NOT_PATIENT_TAG,

  /** 장치 테이블에 없는 태그여서 버렸다 */
  DROPPED_UNKNOWN_DEVICE,

  /** 태그 장치에 병동이 없어 보낼 통로가 없다 */
  DROPPED_NO_WARD,

  /** 같은 출처에서 이미 받은 위치보다 측정 시각이 같거나 오래됐다(중복·순서 뒤바뀜) */
  DROPPED_OUT_OF_ORDER,

  /** 처리 중 오류(DB 등). 배열로 받았을 때 그 한 건만 이 값이고 나머지는 계속 처리한다 */
  FAILED
}

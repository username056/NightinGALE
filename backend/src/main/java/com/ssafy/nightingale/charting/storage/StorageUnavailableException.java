package com.ssafy.nightingale.charting.storage;

/** 저장소를 쓸 수 없음. 공개 주소 미설정, 연결·응답 오류. 호출한 쪽은 503 으로 바꾸고 자산 상태는 그대로 둠 */
public class StorageUnavailableException extends RuntimeException {

  public StorageUnavailableException(String message) {
    super(message);
  }

  public StorageUnavailableException(String message, Throwable cause) {
    super(message, cause);
  }
}

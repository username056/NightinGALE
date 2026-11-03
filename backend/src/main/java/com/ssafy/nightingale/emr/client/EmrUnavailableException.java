package com.ssafy.nightingale.emr.client;

import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;

/**
 * EMR 이 응답하지 않는다(연결 실패, 시간 초과, 5xx). 그대로 올라가면 503 {@code EMR_UNAVAILABLE} 이 되고, 명단 캐시는 이걸 잡아 마지막
 * 명단으로 버틴다.
 */
public class EmrUnavailableException extends BusinessException {

  public EmrUnavailableException() {
    super(ErrorCode.EMR_UNAVAILABLE);
  }
}

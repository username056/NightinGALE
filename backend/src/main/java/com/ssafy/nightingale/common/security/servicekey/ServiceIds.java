package com.ssafy.nightingale.common.security.servicekey;

/** 서비스 키로 호출하는 내부 서비스 ID. {@code nightingale.security.service-keys} 의 키와 같다. */
public final class ServiceIds {

  /** 낙상 AI 서버. */
  public static final String FALL_AI = "FALL_AI";

  /** 병동 게이트웨이(Portenta C33). 태그 가속도 묶음을 보낸다(낙상 FD-01). */
  public static final String GATEWAY = "GATEWAY";

  /** 위치 재생 도구. 계산된 위치를 보내 대시보드 표시를 확인한다(개발·시연용). */
  public static final String REPLAY = "REPLAY";

  private ServiceIds() {}
}

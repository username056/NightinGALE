package com.ssafy.nightingale.common.model;

/** 데이터가 들어온 경로. 경보·방문에 함께 쓴다. 재생 데이터는 실제 데이터와 섞이지 않게 REPLAY 로 구분한다. */
public enum Source {
  /** 장비·AI 가 자동으로 만든 것. */
  AUTO,
  /** 간호사가 화면에서 직접 넣은 것. */
  MANUAL,
  /** 재생 도구가 넣은 개발·시연용 데이터. */
  REPLAY
}

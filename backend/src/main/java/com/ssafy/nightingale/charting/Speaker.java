package com.ssafy.nightingale.charting;

/** 원본 음성의 STT 발화자 역할. 화자 분리 결과가 누구인지 확정되지 않았으면 UNKNOWN을 사용한다. */
public enum Speaker {
  /** 로그인 간호사 또는 화자 매핑으로 간호사임이 확인된 발화. */
  NURSE,
  /** 매칭된 환자의 발화로 확인된 경우. */
  PATIENT,
  /** 화자 분리 라벨은 있지만 간호사·환자 중 누구인지 아직 판단하지 못한 경우. */
  UNKNOWN,
  /** 보호자·동료 의료진·방송처럼 간호사와 환자가 아닌 것으로 확인된 경우. */
  OTHER
}

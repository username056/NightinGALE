package com.ssafy.nightingale.positioning;

import com.fasterxml.jackson.annotation.JsonProperty;

/** 위치를 계산한 대상의 종류. 환자와 간호사를 섞지 않으려고 따로 둔다. */
public enum TargetKind {
  @JsonProperty("patient_tag")
  PATIENT_TAG,

  @JsonProperty("nurse_phone")
  NURSE_PHONE
}

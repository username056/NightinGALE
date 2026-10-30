package com.ssafy.nightingale.nurse.dto;

import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;

/** 로그인한 간호사. phoneDeviceId 는 앱이 근접 측정에 쓰는 폰 장비 ID 이고 등록이 없으면 null. */
public record NurseResponse(
    String staffId, String name, String role, String wardId, Shift shift, String phoneDeviceId) {

  public static NurseResponse of(NurseRef nurse, String phoneDeviceId) {
    return new NurseResponse(
        nurse.staffId(), nurse.name(), nurse.role(), nurse.wardId(), nurse.shift(), phoneDeviceId);
  }
}

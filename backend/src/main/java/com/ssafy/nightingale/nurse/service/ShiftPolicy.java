package com.ssafy.nightingale.nurse.service;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.nurse.domain.Shift;
import java.time.Instant;
import java.time.LocalTime;
import java.time.ZoneId;
import org.springframework.stereotype.Component;

/** 로그인 때 근무조를 보내지 않으면 현재 시각으로 정한다. 기본 DAY 07:00~19:00, NIGHT 19:00~07:00(Asia/Seoul). */
@Component
public class ShiftPolicy {

  private final LocalTime dayStart;
  private final LocalTime nightStart;
  private final ZoneId zone;

  public ShiftPolicy(NightingaleProperties props) {
    NightingaleProperties.Shift shift = props.nurse().shift();
    this.dayStart = LocalTime.parse(shift.dayStart());
    this.nightStart = LocalTime.parse(shift.nightStart());
    this.zone = shift.zone();
  }

  public Shift shiftAt(Instant instant) {
    LocalTime time = instant.atZone(zone).toLocalTime();
    return !time.isBefore(dayStart) && time.isBefore(nightStart) ? Shift.DAY : Shift.NIGHT;
  }
}

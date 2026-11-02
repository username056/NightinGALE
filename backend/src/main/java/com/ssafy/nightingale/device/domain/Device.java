package com.ssafy.nightingale.device.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 장치(환자 태그·간호사 폰·앵커). {@code code} 가 팀 공통 논리 ID(예: patient-tag-01)다.
 *
 * <p>등록·수정 API(S15P31C101-268) 전까지는 마이그레이션이 넣은 행을 읽고 마지막 수신 시각만 갱신한다.
 */
@Entity
@Table(name = "device")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Device {

  @Id private UUID id;

  @Column(nullable = false, unique = true)
  private String code;

  @Column(nullable = false)
  private String kind;

  private String board;

  @Column(name = "uwb_addr")
  private String uwbAddr;

  /** 병동이 정해지지 않은 장치면 null */
  @Column(name = "ward_id")
  private UUID wardId;

  @Column(name = "staff_id")
  private String staffId;

  @Column(name = "ref_height_m")
  private BigDecimal refHeightM;

  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "battery_pct")
  private Integer batteryPct;

  @Column(name = "last_seen_at")
  private Instant lastSeenAt;

  @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
  private Instant createdAt;
}

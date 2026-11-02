package com.ssafy.nightingale.device.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.math.BigDecimal;
import java.time.Duration;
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
 * <p>등록 API 로 만들고, 마지막 수신 시각·배터리는 데이터를 받을 때 갱신한다.
 */
@Entity
@Table(name = "device")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Device {

  /** 환자 태그. 환자를 연결할 수 있는 종류 */
  public static final String PATIENT_TAG = "patient_tag";

  /** 마지막 수신이 이보다 오래되면 끊긴 것으로 본다. 수신 기록 간격(5초)과 게이트웨이 전송 간격보다 넉넉하게 둔다 */
  public static final Duration OFFLINE_AFTER = Duration.ofSeconds(15);

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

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

  /** 새 장치. 배터리·마지막 수신은 비워 두고 데이터를 받을 때 채운다 */
  public static Device register(
      String code, String kind, String board, String uwbAddr, UUID wardId, String staffId) {
    Device device = new Device();
    device.code = code;
    device.kind = kind;
    device.board = board;
    device.uwbAddr = uwbAddr;
    device.wardId = wardId;
    device.staffId = staffId;
    return device;
  }

  public boolean isPatientTag() {
    return PATIENT_TAG.equals(kind);
  }

  /** {@code now} 기준으로 연결돼 있는지. 받은 적이 없으면 false */
  public boolean isOnlineAt(Instant now) {
    return lastSeenAt != null && !lastSeenAt.isBefore(now.minus(OFFLINE_AFTER));
  }
}

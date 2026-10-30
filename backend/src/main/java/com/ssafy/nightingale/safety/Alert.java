package com.ssafy.nightingale.safety;

import com.ssafy.nightingale.common.model.Source;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import jakarta.persistence.Version;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.annotations.UpdateTimestamp;
import org.hibernate.type.SqlTypes;

/**
 * 경보. 발생·첫 방문·현장 확인·종료를 한 행에 기록
 *
 * <ul>
 *   <li>병동: {@code ward.id} 만 보관, {@code Ward} 엔티티 직접 참조 안 함
 *   <li>환자·간호사: EMR ID 문자열로만 보관
 * </ul>
 */
@Entity
@Table(name = "alert")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Alert {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "event_id", nullable = false, unique = true, updatable = false)
  private String eventId;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private AlertType type;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false)
  private AlertStatus status;

  @Column(name = "tag_id", updatable = false)
  private String tagId;

  @Column(name = "emr_patient_id")
  private String emrPatientId;

  @Column(name = "device_serial", updatable = false)
  private String deviceSerial;

  /** 모르는 병동 코드로 들어온 경보면 null */
  @Column(name = "ward_id")
  private UUID wardId;

  @Column(name = "room_name")
  private String roomName;

  @JdbcTypeCode(SqlTypes.SMALLINT)
  @Column(name = "bed_no")
  private Integer bedNo;

  @Column(name = "fall_high_risk")
  private Boolean fallHighRisk;

  @JdbcTypeCode(SqlTypes.JSON)
  private Map<String, Object> payload;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private Source source;

  @Column(name = "occurred_at", nullable = false, updatable = false)
  private Instant occurredAt;

  @Column(name = "arrived_at")
  private Instant arrivedAt;

  @Column(name = "arrived_by")
  private String arrivedBy;

  @Column(name = "confirmed_at")
  private Instant confirmedAt;

  @Column(name = "confirmed_by")
  private String confirmedBy;

  @Enumerated(EnumType.STRING)
  private ConfirmResult result;

  @Column(name = "closed_at")
  private Instant closedAt;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  @UpdateTimestamp
  @Column(name = "updated_at", nullable = false)
  private Instant updatedAt;

  @Version
  @Column(nullable = false)
  private int version;

  /** 새 경보. 상태 OPEN, 도착·확인·종료는 비움 */
  static Alert open(AlertCreateCommand command, UUID wardId) {
    Alert alert = new Alert();
    alert.eventId = command.eventId();
    alert.type = command.type();
    alert.status = AlertStatus.OPEN;
    alert.tagId = command.tagId();
    alert.emrPatientId = command.emrPatientId();
    alert.deviceSerial = command.deviceSerial();
    alert.wardId = wardId;
    alert.roomName = command.roomName();
    alert.bedNo = command.bedNo();
    alert.fallHighRisk = command.fallHighRisk();
    alert.payload = new LinkedHashMap<>(command.payload());
    alert.source = command.source();
    alert.occurredAt = command.occurredAt();
    return alert;
  }

  /** payload 통째로 교체. 열린 경보만 가능, null 값 키도 유지 */
  void replacePayload(Map<String, Object> payload) {
    if (status != AlertStatus.OPEN) {
      throw new BusinessException(ErrorCode.ALERT_NOT_OPEN);
    }
    this.payload = payload == null ? new LinkedHashMap<>() : new LinkedHashMap<>(payload);
  }
}

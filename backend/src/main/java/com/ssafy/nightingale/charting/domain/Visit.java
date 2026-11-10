package com.ssafy.nightingale.charting.domain;

import com.ssafy.nightingale.charting.VisitEndType;
import com.ssafy.nightingale.common.model.Source;
import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.EnumType;
import jakarta.persistence.Enumerated;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Duration;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.CreationTimestamp;

/**
 * 간호사의 환자 방문(VIS-01). 앱이 UWB 근접으로 시작하고 멀어지면 끝낸다.
 *
 * <ul>
 *   <li>같은 간호사가 여러 환자 방문을 동시에 열어 둘 수 있다. 같은 환자는 열린 방문 하나(부분 유일 인덱스)
 *   <li>환자는 시작 시각에 태그에 연결된 환자로 정해 두고 바꾸지 않는다
 *   <li>태그에 연결된 환자가 없으면 환자 없이 연다(녹음·구술은 진행, 초안은 환자 미정). 이때 같은 간호사·태그로 열린 방문 하나
 * </ul>
 */
@Entity
@Table(name = "visit")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Visit {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "staff_id", nullable = false, updatable = false)
  private String staffId;

  @Column(name = "nurse_name", updatable = false)
  private String nurseName;

  /** 방문 간호사 병동 코드(JWT). 실시간 알림을 보낼 곳 */
  @Column(name = "ward_id", updatable = false)
  private String wardId;

  @Column(name = "tag_id", nullable = false, updatable = false)
  private String tagId;

  /** 태그에 연결된 환자가 없으면 null */
  @Column(name = "emr_patient_id", updatable = false)
  private String emrPatientId;

  @Column(name = "started_at", nullable = false, updatable = false)
  private Instant startedAt;

  @Column(name = "ended_at")
  private Instant endedAt;

  @Enumerated(EnumType.STRING)
  @Column(name = "end_type")
  private VisitEndType endType;

  @Enumerated(EnumType.STRING)
  @Column(nullable = false, updatable = false)
  private Source source;

  @CreationTimestamp
  @Column(name = "created_at", nullable = false, updatable = false)
  private Instant createdAt;

  public static Visit start(
      String staffId,
      String nurseName,
      String wardId,
      String tagId,
      String emrPatientId,
      Instant startedAt,
      Source source) {
    Visit visit = new Visit();
    visit.staffId = staffId;
    visit.nurseName = nurseName;
    visit.wardId = wardId;
    visit.tagId = tagId;
    visit.emrPatientId = emrPatientId;
    visit.startedAt = startedAt;
    visit.source = source;
    return visit;
  }

  public boolean isOpen() {
    return endedAt == null;
  }

  /**
   * 열린 방문을 끝낸다. 시작보다 이른 종료 시각(폰 시계 차이)은 시작 시각으로 맞춘다.
   *
   * @return 이번에 끝냈으면 true, 이미 끝나 있었으면 false
   */
  public boolean end(Instant at, VisitEndType type) {
    if (!isOpen()) {
      return false;
    }
    this.endedAt = at.isBefore(startedAt) ? startedAt : at;
    this.endType = type;
    return true;
  }

  /** 방문 시간(초). 열린 방문이면 null */
  public Integer durationSec() {
    if (endedAt == null) {
      return null;
    }
    return Math.toIntExact(Duration.between(startedAt, endedAt).toSeconds());
  }
}

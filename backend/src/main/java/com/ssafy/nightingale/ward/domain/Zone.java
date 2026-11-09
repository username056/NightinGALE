package com.ssafy.nightingale.ward.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/** 배치 버전 하나의 구역 다각형. {@code code} 가 위치의 {@code zone_id} 다. 버전과 함께 만들고 바꾸지 않는다. */
@Entity
@Table(name = "zone")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class Zone {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "layout_version_id", nullable = false, updatable = false)
  private UUID layoutVersionId;

  /** 등록한 순서(0부터). 위치 서버는 앞에서부터 처음 맞는 구역을 쓴다 */
  @Column(nullable = false, updatable = false)
  private int seq;

  @Column(nullable = false, updatable = false)
  private String code;

  @Column(updatable = false)
  private String kind;

  @Column(updatable = false)
  private String name;

  @Column(name = "room_name", updatable = false)
  private String roomName;

  /** [[x, y], ...] JSON. 서비스가 읽고 쓴다 */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false, updatable = false)
  private String polygon;

  public static Zone of(
      UUID layoutVersionId,
      int seq,
      String code,
      String kind,
      String name,
      String roomName,
      String polygonJson) {
    Zone zone = new Zone();
    zone.layoutVersionId = layoutVersionId;
    zone.seq = seq;
    zone.code = code;
    zone.kind = kind;
    zone.name = name;
    zone.roomName = roomName;
    zone.polygon = polygonJson;
    return zone;
  }
}

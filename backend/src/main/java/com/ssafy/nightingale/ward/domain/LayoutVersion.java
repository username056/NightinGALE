package com.ssafy.nightingale.ward.domain;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.GeneratedValue;
import jakarta.persistence.GenerationType;
import jakarta.persistence.Id;
import jakarta.persistence.Table;
import java.time.Instant;
import java.util.UUID;
import lombok.AccessLevel;
import lombok.Getter;
import lombok.NoArgsConstructor;
import org.hibernate.annotations.JdbcTypeCode;
import org.hibernate.type.SqlTypes;

/**
 * 병동 배치 설정 한 벌({@code config_version}). 한 번 만들면 내용은 바꾸지 않고, 설정을 바꾸면 새 버전을 만들어 활성을 옮긴다. 과거 위치가 버전
 * 문자열로 참조하므로 지우지 않는다.
 */
@Entity
@Table(name = "layout_version")
@Getter
@NoArgsConstructor(access = AccessLevel.PROTECTED)
public class LayoutVersion {

  @Id
  @GeneratedValue(strategy = GenerationType.UUID)
  private UUID id;

  @Column(name = "ward_id", nullable = false, updatable = false)
  private UUID wardId;

  @Column(nullable = false, updatable = false)
  private String version;

  @Column(name = "bounds_min_x_m", nullable = false, updatable = false)
  private double boundsMinX;

  @Column(name = "bounds_min_y_m", nullable = false, updatable = false)
  private double boundsMinY;

  @Column(name = "bounds_max_x_m", nullable = false, updatable = false)
  private double boundsMaxX;

  @Column(name = "bounds_max_y_m", nullable = false, updatable = false)
  private double boundsMaxY;

  /** 벽·앵커·침상·출입문·센서·설정값 JSON. 서비스가 읽고 쓴다 */
  @JdbcTypeCode(SqlTypes.JSON)
  @Column(nullable = false, updatable = false)
  private String extras;

  @Column(nullable = false)
  private boolean active;

  @Column(name = "created_at", nullable = false, insertable = false, updatable = false)
  private Instant createdAt;

  /** 새 활성 버전. 같은 병동의 이전 활성 버전은 먼저 {@link #deactivate()} 해야 한다 */
  public static LayoutVersion activate(
      UUID wardId, String version, double[] bounds, String extrasJson) {
    LayoutVersion layout = new LayoutVersion();
    layout.wardId = wardId;
    layout.version = version;
    layout.boundsMinX = bounds[0];
    layout.boundsMinY = bounds[1];
    layout.boundsMaxX = bounds[2];
    layout.boundsMaxY = bounds[3];
    layout.extras = extrasJson;
    layout.active = true;
    return layout;
  }

  public void deactivate() {
    active = false;
  }
}

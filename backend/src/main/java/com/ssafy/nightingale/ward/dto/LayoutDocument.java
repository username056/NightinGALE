package com.ssafy.nightingale.ward.dto;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.util.List;
import java.util.Map;

/**
 * 병동 배치 한 벌. 등록 요청과 조회 응답이 같은 모양이고, 공통 도면 {@code frontend/src/mocks/data/lab-layout.json} 과 같은
 * 구조(camelCase)다. 그 파일을 그대로 올려도 되고({@code _comment} 는 무시), 조회 결과를 파일로 저장하면 웹·위치 서버가 그대로 읽는다. 모르는
 * 키(오타 등)는 저장하지 않고 400 으로 거절한다.
 *
 * <p>위치 서버는 아직 이 API 가 아니라 파일을 읽어 위치에 그 {@code configVersion} 을 싣는다. 그래서 도면을 바꾸면 파일의 configVersion
 * 을 올리고 그 파일을 그대로 등록한다. 서버가 버전을 지어 주지 않는 것도 그래서다(위치가 가리키는 버전이 DB 에 있어야 한다).
 *
 * <p>공통 도면에 대시보드 {@code WardLayout} 항목(walls·anchors·beds·doors·mmwaveSensors)과 관리자 설정값({@code
 * settings})을 더했다. 좌표는 모두 지도 좌표(m, y 위로)이고, {@code anchorsMeasured} 만 앵커 좌표계다.
 *
 * <p>목록은 비우면 빈 목록, 선택 객체는 비우면 null 이다. 여러 필드에 걸친 조건(ID 중복, 없는 구역 참조, 꼭짓점 수 등)은 서비스가 검사해
 * WARD_LAYOUT_INVALID 로 알린다.
 *
 * @param configVersion 배치 버전. 등록할 때 필수이고 전역 유일. 공통 도면 파일의 값과 같게 둔다. 설정값만 바꾸면 서버가 {@code <도면
 *     버전>-s<번호>} 로 정한다
 * @param unit 좌표 단위. "m" 만. 비워도 된다
 * @param bounds 지도 범위 [minX, minY, maxX, maxY]
 * @param zones 구역. 위치 서버는 앞에서부터 처음 맞는 구역을 쓰므로 순서를 지킨다
 * @param walls 단순 벽 선분. 평면도({@code plan})가 있으면 비워 둔다
 * @param plan 건축 평면도 표현(두께 있는 벽·문·창·막힌 벽체). 위치 서버는 plan.walls 로 벽 통과를 검사한다
 * @param mapTransform 앵커 좌표 → 지도 좌표 변환
 * @param anchorsMeasured 앵커 실측 좌표(앵커 좌표계, 예: A 원점). 이름 → [x, y]
 * @param signalAnchors 신호 상태를 보일 앵커와 별칭(예: 게이트웨이 c33-02 → A)
 * @param anchors 지도에 그릴 앵커(지도 좌표)
 * @param beds 침상 중심. 반경은 settings.bedRadiusM
 * @param doors 출입문 선분. 접근 반경은 settings.approachRadiusM
 * @param mmwaveSensors mmWave 센서 위치
 * @param settings 관리자 조정값. 등록 때 비운 값은 현재 활성 버전 값을 쓴다
 */
@JsonIgnoreProperties({"_comment"})
public record LayoutDocument(
    @Schema(description = "배치 버전. 공통 도면 파일의 값과 같게", example = "lab-2026-11-09-v4")
        @NotBlank(message = "configVersion 을 입력하세요. 도면을 바꾸면 파일의 configVersion 을 올려서 등록합니다.")
        @Pattern(regexp = ID, message = "configVersion 은 영문·숫자·-·_ 64자 이내입니다.")
        String configVersion,
    @Schema(description = "단위. m 만", example = "m", nullable = true)
        @Pattern(regexp = "m", message = "unit 은 m 만 됩니다.")
        String unit,
    @Schema(description = "[minX, minY, maxX, maxY]", example = "[-4.9, 0, 19.5, 13.6]")
        @NotNull(message = "bounds 를 입력하세요.")
        List<@NotNull Double> bounds,
    @NotNull(message = "zones 를 입력하세요.") List<@NotNull @Valid Zone> zones,
    List<@NotNull @Valid Segment> walls,
    @Valid Plan plan,
    @Valid MapTransform mapTransform,
    Map<String, @NotNull List<@NotNull Double>> anchorsMeasured,
    List<@NotNull @Valid SignalAnchor> signalAnchors,
    List<@NotNull @Valid Point> anchors,
    List<@NotNull @Valid Bed> beds,
    List<@NotNull @Valid Door> doors,
    List<@NotNull @Valid Point> mmwaveSensors,
    @Valid LayoutSettings settings) {

  /** 구역·벽·장치 ID 형식. 장치 ID 와 같다 */
  static final String ID = "[A-Za-z0-9_-]{1,64}";

  public LayoutDocument {
    unit = unit == null ? "m" : unit;
    walls = orEmpty(walls);
    anchorsMeasured = anchorsMeasured == null ? Map.of() : anchorsMeasured;
    signalAnchors = orEmpty(signalAnchors);
    anchors = orEmpty(anchors);
    beds = orEmpty(beds);
    doors = orEmpty(doors);
    mmwaveSensors = orEmpty(mmwaveSensors);
  }

  /** 버전과 설정값만 바꾼 사본 */
  public LayoutDocument with(String configVersion, LayoutSettings settings) {
    return new LayoutDocument(
        configVersion,
        unit,
        bounds,
        zones,
        walls,
        plan,
        mapTransform,
        anchorsMeasured,
        signalAnchors,
        anchors,
        beds,
        doors,
        mmwaveSensors,
        settings);
  }

  static <T> List<T> orEmpty(List<T> list) {
    return list == null ? List.of() : list;
  }

  /**
   * 구역 다각형. {@code id} 가 위치의 {@code zone_id} 다.
   *
   * @param kind room / corridor / toilet / exit
   * @param label 표시 이름(예: 305호)
   * @param roomName 입원실이면 EMR 병실 이름(예: 305호). 환자 병실과 구역을 맞출 때 쓴다
   * @param polygon 꼭짓점 [[x, y], ...]. 3개 이상
   */
  public record Zone(
      @Schema(example = "room-101")
          @NotBlank(message = "zone.id 를 입력하세요.")
          @Pattern(regexp = ID, message = "zone.id 는 영문·숫자·-·_ 64자 이내입니다.")
          String id,
      @Schema(example = "room", nullable = true)
          @Pattern(
              regexp = "room|corridor|toilet|exit",
              message = "zone.kind 는 room, corridor, toilet, exit 중 하나입니다.")
          String kind,
      @Schema(example = "305호", nullable = true) String label,
      @Schema(example = "305호", nullable = true) String roomName,
      @NotNull(message = "zone.polygon 을 입력하세요.") List<@NotNull List<@NotNull Double>> polygon) {}

  /** 선분. 단순 벽 */
  public record Segment(
      @NotBlank(message = "wall.id 를 입력하세요.")
          @Pattern(regexp = ID, message = "wall.id 는 영문·숫자·-·_ 64자 이내입니다.")
          String id,
      @NotNull(message = "wall.a 를 입력하세요.") List<@NotNull Double> a,
      @NotNull(message = "wall.b 를 입력하세요.") List<@NotNull Double> b) {}

  /** 건축 평면도 표현. 대시보드 {@code FloorPlan} 과 같다 */
  public record Plan(
      List<@NotNull @Valid ThickSegment> walls,
      List<@NotNull @Valid Opening> openings,
      List<@NotNull @Valid ThickSegment> windows,
      List<@NotNull @Valid Solid> solids) {

    public Plan {
      walls = orEmpty(walls);
      openings = orEmpty(openings);
      windows = orEmpty(windows);
      solids = orEmpty(solids);
    }
  }

  /** 두께 있는 벽·창. thickness 는 m */
  public record ThickSegment(
      @NotBlank(message = "plan 벽·창 id 를 입력하세요.")
          @Pattern(regexp = ID, message = "plan 벽·창 id 는 영문·숫자·-·_ 64자 이내입니다.")
          String id,
      @NotNull(message = "plan 벽·창 a 를 입력하세요.") List<@NotNull Double> a,
      @NotNull(message = "plan 벽·창 b 를 입력하세요.") List<@NotNull Double> b,
      @NotNull(message = "plan 벽·창 thickness 를 입력하세요.") Double thickness) {}

  /**
   * 문. a→b 가 벽의 트인 구간.
   *
   * @param kind sliding / swing / double
   * @param side 1 이면 a→b 진행 방향 왼쪽으로 열림, -1 이면 오른쪽
   */
  public record Opening(
      @NotBlank(message = "opening.id 를 입력하세요.")
          @Pattern(regexp = ID, message = "opening.id 는 영문·숫자·-·_ 64자 이내입니다.")
          String id,
      @NotNull(message = "opening.a 를 입력하세요.") List<@NotNull Double> a,
      @NotNull(message = "opening.b 를 입력하세요.") List<@NotNull Double> b,
      @NotNull(message = "opening.kind 를 입력하세요.")
          @Pattern(
              regexp = "sliding|swing|double",
              message = "opening.kind 는 sliding, swing, double 중 하나입니다.")
          String kind,
      @NotNull(message = "opening.side 를 입력하세요.") Integer side) {}

  /** 막힌 벽체·샤프트 */
  public record Solid(
      @NotBlank(message = "solid.id 를 입력하세요.")
          @Pattern(regexp = ID, message = "solid.id 는 영문·숫자·-·_ 64자 이내입니다.")
          String id,
      @NotNull(message = "solid.polygon 을 입력하세요.") List<@NotNull List<@NotNull Double>> polygon) {}

  /** 앵커 좌표 → 지도 좌표: X = tx + cos(rot)x − sin(rot)y, Y = ty + sin(rot)x + cos(rot)y */
  @JsonIgnoreProperties({"_comment"})
  public record MapTransform(
      @NotNull(message = "mapTransform.tx 를 입력하세요.") Double tx,
      @NotNull(message = "mapTransform.ty 를 입력하세요.") Double ty,
      @NotNull(message = "mapTransform.rotDeg 를 입력하세요.") Double rotDeg) {}

  /** 신호 상태를 보일 앵커. aliases 는 거리 메시지의 anchorId 가 다를 때(예: c33-02) */
  public record SignalAnchor(
      @NotBlank(message = "signalAnchor.id 를 입력하세요.") String id, List<@NotBlank String> aliases) {

    public SignalAnchor {
      aliases = orEmpty(aliases);
    }
  }

  /** 지도 위 한 점(앵커·mmWave 센서) */
  public record Point(
      @NotBlank(message = "id 를 입력하세요.")
          @Pattern(regexp = ID, message = "id 는 영문·숫자·-·_ 64자 이내입니다.")
          String id,
      @NotNull(message = "x 를 입력하세요.") Double x,
      @NotNull(message = "y 를 입력하세요.") Double y) {}

  /**
   * 침상 중심.
   *
   * @param zoneId 침상이 있는 입원실 구역
   * @param bedNo EMR 침상 번호
   */
  public record Bed(
      @NotBlank(message = "bed.id 를 입력하세요.")
          @Pattern(regexp = ID, message = "bed.id 는 영문·숫자·-·_ 64자 이내입니다.")
          String id,
      @NotBlank(message = "bed.zoneId 를 입력하세요.") String zoneId,
      String label,
      Integer bedNo,
      @NotNull(message = "bed.x 를 입력하세요.") Double x,
      @NotNull(message = "bed.y 를 입력하세요.") Double y) {}

  /** 출입문 선분 */
  public record Door(
      @NotBlank(message = "door.id 를 입력하세요.")
          @Pattern(regexp = ID, message = "door.id 는 영문·숫자·-·_ 64자 이내입니다.")
          String id,
      @NotBlank(message = "door.zoneId 를 입력하세요.") String zoneId,
      @NotNull(message = "door.a 를 입력하세요.") List<@NotNull Double> a,
      @NotNull(message = "door.b 를 입력하세요.") List<@NotNull Double> b) {}
}

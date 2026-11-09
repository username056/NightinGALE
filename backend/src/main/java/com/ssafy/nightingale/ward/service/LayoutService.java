package com.ssafy.nightingale.ward.service;

import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.ward.domain.LayoutVersion;
import com.ssafy.nightingale.ward.domain.Ward;
import com.ssafy.nightingale.ward.domain.Zone;
import com.ssafy.nightingale.ward.dto.LayoutDocument;
import com.ssafy.nightingale.ward.dto.LayoutSettings;
import com.ssafy.nightingale.ward.dto.WardSummary;
import com.ssafy.nightingale.ward.repository.LayoutVersionRepository;
import com.ssafy.nightingale.ward.repository.WardRepository;
import com.ssafy.nightingale.ward.repository.ZoneRepository;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.ObjectMapper;

/**
 * 병동 배치(지도 범위·구역·평면도·앵커·침상·출입문·센서·관리자 설정값) 등록과 조회.
 *
 * <p>배치는 버전 단위로 저장한다. 등록하거나 설정값을 바꾸면 새 {@code configVersion} 을 만들고 활성을 옮긴다. 이전 버전은 과거 위치가 참조하므로 남겨
 * 둔다. 같은 병동의 등록은 병동 행을 잠가 한 번에 하나씩 처리한다.
 *
 * <p>구역은 {@code zone} 테이블에, 범위는 {@code layout_version} 컬럼에, 나머지는 {@code layout_version.extras} JSON
 * 에 둔다.
 */
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class LayoutService {

  private static final TypeReference<List<List<Double>>> POLYGON = new TypeReference<>() {};

  /** 설정값만 바꾼 버전의 꼬리. {@link #settingsVersion} */
  private static final Pattern SETTINGS_SUFFIX = Pattern.compile("-s\\d+$");

  private final WardRepository wardRepository;
  private final LayoutVersionRepository layoutVersionRepository;
  private final ZoneRepository zoneRepository;
  private final ObjectMapper objectMapper;

  /** 모든 병동과 지금 쓰는 배치 버전. 병동 ID 순 */
  public List<WardSummary> wards() {
    Map<UUID, String> versions =
        layoutVersionRepository.findByActiveTrue().stream()
            .collect(Collectors.toMap(LayoutVersion::getWardId, LayoutVersion::getVersion));
    return wardRepository.findAllByOrderByCodeAsc().stream()
        .map(ward -> new WardSummary(ward.getCode(), ward.getName(), versions.get(ward.getId())))
        .toList();
  }

  /**
   * 병동이 지금 쓰는 배치.
   *
   * @throws BusinessException 없는 병동이면 WARD_NOT_FOUND, 배치가 없으면 WARD_LAYOUT_NOT_FOUND
   */
  public LayoutDocument active(String wardCode) {
    Ward ward =
        wardRepository
            .findByCode(wardCode)
            .orElseThrow(() -> new BusinessException(ErrorCode.WARD_NOT_FOUND));
    return find(ward).orElseThrow(() -> new BusinessException(ErrorCode.WARD_LAYOUT_NOT_FOUND));
  }

  /** 병동이 지금 쓰는 배치. 배치가 없으면 빈 값. 스냅샷(API-04)이 쓴다 */
  public Optional<LayoutDocument> find(Ward ward) {
    return activeVersion(ward).map(this::toDocument);
  }

  /**
   * 배치를 새 버전으로 등록하고 활성으로 둔다. 비운 설정값은 이전 활성 버전 값(없으면 기본값)을 쓴다.
   *
   * @throws BusinessException 없는 병동이면 WARD_NOT_FOUND, 내용이 맞지 않으면 WARD_LAYOUT_INVALID, 이미 있는 버전이면
   *     WARD_LAYOUT_VERSION_DUPLICATED
   */
  @Transactional
  public LayoutDocument register(String wardCode, LayoutDocument request) {
    Ward ward = lock(wardCode);
    List<String> problems = LayoutValidator.problems(request);
    if (!problems.isEmpty()) {
      throw new BusinessException(ErrorCode.WARD_LAYOUT_INVALID, problems);
    }
    Optional<LayoutVersion> current = activeVersion(ward);
    LayoutSettings base = current.map(this::settingsOf).orElse(LayoutSettings.DEFAULTS);
    LayoutSettings settings = request.settings() == null ? base : request.settings().orElse(base);
    checkSettings(settings);
    return save(ward, current, request.with(request.configVersion(), settings));
  }

  /**
   * 관리자 설정값만 바꾼다. 현재 활성 배치를 복사해 {@code <도면 버전>-s<번호>} 로 새 버전을 만든다. 비운 값은 그대로 둔다.
   *
   * <p>도면은 그대로라 위치 서버가 싣는 도면 버전(예: lab-2026-11-09-v4)의 행도 DB 에 남아 있다.
   *
   * @throws BusinessException 없는 병동이면 WARD_NOT_FOUND, 배치가 없으면 WARD_LAYOUT_NOT_FOUND, 야간 시작·끝이 같으면
   *     WARD_LAYOUT_INVALID
   */
  @Transactional
  public LayoutDocument updateSettings(String wardCode, LayoutSettings request) {
    Ward ward = lock(wardCode);
    LayoutVersion current =
        activeVersion(ward)
            .orElseThrow(() -> new BusinessException(ErrorCode.WARD_LAYOUT_NOT_FOUND));
    LayoutDocument document = toDocument(current);
    LayoutSettings settings = request.orElse(document.settings());
    checkSettings(settings);
    return save(
        ward, Optional.of(current), document.with(settingsVersion(current.getVersion()), settings));
  }

  private static void checkSettings(LayoutSettings settings) {
    List<String> problems = LayoutValidator.settingsProblems(settings);
    if (!problems.isEmpty()) {
      throw new BusinessException(ErrorCode.WARD_LAYOUT_INVALID, problems);
    }
  }

  private LayoutDocument save(Ward ward, Optional<LayoutVersion> current, LayoutDocument document) {
    String version = document.configVersion();
    if (layoutVersionRepository.existsByVersion(version)) {
      throw new BusinessException(ErrorCode.WARD_LAYOUT_VERSION_DUPLICATED);
    }

    // 병동당 활성 하나(부분 유니크 인덱스). Hibernate 는 INSERT 를 UPDATE 보다 먼저 보내므로 해제를 먼저 반영한다
    current.ifPresent(
        previous -> {
          previous.deactivate();
          layoutVersionRepository.flush();
        });

    double[] bounds = document.bounds().stream().mapToDouble(Double::doubleValue).toArray();
    LayoutVersion saved;
    try {
      saved =
          layoutVersionRepository.saveAndFlush(
              LayoutVersion.activate(
                  ward.getId(),
                  version,
                  bounds,
                  objectMapper.writeValueAsString(Extras.of(document))));
    } catch (DataIntegrityViolationException e) {
      // 다른 병동이 같은 버전 문자열을 동시에 등록했다
      throw new BusinessException(ErrorCode.WARD_LAYOUT_VERSION_DUPLICATED);
    }
    List<LayoutDocument.Zone> zones = document.zones();
    zoneRepository.saveAll(
        IntStream.range(0, zones.size())
            .mapToObj(
                i ->
                    Zone.of(
                        saved.getId(),
                        i,
                        zones.get(i).id(),
                        zones.get(i).kind(),
                        zones.get(i).label(),
                        zones.get(i).roomName(),
                        objectMapper.writeValueAsString(zones.get(i).polygon())))
            .toList());
    return toDocument(saved);
  }

  private Ward lock(String wardCode) {
    return wardRepository
        .findByCodeForUpdate(wardCode)
        .orElseThrow(() -> new BusinessException(ErrorCode.WARD_NOT_FOUND));
  }

  private Optional<LayoutVersion> activeVersion(Ward ward) {
    return layoutVersionRepository.findByWardIdAndActiveTrue(ward.getId());
  }

  /**
   * 설정값만 바꾼 버전 이름 {@code <도면 버전>-s<번호>}. 이미 설정 버전이면 뒤의 {@code -s<번호>} 를 떼고 다시 센다(예: lab-v4 →
   * lab-v4-s1 → lab-v4-s2). 번호는 1 부터 쓰이지 않은 첫 번호
   */
  private String settingsVersion(String currentVersion) {
    String geometry = SETTINGS_SUFFIX.matcher(currentVersion).replaceFirst("");
    int number = 1;
    while (layoutVersionRepository.existsByVersion(geometry + "-s" + number)) {
      number++;
    }
    return geometry + "-s" + number;
  }

  private LayoutSettings settingsOf(LayoutVersion layout) {
    return extrasOf(layout).settings();
  }

  private Extras extrasOf(LayoutVersion layout) {
    return objectMapper.readValue(layout.getExtras(), Extras.class);
  }

  private LayoutDocument toDocument(LayoutVersion layout) {
    Extras extras = extrasOf(layout);
    List<LayoutDocument.Zone> zones =
        zoneRepository.findByLayoutVersionIdOrderBySeqAsc(layout.getId()).stream()
            .map(
                zone ->
                    new LayoutDocument.Zone(
                        zone.getCode(),
                        zone.getKind(),
                        zone.getName(),
                        zone.getRoomName(),
                        objectMapper.readValue(zone.getPolygon(), POLYGON)))
            .toList();
    return new LayoutDocument(
        layout.getVersion(),
        "m",
        List.of(
            layout.getBoundsMinX(),
            layout.getBoundsMinY(),
            layout.getBoundsMaxX(),
            layout.getBoundsMaxY()),
        zones,
        extras.walls(),
        extras.plan(),
        extras.mapTransform(),
        extras.anchorsMeasured(),
        extras.signalAnchors(),
        extras.anchors(),
        extras.beds(),
        extras.doors(),
        extras.mmwaveSensors(),
        extras.settings());
  }

  /** {@code layout_version.extras} 에 저장하는 모양. 범위·구역 외 나머지 */
  record Extras(
      List<LayoutDocument.Segment> walls,
      LayoutDocument.Plan plan,
      LayoutDocument.MapTransform mapTransform,
      Map<String, List<Double>> anchorsMeasured,
      List<LayoutDocument.SignalAnchor> signalAnchors,
      List<LayoutDocument.Point> anchors,
      List<LayoutDocument.Bed> beds,
      List<LayoutDocument.Door> doors,
      List<LayoutDocument.Point> mmwaveSensors,
      LayoutSettings settings) {

    Extras {
      settings =
          settings == null ? LayoutSettings.DEFAULTS : settings.orElse(LayoutSettings.DEFAULTS);
    }

    static Extras of(LayoutDocument document) {
      return new Extras(
          document.walls(),
          document.plan(),
          document.mapTransform(),
          document.anchorsMeasured(),
          document.signalAnchors(),
          document.anchors(),
          document.beds(),
          document.doors(),
          document.mmwaveSensors(),
          document.settings());
    }
  }
}

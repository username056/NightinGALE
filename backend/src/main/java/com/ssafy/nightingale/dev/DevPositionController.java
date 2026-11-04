package com.ssafy.nightingale.dev;

import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.positioning.IngestOutcome;
import com.ssafy.nightingale.positioning.PositionIngestService;
import com.ssafy.nightingale.positioning.PositionReport;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * 재생 도구·스크립트가 넣는 가짜 위치 입구(API-09, TOOL-02). 위치 팀 없이 개발·시연할 때 쓴다.
 *
 * <p>넣은 위치는 MQTT 로 온 실제 위치와 같은 처리({@link PositionIngestService#acceptAll})를 거친다. 병동은 경로가 아니라 태그 장치의
 * 병동으로 정해지고, 연결된 환자가 붙고, 500ms 전송 간격·3초 stale·30초 unknown 도 똑같이 적용된다. 다른 점은 {@code
 * position.updated} 의 {@code replay} 가 true 라 웹이 '재생' 배지를 붙이는 것뿐이다.
 *
 * <p>본문은 UWB 계획서 6.2 형식 한 건({@code {}}) 또는 배열({@code []}). 한 건이라도 모양이 틀리면 400 으로 거절하고 아무것도 넣지 않는다.
 * 모양은 맞지만 버려진 건(모르는 태그, 간호사 폰, 오래된 측정)은 200 안의 건별 결과로 알려 준다.
 */
@RestController
@RequestMapping(InternalApiRule.PREFIX + "/dev")
@ConditionalOnProperty(name = "nightingale.dev.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DevPositionController {

  /** 배열 한 번에 받는 상한. 실수로 큰 파일을 통째로 보내는 걸 막는다(스크립트는 나눠 보내면 된다) */
  static final int MAX_ITEMS = 1000;

  private final PositionIngestService ingestService;
  private final ObjectMapper objectMapper;
  private final Validator validator;

  @PostMapping("/positions")
  public DevPositionsResponse ingest(@RequestBody JsonNode body) {
    List<PositionReport> reports = toReports(body);
    List<IngestOutcome> outcomes = ingestService.acceptAll(reports, Instant.now(), true);
    return DevPositionsResponse.of(reports, outcomes);
  }

  /** 한 건 또는 배열을 읽고 건마다 Bean Validation 을 돌린다. 틀린 건이 하나라도 있으면 400. */
  private List<PositionReport> toReports(JsonNode body) {
    if (body == null || body.isNull()) {
      throw invalid("본문이 비어 있습니다. 위치 한 건({}) 또는 배열([])을 보내세요.");
    }
    if (body.isArray()) {
      if (body.isEmpty()) {
        throw invalid("배열이 비어 있습니다.");
      }
      if (body.size() > MAX_ITEMS) {
        throw invalid("배열은 한 번에 " + MAX_ITEMS + "건까지입니다(보낸 건수 " + body.size() + ").");
      }
      List<PositionReport> reports = new ArrayList<>(body.size());
      for (int i = 0; i < body.size(); i++) {
        reports.add(toReport(body.get(i), i));
      }
      return reports;
    }
    if (body.isObject()) {
      return List.of(toReport(body, -1));
    }
    throw invalid("본문은 위치 한 건({}) 또는 배열([])이어야 합니다.");
  }

  private PositionReport toReport(JsonNode node, int index) {
    String where = index < 0 ? "" : "[" + index + "] ";
    if (!node.isObject()) {
      throw invalid(where + "위치 한 건은 객체({})여야 합니다.");
    }
    PositionReport report;
    try {
      report = objectMapper.treeToValue(node, PositionReport.class);
    } catch (JacksonException e) {
      throw invalid(where + "값을 읽을 수 없습니다. 필드 형식과 state·target_kind 값을 확인하세요.");
    }
    Set<ConstraintViolation<PositionReport>> violations = validator.validate(report);
    if (!violations.isEmpty()) {
      // Set 순서는 정해져 있지 않으므로 속성 경로로 정렬해 전부 붙인다. 같은 입력이면 같은 메시지
      String reasons =
          violations.stream()
              .map(v -> v.getPropertyPath() + ": " + v.getMessage())
              .sorted()
              .collect(Collectors.joining("; "));
      throw invalid(where + reasons);
    }
    return report;
  }

  private static BusinessException invalid(String detail) {
    return new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, detail);
  }
}

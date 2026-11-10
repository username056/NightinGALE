package com.ssafy.nightingale.dev;

import com.ssafy.nightingale.common.security.InternalApiRule;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import com.ssafy.nightingale.pattern.dto.PatternFinding;
import com.ssafy.nightingale.pattern.dto.PatternResult;
import com.ssafy.nightingale.pattern.service.PatternService;
import com.ssafy.nightingale.pattern.service.PatternStates;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.ConstraintViolation;
import jakarta.validation.Validator;
import java.time.LocalDate;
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
 * 개발용 판정 입구(BHV-02·03). 판정 모듈 없이 환자 카드의 패턴 표시와 패턴 변화 경보를 시연·시험할 때 쓴다.
 *
 * <p>넣은 판정은 판정 모듈이 보낼 판정과 같은 처리({@link PatternService#accept})를 거친다. 환자 병동은 EMR 명단으로 찾고, 메모리에
 * 환자·항목별 최신 1건으로 두고 {@code pattern.detected} 를 보내고, change 면 BEHAVIOR 경보도 만든다. 다른 점은 {@code replay}
 * 가 true 이고 경보 이벤트 ID 가 판정 ID 기준이라는 것이다(판정 ID 를 주지 않으면 넣을 때마다 새 경보).
 *
 * <p>본문은 판정 한 건({@code {}}) 또는 배열({@code []}). 한 건이라도 모양이 틀리면 400 으로 거절하고 아무것도 넣지 않는다. 모양은 맞지만 버려진
 * 건(EMR 에 없는 환자, 퇴원 환자)은 200 안의 건별 결과로 알려 준다. 위치 입구(API-09)와 같은 규칙이다.
 */
@Tag(
    name = "개발·시연",
    description = "nightingale.dev.enabled=true 일 때만 열리는 내부 API. 재생 도구 서비스 키(X-Service-Key)로 부른다")
@RestController
@RequestMapping(InternalApiRule.PREFIX + "/dev")
@ConditionalOnProperty(name = "nightingale.dev.enabled", havingValue = "true")
@RequiredArgsConstructor
public class DevPatternController {

  /** 배열 한 번에 받는 상한. 위치 입구와 같다 */
  static final int MAX_ITEMS = 1000;

  private final PatternService patternService;
  private final ObjectMapper objectMapper;
  private final Validator validator;

  @Operation(
      summary = "이상행동 판정 넣기 (BHV-02·03, 시연용)",
      description =
          "판정 한 건 또는 배열을 넣으면 환자 병동에 pattern.detected(replay true)가 나가고 스냅샷 patterns 에 실린다. "
              + "필수: emrPatientId, item(gait_speed·activity_range), level(watch·change·recovered), current, "
              + "unit, startedOn, days(1 이상). 선택: baseline, quality(기본 ok), judgedFor(기본 오늘), "
              + "summary(없으면 만듦), findingId. 같은 환자·항목은 나중에 넣은 것이 이긴다. "
              + "level 이 change 면 BEHAVIOR 경보(safety.event.created, kind pattern_change, evidence = summary)도 "
              + "만든다. 같은 findingId 로 다시 넣으면 경보는 새로 만들지 않는다. "
              + "응답은 건별 결과 outcome(PUBLISHED, STORED, DROPPED_UNKNOWN_PATIENT, DROPPED_NOT_ADMITTED, FAILED)과 "
              + "alert(NONE, CREATED, DUPLICATE, FAILED). "
              + "오류: 400 COMMON_INVALID_REQUEST(한 건이라도 모양이 틀리면 전체 거절), 401 SERVICE_KEY_INVALID")
  @SecurityRequirement(name = "serviceKey")
  @PostMapping("/patterns")
  public DevPatternsResponse inject(@RequestBody JsonNode body) {
    List<DevPatternRequest> requests = toRequests(body);
    LocalDate today = LocalDate.now(PatternStates.HOSPITAL_ZONE);
    List<DevPatternsResponse.Item> items = new ArrayList<>(requests.size());
    for (DevPatternRequest request : requests) {
      PatternFinding finding = request.toFinding(today);
      PatternResult result = patternService.accept(finding);
      items.add(
          new DevPatternsResponse.Item(
              finding.emrPatientId(), finding.item(), result.outcome(), result.alert()));
    }
    return DevPatternsResponse.of(items);
  }

  /** 한 건 또는 배열을 읽고 건마다 Bean Validation 을 돌린다. 틀린 건이 하나라도 있으면 400. */
  private List<DevPatternRequest> toRequests(JsonNode body) {
    if (body == null || body.isNull()) {
      throw invalid("본문이 비어 있습니다. 판정 한 건({}) 또는 배열([])을 보내세요.");
    }
    if (body.isArray()) {
      if (body.isEmpty()) {
        throw invalid("배열이 비어 있습니다.");
      }
      if (body.size() > MAX_ITEMS) {
        throw invalid("배열은 한 번에 " + MAX_ITEMS + "건까지입니다(보낸 건수 " + body.size() + ").");
      }
      List<DevPatternRequest> requests = new ArrayList<>(body.size());
      for (int i = 0; i < body.size(); i++) {
        requests.add(toRequest(body.get(i), i));
      }
      return requests;
    }
    if (body.isObject()) {
      return List.of(toRequest(body, -1));
    }
    throw invalid("본문은 판정 한 건({}) 또는 배열([])이어야 합니다.");
  }

  private DevPatternRequest toRequest(JsonNode node, int index) {
    String where = index < 0 ? "" : "[" + index + "] ";
    if (!node.isObject()) {
      throw invalid(where + "판정 한 건은 객체({})여야 합니다.");
    }
    DevPatternRequest request;
    try {
      request = objectMapper.treeToValue(node, DevPatternRequest.class);
    } catch (JacksonException e) {
      throw invalid(where + "값을 읽을 수 없습니다. 필드 형식과 item·level·quality 값, 날짜(YYYY-MM-DD)를 확인하세요.");
    }
    Set<ConstraintViolation<DevPatternRequest>> violations = validator.validate(request);
    if (!violations.isEmpty()) {
      // Set 순서는 정해져 있지 않으므로 속성 경로로 정렬해 전부 붙인다. 같은 입력이면 같은 메시지
      String reasons =
          violations.stream()
              .map(v -> v.getPropertyPath() + ": " + v.getMessage())
              .sorted()
              .collect(Collectors.joining("; "));
      throw invalid(where + reasons);
    }
    return request;
  }

  private static BusinessException invalid(String detail) {
    return new BusinessException(ErrorCode.COMMON_INVALID_REQUEST, detail);
  }
}

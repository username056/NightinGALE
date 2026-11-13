package com.ssafy.nightingale.route;

import com.openai.errors.OpenAIServiceException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.stereotype.Component;
import org.springframework.util.MimeTypeUtils;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * SSAFY GMS(OpenAI 호환 프록시)로 경로를 판정한다. 호출 방식은 차팅({@code charting.ai.GmsFdarModelClient})과 같다.
 *
 * <ul>
 *   <li>제한시간·재시도는 공통 설정을 따른다({@code spring.ai.openai.timeout} 20초, 재시도 없음)
 *   <li>제공자 구조화 출력(response_format)·도구 호출은 쓰지 않는다(GMS 호환성 미확인). 프롬프트에 형식을 적고 응답 JSON 을 직접 파싱한다
 *   <li>한 이동에 {@code votes} 번 묻고 과반으로 정한다. GMS 추론형 모델은 temperature 를 바꿀 수 없어 답이 매번 조금 다를 수 있다. 과반이
 *       먼저 정해지면 남은 호출은 하지 않는다
 *   <li>지도 그림은 있으면 같이 보낸다. GMS 가 그림을 거절하면(4xx) 그 뒤로는 글만 보낸다
 *   <li>GMS 가 댄 근거 이름이 {@link RouteFacts#EVIDENCE_KEYS} 에 없으면 버리고, 남은 근거가 없으면 그 응답은 세지 않는다
 *   <li>환자 이름·ID 는 보내지 않는다. 가는 것은 시각·구역·칸·숫자뿐이다
 *   <li>로그에 요청 원문·응답 본문을 남기지 않는다
 * </ul>
 */
@Slf4j
@Component
public class GmsRouteJudge implements RouteJudge {

  /** 한 이동에서 GMS 에 보내는 칸 수 상한. 넘으면 일정 간격으로 솎는다 */
  static final int MAX_CELLS = 80;

  static final int MAX_NOTE_CHARS = 120;

  /** 화면 문구에 들어가면 안 되는 말. 진단하지 않는다는 원칙(설계 문서) */
  static final List<String> BANNED_WORDS = List.of("치매", "섬망", "배회", "망상", "진단", "증상", "질환");

  static final String SYSTEM_PROMPT =
      """
      너는 요양병원 환자 태그의 이동 한 번이 그 환자가 평소 다니던 경로와 다른지 판단한다.

      입력(JSON)
      - trip: 이번 이동. start 는 출발 시각(HH:mm), slot 은 day(주간)/night(야간), zoneSeq 는 지나간 구역 순서, cells 는 지나간 칸 순서
      - 칸 이름 "x,y" 는 한 변 1 m 격자의 정수 좌표다. x 는 오른쪽으로, y 는 위쪽으로 커진다. 두 숫자가 각각 1 이하로 다르면 이웃 칸이다
      - facts: 서버가 평소 기록(직전 최대 14일)과 비교해 계산한 사실. 숫자는 이 값을 그대로 쓰고 직접 다시 세지 않는다
        - usualDestinations: 같은 출발 지점에서 평소 간 도착 구역(trips 는 이동 수, days 는 날 수)
        - sameOdTrips, sameOdDays: 출발·도착 지점이 이번과 같은 평소 이동 수와 날 수. sameOdDaysInSlot 은 그중 같은 시간대(slot)인 날 수
        - usualLengthM: 출발·도착이 같은 평소 이동 길이의 중앙값(m). 없으면 null
        - newCells: 평소 어떤 이동도 지나지 않은 칸 수(이웃 칸까지 지난 것으로 쳐서 비교). newCellList 는 그 칸들
        - reversals: 되돌아선 횟수. revisits: 지나간 칸에 다시 들어온 횟수
        - daysObserved: 평소 기록이 있는 날 수
      - patient.homeZone: 이 환자의 병실 구역
      - zones: 병동 구역. kind 는 room(병실)/corridor(복도·휴게 공간)/toilet(화장실)/exit(비상계단). restricted 가 true 면 환자가 들어가면 안 되는 곳. xCells·yCells 는 그 구역이 차지하는 칸 범위 [최소, 최대]
      - similarPastTrips: 같은 출발 지점의 평소 이동 예
      - nurseNotes: 간호사가 이 환자의 예전 판정에 남긴 평가. label 은 correct(판정이 맞았음)/wrong(판정이 틀렸음)/usual(원래 그렇게 다니는 환자). 이번 이동이 wrong·usual 로 평가된 이동과 같은 종류면 다르지 않다고 본다
      - hasImage 가 true 면 병동 지도 그림이 함께 온다. 회색 선은 평소 이동, 빨간 선은 이번 이동, 초록 원(S)은 출발, 빨간 네모(E)는 도착이고 구역 이름은 영문 ID 로 적혀 있다

      판단 규칙
      - "다르다"는 이 환자의 평소 기록에 비추어 눈에 띄게 다른 이동일 때만이다. 평소 가던 곳을 평소 가던 길로 갔으면 다르지 않다
      - 같은 목적지로 가면서 길이 1~2칸 비켜난 정도, 평소보다 조금 길거나 짧은 정도는 다르지 않다
      - 측정 흔들림일 수 있는 작은 차이(newCells 1~2개, 길이 차이 조금)만으로 다르다고 하지 않는다
      - 진단하지 않는다. 배회·섬망·치매 같은 진단명이나 원인 추측을 쓰지 않는다. 본 사실만 쓴다
      - 입력에 없는 사실을 만들지 않는다

      type (다를 때 하나만)
      - NEW_DESTINATION: 평소 가지 않던 곳에 도착함(다른 병실, 들어가면 안 되는 구역 포함)
      - DETOUR: 평소 가던 곳에 갔지만 평소와 뚜렷이 다른 길로 돌아서 감
      - BACK_AND_FORTH: 가다가 되돌아오기를 반복함
      - UNUSUAL_TIME: 길은 평소와 같지만 평소 그 시간대(slot)에는 하지 않던 이동
      - DIRECTION_CHANGE: 평소 가던 방향으로 가다가 중간에 다른 쪽으로 틀어짐

      출력
      - 아래 JSON 하나만 출력한다. 코드 블록·설명 없이
      - different 가 false 면 type 은 "NONE", where·note 는 "", evidence 는 []
      - where: 어디서부터 달라졌는지 짧게. 구역은 zones 의 name 으로 쓴다
      - evidence: 판단에 쓴 사실의 이름 목록. 쓸 수 있는 이름: slot, lengthM, toZone, zoneSeq, usualDestinations, sameOdTrips, sameOdDays, sameOdDaysInSlot, usualLengthM, newCells, reversals, revisits, similarPastTrips, nurseNotes, image
      - note: 간호사 화면에 띄울 한 문장. 한국어, 60자 이내, "~함" 으로 끝낸다(예: "밤에 평소 가지 않던 비상계단 쪽으로 이동함")
      {"different":false,"type":"NONE","where":"","evidence":[],"note":""}
      """;

  /** GMS 에 한 번 묻는 쪽. 테스트는 가짜로 바꾼다 */
  @FunctionalInterface
  interface Asker {
    /**
     * @param png 지도 그림. 없으면 null
     * @return 모델 응답 본문
     */
    String ask(String userJson, byte[] png);
  }

  private final Asker asker;
  private final ObjectMapper objectMapper;
  private final int votes;
  private final String model;

  /** GMS 가 그림을 거절했다. 이 뒤로는 글만 보낸다(서버를 다시 켜면 한 번 더 시도) */
  private volatile boolean imageRejected;

  @Autowired
  public GmsRouteJudge(
      ChatClient.Builder chatClientBuilder,
      ObjectMapper objectMapper,
      RouteProperties props,
      @Value("${spring.ai.openai.chat.options.model:unknown}") String model) {
    this(gmsAsker(chatClientBuilder.build()), objectMapper, props.votes(), model);
  }

  GmsRouteJudge(Asker asker, ObjectMapper objectMapper, int votes, String model) {
    this.asker = asker;
    this.objectMapper = objectMapper;
    this.votes = Math.max(1, votes);
    this.model = model;
  }

  private static Asker gmsAsker(ChatClient chatClient) {
    return (userJson, png) ->
        chatClient
            .prompt()
            .system(SYSTEM_PROMPT)
            .user(
                user -> {
                  user.text(userJson);
                  if (png != null) {
                    user.media(MimeTypeUtils.IMAGE_PNG, new ByteArrayResource(png));
                  }
                })
            .call()
            .content();
  }

  @Override
  public Verdict judge(Input input) {
    byte[] png = imageRejected ? null : input.mapPng();
    int needed = votes / 2 + 1;
    List<Vote> valid = new ArrayList<>();
    int yes = 0;
    boolean withImage = false;
    for (int i = 0; i < votes; i++) {
      Asked asked = ask(input, png);
      if (asked == null) {
        continue;
      }
      Vote vote = parse(asked.content());
      if (vote == null) {
        continue;
      }
      valid.add(vote);
      withImage |= asked.withImage();
      if (vote.different()) {
        yes++;
      }
      if (yes >= needed || valid.size() - yes >= needed) {
        break;
      }
    }
    if (valid.isEmpty()) {
      return Verdict.failure(withImage, model);
    }
    boolean different = yes * 2 > valid.size();
    if (!different) {
      return new Verdict(
          false, false, null, null, null, List.of(), valid.size(), yes, withImage, model);
    }
    Vote chosen = representative(valid);
    return new Verdict(
        false,
        true,
        chosen.type(),
        chosen.where(),
        chosen.note(),
        chosen.evidence(),
        valid.size(),
        yes,
        withImage,
        model);
  }

  /** "다르다"고 한 응답 중 가장 많이 나온 종류의 첫 응답 */
  private static Vote representative(List<Vote> valid) {
    Map<RouteDeviationType, Integer> counts = new EnumMap<>(RouteDeviationType.class);
    for (Vote vote : valid) {
      if (vote.different()) {
        counts.merge(vote.type(), 1, Integer::sum);
      }
    }
    RouteDeviationType top = null;
    for (Vote vote : valid) { // 같은 수면 먼저 나온 종류
      if (vote.different() && (top == null || counts.get(vote.type()) > counts.get(top))) {
        top = vote.type();
      }
    }
    for (Vote vote : valid) {
      if (vote.different() && vote.type() == top) {
        return vote;
      }
    }
    throw new IllegalStateException("no different vote");
  }

  /** 한 번 묻는다. 그림을 거절당하면 글만으로 한 번 더. 실패하면 null */
  private Asked ask(Input input, byte[] png) {
    boolean sendImage = png != null && !imageRejected;
    try {
      return new Asked(asker.ask(userMessage(input, sendImage), sendImage ? png : null), sendImage);
    } catch (RuntimeException e) {
      if (sendImage && isRequestRejected(e)) {
        imageRejected = true;
        log.warn("route judge: GMS rejected the map image, switching to text only ({})", brief(e));
        try {
          return new Asked(asker.ask(userMessage(input, false), null), false);
        } catch (RuntimeException retryFailure) {
          log.warn("route judge call failed ({})", brief(retryFailure));
          return null;
        }
      }
      log.warn("route judge call failed ({})", brief(e));
      return null;
    }
  }

  /** 요청 내용을 거절한 4xx(그림 미지원 등). 인증·한도(401·403·429)는 그림 탓이 아니다 */
  private static boolean isRequestRejected(RuntimeException e) {
    if (e instanceof OpenAIServiceException service) {
      int status = service.statusCode();
      return status >= 400 && status < 500 && status != 401 && status != 403 && status != 429;
    }
    return false;
  }

  /** 로그용. 응답 본문이 섞이지 않게 예외 종류와 상태 코드만 */
  private static String brief(RuntimeException e) {
    if (e instanceof OpenAIServiceException service) {
      return e.getClass().getSimpleName() + " status=" + service.statusCode();
    }
    return e.getClass().getSimpleName();
  }

  /** GMS 에 보내는 사용자 메시지(JSON). 환자 이름·ID 는 넣지 않는다 */
  String userMessage(Input input, boolean hasImage) {
    Trip trip = input.trip();
    RouteFacts facts = input.facts();
    Map<String, Object> tripJson = new LinkedHashMap<>();
    tripJson.put("start", facts.start());
    tripJson.put("slot", facts.slot());
    tripJson.put("durationS", facts.durationS());
    tripJson.put("lengthM", facts.lengthM());
    tripJson.put("fromZone", facts.fromZone());
    tripJson.put("toZone", facts.toZone());
    tripJson.put("zoneSeq", facts.zoneSeq());
    tripJson.put("cells", thin(trip.cells()));

    Map<String, Object> factsJson = new LinkedHashMap<>();
    factsJson.put("daysObserved", facts.daysObserved());
    factsJson.put("historyTrips", facts.historyTrips());
    factsJson.put("sameOriginTrips", facts.sameOriginTrips());
    factsJson.put("usualDestinations", facts.usualDestinations());
    factsJson.put("sameOdTrips", facts.sameOdTrips());
    factsJson.put("sameOdDays", facts.sameOdDays());
    factsJson.put("sameOdDaysInSlot", facts.sameOdDaysInSlot());
    factsJson.put("usualLengthM", facts.usualLengthM());
    factsJson.put("newCells", facts.newCells());
    factsJson.put("newCellList", facts.newCellList());
    factsJson.put("reversals", facts.reversals());
    factsJson.put("revisits", facts.revisits());

    Map<String, Object> patient = new LinkedHashMap<>();
    patient.put("homeZone", input.homeZone());

    List<Map<String, Object>> similar = new ArrayList<>();
    for (PastTrip past : input.similar()) {
      Map<String, Object> item = new LinkedHashMap<>();
      item.put("day", past.day());
      item.put("start", past.start());
      item.put("slot", past.slot());
      item.put("toZone", past.toZone());
      item.put("lengthM", past.lengthM());
      item.put("cells", thin(past.cells()));
      similar.add(item);
    }

    Map<String, Object> root = new LinkedHashMap<>();
    root.put("trip", tripJson);
    root.put("facts", factsJson);
    root.put("patient", patient);
    root.put("zones", input.zones());
    root.put("similarPastTrips", similar);
    root.put("nurseNotes", input.nurseNotes());
    root.put("hasImage", hasImage);
    return objectMapper.writeValueAsString(root);
  }

  /** 칸이 너무 많으면 처음·끝을 남기고 일정 간격으로 솎는다 */
  static List<String> thin(List<String> cells) {
    if (cells.size() <= MAX_CELLS) {
      return cells;
    }
    List<String> out = new ArrayList<>(MAX_CELLS);
    double step = (cells.size() - 1) / (double) (MAX_CELLS - 1);
    for (int i = 0; i < MAX_CELLS; i++) {
      out.add(cells.get((int) Math.round(i * step)));
    }
    return out;
  }

  /**
   * 응답 JSON → 한 표. 형식이 틀리면 null(그 응답은 세지 않는다).
   *
   * <ul>
   *   <li>앞뒤 코드 블록 표시(```json)는 걷어 낸다
   *   <li>different 가 true 인데 type 이 다섯 가지가 아니거나, 쓸 수 있는 근거가 하나도 없으면 null
   *   <li>note 에 진단명이 섞였으면 note 만 버린다(부르는 쪽이 기본 문구를 쓴다)
   * </ul>
   */
  Vote parse(String content) {
    if (content == null || content.isBlank()) {
      return null;
    }
    JsonNode root;
    try {
      root = objectMapper.readTree(stripCodeFence(content));
    } catch (JacksonException e) {
      return null;
    }
    if (root == null || !root.isObject()) {
      return null;
    }
    JsonNode different = root.get("different");
    if (different == null || !different.isBoolean()) {
      return null;
    }
    if (!different.booleanValue()) {
      return new Vote(false, null, null, null, List.of());
    }
    RouteDeviationType type = RouteDeviationType.ofModelName(text(root.get("type"))).orElse(null);
    if (type == null) {
      return null;
    }
    List<String> evidence = new ArrayList<>();
    JsonNode evidenceNode = root.get("evidence");
    if (evidenceNode != null && evidenceNode.isArray()) {
      for (int i = 0; i < evidenceNode.size(); i++) {
        String key = text(evidenceNode.get(i));
        if (key != null && RouteFacts.EVIDENCE_KEYS.contains(key) && !evidence.contains(key)) {
          evidence.add(key);
        }
      }
    }
    if (evidence.isEmpty()) {
      return null;
    }
    return new Vote(
        true, type, clean(text(root.get("where"))), clean(text(root.get("note"))), evidence);
  }

  private static String text(JsonNode node) {
    return node != null && node.isString() ? node.asString() : null;
  }

  /** 빈 말·너무 긴 말·진단명이 섞인 말은 null */
  private static String clean(String value) {
    if (value == null || value.isBlank()) {
      return null;
    }
    String text = value.strip();
    if (text.length() > MAX_NOTE_CHARS) {
      text = text.substring(0, MAX_NOTE_CHARS);
    }
    for (String banned : BANNED_WORDS) {
      if (text.contains(banned)) {
        return null;
      }
    }
    return text;
  }

  static String stripCodeFence(String content) {
    String text = content.strip();
    if (!text.startsWith("```")) {
      return text;
    }
    int firstLineEnd = text.indexOf('\n');
    int closing = text.lastIndexOf("```");
    if (firstLineEnd < 0 || closing <= firstLineEnd) {
      return text;
    }
    return text.substring(firstLineEnd + 1, closing).strip();
  }

  private record Asked(String content, boolean withImage) {}

  /** 응답 하나 */
  record Vote(
      boolean different,
      RouteDeviationType type,
      String where,
      String note,
      List<String> evidence) {}
}

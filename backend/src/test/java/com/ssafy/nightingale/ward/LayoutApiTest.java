package com.ssafy.nightingale.ward;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.hasSize;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.AbstractIntegrationTest;
import com.ssafy.nightingale.nurse.domain.NurseRef;
import com.ssafy.nightingale.nurse.domain.Shift;
import com.ssafy.nightingale.nurse.service.TokenService;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;
import tools.jackson.databind.node.ObjectNode;

/**
 * 병동 목록과 배치 등록·조회·설정값 변경. 기본 배치(ward-3, 공통 도면 lab-2026-11-09-v4)는 V13 마이그레이션이 넣고, 병실 이름(221호·222호)은
 * V17 이 바꾼다.
 *
 * <p>DB 를 다른 테스트와 같이 쓰므로 등록하는 테스트는 병동을 새로 만들어 쓴다. 등록·설정값 변경은 그 병동 수간호사 토큰으로 부른다.
 */
class LayoutApiTest extends AbstractIntegrationTest {

  /** 웹·위치 서버가 같이 읽는 공통 도면. 테스트는 backend 폴더에서 돈다 */
  private static final Path COMMON_LAYOUT = Path.of("../frontend/src/mocks/data/lab-layout.json");

  /** 구역 둘, 벽·침상·출입문 하나씩. settings 는 비움. %s 는 configVersion */
  private static final String LAYOUT =
      """
      {
        "configVersion": "%s",
        "bounds": [0.0, 0.0, 10.0, 6.0],
        "zones": [
          {"id": "room-1", "kind": "room", "label": "301호", "roomName": "301호",
           "polygon": [[0, 2], [5, 2], [5, 6], [0, 6]]},
          {"id": "hall", "kind": "corridor", "label": "복도", "polygon": [[0, 0], [10, 0], [10, 2], [0, 2]]}
        ],
        "walls": [{"id": "w1", "a": [0, 2], "b": [4, 2]}],
        "anchors": [{"id": "A", "x": 1.0, "y": 1.9}],
        "beds": [{"id": "bed-1", "zoneId": "room-1", "label": "1번 침상", "bedNo": 1, "x": 1.0, "y": 5.0}],
        "doors": [{"id": "door-1", "zoneId": "hall", "a": [10, 0], "b": [10, 2]}]
      }
      """;

  @Autowired private WebApplicationContext context;
  @Autowired private JdbcTemplate jdbcTemplate;
  @Autowired private ObjectMapper objectMapper;
  @Autowired private TokenService tokenService;

  private MockMvc mockMvc;

  @BeforeEach
  void setUp() {
    mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
  }

  @Test
  void seededCommonLayoutIsServedForWard3() throws Exception {
    mockMvc
        .perform(get("/api/wards/ward-3/layout"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configVersion").value("lab-2026-11-09-v4"))
        .andExpect(jsonPath("$.unit").value("m"))
        .andExpect(jsonPath("$.bounds", contains(-4.9, 0.0, 19.5, 13.6)))
        .andExpect(
            jsonPath(
                "$.zones[*].id",
                contains(
                    "room-303",
                    "room-101",
                    "corridor",
                    "staff-only",
                    "lounge",
                    "stairs",
                    "toilet")))
        .andExpect(jsonPath("$.zones[0].label").value("222호"))
        .andExpect(jsonPath("$.zones[0].roomName").value("222호"))
        .andExpect(jsonPath("$.zones[1].label").value("221호"))
        .andExpect(jsonPath("$.zones[1].roomName").value("221호"))
        .andExpect(jsonPath("$.plan.walls", hasSize(17)))
        .andExpect(jsonPath("$.plan.openings[2].kind").value("double"))
        .andExpect(jsonPath("$.mapTransform.rotDeg").value(180.0))
        .andExpect(jsonPath("$.anchorsMeasured.B", contains(4.1, -0.34)))
        .andExpect(jsonPath("$.signalAnchors[0].aliases", contains("c33-02")))
        .andExpect(jsonPath("$.settings.bedRadiusM").value(1.5))
        .andExpect(jsonPath("$.settings.nightStart").value("22:00"));
  }

  /** 공통 도면 파일을 그대로 올리면(_comment 포함) 조회 결과가 파일 내용과 같다(_comment, 서버가 더한 항목 제외) */
  @Test
  void commonLayoutFileRoundTrips() throws Exception {
    String ward = newWard();
    ObjectNode file = (ObjectNode) objectMapper.readTree(Files.readString(COMMON_LAYOUT));
    file.put("configVersion", "lab-" + UUID.randomUUID());

    String body =
        register(ward, file.toString())
            .andExpect(status().isOk())
            .andReturn()
            .getResponse()
            .getContentAsString();
    JsonNode saved = objectMapper.readTree(body);

    for (String key : file.propertyNames()) {
      if (!key.equals("_comment")) {
        assertThat(canonical(saved.get(key))).as(key).isEqualTo(canonical(file.get(key)));
      }
    }
  }

  @Test
  void wardListShowsActiveVersion() throws Exception {
    String ward = newWard();
    mockMvc
        .perform(get("/api/wards"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$[?(@.wardId == 'ward-3')].configVersion").value("lab-2026-11-09-v4"))
        .andExpect(jsonPath("$[?(@.wardId == 'ward-3')].name").value("3병동"))
        .andExpect(jsonPath("$[*].wardId", hasItem(ward)));
  }

  @Test
  void registeredLayoutBecomesActiveWithDefaultSettings() throws Exception {
    String ward = newWard();
    String version = newVersion();
    register(ward, layout(version))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configVersion").value(version))
        .andExpect(jsonPath("$.zones[*].id", contains("room-1", "hall")))
        .andExpect(jsonPath("$.plan").doesNotExist())
        .andExpect(jsonPath("$.settings.bedRadiusM").value(1.5))
        .andExpect(jsonPath("$.settings.approachRadiusM").value(3.0));

    mockMvc
        .perform(get("/api/wards/" + ward + "/layout"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configVersion").value(version))
        .andExpect(jsonPath("$.zones[0].roomName").value("301호"))
        .andExpect(jsonPath("$.beds[0].bedNo").value(1))
        .andExpect(jsonPath("$.doors[0].a", contains(10.0, 0.0)))
        .andExpect(jsonPath("$.walls[0].id").value("w1"))
        .andExpect(jsonPath("$.anchors[0].y").value(1.9));
  }

  /** 위치 서버가 파일의 버전을 싣으므로 서버가 버전을 지어 주지 않는다 */
  @Test
  void configVersionIsRequired() throws Exception {
    String ward = newWard();
    register(ward, layout("").replace("\"configVersion\": \"\",", ""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    assertThat(versionsOf(ward)).isZero();
  }

  @Test
  void reRegisteringKeepsOldVersionAndPreviousSettings() throws Exception {
    String ward = newWard();
    register(
            ward,
            withSettings(layout(newVersion()), "{\"bedRadiusM\": 2.0, \"nightStart\": \"21:00\"}"))
        .andExpect(status().isOk());
    String second = newVersion();
    register(ward, withSettings(layout(second), "{\"nightStart\": \"23:00\"}"))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configVersion").value(second))
        .andExpect(jsonPath("$.settings.bedRadiusM").value(2.0))
        .andExpect(jsonPath("$.settings.nightStart").value("23:00"));

    assertThat(versionsOf(ward)).isEqualTo(2);
    assertThat(activeVersionsOf(ward)).isEqualTo(1);
  }

  /** 설정값만 바꾸면 <도면 버전>-s<번호>. 도면을 다시 올리면 번호는 새 도면 버전에서 다시 센다 */
  @Test
  void changingSettingsCreatesSettingsVersionOfSameGeometry() throws Exception {
    String ward = newWard();
    String version = newVersion();
    register(ward, layout(version)).andExpect(status().isOk());

    updateSettings(ward, "{\"bedRadiusM\": 1.2, \"nightEnd\": \"07:00\"}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configVersion").value(version + "-s1"))
        .andExpect(jsonPath("$.settings.bedRadiusM").value(1.2))
        .andExpect(jsonPath("$.settings.nightEnd").value("07:00"))
        .andExpect(jsonPath("$.settings.nightStart").value("22:00"))
        .andExpect(jsonPath("$.zones[*].id", contains("room-1", "hall")))
        .andExpect(jsonPath("$.beds[0].id").value("bed-1"));
    updateSettings(ward, "{\"approachRadiusM\": 4.0}")
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.configVersion").value(version + "-s2"))
        .andExpect(jsonPath("$.settings.bedRadiusM").value(1.2));

    mockMvc
        .perform(get("/api/wards/" + ward + "/layout"))
        .andExpect(jsonPath("$.configVersion").value(version + "-s2"));

    String next = newVersion();
    register(ward, layout(next)).andExpect(status().isOk());
    updateSettings(ward, "{\"bedRadiusM\": 1.0}")
        .andExpect(jsonPath("$.configVersion").value(next + "-s1"));
  }

  /** 야간 시작과 끝이 같으면 "야간 없음"인지 "하루 종일"인지 알 수 없어 거절한다. 기존 값과 합친 뒤에 본다 */
  @Test
  void sameNightStartAndEndIsRejected() throws Exception {
    String ward = newWard();
    register(
            ward,
            withSettings(
                layout(newVersion()), "{\"nightStart\": \"07:00\", \"nightEnd\": \"07:00\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("WARD_LAYOUT_INVALID"));
    assertThat(versionsOf(ward)).isZero();

    register(ward, layout(newVersion())).andExpect(status().isOk());
    // 기존 nightEnd 06:00 과 같아진다
    updateSettings(ward, "{\"nightStart\": \"06:00\"}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("WARD_LAYOUT_INVALID"));
    assertThat(versionsOf(ward)).isEqualTo(1);
  }

  @Test
  void existingVersionIsRejected() throws Exception {
    String ward = newWard();
    register(ward, layout("lab-2026-11-09-v4"))
        .andExpect(status().isConflict())
        .andExpect(jsonPath("$.code").value("WARD_LAYOUT_VERSION_DUPLICATED"));
    assertThat(versionsOf(ward)).isZero();
  }

  @Test
  void inconsistentLayoutIsRejectedWithReasons() throws Exception {
    String ward = newWard();
    String broken =
        layout(newVersion())
            .replace("\"zoneId\": \"room-1\"", "\"zoneId\": \"room-9\"")
            .replace("[[0, 0], [10, 0], [10, 2], [0, 2]]", "[[0, 0], [10, 0]]")
            .replace("\"id\": \"hall\"", "\"id\": \"room-1\"");
    register(ward, broken)
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("WARD_LAYOUT_INVALID"))
        .andExpect(jsonPath("$.details", hasItem("bed bed-1 의 zoneId room-9 가 구역에 없습니다.")))
        .andExpect(jsonPath("$.details", hasItem("zone ID room-1 가 중복입니다.")))
        .andExpect(jsonPath("$.details", hasItem("zone room-1 의 polygon 은 꼭짓점 3개 이상입니다.")));
    assertThat(versionsOf(ward)).isZero();
  }

  @Test
  void malformedFieldsAreRejected() throws Exception {
    String ward = newWard();
    register(ward, layout(newVersion()).replace("\"kind\": \"room\"", "\"kind\": \"BED\""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    register(ward, "{\"configVersion\": \"%s\", \"zones\": []}".formatted(newVersion()))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    register(ward, layout(newVersion()).replaceFirst("\\{", "{\"unit\": \"cm\","))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    register(ward, withSettings(layout(newVersion()), "{\"nightStart\": \"25:00\"}"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"));
    assertThat(versionsOf(ward)).isZero();
  }

  /** 키 오타가 조용히 빠진 채 저장되지 않게 _comment 말고는 모르는 키를 거절한다 */
  @Test
  void unknownKeysAreRejected() throws Exception {
    String ward = newWard();
    register(
            ward,
            layout(newVersion())
                .replaceFirst("\\{", "{\"mapTransfrom\": {\"tx\": 0, \"ty\": 0, \"rotDeg\": 0},"))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
        .andExpect(jsonPath("$.details[0]").value("모르는 키입니다: mapTransfrom"));
    register(ward, layout(newVersion()).replace("\"label\": \"301호\"", "\"lable\": \"301호\""))
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
        .andExpect(jsonPath("$.details[0]").value("모르는 키입니다: zones[0].lable"));
    updateSettings(ward, "{\"bedRadius\": 1.0}")
        .andExpect(status().isBadRequest())
        .andExpect(jsonPath("$.code").value("COMMON_INVALID_REQUEST"))
        .andExpect(jsonPath("$.details[0]").value("모르는 키입니다: bedRadius"));
    assertThat(versionsOf(ward)).isZero();
  }

  /** 등록·설정값 변경은 자기 병동 수간호사만. 조회는 막지 않는다 */
  @Test
  void onlyHeadNurseOfTheWardCanChangeLayout() throws Exception {
    String ward = newWard();
    String body = layout(newVersion());
    mockMvc
        .perform(
            put("/api/wards/" + ward + "/layout")
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isUnauthorized())
        .andExpect(jsonPath("$.code").value("COMMON_UNAUTHORIZED"));
    register(ward, body, token("NURSE", ward))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    register(ward, body, token("HEAD_NURSE", "ward-2"))
        .andExpect(status().isForbidden())
        .andExpect(jsonPath("$.code").value("COMMON_FORBIDDEN"));
    mockMvc
        .perform(
            patch("/api/wards/ward-3/layout/settings")
                .header("Authorization", token("HEAD_NURSE", "ward-2"))
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"bedRadiusM\": 1.0}"))
        .andExpect(status().isForbidden());
    assertThat(versionsOf(ward)).isZero();

    register(ward, body, token("HEAD_NURSE", ward)).andExpect(status().isOk());
  }

  @Test
  void wardWithoutLayoutAndUnknownWard() throws Exception {
    String ward = newWard();
    mockMvc
        .perform(get("/api/wards/" + ward + "/layout"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("WARD_LAYOUT_NOT_FOUND"));
    updateSettings(ward, "{\"bedRadiusM\": 1.0}")
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("WARD_LAYOUT_NOT_FOUND"));
    mockMvc
        .perform(get("/api/wards/ward-9/layout"))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("WARD_NOT_FOUND"));
    register("ward-9", layout(newVersion()))
        .andExpect(status().isNotFound())
        .andExpect(jsonPath("$.code").value("WARD_NOT_FOUND"));
  }

  private ResultActions register(String ward, String body) throws Exception {
    return register(ward, body, token("HEAD_NURSE", ward));
  }

  private ResultActions register(String ward, String body, String authorization) throws Exception {
    return mockMvc.perform(
        put("/api/wards/" + ward + "/layout")
            .header("Authorization", authorization)
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private ResultActions updateSettings(String ward, String body) throws Exception {
    return mockMvc.perform(
        patch("/api/wards/" + ward + "/layout/settings")
            .header("Authorization", token("HEAD_NURSE", ward))
            .contentType(MediaType.APPLICATION_JSON)
            .content(body));
  }

  private String token(String role, String ward) {
    return "Bearer "
        + tokenService
            .issue(new NurseRef("H-001", "수간호사", role, ward, Shift.DAY), Instant.now())
            .value();
  }

  private static String layout(String configVersion) {
    return LAYOUT.formatted(configVersion);
  }

  private static String newVersion() {
    return "lab-test-" + UUID.randomUUID().toString().substring(0, 8);
  }

  private static String withSettings(String layout, String settings) {
    return layout.replaceFirst("\\{", "{\"settings\": " + settings + ",");
  }

  /** 비교용 값. 숫자는 double(파일의 0 과 응답의 0.0 을 같게), _comment·null 값 필드는 뺀다 */
  private static Object canonical(JsonNode node) {
    if (node == null || node.isNull()) {
      return null;
    }
    if (node.isNumber()) {
      return node.asDouble();
    }
    if (node.isArray()) {
      List<Object> list = new ArrayList<>();
      node.forEach(item -> list.add(canonical(item)));
      return list;
    }
    if (node.isObject()) {
      Map<String, Object> map = new TreeMap<>();
      for (String key : node.propertyNames()) {
        Object value = canonical(node.get(key));
        if (!key.equals("_comment") && value != null) {
          map.put(key, value);
        }
      }
      return map;
    }
    return node.asString();
  }

  private String newWard() {
    String code = "test-" + UUID.randomUUID().toString().substring(0, 8);
    jdbcTemplate.update("INSERT INTO ward (code, name) VALUES (?, ?)", code, code);
    return code;
  }

  private int versionsOf(String ward) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM layout_version v JOIN ward w ON w.id = v.ward_id WHERE w.code = ?",
        Integer.class,
        ward);
  }

  private int activeVersionsOf(String ward) {
    return jdbcTemplate.queryForObject(
        "SELECT count(*) FROM layout_version v JOIN ward w ON w.id = v.ward_id"
            + " WHERE w.code = ? AND v.active",
        Integer.class,
        ward);
  }
}

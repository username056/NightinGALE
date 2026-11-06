package com.ssafy.nightingale.fall;

import static com.ssafy.nightingale.fall.SensorBatchJson.batch;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.springframework.security.test.web.servlet.setup.SecurityMockMvcConfigurers.springSecurity;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.ssafy.nightingale.TestcontainersConfiguration;
import com.ssafy.nightingale.fall.dto.SensorBatchRequest.UwbRange;
import com.ssafy.nightingale.fall.service.UwbDebugRelay.UwbRangePayload;
import com.ssafy.nightingale.realtime.MessageTypes;
import com.ssafy.nightingale.realtime.WardSocketHandler;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.context.WebApplicationContext;

/** FD-01 의 선택 필드 uwb: 받아도 가속도 저장은 그대로이고, uwb-debug 가 켜져 있으면 병동으로 uwb.range 를 보낸다. */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(properties = "nightingale.fall.uwb-debug=true")
@ActiveProfiles("test")
class UwbDebugRelayTest {

  private static final String PATH = "/api/internal/sensor-batches";
  private static final String GATEWAY_KEY = "test-gateway-service-key";
  private static final String TAG = "patient-tag-01";

  @Autowired private WebApplicationContext context;
  // 실제 병동 WebSocket 처리기를 감싸 broadcast 호출만 확인한다(RealtimePublisher 구현이 이 빈 하나라 통째로 바꾸면 WebSocket 설정이
  // 깨진다)
  @MockitoSpyBean private WardSocketHandler realtimePublisher;

  @Test
  void rangesAreRelayedToTheTagsWardAndSamplesAreStillStored() throws Exception {
    MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    String body =
        batch(TAG, UUID.randomUUID().toString(), 1, 25)
            .replace(
                "\"battery\": 87,",
                "\"battery\": 87, \"uwb\": [{\"ms\": 1000, \"status\": 0, \"distanceCm\": 88},"
                    + " {\"ms\": 1200, \"status\": 33, \"distanceCm\": 65535}],");

    mockMvc
        .perform(
            post(PATH)
                .header("X-Service-Key", GATEWAY_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.results[0].status").value("STORED"))
        .andExpect(jsonPath("$.results[0].inserted").value(25));

    ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
    verify(realtimePublisher).broadcast(anyString(), eq(MessageTypes.UWB_RANGE), payload.capture());
    UwbRangePayload p = (UwbRangePayload) payload.getValue();
    assertThat(p.anchorId()).isEqualTo("c33-01");
    assertThat(p.tagId()).isEqualTo(TAG);
    assertThat(p.gatewayId()).isEqualTo("c33-01");
    assertThat(p.ranges())
        .containsExactly(new UwbRange(1000L, 0, 88), new UwbRange(1200L, 33, 65535));
  }

  @Test
  void batchWithoutRangesSendsNothing() throws Exception {
    MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    mockMvc
        .perform(
            post(PATH)
                .header("X-Service-Key", GATEWAY_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(batch(TAG, UUID.randomUUID().toString(), 1, 10)))
        .andExpect(status().isOk());

    verify(realtimePublisher, never()).broadcast(anyString(), eq(MessageTypes.UWB_RANGE), any());
  }

  @Test
  void anchorRangesAreSplitPerAnchorAndUnknownTagIsSkipped() throws Exception {
    MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    String body =
        """
        {"gatewayId": "c33-anchor-b", "ranges": [
          {"anchorId": "B", "tagId": "patient-tag-01", "ms": 1000, "status": 0, "distanceCm": 310},
          {"anchorId": "C", "tagId": "patient-tag-01", "ms": 900, "status": 0, "distanceCm": 198},
          {"anchorId": "B", "tagId": "patient-tag-01", "ms": 1200, "status": 0, "distanceCm": 312},
          {"anchorId": "B", "tagId": "no-such-tag", "ms": 1200, "status": 0, "distanceCm": 1}]}
        """;

    mockMvc
        .perform(
            post("/api/internal/uwb-ranges")
                .header("X-Service-Key", GATEWAY_KEY)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body))
        .andExpect(status().isOk())
        .andExpect(jsonPath("$.accepted").value(4));

    ArgumentCaptor<Object> payload = ArgumentCaptor.forClass(Object.class);
    verify(realtimePublisher, times(2))
        .broadcast(eq("ward-3"), eq(MessageTypes.UWB_RANGE), payload.capture());
    UwbRangePayload b = (UwbRangePayload) payload.getAllValues().get(0);
    UwbRangePayload c = (UwbRangePayload) payload.getAllValues().get(1);
    assertThat(b.anchorId()).isEqualTo("B");
    assertThat(b.gatewayId()).isEqualTo("c33-anchor-b");
    assertThat(b.ranges())
        .containsExactly(new UwbRange(1000L, 0, 310), new UwbRange(1200L, 0, 312));
    assertThat(c.anchorId()).isEqualTo("C");
    assertThat(c.ranges()).containsExactly(new UwbRange(900L, 0, 198));
  }

  @Test
  void anchorRangesNeedGatewayKey() throws Exception {
    MockMvc mockMvc = MockMvcBuilders.webAppContextSetup(context).apply(springSecurity()).build();
    mockMvc
        .perform(
            post("/api/internal/uwb-ranges")
                .contentType(MediaType.APPLICATION_JSON)
                .content(
                    "{\"gatewayId\": \"x\", \"ranges\": [{\"anchorId\": \"A\", \"tagId\":"
                        + " \"patient-tag-01\", \"ms\": 1, \"status\": 0, \"distanceCm\": 1}]}"))
        .andExpect(status().isUnauthorized());
  }
}

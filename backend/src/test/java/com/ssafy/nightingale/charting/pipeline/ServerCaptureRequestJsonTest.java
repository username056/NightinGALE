package com.ssafy.nightingale.charting.pipeline;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.charting.TemplateType;
import com.ssafy.nightingale.charting.dto.ServerCaptureRequest;
import com.ssafy.nightingale.charting.dto.TranscriptionResponse;
import java.util.List;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class ServerCaptureRequestJsonTest {

  /** 앱 CaptureQueue.handleServerPipeline + CaptureRestore.captureBody 가 만드는 본문 모양 */
  @Test
  void readsAppBody() {
    String body =
        """
        {"capturedAt":"2026-11-21T05:00:00Z",
         "speakerTurns":[{"start":0.0,"end":1.8,"cluster":0},{"start":1.9,"end":4.0,"cluster":1}],
         "nurseSimilarity":{"0":0.72,"1":0.1},
         "clientCaptureId":"3c1f2e4d-5a6b-4c7d-8e9f-0a1b2c3d4e5f","templateType":"ROUNDING",
         "candidateTagIds":["patient-tag-01"],"alertId":null,
         "audio":{"audioAssetId":"0f8e2c4a-6a7b-4c1d-9e2f-3b4a5c6d7e8f"}}
        """;
    ServerCaptureRequest r = new ObjectMapper().readValue(body, ServerCaptureRequest.class);
    assertThat(r.templateType()).isEqualTo(TemplateType.ROUNDING);
    assertThat(r.speakerTurns()).hasSize(2);
    assertThat(r.nurseSimilarity()).containsEntry(0, 0.72);
    assertThat(r.isAlertIdMatchingTemplate()).isTrue();
  }

  @Test
  void toSegments_clampsToDurationAndAddsTokenMarker() {
    TranscriptionResponse stt =
        new TranscriptionResponse(
            "whisper-1",
            6.0,
            List.of(
                new TranscriptionResponse.Segment(
                    0.0, 5.5, "어디 아프세요", List.of(new TranscriptionResponse.Word(0.0, 0.5, "어디"))),
                new TranscriptionResponse.Segment(5.2, 6.0, "끝", List.of())));
    List<SpeechSegment> segs = ServerCaptureService.toSegments(stt, 5000);
    assertThat(segs).hasSize(1);
    assertThat(segs.get(0).end()).isLessThan(5.0);
    assertThat(segs.get(0).tokens().get(0).piece()).isEqualTo("▁어디");
  }
}

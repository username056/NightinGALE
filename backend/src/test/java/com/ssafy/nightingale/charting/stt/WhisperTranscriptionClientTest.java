package com.ssafy.nightingale.charting.stt;

import static org.assertj.core.api.Assertions.assertThat;

import com.ssafy.nightingale.charting.dto.TranscriptionResponse;
import com.sun.net.httpserver.Headers;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.ObjectMapper;

class WhisperTranscriptionClientTest {

  private final ObjectMapper mapper = new ObjectMapper();

  @Test
  void transcribe_sendsContentLengthNotChunkedBecauseGmsFailsOnChunked() throws Exception {
    var headers = new AtomicReference<Headers>();
    HttpServer server = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
    server.createContext(
        "/v1/audio/transcriptions",
        ex -> {
          headers.set(ex.getRequestHeaders());
          ex.getRequestBody().readAllBytes();
          byte[] ok = "{\"segments\":[]}".getBytes(StandardCharsets.UTF_8);
          ex.getResponseHeaders().add("Content-Type", "application/json");
          ex.sendResponseHeaders(200, ok.length);
          ex.getResponseBody().write(ok);
          ex.close();
        });
    server.start();
    try {
      var client =
          new WhisperTranscriptionClient(
              mapper,
              "http://127.0.0.1:" + server.getAddress().getPort() + "/v1",
              "k",
              "whisper-1",
              Duration.ofSeconds(5),
              "용어");
      client.transcribe(new byte[] {1, 2, 3}, "audio.m4a");
    } finally {
      server.stop(0);
    }

    assertThat(headers.get().getFirst("Transfer-Encoding")).isNull();
    assertThat(Long.parseLong(headers.get().getFirst("Content-Length"))).isPositive();
  }

  @Test
  void form_hasNoArrayFieldsBecauseGmsRejectsThem() {
    var form = WhisperTranscriptionClient.form(new byte[] {1}, "a.m4a", "whisper-1", "용어");

    assertThat(form.keySet()).noneMatch(k -> k.endsWith("[]"));
    assertThat(form.values()).allSatisfy(v -> assertThat(v).hasSize(1));
    assertThat(form.getFirst("response_format")).isEqualTo("verbose_json");
    assertThat(form.getFirst("prompt")).isEqualTo("용어");
  }

  @Test
  void parse_assignsWordsToSegmentsAndDropsHallucinations() {
    String json =
        """
        {"duration": 12.0,
         "segments": [
           {"start":0.0,"end":2.0,"text":" 어디가 불편하세요?","no_speech_prob":0.01,"avg_logprob":-0.2,"compression_ratio":1.1},
           {"start":2.5,"end":5.0,"text":" 머리가 아파요","no_speech_prob":0.02,"avg_logprob":-0.3,"compression_ratio":1.0},
           {"start":6.0,"end":9.0,"text":" 시청해 주셔서 감사합니다.","no_speech_prob":0.1,"avg_logprob":-0.4,"compression_ratio":1.0},
           {"start":9.0,"end":12.0,"text":" 음","no_speech_prob":0.9,"avg_logprob":-1.5,"compression_ratio":1.0}
         ],
         "words": [
           {"word":"어디가","start":0.0,"end":0.6},{"word":"불편하세요?","start":0.7,"end":1.8},
           {"word":"머리가","start":2.5,"end":3.2},{"word":"아파요","start":3.3,"end":4.6},
           {"word":"시청해","start":6.0,"end":6.5}
         ]}
        """;
    TranscriptionResponse r = WhisperTranscriptionClient.parse(mapper.readTree(json), "whisper-1");

    assertThat(r.durationSec()).isEqualTo(12.0);
    assertThat(r.segments())
        .extracting(TranscriptionResponse.Segment::text)
        .containsExactly("어디가 불편하세요?", "머리가 아파요");
    assertThat(r.segments().get(0).words())
        .extracting(TranscriptionResponse.Word::word)
        .containsExactly("어디가", "불편하세요?");
    assertThat(r.segments().get(1).words())
        .extracting(TranscriptionResponse.Word::word)
        .containsExactly("머리가", "아파요");
  }

  @Test
  void parse_withoutWords_keepsSegmentsWithEmptyWords() {
    String json =
        """
        {"segments":[{"start":1.0,"end":2.0,"text":"네"}]}
        """;
    TranscriptionResponse r = WhisperTranscriptionClient.parse(mapper.readTree(json), "whisper-1");
    assertThat(r.durationSec()).isNull();
    assertThat(r.segments()).hasSize(1);
    assertThat(r.segments().get(0).words()).isEmpty();
  }
}

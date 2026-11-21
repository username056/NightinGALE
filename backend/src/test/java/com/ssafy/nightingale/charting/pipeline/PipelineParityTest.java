package com.ssafy.nightingale.charting.pipeline;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assumptions.assumeTrue;

import com.ssafy.nightingale.charting.dto.UtteranceDto;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/** ai/stt-eval/parity 공용 벡터로 speech-core·Python 과 같은 결과를 내는지 본다. */
class PipelineParityTest {

  private static final Path PARITY = Path.of("..", "ai", "stt-eval", "parity");
  private final ObjectMapper mapper = new ObjectMapper();

  private JsonNode load(String name) throws Exception {
    Path p = PARITY.resolve(name);
    assumeTrue(Files.exists(p), "parity 벡터 없음: " + p.toAbsolutePath());
    return mapper.readTree(Files.readString(p));
  }

  private static SpeechSegment segment(JsonNode s) {
    List<SpeechSegment.Token> tokens = new ArrayList<>();
    for (JsonNode t : s.path("tokens")) {
      tokens.add(new SpeechSegment.Token(t.get(0).asDouble(), t.get(1).asString()));
    }
    JsonNode c = s.path("cluster");
    return new SpeechSegment(
        s.path("start").asDouble(),
        s.path("end").asDouble(),
        s.path("text").asString(""),
        c.isMissingNode() || c.isNull() ? null : c.asInt(),
        tokens);
  }

  @Test
  void mergeCases() throws Exception {
    for (JsonNode c : load("merge_cases.json").path("cases")) {
      List<SpeechSegment> stt = new ArrayList<>();
      c.path("stt").forEach(s -> stt.add(segment(s)));
      List<SpeechSegment> diar = new ArrayList<>();
      c.path("diar").forEach(s -> diar.add(segment(s)));
      List<SpeechSegment> got = SegmentMerge.attachClusters(stt, diar);
      JsonNode exp = c.path("expected");
      assertThat(got).as(c.path("name").asString()).hasSize(exp.size());
      for (int i = 0; i < exp.size(); i++) {
        JsonNode e = exp.get(i);
        SpeechSegment g = got.get(i);
        String name = c.path("name").asString() + "#" + i;
        assertThat(g.start()).as(name).isEqualTo(e.path("start").asDouble());
        assertThat(g.end()).as(name).isEqualTo(e.path("end").asDouble());
        assertThat(g.text()).as(name).isEqualTo(e.path("text").asString());
        assertThat(g.cluster()).as(name).isEqualTo(e.path("cluster").asInt());
      }
    }
  }

  private static double cosine(JsonNode a, JsonNode b) {
    double dot = 0, na = 0, nb = 0;
    for (int i = 0; i < a.size(); i++) {
      double x = a.get(i).asDouble(), y = b.get(i).asDouble();
      dot += x * y;
      na += x * x;
      nb += y * y;
    }
    return dot / (Math.sqrt(na) * Math.sqrt(nb) + 1e-12);
  }

  @Test
  void dialogueCaptureCases() throws Exception {
    int checked = 0;
    for (JsonNode c : load("capture_cases.json").path("cases")) {
      if (!"DIALOGUE".equals(c.path("mode").asString())) {
        continue;
      }
      String name = c.path("name").asString();
      List<SpeechSegment> segs = new ArrayList<>();
      c.path("segments").forEach(s -> segs.add(segment(s)));
      Map<Integer, Double> sims = new LinkedHashMap<>();
      JsonNode nurse = c.path("nurseEmbedding");
      if (!nurse.isMissingNode()) {
        c.path("clusterEmbeddings")
            .properties()
            .forEach(e -> sims.put(Integer.parseInt(e.getKey()), cosine(e.getValue(), nurse)));
      }
      RoleAssigner.Assignment a = RoleAssigner.assign(segs, sims, RoleAssigner.DEFAULT_THRESHOLD);
      List<UtteranceDto> got = UtteranceBuilder.convert(segs, a);
      JsonNode exp = c.path("expected");
      if (exp.has("error")) {
        assertThat(got).as(name).isEmpty();
        checked++;
        continue;
      }
      JsonNode us = exp.path("capture").path("utterances");
      assertThat(got).as(name).hasSize(us.size());
      for (int i = 0; i < us.size(); i++) {
        JsonNode e = us.get(i);
        UtteranceDto g = got.get(i);
        assertThat(g.sequence()).as(name).isEqualTo(e.path("sequence").asInt());
        assertThat(g.speakerLabel()).as(name).isEqualTo(e.path("speakerLabel").asString());
        assertThat(g.speaker().name()).as(name).isEqualTo(e.path("speaker").asString());
        assertThat(g.text()).as(name).isEqualTo(e.path("text").asString());
        assertThat(g.startMs()).as(name).isEqualTo(e.path("startMs").asLong());
        assertThat(g.endMs()).as(name).isEqualTo(e.path("endMs").asLong());
      }
      boolean expLow = exp.path("lowConfidenceSpeakerIndexes").size() > 0;
      assertThat(a.lowConfidence()).as(name).isEqualTo(expLow);
      checked++;
    }
    assertThat(checked).isGreaterThan(3);
  }
}

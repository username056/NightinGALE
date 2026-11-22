package com.ssafy.nightingale.charting.stt;

import com.ssafy.nightingale.charting.dto.TranscriptionResponse;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.client.BufferingClientHttpRequestFactory;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.util.StringUtils;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.ObjectMapper;

/**
 * GMS(OpenAI 호환 프록시)의 /audio/transcriptions 로 음성 전체를 전사한다.
 *
 * <ul>
 *   <li>verbose_json + 구간 시각. 화자 분리와 합치려면 시각이 필요해 whisper-1 을 쓴다(gpt-4o-transcribe 는 시각 없음)
 *   <li>단어 시각은 받지 못한다. GMS 는 timestamp_granularities[] 를 넣으면 500, 배열이 아닌 꼴은 무시한다(2026-11-22 확인).
 *       단어가 없으면 화자는 구간 단위로 붙는다(SegmentMerge). 응답에 words 가 오면 그대로 쓴다
 *   <li>요청은 Content-Length 를 붙여 보낸다. GMS 는 chunked 본문을 OpenAI 로 제대로 넘기지 못해 400(Cloudflare)이 난다
 *   <li>Whisper 가 무음·잡음에서 지어내는 문장을 걸러 낸다({@link #filter})
 *   <li>채팅용 spring.ai.openai.timeout(20s)과 따로 제한시간을 둔다. 30분 녹음은 수십 초 걸릴 수 있다
 *   <li>로그에 음성·전사 원문을 남기지 않는다
 * </ul>
 */
@Slf4j
@Component
public class WhisperTranscriptionClient {

  /** Whisper 가 무음·잡음에서 자주 지어내는 한국어 문장(유튜브 자막 학습 흔적) */
  static final Pattern HALLUCINATION =
      Pattern.compile(
          "(시청\\s*해\\s*주셔서\\s*감사합니다|구독과\\s*좋아요|좋아요와\\s*구독|다음\\s*영상에서\\s*만나요"
              + "|MBC\\s*뉴스|KBS\\s*뉴스|SBS\\s*뉴스|자막\\s*제공|한글\\s*자막|끝까지\\s*시청)");

  private final RestClient restClient;
  private final ObjectMapper objectMapper;
  private final String apiKey;
  private final String model;
  private final String prompt;

  public WhisperTranscriptionClient(
      ObjectMapper objectMapper,
      @Value("${spring.ai.openai.base-url}") String baseUrl,
      @Value("${spring.ai.openai.api-key:}") String apiKey,
      @Value("${nightingale.stt.model:whisper-1}") String model,
      @Value("${nightingale.stt.timeout:120s}") Duration timeout,
      @Value("${nightingale.stt.prompt:}") String prompt) {
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(Duration.ofSeconds(10));
    factory.setReadTimeout(timeout);
    // 본문을 모아 Content-Length 로 보낸다. chunked 로 보내면 GMS 가 OpenAI 로 넘길 때 Cloudflare 가 400 을
    // 낸다(2026-11-22)
    this.restClient =
        RestClient.builder()
            .baseUrl(baseUrl)
            .requestFactory(new BufferingClientHttpRequestFactory(factory))
            .build();
    this.objectMapper = objectMapper;
    this.apiKey = apiKey;
    this.model = model;
    this.prompt = prompt;
  }

  /**
   * @param fileName 확장자로 형식을 알린다(예: audio.m4a)
   * @throws TranscriptionException 호출·응답 해석 실패
   */
  public TranscriptionResponse transcribe(byte[] audio, String fileName) {
    MultiValueMap<String, Object> form = form(audio, fileName, model, prompt);
    String body;
    try {
      body =
          restClient
              .post()
              .uri("/audio/transcriptions")
              .header(HttpHeaders.AUTHORIZATION, "Bearer " + apiKey)
              .contentType(MediaType.MULTIPART_FORM_DATA)
              .body(form)
              .retrieve()
              .body(String.class);
    } catch (RestClientException e) {
      throw new TranscriptionException("STT 호출 실패: " + e.getClass().getSimpleName(), e);
    }
    try {
      return parse(objectMapper.readTree(body), model);
    } catch (JacksonException | IllegalArgumentException | NullPointerException e) {
      throw new TranscriptionException("STT 응답 형식 오류", e);
    }
  }

  /** /audio/transcriptions 요청 본문. GMS 는 같은 이름 필드가 둘 이상이거나 이름이 [] 로 끝나면 거절한다 */
  static MultiValueMap<String, Object> form(
      byte[] audio, String fileName, String model, String prompt) {
    MultiValueMap<String, Object> form = new LinkedMultiValueMap<>();
    form.add(
        "file",
        new ByteArrayResource(audio) {
          @Override
          public String getFilename() {
            return fileName;
          }
        });
    form.add("model", model);
    form.add("language", "ko");
    form.add("response_format", "verbose_json");
    // timestamp_granularities[] 는 넣지 않는다. GMS 는 배열 필드를 받지 않아 500("Arrays are not supported")을 낸다
    form.add("temperature", "0");
    if (StringUtils.hasText(prompt)) {
      form.add("prompt", prompt);
    }
    return form;
  }

  /** verbose_json → 구간 목록. 최상위 words 를 시각으로 구간에 나눠 담는다. */
  static TranscriptionResponse parse(JsonNode root, String model) {
    JsonNode wordsNode = root.path("words");
    List<TranscriptionResponse.Word> words = new ArrayList<>();
    for (JsonNode w : wordsNode) {
      String text = w.path("word").asString("").trim();
      if (!text.isEmpty()) {
        words.add(
            new TranscriptionResponse.Word(
                w.path("start").asDouble(), w.path("end").asDouble(), text));
      }
    }
    List<Raw> raws = new ArrayList<>();
    for (JsonNode s : root.path("segments")) {
      raws.add(
          new Raw(
              s.path("start").asDouble(),
              s.path("end").asDouble(),
              s.path("text").asString(""),
              s.path("no_speech_prob").asDouble(0),
              s.path("avg_logprob").asDouble(0),
              s.path("compression_ratio").asDouble(0)));
    }
    Double duration = root.has("duration") ? root.path("duration").asDouble() : null;
    return new TranscriptionResponse(model, duration, filter(raws, words));
  }

  /** 모델이 낸 구간 하나(거르기 전) */
  record Raw(
      double start,
      double end,
      String text,
      double noSpeechProb,
      double avgLogprob,
      double compressionRatio) {}

  /**
   * 지어낸 구간을 버리고 단어를 구간에 붙인다.
   *
   * <ul>
   *   <li>Whisper 자체 규칙: no_speech_prob &gt; 0.6 이고 avg_logprob &lt; -1 이면 무음
   *   <li>compression_ratio &gt; 2.4: 같은 말 반복 루프
   *   <li>{@link #HALLUCINATION} 문장
   *   <li>단어는 시작 시각이 [구간 시작, 다음 구간 시작) 안에 들면 그 구간 것. 버린 구간의 단어도 버린다
   * </ul>
   */
  static List<TranscriptionResponse.Segment> filter(
      List<Raw> raws, List<TranscriptionResponse.Word> words) {
    List<TranscriptionResponse.Segment> out = new ArrayList<>();
    for (int i = 0; i < raws.size(); i++) {
      Raw r = raws.get(i);
      String text = r.text().trim().replaceAll("\\s+", " ");
      boolean silent = r.noSpeechProb() > 0.6 && r.avgLogprob() < -1.0;
      boolean loop = r.compressionRatio() > 2.4;
      if (text.isEmpty() || silent || loop || HALLUCINATION.matcher(text).find()) {
        continue;
      }
      double from = r.start();
      double until = i + 1 < raws.size() ? raws.get(i + 1).start() : Double.MAX_VALUE;
      List<TranscriptionResponse.Word> mine = new ArrayList<>();
      for (TranscriptionResponse.Word w : words) {
        if (w.start() >= from - 0.05 && w.start() < until - 0.05) {
          mine.add(w);
        }
      }
      out.add(new TranscriptionResponse.Segment(r.start(), r.end(), text, List.copyOf(mine)));
    }
    return out;
  }

  /** STT 호출·응답 해석 실패 */
  public static class TranscriptionException extends RuntimeException {
    public TranscriptionException(String message, Throwable cause) {
      super(message, cause);
    }
  }
}

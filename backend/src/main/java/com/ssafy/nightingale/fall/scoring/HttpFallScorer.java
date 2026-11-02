package com.ssafy.nightingale.fall.scoring;

import com.ssafy.nightingale.common.config.NightingaleProperties;
import java.util.Optional;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

/**
 * 낙상 AI 서버의 {@code POST /v1/score}(FD-02) 호출.
 *
 * <p>AI 서버가 죽으면 0.2초마다 실패하므로 로그는 실패가 시작될 때와 회복될 때만 남긴다.
 */
@Slf4j
@Component
public class HttpFallScorer implements FallScorer {

  private final RestClient restClient;
  private volatile boolean failing;

  public HttpFallScorer(NightingaleProperties props) {
    NightingaleProperties.Fall fall = props.fall();
    if (fall.aiBaseUrl() == null || fall.aiBaseUrl().isBlank()) {
      log.info("nightingale.fall.ai-base-url is empty, accel is stored without fall scoring");
      this.restClient = null;
      return;
    }
    SimpleClientHttpRequestFactory factory = new SimpleClientHttpRequestFactory();
    factory.setConnectTimeout(fall.aiConnectTimeout());
    factory.setReadTimeout(fall.aiReadTimeout());
    this.restClient =
        RestClient.builder().baseUrl(fall.aiBaseUrl()).requestFactory(factory).build();
  }

  @Override
  public boolean enabled() {
    return restClient != null;
  }

  @Override
  public Optional<WindowScore> score(ScoreRequest request) {
    if (restClient == null) {
      return Optional.empty();
    }
    try {
      WindowScore score =
          restClient.post().uri("/v1/score").body(request).retrieve().body(WindowScore.class);
      if (score == null || score.score() == null || score.threshold() == null) {
        markFailing(request.tagId(), "response without score or threshold");
        return Optional.empty();
      }
      if (failing) {
        failing = false;
        log.info("fall AI scoring recovered");
      }
      return Optional.of(score);
    } catch (RestClientException e) {
      markFailing(request.tagId(), e.getMessage());
      return Optional.empty();
    }
  }

  private void markFailing(String tagId, String reason) {
    if (!failing) {
      failing = true;
      log.warn("fall AI scoring failed, windows are treated as missing tag={}: {}", tagId, reason);
    }
  }
}

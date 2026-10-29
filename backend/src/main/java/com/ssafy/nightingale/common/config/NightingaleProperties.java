package com.ssafy.nightingale.common.config;

import java.util.List;
import java.util.Map;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/** application.yaml 의 {@code nightingale.*} 설정. 값과 기본값은 application.yaml 을 본다. */
@ConfigurationProperties(prefix = "nightingale")
public record NightingaleProperties(
    @DefaultValue Security security,
    @DefaultValue Cors cors,
    @DefaultValue Storage storage,
    @DefaultValue Emr emr,
    @DefaultValue Dev dev) {

  /**
   * 보안. permitAll 이 true 면 사용자 체인의 요청을 인증 없이 허용한다(개발용). 서비스 키 체인({@code /api/internal/**})은 이 값과
   * 상관없이 항상 키를 검사한다.
   *
   * @param serviceKeys 서비스 ID → 서비스 키. 서비스 ID 는 {@code ServiceIds} 와 같다
   */
  public record Security(
      @DefaultValue("false") boolean permitAll, Map<String, String> serviceKeys) {

    public Security {
      serviceKeys = serviceKeys == null ? Map.of() : Map.copyOf(serviceKeys);
    }
  }

  /** 브라우저(대시보드)에서 허용할 Origin. WebSocket 핸드셰이크에도 같은 목록을 쓴다. */
  public record Cors(@DefaultValue({"http://localhost:5173"}) List<String> allowedOrigins) {}

  /**
   * 객체 저장소. 로컬은 MinIO, 운영은 S3 호환 저장소. endpoint 가 비어 있으면 AWS 기본 엔드포인트, accessKey 가 비어 있으면 AWS 기본 자격
   * 증명 체인을 쓴다.
   */
  public record Storage(
      @DefaultValue("true") boolean enabled,
      String endpoint,
      @DefaultValue("ap-northeast-2") String region,
      String accessKey,
      String secretKey,
      @DefaultValue("recordings") String bucket,
      @DefaultValue("true") boolean pathStyle,
      @DefaultValue("false") boolean createBucket) {}

  /** EMR 연동. mode 는 mock(인메모리) 또는 fhir(HAPI FHIR 등 FHIR 서버). */
  public record Emr(@DefaultValue("mock") String mode, String fhirBaseUrl) {}

  /** 개발·시연 전용 기능. enabled 가 true 일 때만 {@code dev} 패키지의 빈을 만든다. local·test 에서만 켠다. */
  public record Dev(@DefaultValue("false") boolean enabled) {}
}

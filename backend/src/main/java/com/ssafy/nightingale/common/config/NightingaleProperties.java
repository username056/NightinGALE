package com.ssafy.nightingale.common.config;

import java.time.Duration;
import java.time.ZoneId;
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
    @DefaultValue Dev dev,
    @DefaultValue Nurse nurse) {

  /**
   * 보안. permitAll 이 true 면 사용자 체인의 요청을 인증 없이 허용한다(개발용). 토큰이 오면 검증은 한다. 서비스 키 체인({@code
   * /api/internal/**})은 이 값과 상관없이 항상 키를 검사한다.
   *
   * @param serviceKeys 서비스 ID → 서비스 키. 서비스 ID 는 {@code ServiceIds} 와 같다
   * @param jwt 사람(간호사) 로그인 토큰
   */
  public record Security(
      @DefaultValue("false") boolean permitAll,
      Map<String, String> serviceKeys,
      @DefaultValue Jwt jwt) {

    public Security {
      serviceKeys = serviceKeys == null ? Map.of() : Map.copyOf(serviceKeys);
    }
  }

  /** 로그인 토큰. secret 은 HS256 서명 키로 32바이트 이상이어야 한다. ttl 기본 13시간(근무조 12시간 + 교대 앞뒤 여유). */
  public record Jwt(String secret, @DefaultValue("13h") Duration ttl) {}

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

  /** EMR 연동. baseUrl 은 Mock EMR(backend/mock-emr) 주소, timeout 은 연결·응답 대기 한도다. */
  public record Emr(String baseUrl, @DefaultValue("3s") Duration timeout) {}

  /** 개발·시연 전용 기능. enabled 가 true 일 때만 {@code dev} 패키지의 빈을 만든다. local·test 에서만 켠다. */
  public record Dev(@DefaultValue("false") boolean enabled) {}

  /**
   * 간호사. phoneDevices 는 EMR staffId → 간호사 폰 장비 ID(예: N-001 → nurse1). device 테이블이 생기기 전까지 설정으로 둔다.
   * 근무조 경계는 병동 설정이 생기기 전까지의 기본값이다.
   */
  public record Nurse(Map<String, String> phoneDevices, @DefaultValue Shift shift) {}

  /** 2교대 경계. dayStart 부터 nightStart 전까지 DAY, 나머지 NIGHT. 시각은 zone 기준 "HH:mm". */
  public record Shift(
      @DefaultValue("07:00") String dayStart,
      @DefaultValue("19:00") String nightStart,
      @DefaultValue("Asia/Seoul") ZoneId zone) {}
}

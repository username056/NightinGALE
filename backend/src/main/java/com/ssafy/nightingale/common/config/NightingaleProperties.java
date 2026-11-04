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
    @DefaultValue Nurse nurse,
    @DefaultValue Fall fall) {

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
   *
   * @param publicEndpoint 폰·브라우저가 직접 접근할 주소. 업로드·재생 URL 서명 전용
   *     <ul>
   *       <li>서명에 host 가 들어가 내부 주소({@code endpoint})로 대신 서명 불가
   *       <li>비어 있으면 업로드 URL 발급만 503(CHARTING_STORAGE_UNAVAILABLE)
   *     </ul>
   *
   * @param uploadUrlTtl 업로드 URL 유효 시간. 발급 시점부터
   * @param playbackUrlTtl 재생 URL 유효 시간. 발급 시점부터(S15P31C101-547)
   */
  public record Storage(
      @DefaultValue("true") boolean enabled,
      String endpoint,
      String publicEndpoint,
      @DefaultValue("ap-northeast-2") String region,
      String accessKey,
      String secretKey,
      @DefaultValue("recordings") String bucket,
      @DefaultValue("true") boolean pathStyle,
      @DefaultValue("false") boolean createBucket,
      @DefaultValue("30m") Duration uploadUrlTtl,
      @DefaultValue("5m") Duration playbackUrlTtl) {}

  /**
   * EMR 연동. baseUrl 은 Mock EMR(backend/mock-emr) 주소, timeout 은 연결·응답 대기 한도다.
   *
   * @param mockApiKey Mock EMR 간호기록 저장(MEMR-05)에 보내는 {@code X-API-KEY}. Mock EMR 의 {@code
   *     mock-emr.api-key} 와 같은 값이어야 한다. 아직 운영 설정에는 없다(보내는 기능을 올릴 때 추가)
   * @param refreshInterval 메모리에 둔 병동 명단을 EMR 에서 다시 읽는 간격(EMR-03). 기본 30초. 시연에서 더 빨리 보고 싶으면 {@code
   *     EMR_REFRESH_INTERVAL=10s}
   */
  public record Emr(
      String baseUrl,
      @DefaultValue("3s") Duration timeout,
      String mockApiKey,
      @DefaultValue("30s") Duration refreshInterval) {}

  /** 개발·시연 전용 기능. enabled 가 true 일 때만 {@code dev} 패키지의 빈을 만든다. local·test 에서만 켠다. */
  public record Dev(@DefaultValue("false") boolean enabled) {}

  /**
   * 간호사. phoneDevices 는 EMR staffId → 간호사 폰 장비 ID(예: N-001 → nurse1). device 테이블이 생기기 전까지 설정으로 둔다.
   * 근무조 경계는 병동 설정이 생기기 전까지의 기본값이다.
   */
  public record Nurse(Map<String, String> phoneDevices, @DefaultValue Shift shift) {}

  /**
   * 낙상 의심 판정(docs/계획서/낙상_백엔드_파이프라인_계획서.md). 창·간격·연속·묶기 기본값은 {@code ai/Fall/model/evaluate.py} 와 같다.
   *
   * @param aiBaseUrl 낙상 AI 서버 주소. 비어 있으면 가속도는 받아 저장만 하고 판정하지 않는다
   * @param aiConnectTimeout AI 서버 연결 대기 한도
   * @param aiReadTimeout AI 서버 응답 대기 한도. 넘으면 그 창은 누락으로 보고 연속 판정을 끊는다
   * @param sampleRateHz 태그 샘플링 주기. 창·간격의 샘플 수를 여기서 계산한다
   * @param window 판정 창 길이(과거 2초)
   * @param hop 판정 간격(0.2초마다 한 번)
   * @param consecutiveWindows 점수가 임계값 이상인 창이 이만큼 이어지면 경보
   * @param merge 같은 태그의 마지막 경보 창에서 이 시간 안에 다시 울리면 새 경보 대신 기존 경보를 갱신
   * @param maxLag 판정이 밀려도 되는 한도(데이터 시간). AI 가 이보다 오래 느리면 오래된 묶음부터 버린다. 낙상은 늦은 경보도 의미가 있어 짧게 잡지 않는다
   * @param lagWarn 판정이 이만큼 밀리면 경고 로그를 남긴다(버리기 전에 알 수 있게)
   */
  public record Fall(
      String aiBaseUrl,
      @DefaultValue("500ms") Duration aiConnectTimeout,
      @DefaultValue("1s") Duration aiReadTimeout,
      @DefaultValue("50") int sampleRateHz,
      @DefaultValue("2s") Duration window,
      @DefaultValue("200ms") Duration hop,
      @DefaultValue("2") int consecutiveWindows,
      @DefaultValue("5s") Duration merge,
      @DefaultValue("60s") Duration maxLag,
      @DefaultValue("5s") Duration lagWarn) {

    /** 창 하나의 샘플 수(50Hz·2초면 100) */
    public int windowSamples() {
      return Math.toIntExact(sampleRateHz * window.toMillis() / 1000);
    }

    /** 판정 간격의 샘플 수(50Hz·0.2초면 10) */
    public int hopSamples() {
      return Math.toIntExact(sampleRateHz * hop.toMillis() / 1000);
    }

    /** 밀림 한도의 샘플 수(50Hz·60초면 3000) */
    public long maxLagSamples() {
      return sampleRateHz * maxLag.toMillis() / 1000;
    }
  }

  /** 2교대 경계. dayStart 부터 nightStart 전까지 DAY, 나머지 NIGHT. 시각은 zone 기준 "HH:mm". */
  public record Shift(
      @DefaultValue("07:00") String dayStart,
      @DefaultValue("19:00") String nightStart,
      @DefaultValue("Asia/Seoul") ZoneId zone) {}
}

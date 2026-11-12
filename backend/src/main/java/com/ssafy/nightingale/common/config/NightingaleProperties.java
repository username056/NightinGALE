package com.ssafy.nightingale.common.config;

import java.time.Duration;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;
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
    @DefaultValue Fall fall,
    @DefaultValue Positioning positioning) {

  /**
   * 보안. permitAll 이 true 면 사용자 체인의 요청을 인증 없이 허용한다(개발용). 토큰이 오면 검증은 한다. 서비스 키 체인({@code
   * /api/internal/**})은 이 값과 상관없이 항상 키를 검사한다.
   *
   * @param serviceKeys 서비스 ID → 서비스 키. 서비스 ID 는 {@code ServiceIds} 와 같다. 값이 빈 키는 설정하지 않은 것으로 보고 뺀다.
   *     운영 compose 는 시연용 REPLAY 키를 비어 있어도 넘기기 때문이다. 그 서비스를 허용하는 내부 API 규칙이 있으면 SecurityConfig 가
   *     "서비스 키가 설정되지 않았습니다"로 기동을 막는다(S15P31C101-745)
   * @param jwt 사람(간호사) 로그인 토큰
   */
  public record Security(
      @DefaultValue("false") boolean permitAll,
      Map<String, String> serviceKeys,
      @DefaultValue Jwt jwt) {

    public Security {
      serviceKeys =
          serviceKeys == null
              ? Map.of()
              : serviceKeys.entrySet().stream()
                  .filter(entry -> entry.getValue() != null && !entry.getValue().isBlank())
                  .collect(Collectors.toUnmodifiableMap(Map.Entry::getKey, Map.Entry::getValue));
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
   * @param deletionRecoveryInterval 삭제되지 않은 RustFS 객체 회수 간격
   * @param deletionGrace 폐기 직후 worker와 겹치지 않도록 회수 전 기다리는 시간
   * @param deletionBatchSize 회수 한 번에 worker 큐에 넣는 최대 객체 수
   * @param deletionWorkerThreads 객체 삭제 전용 worker 수
   * @param deletionQueueCapacity 객체 삭제 대기 큐 크기. 넘치면 DB 상태를 회수한다
   * @param unusedAudioRetention 접수에 쓰이지 않은 음성을 남겨 두는 시간. 지나면 삭제 처리해 객체 회수 대상으로 넘긴다(업로드 뒤 앱이 녹음을
   *     취소했거나 접수에 실패한 음성)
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
      @DefaultValue("30m") Duration playbackUrlTtl,
      @DefaultValue("1m") Duration deletionRecoveryInterval,
      @DefaultValue("1m") Duration deletionGrace,
      @DefaultValue("20") int deletionBatchSize,
      @DefaultValue("1") int deletionWorkerThreads,
      @DefaultValue("100") int deletionQueueCapacity,
      @DefaultValue("24h") Duration unusedAudioRetention) {}

  /**
   * EMR 연동. baseUrl 은 Mock EMR(backend/mock-emr) 주소, timeout 은 연결·응답 대기 한도다.
   *
   * @param mockApiKey Mock EMR 간호기록 저장(MEMR-05)에 보내는 {@code X-API-KEY}. Mock EMR 의 {@code
   *     mock-emr.api-key} 와 같은 값이어야 함. 운영은 서버 {@code .env} 의 {@code MOCK_EMR_API_KEY}. 전송이 켜져 있는데
   *     비어 있으면 기동 실패
   * @param refreshInterval 메모리에 둔 병동 명단을 EMR 에서 다시 읽는 간격(EMR-03). 기본 30초. 시연에서 더 빨리 보고 싶으면 {@code
   *     EMR_REFRESH_INTERVAL=10s}
   * @param send 확정 초안의 자동 전송(S15P31C101-332)
   */
  public record Emr(
      String baseUrl,
      @DefaultValue("3s") Duration timeout,
      String mockApiKey,
      @DefaultValue("30s") Duration refreshInterval,
      @DefaultValue Send send) {}

  /**
   * 확정 초안을 EMR 간호기록으로 자동 전송(S15P31C101-332). 확정 커밋 직후 worker 가 보내고, 남은 건은 회수 스케줄러가 다시 넣음
   *
   * @param enabled false 면 확정해도 보내지 않고 회수도 안 함. 초안은 CONFIRMED 로 남고 다시 보내기는 503
   * @param recoveryInterval 회수 스케줄러가 남은 건을 찾는 간격
   * @param lease 결과가 반영되지 않은 시도를 회수하기까지 기다리는 시간. HTTP 최악 시간(연결 + 읽기 한도)보다 넉넉해야 함. 커밋 뒤 전송이 시작되지 않은
   *     CONFIRMED 건도 이 시간이 지나면 회수
   * @param maxAttempts 최초 전송을 포함한 총 HTTP 호출 상한
   * @param maxPrepareAttempts EMR 본문 생성 연속 실패 상한. HTTP 호출 횟수와 별도. 상한이면 이전 HTTP 결과의 불확실성에 따라
   *     SEND_FAILED 또는 SEND_UNKNOWN 으로 종료
   * @param prepareRetryDelay 본문 생성 n 번째 실패 뒤 재시도 대기 기본 시간. n 배로 늘어남
   * @param retryDelay 재시도 가능한 실패 뒤 다음 시도까지 기다리는 기본 시간. n 번째 시도 뒤에는 n 배. EMR 이 Retry-After 를 주면 더 긴
   *     쪽
   * @param recoveryBatchSize 회수 한 번에 가져오는 최대 건수. 네 종류(최초·재시도·결과 미반영·다시 보내기)를 처리 예정 시각 순서로 합친 합계
   * @param workerCoreSize 전송 worker 기본 스레드 수
   * @param workerMaxSize 큐가 찼을 때 늘릴 수 있는 최대 스레드 수
   * @param queueCapacity 전송 대기 큐 크기. 넘치면 버리고 경고 로그를 남김(DB 상태가 남아 회수됨)
   */
  public record Send(
      @DefaultValue("true") boolean enabled,
      @DefaultValue("15s") Duration recoveryInterval,
      @DefaultValue("30s") Duration lease,
      @DefaultValue("5") int maxAttempts,
      @DefaultValue("5") int maxPrepareAttempts,
      @DefaultValue("15s") Duration prepareRetryDelay,
      @DefaultValue("10s") Duration retryDelay,
      @DefaultValue("20") int recoveryBatchSize,
      @DefaultValue("2") int workerCoreSize,
      @DefaultValue("4") int workerMaxSize,
      @DefaultValue("100") int queueCapacity) {}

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
   * @param window 판정 창 길이(과거 5초). 낙상 AI 모델(harnet5 H3)의 입력 길이와 같아야 한다. 짧으면 AI 가 모든 창을 422 로 거절해 경보가
   *     나지 않는다
   * @param hop 판정 간격(0.2초마다 한 번)
   * @param consecutiveWindows 점수가 임계값 이상인 창이 이만큼 이어지면 경보
   * @param merge 같은 태그의 마지막 경보 창에서 이 시간 안에 다시 울리면 새 경보 대신 기존 경보를 갱신
   * @param maxLag 판정이 밀려도 되는 한도(데이터 시간). AI 가 이보다 오래 느리면 오래된 묶음부터 버린다. 낙상은 늦은 경보도 의미가 있어 짧게 잡지 않는다
   * @param lagWarn 판정이 이만큼 밀리면 경고 로그를 남긴다(버리기 전에 알 수 있게)
   * @param retention 받은 지 이만큼 지난 가속도 원시값({@code accel_batch})을 지운다. 0 이면 지우지 않는다. 판정은 메모리의 창으로 하고
   *     경보는 {@code alert} 에 남으므로 원시값이 없어도 된다. 다만 중복 저장 확인이 저장된 순번을 보므로, 게이트웨이가 늦게 다시 보낼 수 있는 시간(C33
   *     게이트웨이는 60초까지 쌓아 둔다)보다 길게 둔다
   * @param uwbDebug FD-01 에 함께 온 UWB 측거({@code uwb})를 로그와 병동 WebSocket({@code uwb.range})으로 내보낼지.
   *     시험 중 거리를 보기 위한 것이라 기본은 끔. 저장하지 않는다
   * @param rangesMqtt 받은 UWB 측거를 위치 서버로 넘기는 MQTT 발행(토픽 {@code nightingale/ranges}, 서버 위치 계산
   *     S15P31C101-625). uwbDebug 와 상관없이 켜고 끈다. 저장하지 않는다
   * @param mmwave mmWave(C4001) 낙상 확인. 켜면 가속도 낙상 판정만으로는 경보를 만들지 않고, mmWave 가 사람 있음 → 없음으로 바뀌어야 만든다
   */
  public record Fall(
      String aiBaseUrl,
      @DefaultValue("500ms") Duration aiConnectTimeout,
      @DefaultValue("1s") Duration aiReadTimeout,
      @DefaultValue("50") int sampleRateHz,
      @DefaultValue("5s") Duration window,
      @DefaultValue("200ms") Duration hop,
      @DefaultValue("2") int consecutiveWindows,
      @DefaultValue("5s") Duration merge,
      @DefaultValue("60s") Duration maxLag,
      @DefaultValue("5s") Duration lagWarn,
      @DefaultValue("5m") Duration retention,
      @DefaultValue("false") boolean uwbDebug,
      @DefaultValue Mqtt rangesMqtt,
      @DefaultValue Mmwave mmwave) {

    /** 창 하나의 샘플 수(50Hz·5초면 250) */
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

  /**
   * 위치 수신(POS-02). 위치 팀 프로그램이 MQTT 로 보내는 계산된 위치를 받아 메모리에 태그별 마지막 위치만 두고 {@code position.updated} 로
   * 보낸다. 판단은 모두 서버 수신 시각 기준이다.
   *
   * @param mqtt 브로커 연결과 토픽
   * @param staleAfter 마지막 수신 뒤 이만큼 새 위치가 없으면 stale(마지막 좌표는 유지)
   * @param unknownAfter 마지막 수신 뒤 이만큼 새 위치가 없으면 unknown(좌표·구역 없음)
   * @param minBroadcastInterval 같은 태그를 다시 보내기까지의 최소 간격(환자당 초당 2회). 상태·구역이 바뀌면 간격과 상관없이 바로 보낸다
   * @param lookupCacheTtl 태그 → 장치·병동·환자 조회 결과를 메모리에 두는 시간. 위치마다 DB 를 묻지 않기 위한 것. 환자 연결이 바뀌면 시간과
   *     상관없이 바로 고치고, 장치의 병동이 바뀌는 것(등록 API 는 아직 수정이 없다)은 이 시간 안에 반영된다
   */
  public record Positioning(
      @DefaultValue Mqtt mqtt,
      @DefaultValue("3s") Duration staleAfter,
      @DefaultValue("30s") Duration unknownAfter,
      @DefaultValue("500ms") Duration minBroadcastInterval,
      @DefaultValue("60s") Duration lookupCacheTtl) {}

  /**
   * MQTT 브로커 연결. enabled 가 false 면 구독·발행하지 않는다(테스트, 브로커 없는 서버). 위치 구독({@code positioning.mqtt})과
   * UWB 측거 발행({@code fall.ranges-mqtt})이 같은 모양을 쓴다.
   *
   * @param url {@code tcp://호스트:포트} 또는 {@code ssl://호스트:포트}
   * @param topic 위치 팀이 보내는 토픽. 한 건({@code {...}})이든 여러 건({@code [...]})이든 받는다
   * @param clientId 브로커에 알리는 클라이언트 ID 의 앞부분. 같은 ID 로 둘이 붙으면 브로커가 먼저 것을 끊으므로 기동할 때마다 뒤에 무작위 접미어를
   *     붙인다(브로커 로그에서는 이 앞부분으로 우리 서버를 알아본다)
   * @param username 브로커 아이디. 비어 있으면 인증 없이 붙는다(로컬 Mosquitto)
   * @param password 브로커 비밀번호
   */
  /**
   * mmWave(C4001) 낙상 확인. 가속도 낙상이 먼저 나고, 그 뒤 mmWave 가 사람 있음(1) → 없음(0)으로 바뀌면(넘어져 움직임이 멈춤) 경보를 만든다.
   * 센서는 앵커 A(게이트웨이)에 달려 {@code POST /api/internal/mmwave} 로 바뀐 순간을 보낸다.
   *
   * @param gate 켜면 mmWave 확인 없이는 낙상 경보를 만들지 않는다(센서가 꺼져 있거나 방 밖에서 넘어지면 경보가 없다). 끄면 지금처럼 가속도 판정만으로
   *     만든다
   * @param lookBack 첫 경보 창 끝보다 이만큼 앞의 1 → 0 도 인정한다. 창 끝은 충격보다 늦게 찍히고(창 안 어딘가에 충격) 서버·게이트웨이 시계가 조금
   *     어긋날 수 있어서
   * @param confirmWindow 첫 경보 창 끝 뒤로 이만큼 안에 1 → 0 이 와야 한다
   * @param grace 확인 창이 지나고도 이만큼 더 기다린 뒤 버린다(게이트웨이 전송 지연)
   * @param keep mmWave 바뀜 기록을 메모리에 두는 시간. AI 판정이 밀려도(max-lag) 확인할 수 있게 그보다 길게
   */
  public record Mmwave(
      @DefaultValue("false") boolean gate,
      @DefaultValue("5s") Duration lookBack,
      @DefaultValue("10s") Duration confirmWindow,
      @DefaultValue("5s") Duration grace,
      @DefaultValue("2m") Duration keep) {}

  public record Mqtt(
      @DefaultValue("false") boolean enabled,
      @DefaultValue("tcp://localhost:1883") String url,
      @DefaultValue("nightingale/positions") String topic,
      @DefaultValue("nightingale-backend") String clientId,
      String username,
      String password) {}

  /** 2교대 경계. dayStart 부터 nightStart 전까지 DAY, 나머지 NIGHT. 시각은 zone 기준 "HH:mm". */
  public record Shift(
      @DefaultValue("07:00") String dayStart,
      @DefaultValue("19:00") String nightStart,
      @DefaultValue("Asia/Seoul") ZoneId zone) {}
}

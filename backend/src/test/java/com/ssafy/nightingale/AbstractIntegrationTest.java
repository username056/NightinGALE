package com.ssafy.nightingale;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;

import com.ssafy.nightingale.charting.CaptureEventRecorder;
import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.ai.FdarModelClient;
import com.ssafy.nightingale.charting.send.DraftSendEventRecorder;
import com.ssafy.nightingale.charting.send.DraftSendWorker;
import com.ssafy.nightingale.emr.client.EmrNursingRecordClient;
import com.ssafy.nightingale.emr.client.EmrNursingRecordReader;
import com.ssafy.nightingale.emr.client.EmrPatientClient;
import com.ssafy.nightingale.emr.client.EmrStaffClient;
import com.ssafy.nightingale.emr.client.NursingRecordSendError;
import com.ssafy.nightingale.emr.client.NursingRecordSendResult;
import com.ssafy.nightingale.fall.scoring.FallScorer;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.ward.service.WardService;
import java.time.Duration;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

/**
 * 통합 테스트(@SpringBootTest) 공통 설정. 상속한 테스트는 Spring 컨텍스트와 테스트용 PostgreSQL 을 하나만 띄워 같이 쓴다.
 *
 * <p>Spring 은 설정(properties·@Import·@MockitoBean·@MockitoSpyBean 조합)이 같은 테스트끼리만 컨텍스트를 같이 쓰고, 하나라도
 * 다르면 새로 띄운다(PostgreSQL 컨테이너 포함 약 3초). 그래서 몇몇 테스트만 쓰는 mock·spy 도 여기 모아 둔다.
 * 테스트에서 @MockitoBean·@MockitoSpyBean 을 따로 선언하지 말고 아래 필드를 쓴다.
 *
 * <ul>
 *   <li>mock 은 테스트 설정의 실제 빈과 같게 동작한다. {@link FallScorer#enabled()} 는 false(AI 주소 없음), {@link
 *       EmrPatientClient} 는 명단 갱신이 1시간 뒤라 부르지 않고, {@link FdarModelClient} 는 초안 자동 생성이 꺼져 있어 부르지
 *       않는다. {@link EmrStaffClient} 는 Mock EMR 이 없어 실제로는 실패하므로 stub 하지 않으면 빈 값(빈 명단)을 준다. spy 는 실제
 *       빈을 그대로 부른다.
 *   <li>stub 과 호출 기록은 테스트 메서드마다 지워진다.
 *   <li>DB 는 상속한 테스트 모두가 같이 쓴다. 다른 테스트가 남긴 행이 보일 수 있다.
 *   <li>장치 상태 감시(5초마다)가 앞 테스트가 만든 장치의 device.status 를 보낼 수 있다. {@link #realtimePublisher} 호출을 셀 때는
 *       메시지 종류를 지정한다.
 *   <li>확정하면 EMR 전송 worker 가 다른 스레드에서 {@link #emrNursingRecordClient} 호출. 기본 응답은 "타임아웃(저장 여부 불명,
 *       재시도)"이라 초안은 SENDING 으로 남음(회수 스케줄러는 test 프로파일에서 멈춰 있음). 확정한 테스트는 DB 를 지우기 전에 {@link
 *       #awaitEmrSendIdle()} 호출
 *   <li>{@link EmrNursingRecordReader}(EMR 간호기록 목록)는 stub 하지 않으면 empty(EMR 이 모르는 환자)를 준다
 * </ul>
 */
@Import({
  TestcontainersConfiguration.class,
  CaptureEventRecorder.class,
  DraftSendEventRecorder.class
})
@SpringBootTest
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

  @MockitoBean protected EmrPatientClient emrPatientClient;
  @MockitoBean protected FdarModelClient fdarModelClient;
  @MockitoBean protected FallScorer fallScorer;
  @MockitoSpyBean protected RealtimePublisher realtimePublisher;
  @MockitoSpyBean protected WardService wardService;
  @MockitoSpyBean protected TemplateCatalog templateCatalog;
  @MockitoBean protected EmrNursingRecordClient emrNursingRecordClient;
  @MockitoBean protected EmrStaffClient emrStaffClient;
  @MockitoBean protected EmrNursingRecordReader emrNursingRecordReader;

  @Autowired private DraftSendWorker draftSendWorker;

  /** 전송 worker 가 mock 을 부를 때 null 이 나오지 않게. 필요한 테스트는 다시 stub */
  @BeforeEach
  void stubEmrNursingRecordDefault() {
    given(emrNursingRecordClient.send(any()))
        .willReturn(
            new NursingRecordSendResult.Failure(
                NursingRecordSendError.TIMEOUT, NursingRecordSendResult.Certainty.UNKNOWN, true));
  }

  /** stub·호출 기록을 지우기 전에(테스트 메서드 뒤 Mockito reset) 전송이 끝나 있게 */
  @AfterEach
  void awaitEmrSendBeforeMockReset() throws InterruptedException {
    awaitEmrSendIdle();
  }

  /** EMR 전송 worker 의 큐가 비고 실행 중인 전송이 끝날 때까지 대기 */
  protected void awaitEmrSendIdle() throws InterruptedException {
    assertThat(draftSendWorker.awaitIdle(Duration.ofSeconds(15))).as("EMR 전송 worker 대기").isTrue();
  }
}

package com.ssafy.nightingale;

import com.ssafy.nightingale.charting.CaptureEventRecorder;
import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.ai.FdarModelClient;
import com.ssafy.nightingale.emr.client.EmrPatientClient;
import com.ssafy.nightingale.fall.scoring.FallScorer;
import com.ssafy.nightingale.realtime.RealtimePublisher;
import com.ssafy.nightingale.ward.service.WardService;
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
 *       않는다. spy 는 실제 빈을 그대로 부른다.
 *   <li>stub 과 호출 기록은 테스트 메서드마다 지워진다.
 *   <li>DB 는 상속한 테스트 모두가 같이 쓴다. 다른 테스트가 남긴 행이 보일 수 있다.
 *   <li>장치 상태 감시(5초마다)가 앞 테스트가 만든 장치의 device.status 를 보낼 수 있다. {@link #realtimePublisher} 호출을 셀 때는
 *       메시지 종류를 지정한다.
 * </ul>
 */
@Import({TestcontainersConfiguration.class, CaptureEventRecorder.class})
@SpringBootTest
@ActiveProfiles("test")
public abstract class AbstractIntegrationTest {

  @MockitoBean protected EmrPatientClient emrPatientClient;
  @MockitoBean protected FdarModelClient fdarModelClient;
  @MockitoBean protected FallScorer fallScorer;
  @MockitoSpyBean protected RealtimePublisher realtimePublisher;
  @MockitoSpyBean protected WardService wardService;
  @MockitoSpyBean protected TemplateCatalog templateCatalog;
}

package com.ssafy.nightingale;

import com.ssafy.nightingale.charting.service.CaptureService;
import com.ssafy.nightingale.charting.service.DraftQueryService;
import com.ssafy.nightingale.charting.service.DraftService;
import com.ssafy.nightingale.charting.service.EmrNursingRecordQueryService;
import com.ssafy.nightingale.emr.client.EmrStaffClient;
import com.ssafy.nightingale.safety.AlertQueryService;
import com.ssafy.nightingale.safety.AlertService;
import com.ssafy.nightingale.task.service.PendingService;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

/**
 * 운영과 같은 보안(permit-all=false)에서 인증·권한을 확인하는 테스트 공통 설정. WebSocket 핸드셰이크도 보도록 실제 포트로 띄운다. 상속한 테스트는
 * 컨텍스트 하나를 같이 쓴다. 권한만 확인하므로 API 뒤의 서비스는 mock 이다. 쓰는 규칙은 {@link AbstractIntegrationTest} 와 같다.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest(
    webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
    properties = "nightingale.security.permit-all=false")
@ActiveProfiles("test")
public abstract class AbstractProductionSecurityTest {

  @MockitoBean protected AlertService alertService;
  @MockitoBean protected AlertQueryService alertQueryService;
  @MockitoBean protected CaptureService captureService;
  @MockitoBean protected DraftService draftService;
  @MockitoBean protected DraftQueryService draftQueryService;
  @MockitoBean protected EmrStaffClient emrStaffClient;
  @MockitoBean protected EmrNursingRecordQueryService emrNursingRecordQueryService;
  @MockitoBean protected PendingService pendingService;
}

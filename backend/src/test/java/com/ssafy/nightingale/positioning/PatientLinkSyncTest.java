package com.ssafy.nightingale.positioning;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.then;
import static org.mockito.Mockito.mock;

import org.junit.jupiter.api.Test;
import org.springframework.dao.DataAccessResourceFailureException;

/** 1초 연결 동기화 스케줄러: 수신 서비스의 동기화를 부르고, DB 오류가 나도 스케줄러를 죽이지 않는다. Docker 불필요. */
class PatientLinkSyncTest {

  private final PositionIngestService ingestService = mock(PositionIngestService.class);
  private final PatientLinkSync sync = new PatientLinkSync(ingestService);

  @Test
  void callsTheSyncAndSwallowsErrors() {
    given(ingestService.syncPatientLinks(any())).willReturn(2);
    sync.syncNow();
    then(ingestService).should().syncPatientLinks(any());

    given(ingestService.syncPatientLinks(any()))
        .willThrow(new DataAccessResourceFailureException("db down"));
    assertThatCode(sync::syncNow).doesNotThrowAnyException();
  }
}

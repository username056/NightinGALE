package com.ssafy.nightingale.charting.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;

import com.ssafy.nightingale.charting.TemplateCatalog;
import com.ssafy.nightingale.charting.dto.ManualNursingRecordRequest;
import com.ssafy.nightingale.common.config.NightingaleProperties;
import com.ssafy.nightingale.emr.client.EmrNursingRecordClient;
import com.ssafy.nightingale.global.exception.BusinessException;
import com.ssafy.nightingale.global.exception.ErrorCode;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ManualNursingRecordServiceTest {

  @Test
  void rejectsBeforeCallingEmrWhenSendingIsDisabled() {
    TemplateCatalog templateCatalog = mock(TemplateCatalog.class);
    EmrNursingRecordClient emrClient = mock(EmrNursingRecordClient.class);
    NightingaleProperties properties = mock(NightingaleProperties.class);
    NightingaleProperties.Emr emr = mock(NightingaleProperties.Emr.class);
    NightingaleProperties.Send send = mock(NightingaleProperties.Send.class);
    given(properties.emr()).willReturn(emr);
    given(emr.send()).willReturn(send);
    given(send.enabled()).willReturn(false);
    ManualNursingRecordService service =
        new ManualNursingRecordService(templateCatalog, emrClient, properties);
    ManualNursingRecordRequest request =
        new ManualNursingRecordRequest(
            UUID.randomUUID(),
            "P-0003",
            null,
            List.of(new ManualNursingRecordRequest.FieldValue("focus", "통증")));

    assertThatThrownBy(() -> service.create("N-001", request))
        .isInstanceOfSatisfying(
            BusinessException.class,
            error ->
                assertThat(error.getErrorCode())
                    .isEqualTo(ErrorCode.CHARTING_MANUAL_RECORD_SEND_DISABLED));
    verifyNoInteractions(templateCatalog, emrClient);
  }
}

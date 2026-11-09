package com.ssafy.nightingale.emr.service;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

import com.ssafy.nightingale.emr.client.EmrStaff;
import com.ssafy.nightingale.emr.client.EmrStaffClient;
import com.ssafy.nightingale.emr.client.EmrUnavailableException;
import java.util.List;
import org.junit.jupiter.api.Test;

/** 직원 명단 캐시: EMR 이 죽어 있어도 요청마다 EMR 을 부르지 않는다. Docker 불필요. */
class EmrStaffServiceTest {

  private static final EmrStaff NURSE_A = new EmrStaff("N-001", "간호사 A", "NURSE", "ward-3");
  private static final EmrStaff NURSE_B = new EmrStaff("N-002", "간호사 B", "NURSE", "ward-3");

  private final EmrStaffClient client = mock(EmrStaffClient.class);
  private final EmrStaffService service = new EmrStaffService(client);

  @Test
  void readsOnceThenServesFromMemory() {
    given(client.listByWard("ward-3")).willReturn(List.of(NURSE_A));

    assertThat(service.listByWard("ward-3")).containsExactly(NURSE_A);
    assertThat(service.listByWard("ward-3")).containsExactly(NURSE_A);

    verify(client, times(1)).listByWard("ward-3");
  }

  @Test
  void keepsLastListWhenRefreshFails() {
    given(client.listByWard("ward-3"))
        .willReturn(List.of(NURSE_A))
        .willThrow(new EmrUnavailableException());
    service.listByWard("ward-3");

    service.refreshAll();

    assertThat(service.listByWard("ward-3")).containsExactly(NURSE_A);
  }

  @Test
  void failedFirstReadIsNotRetriedPerRequestButRecoversOnRefresh() {
    given(client.listByWard("ward-3"))
        .willThrow(new EmrUnavailableException())
        .willReturn(List.of(NURSE_A, NURSE_B));

    assertThat(service.listByWard("ward-3")).isEmpty();
    assertThat(service.listByWard("ward-3")).isEmpty();
    verify(client, times(1)).listByWard("ward-3");

    service.refreshAll();

    assertThat(service.listByWard("ward-3")).containsExactly(NURSE_A, NURSE_B);
    verify(client, times(2)).listByWard("ward-3");
  }

  @Test
  void refreshPicksUpChanges() {
    given(client.listByWard("ward-3"))
        .willReturn(List.of(NURSE_A))
        .willReturn(List.of(NURSE_A, NURSE_B));
    service.listByWard("ward-3");

    service.refreshAll();

    assertThat(service.listByWard("ward-3")).containsExactly(NURSE_A, NURSE_B);
  }
}

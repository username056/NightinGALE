package com.ssafy.nightingale.pattern.service;

import com.ssafy.nightingale.behavior.PatternJudgedEvent;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * 이상행동 판정 모듈({@code behavior})의 판정을 받아 카드로 보낸다. 판정 모듈은 새벽 하루 판정과 시연 입구({@code
 * /api/internal/dev/behavior})에서 판정마다 {@link PatternJudgedEvent} 를 발행하고, 여기서 {@link
 * PatternService#accept} 로 넘긴다. 개발용 판정 입구와 같은 처리라 시연과 실제가 같다.
 *
 * <p>판정은 새벽 스케줄 작업에서 나와 트랜잭션이 없으므로 {@code @TransactionalEventListener} 가 아니라 {@code @EventListener}
 * 다. 발행한 스레드에서 바로 돈다. 예외는 판정 모듈이 잡아 로그를 남기고 다음 판정으로 넘어가므로 여기서 따로 잡지 않는다.
 */
@Component
@RequiredArgsConstructor
public class BehaviorJudgmentListener {

  private final PatternService patternService;

  @EventListener
  public void on(PatternJudgedEvent event) {
    patternService.accept(event.finding());
  }
}

package com.ssafy.nightingale.charting.service;

import java.util.UUID;

/**
 * Capture 접수가 커밋됐다는 알림.
 *
 * <ul>
 *   <li>{@link CaptureWriteService} 가 저장 트랜잭션 안에서 발행한다. 받는 쪽은
 *       {@code @TransactionalEventListener}(기본 AFTER_COMMIT)로 받아 커밋된 접수만 처리한다
 *   <li>같은 clientCaptureId 재전송에는 다시 발행하지 않는다
 *   <li>의료 사실·환자 언급 추출(#319), 환자 매칭(#322), 초안 생성(#320) 파이프라인의 시작 신호다. DB 에 쓰는 리스너는 {@code
 *       REQUIRES_NEW} 로 따로 커밋해야 한다(AFTER_COMMIT 단계에서는 끝난 트랜잭션 자원이 아직 묶여 있어 그냥 쓰면 커밋되지 않는다)
 *   <li>로컬 스프링 이벤트라 커밋 직후 리스너가 돌기 전에 서버가 죽으면 유실된다. Capture 에 처리 상태 컬럼이나 Outbox 가 없어 지금은 자동으로 다시 처리할
 *       근거가 없다(MVP best-effort)
 * </ul>
 *
 * @param captureId 커밋된 접수 ID
 */
public record CaptureAcceptedEvent(UUID captureId) {}

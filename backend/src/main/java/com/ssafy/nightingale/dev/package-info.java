/**
 * 개발·시연 전용 기능. {@code nightingale.dev.enabled=true}(local·test)일 때만 빈이 만들어지고, prod 에서는 컨트롤러 자체가 없다.
 *
 * <p>내부 서비스(재생 도구 등)가 부르는 개발용 API 는 {@code /api/internal/dev} 아래에 두고, 호출 가능한 서비스는 {@link
 * com.ssafy.nightingale.dev.DevConfig} 에서 선언한다. 대시보드 시연 패널이 부르는 개발용 API(웹 대시보드 계획서의 {@code
 * /api/dev})는 사용자 체인 쪽이라 이 규칙과 상관없다.
 */
package com.ssafy.nightingale.dev;

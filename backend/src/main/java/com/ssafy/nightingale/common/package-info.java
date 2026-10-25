/**
 * 도메인에 속하지 않는 공통 코드.
 *
 * <ul>
 *   <li>{@code config}: 보안, CORS, OpenAPI, 설정 프로퍼티({@code nightingale.*})
 *   <li>{@code storage}: 객체 저장소(S3 호환) 클라이언트
 * </ul>
 *
 * <p>특정 도메인만 쓰는 코드는 여기 두지 않고 그 도메인 패키지에 둔다.
 */
package com.ssafy.nightingale.common;

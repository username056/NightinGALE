package com.ssafy.nightingale.charting.storage;

import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.Optional;

/**
 * 원본 음성 객체 저장소(RustFS) 접근
 *
 * <ul>
 *   <li>업로드·재생 URL 서명, 업로드된 객체 메타데이터 조회
 *   <li>서비스 단위 테스트에서 가짜로 바꿔 끼우려고 인터페이스로 분리
 *   <li>저장소 장애는 {@link StorageUnavailableException}
 * </ul>
 */
public interface AudioObjectStorage {

  /** 업로드 URL 서명 가능 여부. 공개 주소(publicEndpoint) 미설정이면 false */
  boolean canPresignUpload();

  /**
   * 업로드용 PUT URL 서명
   *
   * <ul>
   *   <li>서명 대상: Content-Type, Content-Length, x-amz-checksum-sha256
   *   <li>서버·DB 호출 없음. 서버 안 계산만
   * </ul>
   *
   * @throws StorageUnavailableException 공개 주소 미설정
   */
  PresignedUpload presignUpload(String objectKey, String mimeType, long sizeBytes, String checksum);

  /**
   * 객체 메타데이터. SHA-256 은 저장소가 돌려줄 때만 값 있음
   *
   * @return 객체 없으면 empty
   * @throws StorageUnavailableException 저장소 연결·응답 오류
   */
  Optional<ObjectHead> head(String objectKey);

  /**
   * 객체 내용 전체. 서버 STT(전사)에 넘길 때만 쓴다. 녹음은 최대 30분 m4a 라 수십 MB 이하
   *
   * @return 객체 없으면 empty
   * @throws StorageUnavailableException 저장소 연결·응답 오류
   */
  Optional<byte[]> download(String objectKey);

  /**
   * 객체 삭제. 이미 없는 객체도 성공으로 본다.
   *
   * @throws StorageUnavailableException 저장소 연결·응답 오류
   */
  void delete(String objectKey);

  /**
   * 재생용 GET URL 서명
   *
   * <ul>
   *   <li>서명 대상: 버킷·객체 키만. Range 등 요청 헤더는 서명하지 않음(플레이어 구간 요청 허용)
   *   <li>유효 시간: {@code playback-url-ttl}
   *   <li>객체 존재 확인 없음. 서버·DB 호출 없이 서버 안 계산만
   * </ul>
   *
   * @throws StorageUnavailableException 공개 주소 미설정, 서명 실패
   */
  PresignedPlayback presignPlayback(String objectKey);

  /**
   * 서명된 업로드 요청
   *
   * @param headers 앱이 PUT 에 그대로 붙일 헤더. host·Content-Length 제외(HTTP 클라이언트가 자동으로 넣음)
   */
  record PresignedUpload(URI url, Instant expiresAt, Map<String, String> headers) {}

  /** 서명된 재생 요청. 헤더 없이 GET 만 하면 됨 */
  record PresignedPlayback(URI url, Instant expiresAt) {}

  /**
   * 저장소에 있는 객체 정보. 저장소가 주지 않은 값은 null(호출한 쪽은 불일치가 아니라 검증 불가로 봄)
   *
   * @param sizeBytes 객체 크기(Content-Length)
   * @param contentType 저장된 Content-Type
   * @param checksumSha256 저장된 SHA-256(base64)
   */
  record ObjectHead(Long sizeBytes, String contentType, String checksumSha256) {}
}

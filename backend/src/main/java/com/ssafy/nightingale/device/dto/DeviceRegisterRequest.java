package com.ssafy.nightingale.device.dto;

import io.swagger.v3.oas.annotations.media.Schema;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * 장치 등록. 값 표기는 DB·웹·UWB 계획서와 같은 소문자다(노션 API 명세서 '정할 것'의 대소문자 항목이 정해지면 맞춘다).
 *
 * <p>오류 문구는 응답 detail 에 그대로 나간다.
 */
public record DeviceRegisterRequest(
    @Schema(description = "장치 ID. 팀 공통 이름(UWB 시뮬레이터 도면과 같음)", example = "patient-tag-04")
        @NotBlank(message = "deviceId 를 입력하세요.")
        @Pattern(regexp = "[A-Za-z0-9_-]{1,64}", message = "deviceId 는 영문·숫자·-·_ 64자 이내입니다.")
        String deviceId,
    @Schema(description = "종류 patient_tag / nurse_phone / anchor / mmwave", example = "patient_tag")
        @NotBlank(message = "kind 를 입력하세요.")
        @Pattern(
            regexp = "patient_tag|nurse_phone|anchor|mmwave",
            message = "kind 는 patient_tag, nurse_phone, anchor, mmwave 중 하나입니다.")
        String kind,
    @Schema(description = "보드 c33_shield / stella / phone", example = "stella", nullable = true)
        @Pattern(
            regexp = "c33_shield|stella|phone",
            message = "board 는 c33_shield, stella, phone 중 하나입니다.")
        String board,
    @Schema(description = "UWB 주소. 폰은 세션마다 바뀔 수 있다", example = "0021", nullable = true)
        @Size(max = 32, message = "uwbAddress 는 32자 이내입니다.")
        String uwbAddress,
    @Schema(description = "병동 ID", example = "ward-3", nullable = true) String wardId,
    @Schema(description = "간호사 폰이면 EMR 직원 ID", example = "N-001", nullable = true)
        @Size(max = 32, message = "staffId 는 32자 이내입니다.")
        String staffId) {}

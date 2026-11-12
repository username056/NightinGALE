package com.nightingale.staff.record

import com.nightingale.staff.data.ApiException
import org.junit.Assert.assertEquals
import org.junit.Test

class CaptureFailurePolicyTest {
    @Test fun notFallCancelsInsteadOfRemainingRetryable() {
        assertEquals(
            CaptureFailureAction.CANCEL,
            captureFailureAction(ApiException(409, "CHARTING_ALERT_NOT_FALL", "낙상 아님")),
        )
    }

    @Test fun expiredAudioGetsANewUploadIdButDiscardedAudioDoesNotComeBack() {
        assertEquals(
            CaptureFailureAction.RESET_AUDIO,
            captureFailureAction(ApiException(409, "CHARTING_AUDIO_EXPIRED", "만료된 음성")),
        )
        assertEquals(
            CaptureFailureAction.CANCEL,
            captureFailureAction(ApiException(409, "CHARTING_AUDIO_DELETED", "폐기된 음성")),
        )
    }

    @Test fun invalidFollowupLinkFallsBackToRoundingInsteadOfDeletingTheDictation() {
        assertEquals(
            CaptureFailureAction.ROUNDING,
            captureFailureAction(ApiException(409, "CHARTING_ALERT_TAG_MISMATCH", "태그 불일치")),
        )
        assertEquals(
            CaptureFailureAction.ROUNDING,
            captureFailureAction(ApiException(409, "CHARTING_ALERT_NOT_FALL_TYPE", "낙상 경보 아님")),
        )
    }

    @Test fun permanentValidationErrorDoesNotRetryOnEveryRestart() {
        assertEquals(
            CaptureFailureAction.TERMINAL,
            captureFailureAction(ApiException(409, "CHARTING_AUDIO_ALREADY_USED", "이미 사용된 음성")),
        )
    }

    @Test fun networkAndUnknownServerErrorsRemainRetryable() {
        assertEquals(CaptureFailureAction.RETRY, captureFailureAction(ApiException(-1, "연결 실패")))
        assertEquals(CaptureFailureAction.RETRY, captureFailureAction(ApiException(503, "CHARTING_STORAGE_UNAVAILABLE", "저장소 오류")))
    }
}

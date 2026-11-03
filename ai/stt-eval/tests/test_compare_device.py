from compare_device import compare


def dev(utts):
    return {"capture": {"utterances": utts}}


def test_same():
    u = [{"speaker": "NURSE", "text": "어디가 불편하세요?", "startSec": 0}]
    c = compare(dev(u), {"utterances": u})
    assert c["same_text"] and c["same_speakers"] and c["text_cer"] == 0


def test_text_and_speaker_differ():
    d = [{"speaker": "NURSE", "text": "어디가 불편하세요", "startSec": 0}, {"speaker": "PATIENT", "text": "네", "startSec": 2}]
    p = [{"speaker": "NURSE", "text": "어디가 편하세요", "startSec": 0}, {"speaker": "OTHER", "text": "네", "startSec": 2}]
    c = compare(dev(d), {"utterances": p})
    assert not c["same_text"] and not c["same_speakers"] and c["utterances"] == (2, 2)

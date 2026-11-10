"""보낼 위치의 최근 3개 중앙값: 한 번 튄 값은 버리고, 크게 건너뛰거나 끊기면 새로 시작"""
from posserver.median import MedianFilter, MedianSettings


def test_single_spike_is_dropped():
    f = MedianFilter()
    out = [f.update(p, 1000 + 0.5 * i) for i, p in enumerate([(1, 1), (1.1, 1), (2.6, 2.2), (1.2, 1), (1.3, 1)])]
    assert max(abs(x - 1.2) for x, _ in out[2:]) < 0.15  # 1.5 m 튄 값이 화면에 나가지 않는다


def test_reset_on_jump_and_gap():
    f = MedianFilter()
    f.update((1, 1), 1000)
    f.update((1, 1), 1000.5)
    assert f.update((6, 6), 1001) == (6, 6)  # 3 m 넘게 건너뛰면 바로 따라간다
    assert f.update((7, 7), 1004) == (7, 7)  # 2초 넘게 끊겼다 오면 새로 시작


def test_n1_is_off():
    f = MedianFilter(MedianSettings(n=1))
    assert f.update((2, 3), 1000) == (2, 3)

package com.ssafy.nightingale.behavior;

import java.util.Arrays;
import java.util.List;

/** 집계·판정이 같이 쓰는 작은 통계 함수. 라이브러리 없이 자바로 충분한 양이다 */
final class Stats {

  private Stats() {}

  static double mean(List<Double> values) {
    double sum = 0;
    for (double v : values) {
      sum += v;
    }
    return sum / values.size();
  }

  /** 표본 표준편차(n − 1). 값이 하나면 0 */
  static double sd(List<Double> values) {
    int n = values.size();
    if (n < 2) {
      return 0;
    }
    double mean = mean(values);
    double sumSq = 0;
    for (double v : values) {
      sumSq += (v - mean) * (v - mean);
    }
    return Math.sqrt(sumSq / (n - 1));
  }

  static double median(List<Double> values) {
    double[] array = new double[values.size()];
    for (int i = 0; i < array.length; i++) {
      array[i] = values.get(i);
    }
    return median(array, array.length);
  }

  /** 앞 {@code k}개의 중앙값. 원본은 건드리지 않는다 */
  static double median(double[] values, int k) {
    double[] copy = Arrays.copyOf(values, k);
    Arrays.sort(copy);
    return k % 2 == 1 ? copy[k / 2] : (copy[k / 2 - 1] + copy[k / 2]) / 2;
  }

  /** 소수점 아래 {@code digits}자리로 반올림(근거·응답용) */
  static double round(double value, int digits) {
    double scale = Math.pow(10, digits);
    return Math.round(value * scale) / scale;
  }
}

package com.ssafy.nightingale.route;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * 격자 칸. 좌표를 한 변 {@code size} m 의 칸으로 바꾼다. 칸 이름은 {@code "x,y"}(칸의 정수 좌표)라 이웃 칸이 숫자로 보인다(GMS 가 읽기
 * 쉽게).
 */
public final class RouteCells {

  private RouteCells() {}

  /** 칸 하나. ix·iy 는 좌표를 칸 크기로 나눠 내림한 값 */
  public record Cell(int ix, int iy) {

    public String label() {
      return ix + "," + iy;
    }

    /** {@code "x,y"} → 칸. 형식이 틀리면 IllegalArgumentException */
    public static Cell parse(String label) {
      int comma = label.indexOf(',');
      if (comma <= 0) {
        throw new IllegalArgumentException("bad cell label: " + label);
      }
      return new Cell(
          Integer.parseInt(label.substring(0, comma)),
          Integer.parseInt(label.substring(comma + 1)));
    }

    /** 가로·세로 칸 차이 중 큰 값. 1 이면 대각선 포함 이웃 */
    public int distanceTo(Cell other) {
      return Math.max(Math.abs(ix - other.ix), Math.abs(iy - other.iy));
    }
  }

  public static Cell of(double x, double y, double size) {
    return new Cell((int) Math.floor(x / size), (int) Math.floor(y / size));
  }

  /** 지금 칸에서 이만큼 넘게 벗어나야 다음 칸으로 넘어간 것으로 본다. 칸 경계에서 좌표가 흔들려 두 칸을 오가는 것을 막는다 */
  static final double STICKY_M = 0.2;

  /**
   * 점들이 지나간 칸 순서. 연속으로 같은 칸은 한 번만 적는다. 칸을 바꾸려면 지금 칸에서 {@value #STICKY_M} m 넘게 벗어나야 한다(경계 흔들림 방지).
   * 실제로 되돌아간 것은 그대로 남는다.
   *
   * @return 칸 이름 목록. 점이 없으면 빈 목록
   */
  public static List<String> sequence(List<TripPoint> points, double size) {
    List<Cell> cells = new ArrayList<>();
    Cell current = null;
    for (TripPoint p : points) {
      if (current != null && within(current, p.x(), p.y(), size)) {
        continue;
      }
      current = of(p.x(), p.y(), size);
      cells.add(current);
    }
    return cells.stream().map(Cell::label).toList();
  }

  /** 점이 그 칸에서 {@value #STICKY_M} m 넘게 벗어나지 않았는지 */
  private static boolean within(Cell cell, double x, double y, double size) {
    return x >= cell.ix() * size - STICKY_M
        && x <= (cell.ix() + 1) * size + STICKY_M
        && y >= cell.iy() * size - STICKY_M
        && y <= (cell.iy() + 1) * size + STICKY_M;
  }

  /** 칸 이름 목록 → 칸 */
  public static List<Cell> parse(List<String> labels) {
    return labels.stream().map(Cell::parse).toList();
  }

  /** 칸들과 그 이웃(대각선 포함)까지 넓힌 집합. "그 길 근처를 지난 적이 있는가"를 볼 때 쓴다 */
  public static Set<Cell> dilate(Iterable<Cell> cells) {
    Set<Cell> out = new HashSet<>();
    for (Cell c : cells) {
      for (int dx = -1; dx <= 1; dx++) {
        for (int dy = -1; dy <= 1; dy++) {
          out.add(new Cell(c.ix() + dx, c.iy() + dy));
        }
      }
    }
    return out;
  }
}

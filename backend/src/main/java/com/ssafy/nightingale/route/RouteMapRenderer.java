package com.ssafy.nightingale.route;

import com.ssafy.nightingale.ward.dto.LayoutDocument;
import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.List;
import javax.imageio.ImageIO;

/**
 * 병동 지도 위에 평소 이동(회색)과 이번 이동(빨간색)을 그린 PNG. GMS 에 같이 보내고, 조회 API 가 화면용으로도 돌려준다.
 *
 * <ul>
 *   <li>구역은 종류별 옅은 색으로 칠하고 영문 구역 ID 를 적는다(한글 글꼴이 서버에 없다. {@link PixelFont})
 *   <li>출발은 초록 원과 S, 도착은 빨간 네모와 E. 이번 이동에는 진행 방향 화살표를 일정 간격으로 그린다
 *   <li>좌표는 지도 좌표(m, y 위로)를 그대로 쓰고 그림에서는 y 를 뒤집는다
 * </ul>
 *
 * <p>순수 계산이라 DB·Spring 없이 테스트한다. 화면 장치·글꼴이 필요 없다(headless).
 */
public final class RouteMapRenderer {

  /** 1 m 를 몇 px 로 그릴지 */
  static final double SCALE = 30;

  static final int MARGIN = 16;
  static final int LEGEND_H = 22;

  /** 이번 이동에 화살표를 그리는 간격(m) */
  static final double ARROW_EVERY_M = 2.5;

  private static final Color BACKGROUND = Color.WHITE;
  private static final Color ZONE_BORDER = new Color(120, 120, 120);
  private static final Color ZONE_LABEL = new Color(70, 70, 70);
  private static final Color WALL = new Color(60, 60, 60);
  private static final Color PAST = new Color(90, 90, 90, 70);
  private static final Color CURRENT = new Color(214, 39, 40);
  private static final Color START = new Color(44, 160, 44);

  private RouteMapRenderer() {}

  /**
   * @param layout 병동 배치(범위·구역·벽)
   * @param past 평소 이동들의 점. 이동마다 [[x, y], ...]
   * @param current 이번 이동의 점
   * @return PNG 바이트
   */
  public static byte[] render(
      LayoutDocument layout, List<List<List<Double>>> past, List<List<Double>> current) {
    double minX = layout.bounds().get(0);
    double minY = layout.bounds().get(1);
    double maxX = layout.bounds().get(2);
    double maxY = layout.bounds().get(3);
    int mapW = (int) Math.ceil((maxX - minX) * SCALE);
    int mapH = (int) Math.ceil((maxY - minY) * SCALE);
    int width = mapW + MARGIN * 2;
    int height = mapH + MARGIN * 2 + LEGEND_H;

    BufferedImage image = new BufferedImage(width, height, BufferedImage.TYPE_INT_RGB);
    Graphics2D g = image.createGraphics();
    try {
      g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
      g.setColor(BACKGROUND);
      g.fillRect(0, 0, width, height);
      Projection p = new Projection(minX, maxY);

      for (LayoutDocument.Zone zone : layout.zones()) {
        Path2D shape = polygon(zone.polygon(), p);
        g.setColor(fill(zone));
        g.fill(shape);
        g.setColor(ZONE_BORDER);
        g.setStroke(new BasicStroke(1f));
        g.draw(shape);
      }
      if (layout.plan() != null) {
        g.setColor(WALL);
        g.setStroke(new BasicStroke(3f, BasicStroke.CAP_BUTT, BasicStroke.JOIN_MITER));
        for (LayoutDocument.ThickSegment wall : layout.plan().walls()) {
          g.drawLine(
              p.x(wall.a().get(0)),
              p.y(wall.a().get(1)),
              p.x(wall.b().get(0)),
              p.y(wall.b().get(1)));
        }
      }
      g.setColor(ZONE_LABEL);
      for (LayoutDocument.Zone zone : layout.zones()) {
        double[] center = center(zone.polygon());
        String label = zone.id().toUpperCase();
        PixelFont.draw(
            g,
            label,
            p.x(center[0]) - PixelFont.width(label, 2) / 2,
            p.y(center[1]) - PixelFont.height(2) / 2,
            2);
      }

      g.setStroke(new BasicStroke(2f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
      g.setColor(PAST);
      for (List<List<Double>> trip : past) {
        g.draw(polyline(trip, p));
      }

      if (!current.isEmpty()) {
        g.setColor(CURRENT);
        g.setStroke(new BasicStroke(3.5f, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
        g.draw(polyline(current, p));
        arrows(g, current, p);
        List<Double> first = current.get(0);
        List<Double> last = current.get(current.size() - 1);
        g.setColor(START);
        g.fillOval(p.x(first.get(0)) - 8, p.y(first.get(1)) - 8, 16, 16);
        g.setColor(Color.WHITE);
        PixelFont.draw(g, "S", p.x(first.get(0)) - 3, p.y(first.get(1)) - 4, 1);
        g.setColor(CURRENT);
        g.fillRect(p.x(last.get(0)) - 8, p.y(last.get(1)) - 8, 16, 16);
        g.setColor(Color.WHITE);
        PixelFont.draw(g, "E", p.x(last.get(0)) - 3, p.y(last.get(1)) - 4, 1);
      }

      g.setColor(ZONE_LABEL);
      PixelFont.draw(
          g, "GRAY=PAST TRIPS  RED=THIS TRIP  S=START  E=END", MARGIN, height - LEGEND_H + 6, 2);
    } finally {
      g.dispose();
    }
    ByteArrayOutputStream out = new ByteArrayOutputStream();
    try {
      ImageIO.write(image, "png", out);
    } catch (IOException e) {
      throw new UncheckedIOException(e);
    }
    return out.toByteArray();
  }

  /** 지도 좌표(m) → 그림 좌표(px). y 는 뒤집는다 */
  private record Projection(double minX, double maxY) {
    int x(double mapX) {
      return MARGIN + (int) Math.round((mapX - minX) * SCALE);
    }

    int y(double mapY) {
      return MARGIN + (int) Math.round((maxY - mapY) * SCALE);
    }
  }

  private static Color fill(LayoutDocument.Zone zone) {
    String kind = zone.kind() == null ? "" : zone.kind();
    return switch (kind) {
      case "toilet" -> new Color(220, 235, 250);
      case "exit" -> new Color(250, 220, 220);
      case "corridor" -> new Color(250, 250, 250);
      case "room" -> new Color(243, 240, 230);
      default -> new Color(238, 238, 238);
    };
  }

  private static Path2D polygon(List<List<Double>> points, Projection p) {
    Path2D path = polyline(points, p);
    path.closePath();
    return path;
  }

  private static Path2D polyline(List<List<Double>> points, Projection p) {
    Path2D path = new Path2D.Double();
    for (int i = 0; i < points.size(); i++) {
      int x = p.x(points.get(i).get(0));
      int y = p.y(points.get(i).get(1));
      if (i == 0) {
        path.moveTo(x, y);
      } else {
        path.lineTo(x, y);
      }
    }
    return path;
  }

  /** 꼭짓점 평균. 구역 이름을 놓을 자리 */
  private static double[] center(List<List<Double>> polygon) {
    double x = 0;
    double y = 0;
    for (List<Double> point : polygon) {
      x += point.get(0);
      y += point.get(1);
    }
    return new double[] {x / polygon.size(), y / polygon.size()};
  }

  /** 진행 방향 화살표. {@value #ARROW_EVERY_M} m 마다 하나 */
  private static void arrows(Graphics2D g, List<List<Double>> points, Projection p) {
    double travelled = 0;
    double next = ARROW_EVERY_M;
    for (int i = 1; i < points.size(); i++) {
      double ax = points.get(i - 1).get(0);
      double ay = points.get(i - 1).get(1);
      double bx = points.get(i).get(0);
      double by = points.get(i).get(1);
      double step = Math.hypot(bx - ax, by - ay);
      travelled += step;
      if (travelled < next || step < 1e-6) {
        continue;
      }
      next = travelled + ARROW_EVERY_M;
      double ux = (p.x(bx) - p.x(ax));
      double uy = (p.y(by) - p.y(ay));
      double norm = Math.hypot(ux, uy);
      if (norm < 1e-6) {
        continue;
      }
      ux /= norm;
      uy /= norm;
      int tipX = p.x(bx);
      int tipY = p.y(by);
      Path2D head = new Path2D.Double();
      head.moveTo(tipX + ux * 7, tipY + uy * 7);
      head.lineTo(tipX - ux * 5 - uy * 6, tipY - uy * 5 + ux * 6);
      head.lineTo(tipX - ux * 5 + uy * 6, tipY - uy * 5 - ux * 6);
      head.closePath();
      g.fill(head);
    }
  }
}

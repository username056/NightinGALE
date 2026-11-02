"""U2 실측 기록기. uwb_distance_log.ino가 시리얼로 찍는 "M," 줄을 골라 실제 거리와 함께 CSV에 쌓고, 거리별로 요약한다.

설치: pip install pyserial
기록: python dist_logger.py log --port COM3 --true-cm 100 --seconds 60 --out u2_shield_stella.csv
      같은 --out에 거리별로 이어 붙인다(파일이 없으면 헤더를 쓴다).
요약: python dist_logger.py summary u2_shield_stella.csv [다른 CSV ...]
      여러 파일을 주면 합쳐서 거리별 성공률·평균·표준편차·편향과, 원시값 대 실제 거리의 기울기(1이면 cm, 10이면 mm)를 출력한다.
"""
import argparse
import csv
import os
import statistics
import time

FIELDS = ["true_cm", "pc_ms", "board_ms", "seq", "status", "distance_raw"]


def log(args):
    import serial

    new_file = not os.path.exists(args.out)
    kept = skipped = 0
    with serial.Serial(args.port, 115200, timeout=1) as port, open(args.out, "a", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        if new_file:
            writer.writerow(FIELDS)
        port.reset_input_buffer()
        print(f"recording true_cm={args.true_cm} for {args.seconds}s from {args.port} -> {args.out}")
        end = time.time() + args.seconds
        while time.time() < end:
            line = port.readline().decode("ascii", errors="replace").strip()
            if not line.startswith("M,"):
                continue
            parts = line.split(",")[1:]
            if len(parts) != 4 or not all(p.isdigit() for p in parts):
                skipped += 1  # 라이브러리 로그와 섞여 깨진 줄
                continue
            writer.writerow([args.true_cm, int(time.time() * 1000), *parts])
            kept += 1
            if kept % 25 == 0:
                f.flush()
                print(f"  {kept} rows, last status={parts[2]} distance_raw={parts[3]}")
    print(f"done: {kept} rows, {skipped} broken lines skipped")


def summary(args):
    by_true = {}
    for path in args.csv:
        with open(path, encoding="utf-8") as f:
            for row in csv.DictReader(f):
                by_true.setdefault(int(row["true_cm"]), []).append(row)

    print("true_cm  rows  ok_rate  mean   median  stdev  min   max   bias_cm")
    xs, ys = [], []
    for true_cm in sorted(by_true):
        rows = by_true[true_cm]
        ok = [int(r["distance_raw"]) for r in rows if r["status"] == "0" and r["distance_raw"] != "65535"]
        if not ok:
            print(f"{true_cm:7d}  {len(rows):4d}  {0:7.1%}  (no valid measurement)")
            continue
        mean = statistics.mean(ok)
        sd = statistics.stdev(ok) if len(ok) > 1 else 0.0
        print(f"{true_cm:7d}  {len(rows):4d}  {len(ok) / len(rows):7.1%}  {mean:6.1f} {statistics.median(ok):6.1f}"
              f"  {sd:5.1f}  {min(ok):4d}  {max(ok):4d}  {mean - true_cm:+7.1f}")
        xs.append(true_cm)
        ys.append(mean)

    if len(xs) >= 2:
        slope, intercept = statistics.linear_regression(xs, ys)
        print(f"\nraw = {slope:.3f} * true_cm {intercept:+.1f}  (기울기 1이면 원시값 단위가 cm, 10이면 mm)")


def main():
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="cmd", required=True)
    p_log = sub.add_parser("log")
    p_log.add_argument("--port", required=True)
    p_log.add_argument("--true-cm", type=int, required=True, help="줄자로 잰 실제 거리(cm)")
    p_log.add_argument("--seconds", type=float, default=60)
    p_log.add_argument("--out", required=True)
    p_sum = sub.add_parser("summary")
    p_sum.add_argument("csv", nargs="+")
    args = parser.parse_args()
    log(args) if args.cmd == "log" else summary(args)


if __name__ == "__main__":
    main()

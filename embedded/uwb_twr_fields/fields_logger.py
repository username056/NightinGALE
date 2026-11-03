"""U3 전 필드 기록기. uwb_twr_fields.ino가 시리얼로 찍는 "F," 줄을 골라 측정 조건과 함께 CSV에 쌓고, 조건별로 요약한다.

설치: pip install pyserial
기록: python fields_logger.py log --port COM4 --label clear --true-cm 200 --seconds 60 --out twr_fields.csv
      같은 --out에 조건별로 이어 붙인다(파일이 없으면 헤더를 쓴다). --label은 가림·방향 같은 조건 이름이다.
요약: python fields_logger.py summary twr_fields.csv [다른 CSV ...]
      조건(label, true_cm)과 상대(peer)별 성공률, 거리, nlos 분포, rssi, AoA 각도·신뢰도(fom)를 출력한다.
      한 조건에 상대가 둘 이상이면(1:N 개시자 기록) 같은 라운드(seq)에 모두 성공한 비율도 출력한다.
CSV는 Excel로 열어 보기만 한다. Excel에서 저장하면 pc_ms가 1.79E+12처럼 뭉개진다.
"""
import argparse
import csv
import os
import statistics
import time
from collections import Counter

BOARD_FIELDS = ["board_ms", "seq", "interval_ms", "rcr", "peer", "status", "nlos", "distance", "rssi",
                "az", "az_fom", "el", "el_fom", "dest_az", "dest_az_fom", "dest_el", "dest_el_fom", "slot"]
FIELDS = ["label", "true_cm", "pc_ms", *BOARD_FIELDS]


def parse(line):
    """'F,'로 시작하는 줄을 필드 목록으로 바꾼다. 다른 로그와 섞여 깨진 줄이면 None."""
    parts = line.split(",")[1:]
    if len(parts) != len(BOARD_FIELDS):
        return None
    try:
        for i, name in enumerate(BOARD_FIELDS):
            if name == "peer":
                int(parts[i], 16)
            else:
                int(parts[i])
    except ValueError:
        return None
    return parts


def log(args):
    import serial

    new_file = not os.path.exists(args.out)
    kept = skipped = 0
    with serial.Serial(args.port, 115200, timeout=1) as port, open(args.out, "a", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        if new_file:
            writer.writerow(FIELDS)
        port.reset_input_buffer()
        print(f"recording label={args.label} true_cm={args.true_cm} for {args.seconds}s from {args.port} -> {args.out}")
        end = time.time() + args.seconds
        while time.time() < end:
            line = port.readline().decode("ascii", errors="replace").strip()
            if not line.startswith("F,"):
                continue
            parts = parse(line)
            if parts is None:
                skipped += 1
                continue
            writer.writerow([args.label, args.true_cm, int(time.time() * 1000), *parts])
            kept += 1
            if kept % 25 == 0:
                f.flush()
                row = dict(zip(BOARD_FIELDS, parts))
                print(f"  {kept} rows, status={row['status']} d={row['distance']} nlos={row['nlos']}"
                      f" rssi={row['rssi']} az={row['az']}/{row['az_fom']} el={row['el']}/{row['el_fom']}")
    print(f"done: {kept} rows, {skipped} broken lines skipped")


def spread(values):
    """중앙값 [최소~최대]. 값이 하나뿐이면 그 값만."""
    if not values:
        return "-"
    lo, hi = min(values), max(values)
    if lo == hi:
        return f"{lo:g}"
    return f"{statistics.median(values):g} [{lo:g}~{hi:g}]"


def summary(args):
    groups = {}
    for path in args.csv:
        with open(path, encoding="utf-8") as f:
            for row in csv.DictReader(f):
                groups.setdefault((row["label"], int(row["true_cm"]), row["peer"]), []).append(row)

    for (label, true_cm, peer), rows in sorted(groups.items()):
        ok = [r for r in rows if r["status"] == "0" and r["distance"] != "65535"]
        print(f"\n== label={label} true_cm={true_cm} peer={peer}: {len(rows)} rows, ok {len(ok)} ({len(ok) / len(rows):.1%})")
        print(f"  status      {dict(Counter(r['status'] for r in rows))}")
        print(f"  interval_ms {dict(Counter(r['interval_ms'] for r in rows))}")
        if not ok:
            continue
        num = lambda key: [int(r[key]) for r in ok]
        deg = lambda key: [round(int(r[key]) / 128, 1) for r in ok]
        print(f"  distance    {spread(num('distance'))}")
        print(f"  nlos        {dict(Counter(r['nlos'] for r in ok))}")
        print(f"  rssi        {spread(num('rssi'))}")
        print(f"  slot        {dict(Counter(r['slot'] for r in ok))}")
        print(f"  rcr         {dict(Counter(r['rcr'] for r in ok))}")
        for key in ("az", "el", "dest_az", "dest_el"):
            print(f"  {key:<11} deg {spread(deg(key))}  fom {spread(num(key + '_fom'))}")

    # 1:N 개시자 기록: 같은 seq(라운드)에 응답자 전부가 성공했는지
    rounds = {}
    for (label, true_cm, peer), rows in groups.items():
        for r in rows:
            ok = r["status"] == "0" and r["distance"] != "65535"
            rounds.setdefault((label, true_cm), {}).setdefault(r["seq"], {})[peer] = ok
    for (label, true_cm), by_seq in sorted(rounds.items()):
        peers = {p for seq in by_seq.values() for p in seq}
        if len(peers) < 2:
            continue
        both = sum(1 for seq in by_seq.values() if len(seq) == len(peers) and all(seq.values()))
        print(f"\n== label={label} true_cm={true_cm} rounds: {len(by_seq)}, all {len(peers)} peers ok in {both}"
              f" ({both / len(by_seq):.1%})")


def main():
    parser = argparse.ArgumentParser()
    sub = parser.add_subparsers(dest="cmd", required=True)
    p_log = sub.add_parser("log")
    p_log.add_argument("--port", required=True)
    p_log.add_argument("--label", required=True, help="측정 조건 이름. 예) clear, body, rot90")
    p_log.add_argument("--true-cm", type=int, default=0, help="줄자로 잰 실제 거리(cm). 모르면 0")
    p_log.add_argument("--seconds", type=float, default=60)
    p_log.add_argument("--out", required=True)
    p_sum = sub.add_parser("summary")
    p_sum.add_argument("csv", nargs="+")
    args = parser.parse_args()
    log(args) if args.cmd == "log" else summary(args)


if __name__ == "__main__":
    main()

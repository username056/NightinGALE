"""C15 시험용 UDP 수신기. uwb_wifi_coexist.ino가 200ms마다 보내는 패킷을 받아 CSV로 남기고 수신율을 집계한다.

사용: python udp_receiver.py [--port 5005] [--out c15_order_B.csv] [--seconds 120]
--seconds가 지나거나 Ctrl+C로 끝내면 요약(받은 수, 순번 누락, 1초 이상 끊긴 구간)을 출력한다.
패킷 형식: order,seq,board_ms,cb_total,ok_total,last_distance
"""
import argparse
import csv
import socket
import time


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--port", type=int, default=5005)
    parser.add_argument("--out", default="c15_udp.csv")
    parser.add_argument("--seconds", type=float, default=0, help="0이면 Ctrl+C까지")
    args = parser.parse_args()

    sock = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
    sock.bind(("0.0.0.0", args.port))
    sock.settimeout(1.0)
    print(f"listening udp/{args.port} -> {args.out}")

    received = 0
    first_seq = last_seq = None
    seen = set()
    gaps = []  # (끊기기 전 수신 시각, 끊긴 초)
    last_recv = None
    start = time.time()

    with open(args.out, "w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow(["recv_ms", "src", "order", "seq", "board_ms", "cb_total", "ok_total", "last_distance"])
        try:
            while not args.seconds or time.time() - start < args.seconds:
                try:
                    data, addr = sock.recvfrom(256)
                except socket.timeout:
                    continue
                now = time.time()
                fields = data.decode("ascii", errors="replace").strip().split(",")
                writer.writerow([int(now * 1000), addr[0], *fields])
                f.flush()
                received += 1
                if last_recv is not None and now - last_recv >= 1.0:
                    gaps.append((last_recv - start, now - last_recv))
                last_recv = now
                try:
                    seq = int(fields[1])
                except (IndexError, ValueError):
                    print(f"bad packet from {addr[0]}: {data!r}")
                    continue
                seen.add(seq)
                first_seq = seq if first_seq is None else min(first_seq, seq)
                last_seq = seq if last_seq is None else max(last_seq, seq)
                if received % 25 == 0:
                    print(f"{now - start:7.1f}s recv={received} seq={seq} {','.join(fields)}")
        except KeyboardInterrupt:
            pass

    print("\n=== summary ===")
    print(f"received: {received}")
    if first_seq is not None:
        expected = last_seq - first_seq + 1
        print(f"seq {first_seq}..{last_seq}, expected {expected}, missing {expected - len(seen)}"
              f" ({(expected - len(seen)) / expected:.1%})")
    for at, length in gaps:
        print(f"gap: {length:.1f}s after {at:.1f}s")


if __name__ == "__main__":
    main()

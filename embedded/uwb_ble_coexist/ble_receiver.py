"""C15 후속 시험용 BLE 수신기. uwb_ble_coexist.ino가 200ms마다 보내는 Notify를 받아 CSV로 남기고 수신율을 집계한다.

설치: pip install bleak
사용: python ble_receiver.py [--name C33-UWB-TEST] [--out c15_ble_B.csv] [--seconds 180]
--seconds가 지나거나 Ctrl+C로 끝내면 요약(받은 수, 순번 누락, 1초 이상 끊긴 구간)을 출력한다.
Notify 형식(15바이트 little-endian): order(1) seq(4) board_ms(4) cb_total(2) ok_total(2) last_distance(2)
"""
import argparse
import asyncio
import csv
import struct
import time

from bleak import BleakClient, BleakScanner

STAT_CHAR = "7c1a0002-5e3f-4b8e-9a2d-1f6c0b5e9a10"


async def run(args):
    print(f"scanning for {args.name} ...")
    device = await BleakScanner.find_device_by_name(args.name, timeout=30.0)
    if device is None:
        print("not found. 보드가 광고 중([BLE] advertising)인지, 노트북 블루투스가 켜져 있는지 확인한다")
        return

    received = 0
    seen = set()
    gaps = []  # (끊기기 전 수신 시각, 끊긴 초)
    last_recv = None
    start = time.time()
    disconnected = asyncio.Event()

    with open(args.out, "w", newline="", encoding="utf-8") as f:
        writer = csv.writer(f)
        writer.writerow(["recv_ms", "order", "seq", "board_ms", "cb_total", "ok_total", "last_distance"])

        def on_notify(_, data: bytearray):
            nonlocal received, last_recv
            now = time.time()
            if len(data) != 15:
                print(f"bad packet: {data.hex()}")
                return
            order, seq, board_ms, cb, ok, dist = struct.unpack("<cIIHHH", data)
            writer.writerow([int(now * 1000), order.decode(), seq, board_ms, cb, ok, dist])
            f.flush()
            received += 1
            if last_recv is not None and now - last_recv >= 1.0:
                gaps.append((last_recv - start, now - last_recv))
            last_recv = now
            seen.add(seq)
            if received % 25 == 0:
                print(f"{now - start:7.1f}s recv={received} seq={seq} cb={cb} ok={ok} d={dist}")

        def on_disconnect(_):
            print(f"{time.time() - start:7.1f}s disconnected")
            disconnected.set()

        async with BleakClient(device, disconnected_callback=on_disconnect) as client:
            print(f"connected to {device.address}")
            await client.start_notify(STAT_CHAR, on_notify)
            try:
                timeout = args.seconds if args.seconds else None
                await asyncio.wait_for(disconnected.wait(), timeout=timeout)
            except asyncio.TimeoutError:
                pass
            if client.is_connected:
                await client.stop_notify(STAT_CHAR)

    print("\n=== summary ===")
    print(f"received: {received}")
    if seen:
        first, last = min(seen), max(seen)
        expected = last - first + 1
        missing = expected - len(seen)
        print(f"seq {first}..{last}, expected {expected}, missing {missing} ({missing / expected:.1%})")
    for at, length in gaps:
        print(f"gap: {length:.1f}s after {at:.1f}s")


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument("--name", default="C33-UWB-TEST")
    parser.add_argument("--out", default="c15_ble.csv")
    parser.add_argument("--seconds", type=float, default=0, help="0이면 연결이 끊기거나 Ctrl+C까지")
    args = parser.parse_args()
    try:
        asyncio.run(run(args))
    except KeyboardInterrupt:
        pass


if __name__ == "__main__":
    main()

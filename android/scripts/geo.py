"""Готовит списки адресов для правил: geosite целиком, из geoip только нужные страны.

Запуск: python3 geo.py <папка с geosite.dat и geoip.dat от v2fly>
"""
import sys
from pathlib import Path

KEEP = {"PRIVATE", "RU", "BY", "KZ"}
OUT = Path(__file__).resolve().parent.parent / "app/src/main/assets/geo"


def varint(data, i):
    shift = value = 0
    while True:
        byte = data[i]
        i += 1
        value |= (byte & 127) << shift
        shift += 7
        if byte < 128:
            return value, i


def entries(data):
    i = 0
    while i < len(data):
        start = i
        _, i = varint(data, i)
        size, i = varint(data, i)
        body = data[i:i + size]
        i += size
        _, j = varint(body, 0)
        length, j = varint(body, j)
        yield body[j:j + length].decode(), data[start:i]


source = Path(sys.argv[1])
OUT.mkdir(parents=True, exist_ok=True)
site = (source / "geosite.dat").read_bytes()
(OUT / "geosite.dat").write_bytes(site)
kept = {code: raw for code, raw in entries((source / "geoip.dat").read_bytes()) if code in KEEP}
assert kept.keys() == KEEP
(OUT / "geoip.dat").write_bytes(b"".join(kept.values()))
# По этому списку приложение отбрасывает правила, которых нет в базах: иначе ядро не запустится.
(OUT / "index.txt").write_text("\n".join([f"geosite:{c.lower()}" for c, _ in entries(site)] + [f"geoip:{c.lower()}" for c in sorted(kept)]) + "\n")

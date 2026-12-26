#!/usr/bin/env python3
"""Resume una captura de hub_trace.log correlacionando por oferta.

Uso:
    tools/hub_report.py <hub_trace.txt>            # resumen por oferta
    tools/hub_report.py <hub_trace.txt> --ref ID   # línea de tiempo de una oferta
    tools/hub_report.py <hub_trace.txt> --raw      # todas las líneas ordenadas

No necesita el teléfono: trabaja sobre el archivo exportado por hub_capture.sh.
"""

import re
import sys
from collections import OrderedDict

LINE_RE = re.compile(r"^ts=(\d+) t=(\S+) stage=(\S+)(.*)$")
FIELD_RE = re.compile(r"(\w+)=([^=]*?)(?= \w+=|$)")

MILESTONES = [
    "HUB_OFFER",
    "HUB_PERSIST",
    "HUD_SHOW_POST",
    "HUD_ADDED",
    "CLICK_RAW",
    "ACCEPT_CLICK",
    "ACCEPT_SCREEN",
    "ACCEPT_MATCH",
    "ROOM_ACCEPT",
    "REJECT_CONFIRMED",
    "REJECT_IGNORED",
    "REJECT_NONE",
    "FINISH_CLICK",
    "FINISH_SCREEN",
    "HUB_FINISH",
    "HUD_TIMEOUT",
    "HUD_DISMISS",
]


def parse(path):
    records = []
    with open(path, "r", encoding="utf-8", errors="replace") as fh:
        for raw in fh:
            raw = raw.strip()
            m = LINE_RE.match(raw)
            if not m:
                continue
            ts = int(m.group(1))
            stage = m.group(3)
            rest = m.group(4)
            fields = dict(FIELD_RE.findall(rest))
            records.append({
                "ts": ts,
                "time": m.group(2),
                "stage": stage,
                "ref": fields.get("ref"),
                "fields": fields,
                "raw": raw,
            })
    records.sort(key=lambda r: r["ts"])
    return records


def short(stage, fields):
    keys = ("decision", "result", "reason", "source", "path", "engineOffer",
            "detectorRef", "rowId", "engineTrip", "engineOfferAfter")
    parts = [stage]
    for key in keys:
        if key in fields and fields[key] not in ("", "null", "None"):
            parts.append(f"{key}={fields[key]}")
    return " ".join(parts)


def anomalies(ref, rows):
    stages = [r["stage"] for r in rows]
    out = []

    if "HUB_OFFER" in stages and "HUD_ADDED" not in stages:
        if "HUD_PERMISSION_DENIED" in stages:
            out.append("HUD no mostrado: permiso de overlay denegado")
        elif "HUD_ERROR" in stages:
            out.append("HUD no mostrado: error al agregar la vista")
        elif "HUD_TIMEOUT" in stages:
            out.append("HUD cerrado por cuenta atrás antes de confirmarse")
        else:
            out.append("oferta detectada sin HUD_ADDED")
    if "HUB_DEDUP_SUPPRESS" in stages:
        out.append("oferta suprimida por deduplicación")
    if "HUB_VALIDATE_REJECT" in stages:
        out.append("oferta rechazada por validación")
    if "REJECT_NONE" in stages:
        out.append("clic de X no reconocido como rechazo (REJECT_NONE)")
    if "REJECT_IGNORED" in stages:
        reasons = [r["fields"].get("reason", "") for r in rows if r["stage"] == "REJECT_IGNORED"]
        out.append("clic de X ignorado: " + ", ".join(filter(None, reasons)))
    if any(r["stage"] == "WATCHER_STOP" and r["fields"].get("reason") == "hud_hidden" for r in rows) \
            and "REJECT_CONFIRMED" not in stages:
        out.append("watcher detenido porque el HUD ya no estaba visible")
    for r in rows:
        if r["stage"] == "ACCEPT_MATCH":
            src = r["fields"].get("source")
            if src in ("stub", "latest_any", "latest_platform"):
                out.append(f"aceptación emparejada por fallback: {src}")
        if r["stage"] in ("FINISH_CLICK", "FINISH_SCREEN"):
            engine = r["fields"].get("engineTripBefore")
            if engine not in (None, "null", "None"):
                out.append(f"{r['stage']} con viaje activo en el motor ({engine})")
    if any(r["stage"] in ("FINISH_CLICK", "FINISH_SCREEN") for r in rows) and "HUB_FINISH" not in stages:
        out.append("finalización detectada sin HUB_FINISH (posible motor desincronizado)")
    return out


def summary(records):
    by_ref = OrderedDict()
    orphans = []
    for r in records:
        if r["ref"]:
            by_ref.setdefault(r["ref"], []).append(r)
        else:
            orphans.append(r)

    print(f"Líneas: {len(records)} | ofertas con ref: {len(by_ref)} | sin ref: {len(orphans)}")
    if records:
        print(f"Rango: {records[0]['time']} -> {records[-1]['time']}")
    print()

    for ref, rows in by_ref.items():
        stages = [r["stage"] for r in rows]
        duration = rows[-1]["ts"] - rows[0]["ts"]
        present = [m for m in MILESTONES if m in stages]
        print(f"ref={ref}")
        print(f"  {rows[0]['time']} -> {rows[-1]['time']} ({duration} ms), {len(rows)} eventos")
        print("  " + " > ".join(present))
        for note in anomalies(ref, rows):
            print(f"  [AVISO] {note}")
        print()

    if orphans:
        counts = OrderedDict()
        for r in orphans:
            counts[r["stage"]] = counts.get(r["stage"], 0) + 1
        print("Eventos sin ref (antes de que exista la oferta):")
        for stage, count in counts.items():
            print(f"  {stage}: {count}")
        print()

    refs_with_stub = [
        ref for ref, rows in by_ref.items()
        if any(r["stage"] == "ACCEPT_MATCH" and r["fields"].get("source") == "stub" for r in rows)
    ]
    if refs_with_stub:
        print("Ofertas aceptadas con stub (importe 0): " + ", ".join(refs_with_stub))


def timeline(records, ref):
    rows = [r for r in records if r["ref"] == ref]
    if not rows:
        for candidate in records:
            if ref in candidate["raw"]:
                rows.append(candidate)
    if not rows:
        print(f"No hay líneas para ref={ref}", file=sys.stderr)
        return
    base = rows[0]["ts"]
    for r in rows:
        print(f"+{r['ts'] - base:>7} ms  {short(r['stage'], r['fields'])}")
        text = r["fields"].get("text")
        desc = r["fields"].get("desc")
        res = r["fields"].get("resId")
        if text or desc or res:
            print(f"           text={text!r} desc={desc!r} resId={res!r}")


def raw(records):
    for r in records:
        print(r["raw"])


def main():
    args = [a for a in sys.argv[1:]]
    if not args:
        print(__doc__, file=sys.stderr)
        return 2
    path = args.pop(0)
    records = parse(path)
    if "--ref" in args:
        idx = args.index("--ref")
        if idx + 1 >= len(args):
            print("Falta el valor de --ref", file=sys.stderr)
            return 2
        timeline(records, args[idx + 1])
    elif "--raw" in args:
        raw(records)
    else:
        summary(records)
    return 0


if __name__ == "__main__":
    sys.exit(main())

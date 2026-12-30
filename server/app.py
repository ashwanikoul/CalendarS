#!/usr/bin/env python3
"""
CalendarS Self-Hosted NAS Server (v2.0)
Zero external dependencies — runs on Python 3.12+ stdlib + SQLite (WAL mode).
Provides:
  - Passphrase login / device pairing -> persistent Bearer sync token
  - Offline-first Last-Write-Wins (LWW) + tombstone two-way sync (/api/sync)
  - Full Web UI (/) matching CalendarS mobile design
  - Optional read-only iCalendar (.ics) feed (/api/calendar.ics?token=...)
"""

from __future__ import annotations

import datetime as dt
import hashlib
import hmac
import json
import os
import secrets
import sqlite3
import threading
import time
from http import HTTPStatus
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from pathlib import Path
from typing import Any
from urllib.parse import parse_qs, urlparse

SERVER_VERSION = "2.3.0"
HOST = os.environ.get("CALENDARS_HOST", "0.0.0.0")
PORT = int(os.environ.get("CALENDARS_PORT", "8787"))
DATA_DIR = Path(os.environ.get("CALENDARS_DATA_DIR", "/data"))
DB_PATH = DATA_DIR / "calendars.db"
SERVER_NAME = os.environ.get("CALENDARS_SERVER_NAME", "CalendarS NAS")
PASSPHRASE = os.environ.get("CALENDARS_PASSPHRASE", "").strip()
ENV_SYNC_TOKEN = os.environ.get("CALENDARS_SYNC_TOKEN", "").strip()
STATIC_DIR = Path(__file__).resolve().parent / "static"

DB_LOCK = threading.RLock()
AUTH_FAILURES: dict[str, list[float]] = {}
AUTH_LOCK = threading.Lock()
_SCHEMA_VERIFIED = False


def ensure_schema(conn: sqlite3.Connection) -> None:
    global _SCHEMA_VERIFIED
    if _SCHEMA_VERIFIED:
        return
    ev_cols = {r["name"] for r in conn.execute("PRAGMA table_info(events)").fetchall()}
    if "recurrence_rule" not in ev_cols:
        conn.execute("ALTER TABLE events ADD COLUMN recurrence_rule TEXT")
    if "recurrence_until_millis" not in ev_cols:
        conn.execute("ALTER TABLE events ADD COLUMN recurrence_until_millis INTEGER")
    _SCHEMA_VERIFIED = True


def now_ms() -> int:
    return int(time.time() * 1000)


def get_conn() -> sqlite3.Connection:
    DATA_DIR.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(str(DB_PATH), timeout=30.0, check_same_thread=False)
    conn.row_factory = sqlite3.Row
    conn.execute("PRAGMA journal_mode=WAL;")
    conn.execute("PRAGMA foreign_keys=ON;")
    conn.execute("PRAGMA synchronous=NORMAL;")
    return conn


def init_db() -> str:
    """Initialize SQLite schema and return the active persistent sync token."""
    with DB_LOCK:
        conn = get_conn()
        try:
            conn.executescript(
                """
                CREATE TABLE IF NOT EXISTS meta (
                    key TEXT PRIMARY KEY,
                    value TEXT NOT NULL
                );

                CREATE TABLE IF NOT EXISTS shift_presets (
                    sync_id TEXT PRIMARY KEY,
                    name TEXT NOT NULL,
                    short_code TEXT NOT NULL,
                    color_argb INTEGER NOT NULL,
                    start_minute INTEGER NOT NULL,
                    end_minute INTEGER NOT NULL,
                    is_all_day INTEGER NOT NULL DEFAULT 0,
                    is_overnight INTEGER NOT NULL DEFAULT 0,
                    reminder_enabled INTEGER NOT NULL DEFAULT 0,
                    reminder_minutes_before INTEGER NOT NULL DEFAULT 60,
                    sort_order INTEGER NOT NULL DEFAULT 0,
                    updated_at INTEGER NOT NULL,
                    deleted INTEGER NOT NULL DEFAULT 0
                );

                CREATE TABLE IF NOT EXISTS secondary_tags (
                    sync_id TEXT PRIMARY KEY,
                    name TEXT NOT NULL,
                    short_code TEXT NOT NULL,
                    color_argb INTEGER NOT NULL,
                    updated_at INTEGER NOT NULL,
                    deleted INTEGER NOT NULL DEFAULT 0
                );

                CREATE TABLE IF NOT EXISTS shift_assignments (
                    date_epoch_day INTEGER PRIMARY KEY,
                    preset_sync_id TEXT,
                    custom_name TEXT,
                    custom_short_code TEXT,
                    custom_color_argb INTEGER,
                    custom_start_minute INTEGER,
                    custom_end_minute INTEGER,
                    custom_is_all_day INTEGER NOT NULL DEFAULT 0,
                    custom_is_overnight INTEGER NOT NULL DEFAULT 0,
                    secondary_tag_name TEXT,
                    secondary_tag_code TEXT,
                    secondary_tag_color_argb INTEGER,
                    notes TEXT NOT NULL DEFAULT '',
                    reminder_enabled INTEGER,
                    reminder_minutes_before INTEGER,
                    updated_at INTEGER NOT NULL,
                    deleted INTEGER NOT NULL DEFAULT 0
                );

                CREATE TABLE IF NOT EXISTS events (
                    sync_id TEXT PRIMARY KEY,
                    title TEXT NOT NULL,
                    description TEXT NOT NULL DEFAULT '',
                    location TEXT NOT NULL DEFAULT '',
                    start_millis INTEGER NOT NULL,
                    end_millis INTEGER NOT NULL,
                    is_all_day INTEGER NOT NULL DEFAULT 0,
                    color_argb INTEGER NOT NULL,
                    reminder_minutes INTEGER,
                    recurrence_rule TEXT,
                    recurrence_until_millis INTEGER,
                    updated_at INTEGER NOT NULL,
                    deleted INTEGER NOT NULL DEFAULT 0
                );

                CREATE INDEX IF NOT EXISTS idx_presets_updated ON shift_presets(updated_at);
                CREATE INDEX IF NOT EXISTS idx_tags_updated ON secondary_tags(updated_at);
                CREATE INDEX IF NOT EXISTS idx_assignments_updated ON shift_assignments(updated_at);
                CREATE INDEX IF NOT EXISTS idx_events_updated ON events(updated_at);
                CREATE INDEX IF NOT EXISTS idx_events_start ON events(start_millis);
                """
            )
            # Lossless schema upgrade for existing v2.0 databases
            ensure_schema(conn)
            if ENV_SYNC_TOKEN:
                conn.execute(
                    "INSERT INTO meta(key, value) VALUES('sync_token', ?) "
                    "ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                    (ENV_SYNC_TOKEN,),
                )
                token = ENV_SYNC_TOKEN
            else:
                row = conn.execute("SELECT value FROM meta WHERE key='sync_token'").fetchone()
                if row:
                    token = row["value"]
                else:
                    token = secrets.token_urlsafe(32)
                    conn.execute("INSERT INTO meta(key, value) VALUES('sync_token', ?)", (token,))
            conn.commit()
            return token
        finally:
            conn.close()


def get_active_token() -> str:
    with DB_LOCK:
        conn = get_conn()
        try:
            row = conn.execute("SELECT value FROM meta WHERE key='sync_token'").fetchone()
            return row["value"] if row else ""
        finally:
            conn.close()


def rotate_token() -> str:
    new_token = secrets.token_urlsafe(32)
    with DB_LOCK:
        conn = get_conn()
        try:
            conn.execute(
                "INSERT INTO meta(key, value) VALUES('sync_token', ?) "
                "ON CONFLICT(key) DO UPDATE SET value=excluded.value",
                (new_token,),
            )
            conn.commit()
            return new_token
        finally:
            conn.close()


def verify_passphrase(candidate: str) -> bool:
    if not PASSPHRASE:
        return False
    return hmac.compare_digest(candidate.encode("utf-8"), PASSPHRASE.encode("utf-8"))


def verify_token(candidate: str) -> bool:
    active = get_active_token()
    if not active or not candidate:
        return False
    return hmac.compare_digest(candidate.encode("utf-8"), active.encode("utf-8"))


def check_rate_limit(client_ip: str) -> bool:
    """Allow up to 10 failed auth attempts per 60s per IP."""
    now = time.time()
    with AUTH_LOCK:
        attempts = [t for t in AUTH_FAILURES.get(client_ip, []) if now - t < 60.0]
        AUTH_FAILURES[client_ip] = attempts
        return len(attempts) < 10


def record_auth_failure(client_ip: str) -> None:
    with AUTH_LOCK:
        AUTH_FAILURES.setdefault(client_ip, []).append(time.time())


def row_to_preset(r: sqlite3.Row) -> dict[str, Any]:
    return {
        "syncId": r["sync_id"],
        "name": r["name"],
        "shortCode": r["short_code"],
        "colorArgb": r["color_argb"],
        "startMinute": r["start_minute"],
        "endMinute": r["end_minute"],
        "isAllDay": bool(r["is_all_day"]),
        "isOvernight": bool(r["is_overnight"]),
        "reminderEnabled": bool(r["reminder_enabled"]),
        "reminderMinutesBefore": r["reminder_minutes_before"],
        "sortOrder": r["sort_order"],
        "updatedAt": r["updated_at"],
        "deleted": bool(r["deleted"]),
    }


def row_to_tag(r: sqlite3.Row) -> dict[str, Any]:
    return {
        "syncId": r["sync_id"],
        "name": r["name"],
        "shortCode": r["short_code"],
        "colorArgb": r["color_argb"],
        "updatedAt": r["updated_at"],
        "deleted": bool(r["deleted"]),
    }


def row_to_assignment(r: sqlite3.Row) -> dict[str, Any]:
    return {
        "dateEpochDay": r["date_epoch_day"],
        "presetSyncId": r["preset_sync_id"],
        "customName": r["custom_name"],
        "customShortCode": r["custom_short_code"],
        "customColorArgb": r["custom_color_argb"],
        "customStartMinute": r["custom_start_minute"],
        "customEndMinute": r["custom_end_minute"],
        "customIsAllDay": bool(r["custom_is_all_day"]),
        "customIsOvernight": bool(r["custom_is_overnight"]),
        "secondaryTagName": r["secondary_tag_name"],
        "secondaryTagCode": r["secondary_tag_code"],
        "secondaryTagColorArgb": r["secondary_tag_color_argb"],
        "notes": r["notes"] or "",
        "reminderEnabled": None if r["reminder_enabled"] is None else bool(r["reminder_enabled"]),
        "reminderMinutesBefore": r["reminder_minutes_before"],
        "updatedAt": r["updated_at"],
        "deleted": bool(r["deleted"]),
    }


def row_to_event(r: sqlite3.Row) -> dict[str, Any]:
    return {
        "syncId": r["sync_id"],
        "title": r["title"],
        "description": r["description"] or "",
        "location": r["location"] or "",
        "startMillis": r["start_millis"],
        "endMillis": r["end_millis"],
        "isAllDay": bool(r["is_all_day"]),
        "colorArgb": r["color_argb"],
        "reminderMinutes": r["reminder_minutes"],
        "recurrenceRule": r["recurrence_rule"],
        "recurrenceUntilMillis": r["recurrence_until_millis"],
        "updatedAt": r["updated_at"],
        "deleted": bool(r["deleted"]),
    }


def perform_sync(payload: dict[str, Any]) -> dict[str, Any]:
    """
    Merge client changes into SQLite (Last-Write-Wins on updatedAt) and return
    all server records updated strictly after `lastSyncAt` (or full snapshot if 0).
    """
    last_sync_at = int(payload.get("lastSyncAt") or 0)
    in_presets = payload.get("presets") or []
    in_tags = payload.get("secondaryTags") or []
    in_assignments = payload.get("assignments") or []
    in_events = payload.get("events") or []

    server_time = now_ms()
    accepted = {"presets": 0, "secondaryTags": 0, "assignments": 0, "events": 0}

    with DB_LOCK:
        conn = get_conn()
        try:
            ensure_schema(conn)
            # 1. Merge Shift Presets
            for item in in_presets:
                sid = str(item.get("syncId") or "").strip()
                if not sid:
                    continue
                inc_updated = int(item.get("updatedAt") or server_time)
                stored_updated = max(inc_updated, server_time)
                existing = conn.execute(
                    "SELECT updated_at FROM shift_presets WHERE sync_id = ?", (sid,)
                ).fetchone()
                if existing is None or inc_updated >= existing["updated_at"]:
                    conn.execute(
                        """
                        INSERT INTO shift_presets(
                            sync_id, name, short_code, color_argb, start_minute, end_minute,
                            is_all_day, is_overnight, reminder_enabled, reminder_minutes_before,
                            sort_order, updated_at, deleted
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT(sync_id) DO UPDATE SET
                            name=excluded.name,
                            short_code=excluded.short_code,
                            color_argb=excluded.color_argb,
                            start_minute=excluded.start_minute,
                            end_minute=excluded.end_minute,
                            is_all_day=excluded.is_all_day,
                            is_overnight=excluded.is_overnight,
                            reminder_enabled=excluded.reminder_enabled,
                            reminder_minutes_before=excluded.reminder_minutes_before,
                            sort_order=excluded.sort_order,
                            updated_at=excluded.updated_at,
                            deleted=excluded.deleted
                        """,
                        (
                            sid,
                            str(item.get("name", "")).strip() or "Shift",
                            str(item.get("shortCode", "")).strip()[:4].upper() or "SH",
                            int(item.get("colorArgb", 0xFF3B82F6)),
                            int(item.get("startMinute", 540)),
                            int(item.get("endMinute", 1020)),
                            1 if item.get("isAllDay") else 0,
                            1 if item.get("isOvernight") else 0,
                            1 if item.get("reminderEnabled") else 0,
                            int(item.get("reminderMinutesBefore", 60)),
                            int(item.get("sortOrder", 0)),
                            stored_updated,
                            1 if item.get("deleted") else 0,
                        ),
                    )
                    accepted["presets"] += 1

            # 2. Merge Secondary Tags
            for item in in_tags:
                sid = str(item.get("syncId") or "").strip()
                if not sid:
                    continue
                inc_updated = int(item.get("updatedAt") or server_time)
                stored_updated = max(inc_updated, server_time)
                existing = conn.execute(
                    "SELECT updated_at FROM secondary_tags WHERE sync_id = ?", (sid,)
                ).fetchone()
                if existing is None or inc_updated >= existing["updated_at"]:
                    conn.execute(
                        """
                        INSERT INTO secondary_tags(sync_id, name, short_code, color_argb, updated_at, deleted)
                        VALUES (?, ?, ?, ?, ?, ?)
                        ON CONFLICT(sync_id) DO UPDATE SET
                            name=excluded.name,
                            short_code=excluded.short_code,
                            color_argb=excluded.color_argb,
                            updated_at=excluded.updated_at,
                            deleted=excluded.deleted
                        """,
                        (
                            sid,
                            str(item.get("name", "")).strip() or "Tag",
                            str(item.get("shortCode", "")).strip()[:3].upper() or "TG",
                            int(item.get("colorArgb", 0xFFEC4899)),
                            stored_updated,
                            1 if item.get("deleted") else 0,
                        ),
                    )
                    accepted["secondaryTags"] += 1

            # 3. Merge Shift Assignments (keyed by dateEpochDay)
            for item in in_assignments:
                if item.get("dateEpochDay") is None:
                    continue
                epoch_day = int(item["dateEpochDay"])
                inc_updated = int(item.get("updatedAt") or server_time)
                stored_updated = max(inc_updated, server_time)
                existing = conn.execute(
                    "SELECT updated_at FROM shift_assignments WHERE date_epoch_day = ?", (epoch_day,)
                ).fetchone()
                if existing is None or inc_updated >= existing["updated_at"]:
                    rem_en = item.get("reminderEnabled")
                    rem_en_val = None if rem_en is None else (1 if rem_en else 0)
                    rem_min = item.get("reminderMinutesBefore")
                    rem_min_val = None if rem_min is None else int(rem_min)
                    conn.execute(
                        """
                        INSERT INTO shift_assignments(
                            date_epoch_day, preset_sync_id, custom_name, custom_short_code,
                            custom_color_argb, custom_start_minute, custom_end_minute,
                            custom_is_all_day, custom_is_overnight,
                            secondary_tag_name, secondary_tag_code, secondary_tag_color_argb,
                            notes, reminder_enabled, reminder_minutes_before, updated_at, deleted
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT(date_epoch_day) DO UPDATE SET
                            preset_sync_id=excluded.preset_sync_id,
                            custom_name=excluded.custom_name,
                            custom_short_code=excluded.custom_short_code,
                            custom_color_argb=excluded.custom_color_argb,
                            custom_start_minute=excluded.custom_start_minute,
                            custom_end_minute=excluded.custom_end_minute,
                            custom_is_all_day=excluded.custom_is_all_day,
                            custom_is_overnight=excluded.custom_is_overnight,
                            secondary_tag_name=excluded.secondary_tag_name,
                            secondary_tag_code=excluded.secondary_tag_code,
                            secondary_tag_color_argb=excluded.secondary_tag_color_argb,
                            notes=excluded.notes,
                            reminder_enabled=excluded.reminder_enabled,
                            reminder_minutes_before=excluded.reminder_minutes_before,
                            updated_at=excluded.updated_at,
                            deleted=excluded.deleted
                        """,
                        (
                            epoch_day,
                            item.get("presetSyncId"),
                            item.get("customName"),
                            item.get("customShortCode"),
                            None if item.get("customColorArgb") is None else int(item["customColorArgb"]),
                            None if item.get("customStartMinute") is None else int(item["customStartMinute"]),
                            None if item.get("customEndMinute") is None else int(item["customEndMinute"]),
                            1 if item.get("customIsAllDay") else 0,
                            1 if item.get("customIsOvernight") else 0,
                            item.get("secondaryTagName"),
                            item.get("secondaryTagCode"),
                            None if item.get("secondaryTagColorArgb") is None else int(item["secondaryTagColorArgb"]),
                            str(item.get("notes") or ""),
                            rem_en_val,
                            rem_min_val,
                            stored_updated,
                            1 if item.get("deleted") else 0,
                        ),
                    )
                    accepted["assignments"] += 1

            # 4. Merge Events
            for item in in_events:
                sid = str(item.get("syncId") or "").strip()
                if not sid:
                    continue
                inc_updated = int(item.get("updatedAt") or server_time)
                stored_updated = max(inc_updated, server_time)
                raw_rule = item.get("recurrenceRule")
                rule = str(raw_rule).strip().upper() if raw_rule else None
                if rule not in ("DAILY", "WEEKLY", "MONTHLY", "YEARLY"):
                    rule = None
                existing = conn.execute(
                    "SELECT updated_at, recurrence_rule, deleted FROM events WHERE sync_id = ?", (sid,)
                ).fetchone()
                # Auto-heal recurring events that were previously synced to a v2.0 server (which dropped recurrence_rule)
                backfill_recurrence = (
                    existing is not None
                    and not existing["deleted"]
                    and not item.get("deleted")
                    and existing["recurrence_rule"] is None
                    and rule is not None
                )
                if existing is None or inc_updated >= existing["updated_at"] or backfill_recurrence:
                    rem_min = item.get("reminderMinutes")
                    raw_until = item.get("recurrenceUntilMillis")
                    until_ms = None if raw_until is None else int(raw_until)
                    conn.execute(
                        """
                        INSERT INTO events(
                            sync_id, title, description, location, start_millis, end_millis,
                            is_all_day, color_argb, reminder_minutes,
                            recurrence_rule, recurrence_until_millis, updated_at, deleted
                        ) VALUES (?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
                        ON CONFLICT(sync_id) DO UPDATE SET
                            title=excluded.title,
                            description=excluded.description,
                            location=excluded.location,
                            start_millis=excluded.start_millis,
                            end_millis=excluded.end_millis,
                            is_all_day=excluded.is_all_day,
                            color_argb=excluded.color_argb,
                            reminder_minutes=excluded.reminder_minutes,
                            recurrence_rule=excluded.recurrence_rule,
                            recurrence_until_millis=excluded.recurrence_until_millis,
                            updated_at=excluded.updated_at,
                            deleted=excluded.deleted
                        """,
                        (
                            sid,
                            str(item.get("title", "")).strip() or "Event",
                            str(item.get("description") or ""),
                            str(item.get("location") or ""),
                            int(item.get("startMillis", server_time)),
                            int(item.get("endMillis", server_time + 3600_000)),
                            1 if item.get("isAllDay") else 0,
                            int(item.get("colorArgb", 0xFF3B82F6)),
                            None if rem_min is None else int(rem_min),
                            rule,
                            until_ms,
                            stored_updated,
                            1 if item.get("deleted") else 0,
                        ),
                    )
                    accepted["events"] += 1

            conn.commit()

            # Return delta (or full state when lastSyncAt == 0)
            out_presets = [
                row_to_preset(r)
                for r in conn.execute(
                    "SELECT * FROM shift_presets WHERE updated_at > ? ORDER BY sort_order ASC",
                    (last_sync_at,),
                ).fetchall()
            ]
            out_tags = [
                row_to_tag(r)
                for r in conn.execute(
                    "SELECT * FROM secondary_tags WHERE updated_at > ?",
                    (last_sync_at,),
                ).fetchall()
            ]
            out_assignments = [
                row_to_assignment(r)
                for r in conn.execute(
                    "SELECT * FROM shift_assignments WHERE updated_at > ? ORDER BY date_epoch_day ASC",
                    (last_sync_at,),
                ).fetchall()
            ]
            out_events = [
                row_to_event(r)
                for r in conn.execute(
                    "SELECT * FROM events WHERE updated_at > ? ORDER BY start_millis ASC",
                    (last_sync_at,),
                ).fetchall()
            ]

            return {
                "serverTime": server_time,
                "serverName": SERVER_NAME,
                "serverVersion": SERVER_VERSION,
                "accepted": accepted,
                "presets": out_presets,
                "secondaryTags": out_tags,
                "assignments": out_assignments,
                "events": out_events,
            }
        finally:
            conn.close()


def ics_escape(text: str) -> str:
    return (
        text.replace("\\", "\\\\")
        .replace("\r\n", "\\n")
        .replace("\n", "\\n")
        .replace(",", "\\,")
        .replace(";", "\\;")
    )


def build_ics_feed() -> str:
    """Export all non-deleted shifts and events on the NAS as a standard iCalendar (.ics) feed."""
    lines = [
        "BEGIN:VCALENDAR",
        "VERSION:2.0",
        "PRODID:-//CalendarS//Self-Hosted NAS//EN",
        f"X-WR-CALNAME:{ics_escape(SERVER_NAME)}",
    ]
    now_stamp = dt.datetime.now(dt.timezone.utc).strftime("%Y%m%dT%H%M%SZ")

    with DB_LOCK:
        conn = get_conn()
        try:
            presets = {
                r["sync_id"]: r
                for r in conn.execute("SELECT * FROM shift_presets WHERE deleted = 0").fetchall()
            }
            assignments = conn.execute(
                "SELECT * FROM shift_assignments WHERE deleted = 0 ORDER BY date_epoch_day ASC"
            ).fetchall()
            events = conn.execute(
                "SELECT * FROM events WHERE deleted = 0 ORDER BY start_millis ASC"
            ).fetchall()
        finally:
            conn.close()

    epoch = dt.date(1970, 1, 1)
    for a in assignments:
        preset = presets.get(a["preset_sync_id"]) if a["preset_sync_id"] else None
        if preset:
            title = preset["name"]
            short_code = preset["short_code"]
            start_min = preset["start_minute"]
            end_min = preset["end_minute"]
            all_day = bool(preset["is_all_day"])
            overnight = bool(preset["is_overnight"])
        elif a["custom_name"]:
            title = a["custom_name"]
            short_code = a["custom_short_code"] or title[:3].upper()
            start_min = a["custom_start_minute"] if a["custom_start_minute"] is not None else 540
            end_min = a["custom_end_minute"] if a["custom_end_minute"] is not None else 1020
            all_day = bool(a["custom_is_all_day"])
            overnight = bool(a["custom_is_overnight"])
        else:
            continue

        day = epoch + dt.timedelta(days=int(a["date_epoch_day"]))
        lines.append("BEGIN:VEVENT")
        lines.append(f"UID:shift-{day.isoformat()}@calendars.local")
        lines.append(f"DTSTAMP:{now_stamp}")
        lines.append(f"SUMMARY:{ics_escape(title)} [{ics_escape(short_code)}]")
        if all_day:
            next_day = day + dt.timedelta(days=1)
            lines.append(f"DTSTART;VALUE=DATE:{day.strftime('%Y%m%d')}")
            lines.append(f"DTEND;VALUE=DATE:{next_day.strftime('%Y%m%d')}")
        else:
            start_dt = dt.datetime.combine(day, dt.time(start_min // 60, start_min % 60))
            end_day = day + dt.timedelta(days=1) if (overnight or end_min <= start_min) else day
            end_dt = dt.datetime.combine(end_day, dt.time(end_min // 60, end_min % 60))
            lines.append(f"DTSTART:{start_dt.strftime('%Y%m%dT%H%M%S')}")
            lines.append(f"DTEND:{end_dt.strftime('%Y%m%dT%H%M%S')}")
        desc_parts = []
        if a["secondary_tag_name"]:
            desc_parts.append(f"Tag: {a['secondary_tag_name']}")
        if a["notes"]:
            desc_parts.append(a["notes"])
        if desc_parts:
            lines.append(f"DESCRIPTION:{ics_escape(' | '.join(desc_parts))}")
        lines.append("END:VEVENT")

    for ev in events:
        lines.append("BEGIN:VEVENT")
        lines.append(f"UID:event-{ev['sync_id']}@calendars.local")
        lines.append(f"DTSTAMP:{now_stamp}")
        lines.append(f"SUMMARY:{ics_escape(ev['title'])}")
        start_utc = dt.datetime.fromtimestamp(ev["start_millis"] / 1000.0, tz=dt.timezone.utc)
        end_utc = dt.datetime.fromtimestamp(ev["end_millis"] / 1000.0, tz=dt.timezone.utc)
        if ev["is_all_day"]:
            lines.append(f"DTSTART;VALUE=DATE:{start_utc.strftime('%Y%m%d')}")
            lines.append(f"DTEND;VALUE=DATE:{end_utc.strftime('%Y%m%d')}")
        else:
            lines.append(f"DTSTART:{start_utc.strftime('%Y%m%dT%H%M%SZ')}")
            lines.append(f"DTEND:{end_utc.strftime('%Y%m%dT%H%M%SZ')}")
        rule = ev["recurrence_rule"]
        if rule in ("DAILY", "WEEKLY", "MONTHLY", "YEARLY"):
            rrule = f"RRULE:FREQ={rule}"
            if ev["recurrence_until_millis"]:
                until_utc = dt.datetime.fromtimestamp(ev["recurrence_until_millis"] / 1000.0, tz=dt.timezone.utc)
                rrule += f";UNTIL={until_utc.strftime('%Y%m%dT235959Z')}"
            lines.append(rrule)
        if ev["location"]:
            lines.append(f"LOCATION:{ics_escape(ev['location'])}")
        if ev["description"]:
            lines.append(f"DESCRIPTION:{ics_escape(ev['description'])}")
        lines.append("END:VEVENT")

    lines.append("END:VCALENDAR")
    return "\r\n".join(lines) + "\r\n"


class CalendarSHandler(BaseHTTPRequestHandler):
    server_version = f"CalendarS/{SERVER_VERSION}"

    def log_message(self, format: str, *args: Any) -> None:
        # Concise structured log without leaking query tokens
        safe_path = self.path.split("?")[0]
        print(f"[{dt.datetime.now().strftime('%H:%M:%S')}] {self.client_address[0]} {self.command} {safe_path}")

    def _send_json(self, status: int, data: dict[str, Any]) -> None:
        body = json.dumps(data, separators=(",", ":")).encode("utf-8")
        self.send_response(status)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store")
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Headers", "Authorization, Content-Type")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.end_headers()
        self.wfile.write(body)

    def _send_bytes(self, status: int, body: bytes, content_type: str) -> None:
        self.send_response(status)
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Cache-Control", "no-store, no-cache, must-revalidate, max-age=0")
        self.send_header("Pragma", "no-cache")
        self.send_header("Expires", "0")
        self.end_headers()
        self.wfile.write(body)

    def _read_json(self) -> dict[str, Any] | None:
        try:
            length = int(self.headers.get("Content-Length", "0"))
            if length > 20 * 1024 * 1024:  # 20 MB cap
                return None
            raw = self.rfile.read(length) if length > 0 else b"{}"
            parsed = json.loads(raw.decode("utf-8"))
            return parsed if isinstance(parsed, dict) else None
        except Exception:
            return None

    def _bearer_token(self) -> str:
        auth = self.headers.get("Authorization", "")
        if auth.lower().startswith("bearer "):
            return auth[7:].strip()
        return ""

    def _require_auth(self) -> bool:
        if verify_token(self._bearer_token()):
            return True
        self._send_json(HTTPStatus.UNAUTHORIZED, {"error": "Unauthorized — invalid or missing sync token"})
        return False

    def do_OPTIONS(self) -> None:
        self.send_response(HTTPStatus.NO_CONTENT)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Headers", "Authorization, Content-Type")
        self.send_header("Access-Control-Allow-Methods", "GET, POST, OPTIONS")
        self.end_headers()

    def do_GET(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path

        if path == "/api/health":
            self._send_json(
                HTTPStatus.OK,
                {
                    "ok": True,
                    "name": SERVER_NAME,
                    "version": SERVER_VERSION,
                    "authConfigured": bool(PASSPHRASE),
                    "serverTime": now_ms(),
                },
            )
            return

        if path == "/api/status":
            if not self._require_auth():
                return
            with DB_LOCK:
                conn = get_conn()
                try:
                    counts = {
                        "presets": conn.execute("SELECT COUNT(*) FROM shift_presets WHERE deleted=0").fetchone()[0],
                        "secondaryTags": conn.execute("SELECT COUNT(*) FROM secondary_tags WHERE deleted=0").fetchone()[0],
                        "assignments": conn.execute("SELECT COUNT(*) FROM shift_assignments WHERE deleted=0").fetchone()[0],
                        "events": conn.execute("SELECT COUNT(*) FROM events WHERE deleted=0").fetchone()[0],
                    }
                finally:
                    conn.close()
            self._send_json(
                HTTPStatus.OK,
                {
                    "ok": True,
                    "name": SERVER_NAME,
                    "version": SERVER_VERSION,
                    "serverTime": now_ms(),
                    "counts": counts,
                    "tokenPreview": get_active_token()[:8] + "…",
                },
            )
            return

        if path == "/api/calendar.ics":
            qs = parse_qs(parsed.query)
            token = (qs.get("token") or [""])[0] or self._bearer_token()
            if not verify_token(token):
                self._send_json(HTTPStatus.UNAUTHORIZED, {"error": "Invalid token"})
                return
            ics = build_ics_feed().encode("utf-8")
            self._send_bytes(HTTPStatus.OK, ics, "text/calendar; charset=utf-8")
            return

        if path in ("/", "/index.html"):
            index_file = STATIC_DIR / "index.html"
            if index_file.exists():
                self._send_bytes(HTTPStatus.OK, index_file.read_bytes(), "text/html; charset=utf-8")
            else:
                self._send_json(HTTPStatus.NOT_FOUND, {"error": "Web UI not found"})
            return

        self._send_json(HTTPStatus.NOT_FOUND, {"error": "Not found"})

    def do_POST(self) -> None:
        parsed = urlparse(self.path)
        path = parsed.path

        if path == "/api/auth/pair":
            client_ip = self.client_address[0]
            if not check_rate_limit(client_ip):
                self._send_json(HTTPStatus.TOO_MANY_REQUESTS, {"error": "Too many attempts — wait 1 minute"})
                return
            body = self._read_json()
            if body is None:
                self._send_json(HTTPStatus.BAD_REQUEST, {"error": "Invalid JSON body"})
                return
            candidate = str(body.get("passphrase") or "").strip()
            if not PASSPHRASE:
                self._send_json(
                    HTTPStatus.SERVICE_UNAVAILABLE,
                    {"error": "Server passphrase not configured (set CALENDARS_PASSPHRASE)"},
                )
                return
            if not verify_passphrase(candidate):
                record_auth_failure(client_ip)
                self._send_json(HTTPStatus.UNAUTHORIZED, {"error": "Incorrect passphrase"})
                return
            self._send_json(
                HTTPStatus.OK,
                {
                    "ok": True,
                    "token": get_active_token(),
                    "serverName": SERVER_NAME,
                    "version": SERVER_VERSION,
                    "serverTime": now_ms(),
                },
            )
            return

        if path == "/api/auth/rotate":
            if not self._require_auth():
                return
            new_token = rotate_token()
            self._send_json(HTTPStatus.OK, {"ok": True, "token": new_token})
            return

        if path == "/api/sync":
            if not self._require_auth():
                return
            body = self._read_json()
            if body is None:
                self._send_json(HTTPStatus.BAD_REQUEST, {"error": "Invalid JSON sync payload"})
                return
            try:
                result = perform_sync(body)
                self._send_json(HTTPStatus.OK, result)
            except Exception as exc:
                import traceback
                traceback.print_exc()
                self._send_json(HTTPStatus.INTERNAL_SERVER_ERROR, {"error": f"Sync error: {exc}"})
            return

        self._send_json(HTTPStatus.NOT_FOUND, {"error": "Not found"})


def main() -> None:
    if not PASSPHRASE:
        print("WARNING: CALENDARS_PASSPHRASE is not set! Set it in docker-compose.yml or .env to enable pairing.")
    token = init_db()
    print(f"CalendarS NAS Server v{SERVER_VERSION} listening on http://{HOST}:{PORT}")
    print(f"Database: {DB_PATH}")
    print(f"Sync token ready: {token[:8]}... (use Web UI or pair with passphrase)")
    httpd = ThreadingHTTPServer((HOST, PORT), CalendarSHandler)
    try:
        httpd.serve_forever()
    except KeyboardInterrupt:
        print("\nShutting down CalendarS NAS Server...")
        httpd.shutdown()


if __name__ == "__main__":
    main()

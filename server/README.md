# CalendarS NAS Server (Self-Hosted Docker)

Host **CalendarS** privately on your own NAS (Synology, QNAP, TrueNAS SCALE, Unraid, Raspberry Pi, or any Linux Docker host) with **zero Google dependency**.

- **Tiny footprint**: Python 3.12 Alpine image (~55 MB), zero external dependencies, single SQLite database (`/data/calendars.db` in WAL mode).
- **Offline-first sync**: Your Android and iOS apps save everything locally and automatically sync two-way when your NAS is reachable on your local network (or over Tailscale / WireGuard / HTTPS reverse proxy).
- **Built-in Web UI**: Manage shifts, paint days, and edit events from any browser at `http://<nas-ip>:8787`.
- **Optional `.ics` feed**: Subscribe read-only from desktop calendar apps via `/api/calendar.ics?token=<your-token>`.

## Quick Start (Docker Compose)

1. Copy `.env.example` to `.env` and set your own strong passphrase:
   ```bash
   cd server
   cp .env.example .env
   nano .env
   ```
2. Start the container:
   ```bash
   docker compose up -d --build
   ```
3. Open the Web UI in your browser:
   ```
   http://<YOUR-NAS-IP>:8787
   ```
4. Pair your Android / iOS **CalendarS** app:
   - Open **CalendarS → Settings → NAS Sync**.
   - Enter your **Server URL** (e.g. `http://192.168.1.50:8787` or `https://calendars.yourdomain.com`).
   - Enter your **Passphrase** and tap **Connect & Sync**.
   - That's it — your phone receives a persistent sync token and automatically syncs whenever your NAS is reachable, while staying 100% functional offline when you're away.

## Backups
All shifts, presets, tags, notes, and events live in a single SQLite file:
```
server/data/calendars.db
```
Back up the `server/data` folder with your NAS's built-in snapshot or backup tool.

## Remote Access (Optional)
- **Recommended**: Install **Tailscale** or **WireGuard** on your NAS and phone, then use your NAS's Tailscale IP (`http://100.x.y.z:8787`).
- **Reverse Proxy**: Put Caddy, Nginx Proxy Manager, or Traefik in front of port `8787` with HTTPS, and enter `https://calendars.yourdomain.com` in the CalendarS app.

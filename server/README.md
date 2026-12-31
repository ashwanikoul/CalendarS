# CalendarS NAS Server (Self-Hosted Docker)

Host **CalendarS** privately on your own NAS (Synology, QNAP, TrueNAS SCALE, Unraid, Raspberry Pi, or any Linux Docker host) with **zero Google dependency**.

- **Tiny footprint**: Python 3.12 Alpine image (~55 MB), zero external dependencies, single SQLite database (`/data/calendars.db` in WAL mode).
- **Offline-first sync**: Your Android app saves everything locally and automatically syncs two-way when your NAS is reachable on your local network (or over Tailscale / WireGuard / HTTPS reverse proxy).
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
4. Pair your Android **CalendarS** app:
   - Open **CalendarS → NAS & Settings**.
   - Enter your **LAN Server URL** (e.g. `http://192.168.1.50:8787`) and optional **Tailscale Server URL** (e.g. `http://ugreenology:8787`).
   - Enter your **Passphrase** and tap **Connect & Sync**.
   - That's it — your phone receives a persistent sync token and automatically syncs whenever your NAS is reachable, while staying 100% functional offline when you're away.

## Synology DSM (Container Manager) Step-by-Step

1. Open **File Station** on your Synology NAS and create this folder structure inside your `docker` shared folder:
   ```text
   docker/
   └── calendars/
       ├── data/                ← empty folder (stores calendars.db)
       ├── static/
       │   └── index.html       ← copy from server/static/index.html
       ├── app.py               ← copy from server/app.py
       ├── Dockerfile           ← copy from server/Dockerfile
       └── docker-compose.yml   ← copy from server/docker-compose.yml
   ```
2. Open **Container Manager → Project → Create**:
   - **Project name**: `calendars`
   - **Path**: `/docker/calendars`
   - **Source**: Choose **Use existing `docker-compose.yml`** (or paste the compose YAML directly) and replace `change-me-please` with your own passphrase + timezone (e.g. `Europe/London`).
   - Click **Next → Done** (Container Manager builds the image and starts the container automatically).
3. Open `http://<YOUR-SYNOLOGY-IP>:8787` in your browser, or pair your phone in **CalendarS → Settings → Self-Hosted NAS Sync**.

### Adding to Homepage Dashboard (`services.yaml`)

```yaml
- CalendarS:
    icon: calendar.png
    href: http://<YOUR-SYNOLOGY-IP>:8787
    description: Self-Hosted Shift Calendar
    siteMonitor: http://<YOUR-SYNOLOGY-IP>:8787/api/health
```

## Backups
All shifts, presets, tags, notes, and events live in a single SQLite file:
```
server/data/calendars.db
```
Back up the `server/data` folder with your NAS's built-in snapshot or backup tool.

## Remote Access (Optional)
- **Recommended**: Install **Tailscale** or **WireGuard** on your NAS and phone, then use your NAS's Tailscale IP (`http://100.x.y.z:8787`).
- **Reverse Proxy**: Put Caddy, Nginx Proxy Manager, or Traefik in front of port `8787` with HTTPS, and enter `https://calendars.yourdomain.com` in the CalendarS app.

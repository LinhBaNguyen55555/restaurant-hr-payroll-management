---
name: local-pwa-and-tunnel-testing
description: >-
  Use when starting or stopping local backend/frontend servers, exposing the Vite
  PWA over HTTPS for iPhone/mobile testing with Cloudflare Tunnel, fixing Vite port
  conflicts (5173 vs 5174), or querying/updating branch GPS coordinates in MySQL.
---

# Local PWA & Mobile Tunnel Testing Runbook

## 1. Clean Server Startup (Single Origin Port `5173`)
1. Before starting local servers, ensure ports `8080`, `5173`, and `5174` have no duplicate listeners (`Get-NetTCPConnection -LocalPort 8080,5173,5174 -State Listen`). Do not run a second Vite instance on `5174`—different ports split session cookies and PWA caches.
2. Backend (port `8080`):
   - `Set-Location backend; .\mvnw.cmd spring-boot:run`
3. Frontend (port `5173`):
   - Desktop hot-reload (`DEV` unregisters SW): `Set-Location frontend; npm run dev`
   - Real PWA / Mobile test: `Set-Location frontend; npm run build; npm run preview` (`vite.config.ts` binds `127.0.0.1:5173`, sets `allowedHosts: true`, and rewrites proxy `origin` header to `http://127.0.0.1:5173`).
4. After rebuilding `frontend/dist/` (`npm run build`), terminate and restart the `vite preview` process bound to `5173` before verifying in Chrome, then instruct the user to hard-reload (`Ctrl+Shift+R`) so the latest asset hashes take effect immediately.

## 2. Cloudflare Quick Tunnel for Mobile HTTPS (Camera / GPS / iOS PWA)
1. Locate binary (`Get-Command cloudflared` or `C:\Program Files (x86)\cloudflared\cloudflared.exe`).
2. Always start with HTTP/2 to prevent QUIC/UDP DNS `i/o timeout` on Vietnam Wi-Fi or iPhone hotspots:
   ```powershell
   & "C:\Program Files (x86)\cloudflared\cloudflared.exe" tunnel --protocol http2 --url http://127.0.0.1:5173
   ```
3. Verify the generated `https://*.trycloudflare.com` URL serves `/api/v1/health` (`status: UP`) before sharing it with the user, and keep the terminal scrollback top block visible (`Your quick Tunnel has been created!`).
4. iPhone PWA installation requires **Safari** → Share icon → **Add to Home Screen** (only available over HTTPS `trycloudflare.com`). On desktop Chrome, if switching from an older Cache-First build, perform one `Ctrl+Shift+R` or DevTools → Application → Service Workers → Unregister.
5. If `trycloudflare.com` fails with HTTP `429` (`quick tunnel provisioning failed with status 429: [10000] Tunnelstore request failed`), stop retrying blindly; check `Test-Path "$env:USERPROFILE\.cloudflared\cert.pem"` and recommend waiting/changing network IP, authenticating with `cloudflared tunnel login`, or asking the user before switching to any third-party HTTPS tunnel.

## 3. MySQL Workbench / CLI Verification & GPS Test Updates
1. Read `DB_PASSWORD` from `backend/.env` in memory via `$env:MYSQL_PWD` (never print secrets to logs or responses) and invoke `C:\Program Files\MySQL\MySQL Server 8.0\bin\mysql.exe -u root -D restaurant_hr_payroll_management`.
2. When overriding geofence GPS coordinates for local testing, update **both** `branches` and `work_locations` for that `branch_id`, and note indoor laptop Wi-Fi geolocation may need a larger temporary radius (`300–500m`) vs. outdoor/mobile GPS (`150m`).

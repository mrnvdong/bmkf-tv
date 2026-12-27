#!/usr/bin/env bash
set -euo pipefail

# One-Command Zero-Touch Remote OTA Publisher for BMKF TV (com.bmkf.tv)
# Uploads the signed Release APK + manifest JSON directly to Cloudflare Edge KV (CARHUB_KV)
# so every installed BMKF TV across Vietnam & worldwide auto-detects and auto-updates on launch!
#
# Usage:
#   ./scripts/publish_ota.sh [--apk /path/to/app.apk] [--notes "Nội dung cập nhật"] [--force] [--telegram]

SCRIPT_DIR="$(cd "$(dirname "${BASH_SOURCE[0]}")" && pwd)"
PROJECT_DIR="$(cd "$SCRIPT_DIR/.." && pwd)"
if [ -d "/root/workspace/carhub-vf5" ]; then
  CARHUB_DIR="/root/workspace/carhub-vf5"
elif [ -d "$HOME/Documents/Carhub" ]; then
  CARHUB_DIR="$HOME/Documents/Carhub"
else
  CARHUB_DIR="/Users/dongnv/Documents/Carhub"
fi
if [ -z "${CLOUDFLARE_API_TOKEN:-}" ] && [ -f "$HOME/.gemini/config/cloudflare-api-token" ]; then
  export CLOUDFLARE_API_TOKEN="$(tr -d '\r\n' < "$HOME/.gemini/config/cloudflare-api-token")"
fi
KV_NAMESPACE_ID="599ef998d13140c2b85552e48c5b9b60"

GRADLE_FILE="$PROJECT_DIR/app/build.gradle.kts"
VERSION_CODE="$(grep -E 'versionCode\s*=\s*[0-9]+' "$GRADLE_FILE" | head -n1 | sed -E 's/[^0-9]+//g')"
VERSION_NAME="$(grep -E 'versionName\s*=\s*"[^"]+"' "$GRADLE_FILE" | head -n1 | sed -E 's/.*"([^"]+)".*/\1/')"

APK_PATH="$PROJECT_DIR/dist_builds/bmkf-tv-v${VERSION_NAME}-release.apk"
if [ ! -f "$APK_PATH" ] && [ -f "/Users/dongnv/Downloads/BMKF-TV.apk" ]; then
  APK_PATH="/Users/dongnv/Downloads/BMKF-TV.apk"
fi

RELEASE_NOTES="Cập nhật hiệu năng 60fps, nguồn Phim 4K, Truyền hình Quốc Tế & Thể thao trực tiếp mới nhất."
FORCE_UPDATE="false"
SEND_TELEGRAM="0"
OVERRIDE_VCODE=""
OVERRIDE_VNAME=""

while [ $# -gt 0 ]; do
  case "$1" in
    --apk)
      APK_PATH="$2"
      shift 2
      ;;
    --notes)
      RELEASE_NOTES="$2"
      shift 2
      ;;
    --force)
      FORCE_UPDATE="true"
      shift
      ;;
    --telegram)
      SEND_TELEGRAM="1"
      shift
      ;;
    --version-code)
      OVERRIDE_VCODE="$2"
      shift 2
      ;;
    --version-name)
      OVERRIDE_VNAME="$2"
      shift 2
      ;;
    *)
      echo "Unknown option: $1" >&2
      exit 1
      ;;
  esac
done

if [ -n "$OVERRIDE_VCODE" ]; then VERSION_CODE="$OVERRIDE_VCODE"; fi
if [ -n "$OVERRIDE_VNAME" ]; then VERSION_NAME="$OVERRIDE_VNAME"; fi

if [ ! -f "$APK_PATH" ]; then
  echo "[ERROR] APK file not found: $APK_PATH" >&2
  exit 1
fi

if stat --version >/dev/null 2>&1; then
  SIZE_BYTES="$(stat -c%s "$APK_PATH")"
else
  SIZE_BYTES="$(stat -f%z "$APK_PATH")"
fi
if command -v sha256sum >/dev/null 2>&1; then
  SHA256="$(sha256sum "$APK_PATH" | awk '{print $1}')"
else
  SHA256="$(shasum -a 256 "$APK_PATH" | awk '{print $1}')"
fi
PUBLISHED_AT="$(date -u +"%Y-%m-%dT%H:%M:%SZ")"

TMP_MANIFEST="$(mktemp /tmp/bmkf-ota-manifest-XXXXXX.json)"
cleanup() {
  rm -f "$TMP_MANIFEST"
}
trap cleanup EXIT

/usr/bin/python3 - "$TMP_MANIFEST" "$VERSION_CODE" "$VERSION_NAME" "$SHA256" "$SIZE_BYTES" "$FORCE_UPDATE" "$RELEASE_NOTES" "$PUBLISHED_AT" <<'PY'
import json, sys
out_path, v_code, v_name, sha, size_b, force_str, notes, pub_at = sys.argv[1:9]
payload = {
    "appId": "com.bmkf.tv",
    "versionCode": int(v_code),
    "versionName": v_name,
    "sha256": sha.lower(),
    "sizeBytes": int(size_b),
    "minSupportedVersionCode": 1,
    "forceUpdate": (force_str.lower() == "true"),
    "releaseNotes": notes,
    "publishedAt": pub_at,
}
with open(out_path, "w", encoding="utf-8") as f:
    json.dump(payload, f, ensure_ascii=False)
PY

echo "==> Publishing BMKF TV v${VERSION_NAME} (code=${VERSION_CODE}, size=${SIZE_BYTES}B, sha256=${SHA256:0:16}...) to Cloudflare Edge KV..."
(
  cd "$CARHUB_DIR"
  npx wrangler kv key put "bmkf_tv_ota:apk_latest" --namespace-id "$KV_NAMESPACE_ID" --path "$APK_PATH"
  npx wrangler kv key put "bmkf_tv_ota:manifest_v1" --namespace-id "$KV_NAMESPACE_ID" --path "$TMP_MANIFEST"
)

echo "==> Verifying live OTA endpoint https://car.nguyendong.cv/api/bmkf-update ..."
curl -fsS "https://car.nguyendong.cv/api/bmkf-update?_=$(date +%s)" | head -c 600
echo ""
echo "[OTA_PUBLISHED] Live download URL: https://car.nguyendong.cv/downloads/BMKF-TV.apk"

if [ "$SEND_TELEGRAM" = "1" ]; then
  /usr/bin/python3 - "$APK_PATH" "$VERSION_NAME" "$VERSION_CODE" "$RELEASE_NOTES" <<'PY'
import json, os, sys, urllib.request, uuid
apk_path, v_name, v_code, notes = sys.argv[1:5]
sys.path.insert(0, os.path.expanduser("~/.gemini/config/scripts"))
import telegram_notify as tn
cfg = tn.load_config()
token = cfg.get("bot_token") or cfg.get("token")
chat_id = str(cfg.get("chat_id"))
if not token or not chat_id:
    raise SystemExit("Missing telegram-notify.json config")

filename = f"BMKF-TV-v{v_name}.apk"
caption = (
    f"🎬 BMKF TV v{v_name} (Mã {v_code} — Đã phát hành OTA Tự động)\n"
    f"• {notes}\n"
    f"• Các TV đã cài từ bản v3.6.0+ khi bật app sẽ tự động quét, tải & cập nhật trực tiếp.\n"
    f"• Link tải luôn mới nhất cho bạn bè: https://car.nguyendong.cv/downloads/BMKF-TV.apk"
)

boundary = f"----BmkfOtaBoundary{uuid.uuid4().hex}"
parts = []
for k, v in [("chat_id", chat_id), ("caption", caption)]:
    parts.append(f"--{boundary}\r\nContent-Disposition: form-data; name=\"{k}\"\r\n\r\n{v}\r\n".encode("utf-8"))
with open(apk_path, "rb") as f:
    apk_bytes = f.read()
parts.append(
    f"--{boundary}\r\nContent-Disposition: form-data; name=\"document\"; filename=\"{filename}\"\r\nContent-Type: application/vnd.android.package-archive\r\n\r\n".encode("utf-8")
    + apk_bytes
    + f"\r\n--{boundary}--\r\n".encode("utf-8")
)
body = b"".join(parts)
req = urllib.request.Request(
    f"https://api.telegram.org/bot{token}/sendDocument",
    data=body,
    headers={"Content-Type": f"multipart/form-data; boundary={boundary}"},
    method="POST",
)
with urllib.request.urlopen(req, timeout=60) as resp:
    res = json.loads(resp.read().decode("utf-8"))
    print(f"[TELEGRAM_SENT] ok={res.get('ok')} message_id={res.get('result', {}).get('message_id')}")
PY
fi

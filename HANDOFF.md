# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA & AI Dịch Phụ đề Việt)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-16` — **Phiên bản:** `v3.7.0` (`versionCode = 21`), `schemaVersion = 12`, `minSdk = 21` / `targetSdk = 34`.
- **Build, Test & Unslop Audit (`colab-build-guard` trần 5 phút + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`)** trên toàn bộ 67 file nguồn.
  - **`60/60` Unit Tests Suite (`59` active + `1` optional liveSmoke skipped, `0` failed)** + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & `dist_builds/bmkf-tv-v3.7.0-release.apk` (**`3.9 MB`**, SHA-256 `a99cdc8961998cdb04e2e8fcbb93bc422563886e490be02ee9a5a80f55ef4dcb`); `0` session Colab treo, `0` Gradle/Kotlin daemon tồn đọng.
- **Triển khai & Kiểm định thực tế trên VINATV 4K (`192.168.1.31:5555`, Android 9 / SDK 28, 2 GB RAM):**
  - Đã cài đặt trực tiếp `v3.7.0` (`0` crash), xuất bản lên máy chủ **Cloudflare Edge OTA** (`https://car.nguyendong.cv/api/bmkf-update` & `https://car.nguyendong.cv/downloads/BMKF-TV.apk`) và đẩy file lên Telegram `@nguyendong1988`.
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **`v3.7.0` — AI Tự Động Dịch Phụ Đề Tiếng Việt Khi Thiếu Sub Việt (`AiSubtitleEngine.kt`, `TvPlayerActivity.kt`, `ShowBoxProvider.kt`, `SettingsScreen.kt`, `AiSubtitleEngineTest.kt`):**
  - **Tự nhận diện & kích hoạt thông minh:** Khi mở phim/tập phim không có `Vietsub` (và không phải luồng `Thuyết minh` / `Lồng tiếng`), trình phát tự động dò mã IMDb qua Cinemeta v3 + tìm phụ đề trên OpenSubtitles v3 & Stravo II (hỗ trợ cả tiếng Anh, Trung, Hàn, Nhật, Tây Ban Nha, Pháp...); nếu dò được Sub Việt chuẩn thì gắn ngay, nếu chỉ có Sub ngoại ngữ thì **tự động bật AI Dịch Tiếng Việt**.
  - **Dịch AI Điện ảnh theo ngữ cảnh & Ưu tiên vị trí đang xem (`Seek-Aware Progressive Window`):** Gọi Cloudflare Workers AI (`https://car.nguyendong.cv/api/ai-sub` → `@cf/aisingapore/gemma-sea-lion-v4-27b-it` + Cache KV toàn cầu 30 ngày + dự phòng Neural GTX batch trực tiếp trên máy), ưu tiên dịch ngay 22 câu tại đúng giây người dùng đang xem/tua tới (hiện chữ sau ~1.5s, **không rebuffer video**), đồng thời dịch nốt toàn bộ phim ở nền và lưu cache đĩa `cacheDir/ai_subtitles/`.
  - **Hỗ trợ cả luồng phụ đề nhúng (`Player.Listener.onCues`) & 2 chế độ hiển thị:** Trong bảng `Phụ đề` có sẵn **`AI Dịch Tiếng Việt`** và **`AI Song ngữ Việt · Gốc`** (kèm huy hiệu `AI VI` trên HUD và công tắc `AI tự dịch khi thiếu Sub Việt` trong `Cài đặt`).
- **`v3.6.0` — Hệ thống Tự động Cập nhật Từ xa (Remote OTA Auto-Update) Toàn cầu 24/7 (`AppUpdateManager.kt`, `OtaUpdateDialog.kt`, `./scripts/publish_ota.sh`):** Tự quét `https://car.nguyendong.cv/api/bmkf-update` khi mở app, tự tải APK, xác thực chữ ký `SHA-256` và mở thẳng trình cài đặt Android TV.
- **`v3.5.0` — Đại tu Giao diện Apple TV+ tvOS 18 Obsidian Cinema & Tối ưu 60fps (`p50: 53ms → 18ms`, `p99: 2700ms → 113ms`, `Missed Vsync: 55 → 2`, `RenderTarget: 28.22 MB → 1.41 MB`).**
- **`v3.4.0` — Đa nguồn Phim 4K (5 Engine ShowBox), Live TV `vmt47` (`Quốc Tế` 48 kênh & `Châu Á` 40 kênh), Sport TV 5 BLV + 28 FAST, Lọc 18+ 4 tầng & Đo tốc độ 24/7.**

## 3. Quyết định đã chốt & Không làm ngược lại
- **Mọi bản phát hành mới của BMKF TV đều build qua `~/.local/bin/colab-build-guard --max-total 300 --max-stall 90` (ký cùng `~/.android/debug.keystore`) rồi đẩy lên OTA qua `./scripts/publish_ota.sh --notes "..." --telegram`.**
- **Không dùng `Modifier.blur()`, không đổi tên `SourceId.K20` / `k20ManifestUrl`, không commit `local.properties` hay `.apk`, giữ repo `mrnvdong/bmkf-tv` ở chế độ `--private`.**

## 4. Lệnh phát hành OTA & Link chia sẻ cố định
```bash
./scripts/publish_ota.sh --notes "Nội dung nâng cấp mới" --telegram
# Link tải luôn mới nhất cho bạn bè: https://car.nguyendong.cv/downloads/BMKF-TV.apk
```

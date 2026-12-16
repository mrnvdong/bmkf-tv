# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA, Giọng nói & AI Dịch Phụ đề Việt)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-16` — **Phiên bản:** `v3.8.0` (`versionCode = 22`), `schemaVersion = 12`, `minSdk = 21` / `targetSdk = 34`.
- **Build, Test & Unslop Audit (`colab-build-guard` trần 5 phút + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`)**.
  - **`62/62` Unit Tests Suite (`61` active + `1` optional liveSmoke skipped, `0` failed)** + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & `dist_builds/bmkf-tv-v3.8.0-release.apk` (**`4.0 MB`**, SHA-256 `8c7e69596ae57d59f19f2230b89020dffad89281d67c3630a90736f1ff3a95d5`).
- **Triển khai & Kiểm định thực tế trên VINATV 4K (`192.168.1.31:5555`, Android 9 / SDK 28, 2 GB RAM):**
  - Đã cài đặt trực tiếp `v3.8.0` (`0` crash, Visual QA `SHIP / PASS`), xuất bản lên **Cloudflare Edge OTA** (`https://car.nguyendong.cv/api/bmkf-update` & `https://car.nguyendong.cv/downloads/BMKF-TV.apk`) và gửi file APK lên Telegram `@nguyendong1988` (`message_id: 1266`).
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **`v3.8.0` — Đồng bộ 100% Tính năng Thông minh từ BMK TV Home (`data/voice/*`, `VoiceOverlay.kt`, `BmkfTvApp.kt`, `LiveTvActivity.kt`, `SportTvScreen.kt`, `HomeScreen.kt`, `SettingsScreen.kt`, `LocalStorage.kt`):**
  - **Trợ lý Giọng nói Tiếng Việt 2 Kênh + Remote QR Điện thoại HTTPS (`box.nguyendong.cv/tv-remote` mã phòng riêng `bmkf-*` + LAN cổng `8788..8792` không đụng cổng `8787`):** Nhận diện tiếng Việt trực tiếp qua mic remote Bluetooth hoặc quét mã QR bằng iPhone/Android để nói & bấm D-Pad/chuyển kênh (kể cả ngay trong lúc đang xem Truyền hình `LiveTvActivity` hoặc trong `Tìm kiếm`).
  - **Watchdog Tự phục hồi Wi-Fi Android 9 & Biểu tượng Mạng Thời gian thực (`TvNetworkKind`):** Hiển thị trạng thái LAN / Wi-Fi / đang tự kết nối lại trên TopNav.
  - **Đồng bộ Thể thao 24/7, Kệ Truyền hình cá nhân hóa & Cài đặt nâng cao:** Bổ sung 2 kệ `Kênh Thể thao Quốc tế 24/7 (FAST)` & `Kênh Thể thao Việt Nam 24/7` + nút thông minh `Mở SportzX` (khi máy có cài SportzX); ưu tiên kênh `Vừa xem` + `Yêu thích` trên Trang chủ; thêm `Tự mở Truyền hình khi khởi động`, bảng `Chẩn đoán Sức khỏe Nguồn (Circuit Breaker + TTFB)`, tuần tự hóa `LocalStorage` an toàn đa luồng & tinh chỉnh hiển thị 2 dòng bảng `Phụ đề` AI.
- **`v3.7.0` — AI Tự Động Dịch Phụ Đề Tiếng Việt Khi Thiếu Sub Việt & `AI Song ngữ Việt · Gốc` (`AiSubtitleEngine.kt`, `TvPlayerActivity.kt`).**
- **`v3.6.0` — Hệ thống Tự động Cập nhật Từ xa (Remote OTA Auto-Update) Toàn cầu 24/7 (`AppUpdateManager.kt`, `OtaUpdateDialog.kt`, `./scripts/publish_ota.sh`).**
- **`v3.5.0` — Đại tu Giao diện Apple TV+ tvOS 18 Obsidian Cinema & Tối ưu 60fps (`p50: 18ms`, `Missed Vsync: 2`, `RenderTarget: 1.41 MB`).**

## 3. Quyết định đã chốt & Không làm ngược lại
- **Mọi bản phát hành mới của BMKF TV đều build qua `~/.local/bin/colab-build-guard --max-total 300 --max-stall 90` (ký `~/.android/debug.keystore`) rồi đẩy lên OTA qua `./scripts/publish_ota.sh --notes "..." --telegram`.**
- **Không dùng `Modifier.blur()`, không đổi tên `SourceId.K20` / `k20ManifestUrl`, không commit `local.properties` hay `.apk`, giữ repo `mrnvdong/bmkf-tv` ở chế độ `--private`.**

## 4. Lệnh phát hành OTA & Link chia sẻ cố định
```bash
./scripts/publish_ota.sh --notes "Nội dung nâng cấp mới" --telegram
# Link tải luôn mới nhất cho bạn bè: https://car.nguyendong.cv/downloads/BMKF-TV.apk
```

# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA, Giọng nói & AI Dịch Phụ đề Việt)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-17` — **Phiên bản:** `v4.4.0` (`versionCode = 32`), `schemaVersion = 13`, `minSdk = 21` / `targetSdk = 34`.
- **Build, Test, Muse Review & Unslop Audit (`colab-build-guard` RAM-capped + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`, 81 files)**.
  - **`79` Unit Tests (`78` passed + `1` optional liveSmoke skipped, `0` failed)** (thêm `TvosUiUxOverhaulTest`) + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & `dist_builds/bmkf-tv-v4.4.0-release.apk` (`4.70 MB`).
  - Đã qua vòng phản biện kiến trúc + phản biện `git diff` độc lập từ **Muse AI (`muse_review`)**, vá toàn bộ các điểm gắn `FocusRequester` lạnh, chống lặp phím `▶` trong sheet tùy chọn, khóa bẫy focus `VoiceOverlay` và lọc từ khóa nhạy cảm khỏi tìm kiếm gần đây.
- **Triển khai, OTA & Telegram:** Đã cài trực tiếp lên **VINATV 4K (`192.168.1.31:5555`)**, xuất bản lên **Cloudflare Edge OTA** (`https://car.nguyendong.cv/api/bmkf-update` & `https://car.nguyendong.cv/downloads/BMKF-TV.apk`) và gửi file APK tới Telegram `@nguyendong1988`.
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **`v4.4.0` — Đại tu Toàn diện Giao diện & Hiệu năng tvOS 60fps 3 Chặng (Gemini 4 × Muse AI Unified Blueprint):**
  1. **Nền tảng Design System 60fps & Hộp thoại P0 (`Theme.kt`, `TvFocusSpec.kt`, `CommonComponents.kt`, `AppleTvChrome.kt`, `MovieCard.kt`, `OtaUpdateDialog.kt`, `ParentalPinDialog.kt`, `CloudWatchSyncDialog.kt`, `NetworkDiagnosticsDialog.kt`, `VoiceOverlay.kt`):**
     - Sàn chữ chuẩn khoảng cách 3m (`TvTypography >= 12sp`, tên thẻ `14.5sp`, phụ đề 3 thành phần `12.5sp` luôn giữ `Thuyết minh/Lồng tiếng` không bị `4K` che).
     - `Modifier.tvFocusScale` đọc hệ số phóng thuần ở pha Draw (`graphicsLayer {}`, `0` recomposition mỗi frame, `0` xáo trộn chuỗi modifier) + `nonFocusableTap` cố định coroutine + `tvClickableWithMenu` nhận giữ phím `OK` / `MENU`.
     - Đổi tên `LiveTvComponents.kt` → `AppleTvChrome.kt` đồng bộ với Launcher, chặn focus/click tàng hình khi TopNav thu gọn, khóa bẫy focus `Dialog` cho `VoiceOverlay`, thoát an toàn khi OTA bắt buộc nghẽn mạng >30s, cuộn mượt 17 dòng chẩn đoán CDN bằng `▲/▼`.
  2. **Đồng bộ Bố cục Master-Detail 2 Cột Toàn Hệ thống (`HomeScreen.kt`, `LiveTvScreen.kt`, `BrowseCategoryScreen.kt`, `DetailScreen.kt`, `SearchScreen.kt`, `SportTvScreen.kt`, `LibraryScreen.kt`, `SettingsScreen.kt`, `AppNavigation.kt`):**
     - **Thứ tự Tab TopNav thống nhất 100% với BMK TV Home:** `Trang chủ · Truyền hình · Phim · Thể thao · Thư viện · Cài đặt`.
     - **Trang chủ:** Hero gọn 2 dòng bỏ chấm tròn giả, chống giật dwell `150ms`, nhớ vị trí cuộn từng kệ.
     - **Phim, Thể thao, Thư viện, Cài đặt:** Chuyển toàn bộ sang **Rail Trái Cố định + Lưới 3 Cột / Cột Giá trị tvOS** (cuộn vô tận tự nạp trang ở Phim; đưa *Kênh Thể thao VN* & *Quốc tế 24/7* thẳng lên Rail Thể thao + tên đội 2 dòng + menu chọn đài BLV; lọc kênh 18+ trong Yêu thích Thư viện & che mã 6 số ở sidebar; Cài đặt 2 cột 6 nhóm với chữ 2 dòng rõ nghĩa).
     - **Chi tiết & Tìm kiếm:** Lưới tập phim 8 cột cố định theo chặng `48` tập, hủy job tìm kiếm cũ tránh đua dữ liệu, chip *Tìm gần đây* sạch (tự lọc 18+) và nút *QR ĐT*.
  3. **Trình phát Phim/Thể thao & Live TV (`TvPlayerActivity.kt`, `LiveTvActivity.kt`):**
     - **VOD/Sport Player:** HUD 2 tầng rộng rãi (`~660dp` cho tên phim, thanh tiến độ `Canvas` thuần pha Draw `0` relayout), bảng tùy chọn nổi **2 cột** (Rail dọc 4 mục + Lưới 4 cột tập phim / Danh sách dòng giá trị `OK`/`▶` chống repeat storm), giữ nguyên đổi phụ đề `0ms` & giữ phút khi đổi server.
     - **Live TV Player:** Tách nhịp đồng hồ khỏi root khi ẩn HUD, lưới tùy chọn nhanh `2×3` bật/ẩn gọn từ nút *Tùy chọn phát*, giữ `OK` / `MENU` ghim đúng kênh đang trỏ trong ngăn kéo.

## 3. Quyết định đã chốt & Bẫy cần tránh
- **Mọi bản phát hành build qua `~/.local/bin/colab-build-guard`, đẩy OTA qua `./scripts/publish_ota.sh`, giữ repo `mrnvdong/bmkf-tv` `--private`.**
- **Android 9 TV (`Mali-470 MP`, OpenGL ES 2.0, 2 GB RAM) invariants:** Cấm `Modifier.blur()`; cấm Collapsible Rail đổi width; luôn gắn anchor `FocusRequester` vào container `.focusGroup()` ở root tab host; không gọi `prepareStream` khi đổi phụ đề.

## 4. Lệnh phát hành OTA & Link chia sẻ cố định
```bash
./scripts/publish_ota.sh --notes "Nội dung nâng cấp" --telegram
# Link tải luôn mới nhất cho bạn bè: https://car.nguyendong.cv/downloads/BMKF-TV.apk
```

# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA, Giọng nói & AI Dịch Phụ đề Việt)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-18` — **Phiên bản:** `v4.5.0` (`versionCode = 33`), `schemaVersion = 13`, `minSdk = 21` / `targetSdk = 34`.
- **Build, Test & Unslop Audit (`colab-build-guard` RAM-capped + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`, 84 files)**.
  - **100% Unit Tests PASSED** (thêm `FamilyDailyInfoTest`: Tết 2024/2025/2026, nhuận 2025 & 2033, Giao thừa 29 tháng Chạp, parser Vàng/Vietcombank/Petrolimex HQ chống đóng băng & nhận diện Giọng nói Tiếng Việt) + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & `dist_builds/bmkf-tv-v4.5.0-release.apk` (`4.74 MB`).
- **Triển khai, OTA & Telegram:** Đã cài trực tiếp lên **VINATV 4K (`192.168.1.31:5555`)** (`0` crash), xuất bản lên **Cloudflare Edge OTA** (`https://car.nguyendong.cv/api/bmkf-update` & `https://car.nguyendong.cv/downloads/BMKF-TV.apk`) và gửi file APK tới Telegram `@nguyendong1988`.
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **`v4.5.0` — Đồng bộ Tiện ích Gia đình & Kiến trúc Giá Xăng Dầu Chống Đóng Băng 5 Tầng (`VietnameseLunarCalendar.kt`, `FamilyDailyInfoRepository.kt`, `FamilyDailyGlanceComponents.kt`, `HomeScreen.kt`, `AppNavigation.kt`, `SettingsScreen.kt`, `VietnameseIntentParser.kt`):**
  1. **Lịch Âm Hồ Ngọc Đức Offline 100%:** Ngày/tháng/năm Âm lịch theo `Asia/Ho_Chi_Minh` (`< 0.2ms`), xử lý tháng nhuận & Tất niên 29 tháng Chạp, Can Chi, 24 Tiết khí, 6 Giờ Hoàng Đạo và đếm ngược `0..16` ngày tới **Mùng 1 / Ngày Rằm (15 ÂL)**.
  2. **Giá Vàng · USD · Xăng Dầu Chống Đóng Băng 5 Tầng:**
     - **Vàng SJC & Nhẫn 9999 (`tr/lượng` & quy đổi `tr/chỉ` + Vàng thế giới `USD/oz`):** `vang.today` → fallback `webgia` & `24h`.
     - **Tỷ giá Ngoại tệ:** XML chính thức `Vietcombank` (`USD` Mua tiền mặt / Chuyển khoản / Bán ra).
     - **Xăng Dầu Petrolimex HQ 5 tầng chống treo giá:** Kết nối thẳng API JSON gốc của Tập đoàn Petrolimex (`portals.petrolimex.com.vn` + mirror `www.petrolimex.com.vn`) lấy `Zone1Price` và `LastModified` kỳ điều hành thực tế; đối soát đồng thuận song song với `Topi (Petrolimex/PVOIL)` & `Webgia`; tự ép tải lại ngay mốc `15:01` chiều Thứ Năm (`10 phút`/lần trong khung nóng `14:45–19:00`); tự lưu giá kỳ trước để tính mức Tăng/Giảm (`▼ -690 đ`) và báo vàng khi lưu cũ quá hạn.
  3. **Giao diện Trang chủ 1 Điểm chạm, Bảng 2 Cột 3m, Giọng nói & Cài đặt:**
     - Thanh `48dp` một điểm dừng đặt ngay dưới khung Tiêu điểm Trang chủ (`▲` trả về đúng nút `[Phát ngay]` hoặc `[Chi tiết]`, thu thập `StateFlow` cô lập ở nút lá `0` recomposition Trang chủ).
     - Bảng chi tiết 2 cột chữ lớn không cuộn (khóa focus giữa `[Làm mới giá]` và `[Đóng]`), mở bằng giọng nói Tiếng Việt (*"lịch âm hôm nay"*, *"giá vàng"*, *"tỷ giá đô la"*, *"giá xăng dầu"*) và tùy chỉnh trong **Cài đặt → Gia đình & Khóa 18+**.
- **`v4.4.0` — Đại tu Toàn diện Giao diện & Hiệu năng tvOS 60fps 3 Chặng:**
  - Design System 3m (`>= 12sp`), `tvFocusScale` pha Draw `0` relayout, Master-Detail 2 cột toàn bộ các tab, HUD/Menu 2 cột cho VOD/Sport & Live TV Player.

## 3. Quyết định đã chốt & Bẫy cần tránh
- **Build & Daemon Hygiene:** Chạy tuần tự `testDebugUnitTest` rồi `lintVitalRelease assembleRelease` với `--max-workers=1 -Dkotlin.compiler.execution.strategy=in-process` qua `~/.local/bin/colab-build-guard`, giữ `0` daemon Gradle/Kotlin trên Mac và giữ repo `mrnvdong/bmkf-tv` `--private`.
- **Android 9 TV (`Mali-470 MP`, OpenGL ES 2.0, 2 GB RAM) invariants:** Cấm `Modifier.blur()`; cấm số liệu thị trường giả; dùng `HttpClient.okHttp` (đã bọc TLS cho Android 9); không gọi `prepareStream` khi đổi phụ đề.

## 4. Lệnh phát hành OTA & Link chia sẻ cố định
```bash
./scripts/publish_ota.sh --notes "Nội dung nâng cấp" --telegram
# Link tải luôn mới nhất cho bạn bè: https://car.nguyendong.cv/downloads/BMKF-TV.apk
```

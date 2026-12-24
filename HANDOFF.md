# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA, Giọng nói & AI Dịch Phụ đề Việt)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-24` — **Phiên bản:** `v4.6.0` (`versionCode = 34`), `schemaVersion = 13`, `minSdk = 21` / `targetSdk = 34`.
- **Build, Test & Unslop Audit (`colab-build-guard` RAM-capped + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`, 91 files)**.
  - **100% Unit Tests PASSED** (bổ sung `SafeRegexAndStabilityTest`, `RemoteNumberKeypadTest`, `XsmbLotteryTest`, `WeatherAndTizenTubeTest`) + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & **[bmkf-tv-v4.6.0-release.apk](file:///Users/dongnv/Downloads/BMKF/dist_builds/bmkf-tv-v4.6.0-release.apk)** (`4.8 MB`, ký key Mac `fc875114...`, SHA-256 `2065170b4264df878db65a424944f740e7be0a882549186347826bdcaa6859ab`).
- **Triển khai & Đo thực tế trên VINATV 4K (`192.168.1.31:5555`, Android 9, 2 GB RAM):**
  - Đã cài live cả **BMKF TV `v4.6.0`** (`-m speed-profile`) lẫn **BMK TV Home `v3.5.6`** (`-m speed`), `0` crash trong `logcat`.
  - **Hiệu năng RAM Android 9 đo trực tiếp (`dumpsys meminfo com.bmkf.tv`):** `Native Heap = 65.0 MB`, `TOTAL PSS = 99.7 MB` (diệt sạch đỉnh `704 MB` do `Regex.findAll()` trước đây!).
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành (`v4.6.0` — Đồng bộ 100% tính năng & bản vá `v3.5.3–v3.5.6` từ BMK TV Home)
1. **Chống tràn Native Heap & ANR Android 9 (`SafeRegex.kt`, `BmkfTvApp.kt`, toàn bộ parser HTML/RSS/Subtitle):**
   - Thay sạch 100% `Regex.findAll()` (`0` lệnh gọi còn lại trong toàn app), đẩy toàn bộ parser/flow nặng ra `Dispatchers.IO`, giãn khởi động nguội 3 tầng (`0ms` cache đĩa → `2.5s` sync/playlist → `5.5–8.3s` 4 kho tiện ích → `12s` EPG XMLTV).
2. **Bàn phím số cho người lớn tuổi (`RemoteNumberKeypad.kt`, `LiveChannelAggregator.kt`, `LiveTvActivity.kt`, `AppNavigation.kt`):**
   - Khóa cứng `1=VTV1 .. 10=VTV10`, phím `0` quay lại kênh vừa xem, hỗ trợ `KEYCODE_0..9` + `NUMPAD_0..9` + `CH±` + OSD `40sp` ngay từ Trang chủ lẫn Live TV.
3. **Giọng nói Remote trong cả Live TV & Sửa lỗi P0 hậu kiểm (`TvVoiceRecognizer.kt`, `VietnameseIntentParser.kt`, `MainActivity.kt`, `AppNavigation.kt`):**
   - Allowlist dịch vụ nhận diện Google chính chủ (`Katniss`, `TTS`, `GoogleQuickSearchBox`, `AS`), tích hợp `VoiceCommandOverlay` thẳng trong `LiveTvActivity` (tự giảm/khôi phục âm lượng TV).
   - Vá lỗi P0: `handleRecognizedTranscript` đọc StateFlow kênh sống (hết closure rỗng lúc cold-boot), thêm `voiceSessionId` chặn callback trễ, `quickPlayJob` + `quickPlayGen` chống double-launch, hợp nhất `goHome()` + chuyển 3 bảng tiện ích sang in-Activity overlay (`zIndex=24f`, cùng Window với `MainActivity`) để nút HOME cứng/Voice/Remote điện thoại ăn 100% và trả focus về đúng ô khi đóng.
4. **Thanh Tiện ích 3 Ô + Bảng XSMB 27 giải + Dự báo Thời tiết 5 ngày (`XsmbLotteryRepository.kt`, `XsmbLotteryDialog.kt`, `WeatherForecastRepository.kt`, `WeatherForecastDialog.kt`, `FamilyDailyGlanceComponents.kt`):**
   - Thanh Trang chủ 3 ô chữ lớn không cắt: `Âm Lịch/SJC/Xăng` (55%) | `Thời tiết 10 tỉnh/thành VN` (25%) | `Xổ Số Miền Bắc · ĐB` (20%). Mở bằng 1 chạm hoặc giọng nói (*"xổ số miền bắc"*, *"dự báo thời tiết"*, có guard chống nhầm phim/bài hát).
5. **Kệ #1 Bóng đá + SportzX & Kệ #2 Video Gợi Ý TizenTube (`HomeScreen.kt`, `TizenTubeSuggestRepository.kt`, `AndroidManifest.xml`):**
   - Kệ Bóng đá trực tiếp đưa lên đầu kèm thẻ 1 chạm **`Mở SportzX Live`** (`com.sportzx.live`) và **`Xem tất cả Thể thao`**.
   - Kệ **`TizenTube · Video YouTube Gợi Ý`** (Thời sự VTV24 · Highlight Bóng đá · Nhạc Bolero, chạy tuần tự tiết kiệm RAM 3x + fallback Atom XML), bấm OK mở thẳng không quảng cáo vào **TizenTube Cobalt (`io.gh.reisxd.tizentube.cobalt`)**.

## 3. Quyết định đã chốt & Bẫy cần tránh
- **Build & Daemon Hygiene:** Chạy tuần tự `testDebugUnitTest` → `lintVitalRelease assembleRelease` với `--max-workers=1 --no-daemon -Xmx1536m` qua `~/.local/bin/colab-build-guard`, ký key Mac `fc875114...`, giữ repo `mrnvdong/bmkf-tv` `--private`.
- **Android 9 TV (`Mali-470 MP`, 2 GB RAM) invariants:** Cấm `Modifier.blur()`; cấm `Regex.findAll()`; bảng toàn màn hình render in-Activity overlay cùng Window; tất cả refresh repository chạy trên `appScope` + `try/finally`.

## 4. Lệnh cài / phát hành OTA & Link chia sẻ cố định
```bash
adb -s 192.168.1.31:5555 install -r -g dist_builds/bmkf-tv-v4.6.0-release.apk
./scripts/publish_ota.sh --notes "Đồng bộ SafeRegex Android 9, phím số 1-10 VTV, Voice Live TV, XSMB, Thời tiết 5 ngày, Bóng đá/SportzX & TizenTube gợi ý" --telegram
```

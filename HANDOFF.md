# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA, Giọng nói, AI Dịch Phụ đề & Thuyết minh AI)

## 1. Trạng thái hiện tại
- **Cập nhật:** `2026-12-27` — **Phiên bản:** `v4.7.0` (`versionCode = 35`), `schemaVersion = 13`, `minSdk = 21` / `targetSdk = 34` — **ĐÃ BUILD RELEASE TỰ ĐỘNG TỪ NOTE 8 QUA COLAB PRO, KÝ CHỨNG THƯ `fc875114...`, CÀI LIVE TRÊN VINATV 4K `192.168.1.31:5555` & PHÁT HÀNH OTA LIVE**.
- **Kiểm thử, Build & OTA:**
  - `unslop-anything` mobile audit (`TvPlayerActivity.kt`, `SettingsScreen.kt`): **`0` findings (`exit 0`)**; `0` `Regex.findAll()`, `0` `Modifier.blur()`.
  - Google Colab Pro CPU High-RAM (`colab_release_tv.py`, `Gradle 8.9` / `AGP 8.7.2` / `compileSdk 34`): **`testDebugUnitTest lintVitalRelease assembleRelease` 100% PASS**, `apksigner` khớp chứng thư `fc875114...`, APK **`5.08 MB`** (SHA-256 `a478a6c632af119b42f2ce81b06ce8000e01d4c39b7a2277e8ee6ffa9bf62f2e`).
  - **OTA Live:** `https://car.nguyendong.cv/downloads/BMKF-TV.apk` (`versionCode=35`, `versionName=4.7.0`).
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`). Note 8 đã giữ sẵn keystore `fc875114...`, `local.properties` và Wrangler auth để tự build/cài/OTA không cần Mac.

## 2. Đã hoàn thành (`v4.7.0` — Đồng bộ 100% tính năng Thuyết minh AI tự động với BMK TV Home `v3.5.7`)
1. **Động cơ Thuyết minh AI tự động (`AiDubbingController.kt`, `AiSubtitleEngine.kt`, `Models.kt`, `AiDubbingEngineTest.kt`):**
   - 4 chế độ giọng đọc (`Tắt`, `Nam trầm`, `Nữ truyền cảm`, `2 giọng tự phân vai Nam·Nữ` hỗ trợ nhãn `[M]`/`[F]`, tách thoại 2 người theo dấu `-` và đại từ tiếng Việt) + 3 mức hạ tiếng nền (`15%`, `25%`, `40%`).
   - Kết nối siêu tốc **Note 8 Dubbing LAN (`http://192.168.1.33:8791`, `v1.1.1`)** đọc cuốn chiếu trước `+45s` và tự dự phòng sang Android `TextToSpeech` (`vi-VN`) khi dùng ở TV nhà khác ngoài LAN.
   - Tối ưu tuyệt đối cho VINATV 4K (Android 9, 2 GB RAM): 1 `MediaPlayer` audio-only (`prepareAsync()`), cache đĩa tối đa `6 MB`, khóa cache FNV-1a chống lẫn thoại giữa các tập, ducking mượt `140ms / 450ms hold / 360ms` kèm watchdog chống kẹt âm lượng.
2. **Giao diện tvOS Trình phát & Cài đặt (`TvPlayerActivity.kt`, `SettingsScreen.kt`):**
   - Thêm điều khiển **`Thuyết minh AI tự động`** và **`Âm lượng phim gốc khi thuyết minh`** ngay đầu tab `Phụ đề & Thuyết minh` + nhãn HUD `TM NAM` / `TM NỮ` / `TM 2 GIỌNG`.
   - Hỗ trợ tự tìm/dịch phụ đề để đọc khi phim chưa có phụ đề Việt, tự tạm tắt trên server đã có Thuyết minh gốc, cho phép ẩn phụ đề chữ mà vẫn nghe thuyết minh AI, và cấu hình mặc định trong `Cài đặt → Phụ đề & AI`.
- **Cột mốc cũ ổn định (`v4.6.0`):** `SafeRegex.kt` Android 9 (`99.7 MB` PSS), phím số `1..10=VTV1..10` + `0`, Voice Live TV, XSMB 27 giải, Thời tiết 5 ngày, Kệ Bóng đá/SportzX & TizenTube gợi ý.

## 3. Quyết định đã chốt & Bẫy cần tránh
- **Thuyết minh AI:** Chỉ dùng 1 `MediaPlayer` audio-only (`prepareAsync()`), trần cache 6 MB, tuyệt đối không tạo ExoPlayer thứ 2; luôn trả `exoPlayer.volume = 1.0f` khi tắt/seek/pause/dispose.
- **Android 9 TV (`Mali-470 MP`, 2 GB RAM) invariants:** Cấm `Modifier.blur()`; cấm `Regex.findAll()`; bảng toàn màn hình render in-Activity overlay cùng Window; giữ repo `mrnvdong/bmkf-tv` `--private`.

## 4. Lệnh build Release từ Mac, cài TV & phát hành OTA
```bash
git pull --ff-only && ./gradlew testDebugUnitTest lintVitalRelease assembleRelease --no-daemon --max-workers=1
adb -s 192.168.1.31:5555 install -r -g app/build/outputs/apk/release/app-release.apk
./scripts/publish_ota.sh --notes "v4.7.0: Thêm Thuyết minh AI tự động cho Phim (Nam trầm / Nữ / 2 giọng Nam-Nữ, tự hạ tiếng nền êm ái qua Note 8 LAN + TTS TV)" --telegram
```

# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA, Giọng nói, AI Dịch Phụ đề & Thuyết minh AI)

## 1. Trạng thái hiện tại
- **Cập nhật:** `2026-12-27` — **Phiên bản:** `v4.8.0` (`versionCode = 36`), `schemaVersion = 13`, `minSdk = 21` / `targetSdk = 34` — **ĐÃ BUILD RELEASE TRÊN COLAB PRO (`4.9 MB`), KÝ CHỨNG THƯ `fc875114...`, CÀI LIVE TRÊN VINATV 4K `192.168.1.31:5555` & PHÁT HÀNH OTA LIVE**.
- **Kiểm thử, Build & OTA:**
  - `unslop-anything` audit (`SportTvScreen.kt`, `TvPlayerActivity.kt`, `SettingsScreen.kt`): **`0` findings (`exit 0`)**; `0` `Regex.findAll()`, `0` `Modifier.blur()`.
  - Google Colab Pro CPU High-RAM (`Gradle 8.9` / `AGP 8.7.2` / `compileSdk 34`): **`./gradlew testDebugUnitTest assembleRelease` PASS 100%** (bao gồm `SportXzClientTest`, `SourceDirectorySyncTest`, `SixFeatureUpgradeTest`, `AiDubbingEngineTest`), ký khóa `fc875114...` (`dist_builds/bmkf-tv-v4.8.0-release.apk`, SHA-256 `07c2d05c19773e0754b4a200ac92b07284ba3a91ba8f045412a49304e5d79165`).
  - **OTA Live:** `https://car.nguyendong.cv/downloads/BMKF-TV.apk` (`versionCode = 36`, `versionName = 4.8.0`).
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`). Note 8 đã giữ sẵn keystore `fc875114...`, `local.properties` và Wrangler auth để tự build/cài/OTA không cần Mac.

## 2. Đã hoàn thành (`v4.8.0` — Tích hợp nguồn thể thao `SportXZ` `https://sportxz.fun/` & Gộp 6 Đài Trực Tiếp)
1. **Nguồn thể thao quốc tế `SportXZ` (`SportXzClient.kt`, `SportTvProvider.kt`, `SportMatchMerger.kt`, `SportXzClientTest.kt`):**
   - Kết hợp 3 API JSON trực tiếp từ `https://sportxz.fun` (kèm mirror `https://sportxz.bond` & GitHub raw fallback): `/api/events` (Bóng đá châu Âu, UFC/Boxing/F1 trực tiếp), `/api/sky-sports` (tỷ số live & proxy huy hiệu `e0.365dm.com` qua `/api/badge`) và `/api/channels` (**15 cụm / 43 kênh Thể thao Quốc tế 24/7 HD**: `TNT Sports 1–4`, `BEIN SPORTS`, `La Liga TV`, `Premier Sports`, `FOX SPORTS`, `SETANTA`, `TSN`, `ESPN`, `NBC`, `CBS`...).
   - Nâng bộ gộp trận thông minh `SportMatchMerger` từ **5 đài lên 6 đài (`Gộp 6 Đài · Đổi đài 1 chạm`)**: tự gộp chung các server BLV tiếng Việt (`Gà Vàng`, `Sút Bóng`, `Xôi Chè`, `Cola TV`, `Xôi Lạc`) với luồng 1080p60 tiếng Anh chính thức của `SportXZ` (`Sky Sports PL`, `TNT`, `Fubo`, `NBC`) trên cùng 1 thẻ trận.
   - Tối ưu thanh chọn đài bên trái `SportTvScreen.kt`: khử trùng lặp theo prefix nhà đài giúp hiển thị đầy đủ cả 6 nhà đài trực tiếp cùng 2 kệ kênh 24/7 trong khung cố định không cuộn.
2. **Giải mã Media3 ClearKey MPEG-DASH trong `TvPlayerActivity` & Đo tốc độ `.mpd` (`TvPlayerActivity.kt`, `StreamSpeedTester.kt`, `Models.kt`, `SourceDirectorySync.kt`, `MovieSpeedRegistry.kt`):**
   - Bổ sung `clearKey: ClearKeySpec?` cho `StreamSource` và kết nối `DashMediaSource.Factory` + `ClearKeyDashManifestParser` + `ClearKeyDrmHelper.buildDrmSessionManager` ngay trong `TvPlayerActivity.prepareStream()`, giúp Android 9 `VINATV 4K` giải mã phần cứng 60fps các luồng Widevine-tagged ClearKey `.mpd`.
   - Nâng cấp `StreamSpeedTester` nhận diện manifest `<MPD` và kiểm tra khớp `KID` ClearKey trước khi xếp hạng tốc độ; đồng bộ tự động domain `sportxz` từ `https://car.nguyendong.cv/api/sources`.
- **Cột mốc cũ ổn định (`v4.6.0–v4.7.0`):** Thuyết minh AI tự động 4 chế độ qua Note 8 LAN `:8791` + TTS fallback, `SafeRegex.kt` Android 9 (`99.7 MB` PSS), phím số `1..10=VTV1..10` + `0`, Voice Live TV, XSMB 27 giải, Thời tiết 5 ngày.

## 3. Quyết định đã chốt & Bẫy cần tránh
- **Thuyết minh AI:** Chỉ dùng 1 `MediaPlayer` audio-only (`prepareAsync()`), trần cache 6 MB, tuyệt đối không tạo ExoPlayer thứ 2; luôn trả `exoPlayer.volume = 1.0f` khi tắt/seek/pause/dispose.
- **Android 9 TV (`Mali-470 MP`, 2 GB RAM) invariants:** Cấm `Modifier.blur()`; cấm `Regex.findAll()`; bảng toàn màn hình render in-Activity overlay cùng Window; giữ repo `mrnvdong/bmkf-tv` `--private`.

## 4. Lệnh cài TV & phát hành OTA
```bash
adb -s 192.168.1.31:5555 install -r -g dist_builds/bmkf-tv-v4.8.0-release.apk
./scripts/publish_ota.sh --notes "v4.8.0: Thêm nguồn thể thao SportXZ Quốc tế HD (Gộp 6 Đài trực tiếp + 43 kênh TNT/beIN/Sky/LaLiga 24/7)" --telegram
```

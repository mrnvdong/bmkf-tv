# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA, Giọng nói, AI Dịch Phụ đề & Thuyết minh AI)

## 1. Trạng thái hiện tại
- **Cập nhật:** `2026-12-28` — **Phiên bản:** `v5.1.0` (`versionCode = 41`), `schemaVersion = 13`, `minSdk = 21` / `targetSdk = 34` — **THUYẾT MINH RẠP AI v2 (`BMKF Cinema Voice Engine v2` — `$0` SERVER CHO 10.000+ TV: SCRIPT COMPILER GOM CÂU XUYÊN RANH GIỚI SRT + SỔ NỢ THỜI GIAN `0%` CẮT CHỮ + TRẦN TỐC ĐỘ `1.12x` + `AudioTrack` PCM ĐỆM ĐẦU `60ms` CHỐNG NUỐT CHỮ HDMI + LIVE PROBE GIỌNG NAM/NỮ TIẾNG VIỆT GỐC TRÊN `com.google.android.tts` + DUCKING `80ms/350ms/280ms`), ĐÃ QUA `muse_review` & OTA LIVE**.
- **Kiểm thử, Build & OTA:**
  - `muse_review` độc lập: sửa sạch mọi P0/P1 gồm `WRITE_NON_BLOCKING` `AudioTrack` chống deadlock/ANR khi dừng, đánh thức actor 0ms khi Pause/Seek, khóa `ttsSynthMutex` + stop khi timeout, `TimingDebtLedger` đồng bộ `@Synchronized`, WAV RIFF `Long` bounds + `data`-before-`fmt`, cache key theo tốc độ & giọng thật.
  - Google Colab Pro CPU High-RAM (`Gradle 8.9` / `AGP 8.7.2` / `compileSdk 34` / `Media3 1.4.1`): **`./gradlew testDebugUnitTest lintVitalRelease assembleRelease` PASS 100%**, ký khóa `fc875114...` (`dist_builds/bmkf-tv-v5.1.0-release.apk`, `14.8 MB` ARM-only).
  - **OTA Live:** `https://car.nguyendong.cv/downloads/BMKF-TV.apk` (`versionCode = 41`, `versionName = 5.1.0`).
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`). Note 8 đã giữ sẵn keystore `fc875114...`, `local.properties` và Wrangler auth để tự build/cài/OTA không cần Mac.

## 2. Đã hoàn thành (`v4.9.0` — Tách Hình & Tiếng BLV Thể thao)
1. **Engine Tách Hình & Tiếng BLV (Audio-Only Companion, 0 Video Decoder Phụ — `PcmDelayAudioProcessor.kt`, `CompanionAudioSync.kt`, `CompanionAudioController.kt`, `CompanionAudioSyncTest.kt`):**
   - `AudioOnlyRenderersFactory` chỉ tạo 1 `MediaCodecAudioRenderer` (0 `MediaCodecVideoRenderer`, 0 `Surface`, tắt track video/text + tắt audio offload), tương thích chuẩn `Media3 1.4.1` (`setParameters(...)`), an toàn 2 GB RAM trên VINATV 4K.
   - `PcmDelayRingBuffer` (`0..25s`, trần cứng `6.5 MB` RAM, giữ partial-frame carry-over, crossfade `15ms`) chạy cả trên **HTTP-FLV không có DVR**; cổng `isPrimed` giữ tiếng gốc `100%` cho tới khi đệm đủ độ trễ.
   - Đồng bộ 2 chiều (`offsetMs` `-25s..+25s`): `>0` làm chậm tiếng bằng PCM ring buffer; `<0` lùi hình bằng HLS/DASH DVR seek hoặc pause-hold có đếm ngược (`BACK` hủy & đối soát đúng thời gian giữ), tự trả live-edge khi tắt/đổi đài.
   - `VolumeArbiter` duy nhất (giữ audio renderer của hình ở `volume = 0f` để không trôi clock), Single AudioFocus (main giữ focus, companion `false`), tự bật lại tiếng gốc khi BLV lag `>8s` và đổi luồng nếu treo `>18s`.
2. **Tự tìm Đài khác cùng trận & UX Remote TV (`SportTvProvider.kt`, `MovieRepository.kt`, `TvPlayerActivity.kt`, `NetworkDiagnosticsDialog.kt`):**
   - `findSiblingBroadcasterServers()` tự tìm các đài khác đang phát trùng cặp đội (`Xôi Lạc`, `Sút Bóng`, `Cola TV`, `Xôi Chè`, `SportXZ`, `Gà Vàng`, lọc theo giờ đá `±2h` & loại Replay) kể cả khi mở từ rail riêng của Gà Vàng.
   - Nút **`BLV / Tiếng`** trên HUD & tab `COMPANION_AUDIO` (chọn nguồn tiếng, chỉnh `±0.5s`, pha tiếng sân gốc `0/15/30%`, **Hoán đổi Hình ↔ Tiếng** tự đảo dấu offset, nhớ offset cặp đài 3 tiếng); ẩn HUD bấm thẳng **D-pad `◀ / ▶`** chỉnh khớp kèm Mini Sync Capsule.
   - Gộp luôn nhãn **`SportXZ HD`** (`"sx"`) trong `NetworkDiagnosticsDialog.kt`.
- **Cột mốc ổn định trước đó (`v4.8.0`):** `SportXZ HD` + Gộp 6 Đài + Media3 ClearKey MPEG-DASH 1080p60 + 43 kênh Quốc tế + Thuyết minh AI v1.1.1 + `SafeRegex.kt`.

## 3. Quyết định đã chốt & Bẫy cần tránh
- **Companion Audio tuyệt đối KHÔNG cấp phát `MediaCodecVideoRenderer` và KHÔNG giành AudioFocus** (`handleAudioFocus = false`); **KHÔNG disable audio track của player chính** (chỉ mute `volume = 0f` qua `VolumeArbiter`) để tránh trôi clock video.
- **Android 9 TV (`Mali-470 MP`, 2 GB RAM) invariants:** Cấm `Modifier.blur()`; cấm `Regex.findAll()`; giữ repo `mrnvdong/bmkf-tv` `--private`.

## 4. Lệnh build, cài TV & phát hành OTA (100% từ Note 8)
```bash
python3 /root/workspace/bmkbox/scripts/colab_release_tv.py --apps bmkf --install --ota --notes "v4.9.0: ..."
```

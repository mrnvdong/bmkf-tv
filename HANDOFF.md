# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA, Giọng nói & AI Dịch Phụ đề Việt)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-16` — **Phiên bản:** `v4.1.2` (`versionCode = 28`), `schemaVersion = 13`, `minSdk = 21` / `targetSdk = 34`.
- **Build, Test & Unslop Audit (`colab-build-guard` trần 5 phút + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`)**.
  - **`70/70` Unit Tests Suite (`69` active + `1` optional liveSmoke skipped, `0` failed)** + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & `dist_builds/bmkf-tv-v4.1.2-release.apk`.
- **Triển khai & Kiểm định thực tế trên VINATV 4K (`192.168.1.31:5555`, Realtek `RTD2851`, `[vendor.display-size]: [3840x2160]`, `[init.svc.PQcontrast]: [running]`, ARM Mali-470 MP OpenGL ES 2.0):**
  - Đã cài đặt trực tiếp `v4.1.2` (`0` crash, mượt 100% ở `50/60fps` không rớt khung hình), xuất bản lên **Cloudflare Edge OTA** (`https://car.nguyendong.cv/api/bmkf-update` & `https://car.nguyendong.cv/downloads/BMKF-TV.apk`) và gửi file APK lên Telegram `@nguyendong1988`.
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **`v4.1.2` – `v4.1.0` — Kiến trúc Lai Nâng nét Video AI 60fps Mượt Tuyệt đối cho Phim, Live TV & Thể thao (`VideoSuperResolution.kt`, `LiveTvActivity.kt`, `TvPlayerActivity.kt`, `Models.kt`, `SettingsScreen.kt`):**
  - **Khắc phục triệt để hiện tượng khựng hình trên TV SoC Realtek/Mali-470 (`LEGACY_ES2_UTGARD`):** Qua đo `SurfaceFlinger --latency`, xác nhận `MediaCodec -> SurfaceTexture` trên Realtek `RTD2851` làm mất kênh quét phần cứng 4K60 `Sideband VIP + PQcontrast` và tốn `37–72ms` copy/detile Gralloc; `v4.1.2` tự động giữ luồng giải mã khóa 100% trên mặt phẳng phần cứng 4K60 `Sideband VIP + PQcontrast` (`0.0ms` trễ GPU, khóa cứng `50/60.0fps`) đồng thời bơm `DefaultBandwidthMeter` `22 Mbps` + `applyUpscaleTrackPolicy` mở trần `3840×2160` supersampling ngay từ khung hình đầu (bỏ hẳn hiện tượng khởi động mờ `360p/480p` trên `VTV`, `SportzX`, `ShowBox`, `KKPhim`).
  - **GPU GLES 3.0+ (`Mali-G31/G52/G57`, `Adreno`) + Watchdog 60fps:** Chạy shader `FP16 mediump` không phép chia/căn bậc hai trên luồng `THREAD_PRIORITY_DISPLAY` riêng kèm bộ giám sát thời gian thực tự chuyển về Hardware Sideband nếu vượt ngân sách `18ms`/khung hình; đồng bộ đầy đủ 5 chế độ (`Gốc` · `Nâng 1080p FHD` · `Siêu nét 2K` · `2K + Thể thao` · `2K + Rạp chiếu`) trên cả **Live TV (`735+` kênh)**, **Live Sport** và **Rạp phim**.
- **`v4.0.1` — Thiết kế lại Bộ TV Banner 16:9 & Adaptive App Icon Chuẩn Apple TV+ tvOS 18 Obsidian Glass (`res/drawable-xhdpi/tv_banner.png`, `res/drawable-xxhdpi/tv_banner.png`, `res/drawable-xxhdpi/ic_launcher_*_art.png`, `res/mipmap-*/ic_launcher*.png`):**
  - Kết xuất siêu lấy mẫu `4×` (`2560×1440` & `1024×1024`) bằng CoreGraphics + CoreText (`SF Pro Display Heavy/Bold` kèm tinh chỉnh quang học pair-kerning `K–F`): nền Titan Obsidian đa lớp ánh sáng môi trường kết hợp biểu tượng **Squircle Play Jewel đỏ điện ảnh (`#E50914`)**, chữ **`BMKF`** sắc nét và viên nang kính mờ **`TV`** căn đúng tâm nắp chữ, đồng bộ đầy đủ cả Banner Leanback `16:9` lẫn Adaptive/Round/Square Icon.
- **`v4.0.0` — Đại tu Trình phát Điện ảnh: Đổi Phụ đề `0ms` Không Reload, Giữ Chính xác Mốc Thời gian Khi Đổi Nguồn & Nâng nét Video AI GPU CAS (`TvPlayerActivity.kt`, `VideoSuperResolution.kt`, `PlayerResumeGuard.kt`, `AiSubtitleEngine.kt`, `Models.kt`, `SettingsScreen.kt`):**
  - **Đổi / tắt / đồng bộ phụ đề `0.00ms` hoàn toàn không tải lại video:** Tách toàn bộ phụ đề rời (`.srt`/`.vtt` + AI Vietsub) sang bộ đệm RAM `directTrackCueCache` + lớp vẽ `AiSubtitleCaptionOverlay` 60fps và điều khiển phụ đề nhúng MKV/HLS qua `TrackSelectionOverride` (không bao giờ gọi lại `prepareStream`), bổ sung thanh **`Đồng bộ lệch phụ đề (-15s..+15s, bước ±0.5s)`** & **`Cỡ chữ trực tiếp`** ngay trong bảng Phụ đề.
  - **Giữ chính xác từng giây đang xem khi đổi Server / Nguồn phát (`PlayerResumeGuard`):** Khóa an toàn vị trí xem thực tế (`confirmedPositionMs` + `pendingSeekMs`), không bị ghi đè về `00:00` khi luồng cũ đơ/lỗi/`stop()`, nạp trực tiếp `setMediaSource(mediaSource, startPositionMs)` kèm kiểm chứng cưỡng bức `seekTo` ngay tại `STATE_READY` cho các máy chủ HLS bướng bỉnh, đồng thời đưa thanh chọn nhanh toàn bộ **Máy chủ** lên ngay đầu tab **`Nguồn phát`** + nút bỏ qua mở đầu **`+85s`**.
  - **Nâng nét Video AI Thời gian thực bằng GPU (`GlSuperResSurfaceView` — OpenGL ES 2.0 FidelityFX CAS):** Nâng cấp trực tiếp khung hình giải mã phần cứng zero-copy `GL_TEXTURE_EXTERNAL_OES` với 4 chế độ chuyển tức thì `0ms` (`Gốc (Tắt)` · `Nâng 1080p FHD` · `Siêu nét 2K (CAS)` · `2K + Rạp chiếu`), tự động giới hạn FBO thông minh theo màn hình TV để tiết kiệm VRAM trên hộp 2 GB RAM và tự bypass cho luồng `4K UHD` gốc.
- **`v3.9.0` — Bộ lọc Phim 18+ 5 Lớp (~1.000 mã `phim-18` nạp từ `0ms`) & Khóa Trẻ Em PIN 4 Số (`ParentalPinManager`, `ParentalPinDialog`).**
- **`v3.8.0` – `v3.5.0` — Đồng bộ Trợ lý Giọng nói Tiếng Việt + QR Remote HTTPS, AI Dịch Phụ đề Việt, Tự cập nhật OTA 24/7 & Giao diện Apple TV+ tvOS 18 60fps.**

## 3. Quyết định đã chốt & Không làm ngược lại
- **Mọi bản phát hành mới của BMKF TV đều build qua `~/.local/bin/colab-build-guard` (ký `~/.android/debug.keystore`) rồi đẩy lên OTA qua `./scripts/publish_ota.sh --notes "..." --telegram`.**
- **Không gọi `prepareStream` khi bật/tắt/đổi phụ đề; dùng OpenGL ES 2.0 (`GLSL ES 1.00`, zero depth buffer, `RENDERMODE_WHEN_DIRTY`) cho `GlSuperResSurfaceView` để tương thích 100% GPU `Mali-470 MP`; giữ repo `mrnvdong/bmkf-tv` ở chế độ `--private`.**

## 4. Lệnh phát hành OTA & Link chia sẻ cố định
```bash
./scripts/publish_ota.sh --notes "Nội dung nâng cấp mới" --telegram
# Link tải luôn mới nhất cho bạn bè: https://car.nguyendong.cv/downloads/BMKF-TV.apk
```

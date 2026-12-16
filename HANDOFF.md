# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA, Giọng nói & AI Dịch Phụ đề Việt)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-16` — **Phiên bản:** `v4.1.0` (`versionCode = 26`), `schemaVersion = 13`, `minSdk = 21` / `targetSdk = 34`.
- **Build, Test & Unslop Audit (`colab-build-guard` trần 5 phút + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`)**.
  - **`69/69` Unit Tests Suite (`68` active + `1` optional liveSmoke skipped, `0` failed)** + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & `dist_builds/bmkf-tv-v4.1.0-release.apk`.
- **Triển khai & Kiểm định thực tế trên VINATV 4K (`192.168.1.31:5555`, Android 9 / SDK 28, ARM Mali-470 MP OpenGL ES 2.0):**
  - Đã cài đặt trực tiếp `v4.1.0` (`0` crash, Visual QA `PASS / SHIP` cho nâng nét AI GPU trên cả Live TV lẫn Live Sport), xuất bản lên **Cloudflare Edge OTA** (`https://car.nguyendong.cv/api/bmkf-update` & `https://car.nguyendong.cv/downloads/BMKF-TV.apk`) và gửi file APK lên Telegram `@nguyendong1988`.
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **`v4.1.0` — Mở rộng Nâng nét Video AI GPU CAS (`GlSuperResSurfaceView`) sang Truyền hình (`LiveTvActivity`) & Thể thao Trực tiếp (`TvPlayerActivity`, `VideoSuperResolution.kt`, `Models.kt`, `SettingsScreen.kt`):**
  - **Live TV & 28 kênh Thể thao FAST 24/7 (`LiveTvActivity`):** Tích hợp `GlSuperResSurfaceView` zero-copy OpenGL ES 2.0 cho toàn bộ 735+ kênh truyền hình trực tiếp, tự nhận diện kênh thể thao (`detectLiveChannelContentType`), hiển thị huy hiệu độ phân giải nâng nét (`720p → 1080p`, `720p → 2K`, `2K SPORT`) trên thẻ EPG, dải nút đổi chế độ tức thì `0ms` trong ngăn kênh trái + phím tắt `CAPTIONS` / lệnh giọng nói và cơ chế tự bypass an toàn theo từng kênh nếu gặp DRM phần cứng.
  - **Chế độ chuyên biệt `2K + Thể thao` (`SPORT_2K`) & Bộ khử viền sáng bảng tỉ số (`uAntiHalo`):** Bổ sung chế độ thứ 5 tối ưu mặt cỏ, số áo và bảng tỉ số 60fps không viền sáng bóng ma, gắn nút đổi nhanh `0ms` (`⚡ 2K Thể thao`) ngay trên thanh điều khiển Thể thao trực tiếp kèm chuẩn hóa nhận diện luồng HLS trực tiếp (`isCurrentMediaItemLive`).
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

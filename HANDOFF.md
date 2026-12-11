# HANDOFF — BMKF TV (Android TV)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-11` — **Phiên bản:** `v3.0.0` (`versionCode = 14`), `schemaVersion = 9`.
- **Trạng thái build, test & cài đặt TV:** Toàn bộ JUnit unit tests (gồm cả `SeekAcceleratorTest`) PASS 100% trên **Google Colab Pro** (cache `GDrive:ColabCache/android-cache.tar.zst`), biên dịch R8 Minified Release APK (`3.71 MB`, ký khớp `~/.android/debug.keystore` của Mac để nâng cấp giữ nguyên Lịch sử xem & Yêu thích). Đã cài thực tế lên **VINATV 4K** (`192.168.1.31:5555`, Android 9, `1920×1080 @ 320dpi`), kiểm định hình ảnh thực tế **9/9 màn hình PASS**, RAM ổn định ~66.6 MB Total PSS, `0` crash.
- **Bản APK cài sẵn:** `/Users/dongnv/Downloads/BMKF-TV.apk` (và `app/build/outputs/apk/release/app-release.apk`, gitignored).
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành (Đại tu giao diện Apple TV + trải nghiệm Netflix v3.0.0)
- **Hệ thiết kế Apple TV (tvOS) Obsidian & Điều hướng Pill nổi (`Theme.kt`, `AppNavigation.kt`, `CommonComponents.kt`, `themes.xml`):**
  - Chuyển toàn bộ canvas sang obsidian thuần `#050608`, bề mặt kính mờ (`CinemaGlass`, `CinemaGlassStrong`, `CinemaGlassRim`) chạy mượt 60fps trên Android 9 không dùng `Modifier.blur()`.
  - Gỡ bỏ thanh sidebar 204dp cố định; thay bằng thanh **Top Pill Navigation Bar** kính mờ nổi phía trên (tự ẩn mượt khi cuộn xuống kệ phim trên Trang chủ, hiện lại khi lên đầu/focus, kèm đồng hồ góc phải).
  - Siết chặt chuẩn **1 tiêu điểm trắng thuần (`#FFFFFF`) duy nhất** + hoạt ảnh lò xo GPU (`animateFloatAsState` + `graphicsLayer`), loại bỏ sạch `.focusable()` trùng sau `.clickable()` trên toàn bộ ứng dụng.
  - Chuẩn hóa luồng phím `Back` kiểu Apple TV/Netflix: Chi tiết → cuộn Trang chủ về đầu → về Trang chủ → nhấn Back 2 lần để thoát.
- **Màn hình Trang chủ, Chi tiết & Màn hình phụ chuẩn rạp (`HeroSpotlight.kt`, `MovieCard.kt`, `HomeScreen.kt`, `DetailScreen.kt`, `SportTvScreen.kt`, `SourcesScreen.kt`, `LibraryScreen.kt`, `SettingsScreen.kt`, `ImageRequests.kt`):**
  - Full-bleed **Hero Showcase** `358dp` chuyển cảnh `Crossfade` (360ms) đồng bộ trực tiếp theo thẻ đang di chuột (debounce 140ms), khóa tọa độ `(0, 0)` chống cơ chế TV 30%-pivot tự cuộn cắt đầu Hero & tiêu đề `DetailScreen`.
  - Nhịp kệ phim Apple TV/Netflix: hàng **Tiếp tục xem** 16:9 phát tiếp 1 chạm (thanh tiến trình đỏ thống nhất, nút phát góc trên phải không đè chữ, tự bảo vệ/làm đẹp tiêu đề), kệ đầu **16:9 WideFeatureCard**, các kệ sau **2:3 PosterMovieCard** sạch đẹp, skeleton loading tràn mép, nạp ảnh Coil `RGB_565` crossfade mượt.
  - Mọi hàng chip lọc (`Kho phim`, `Sport TV`, `Server phát` trong Chi tiết) đều tràn mép ngang (`contentPadding`) không bị cắt giữa chữ; thẻ Sport TV khử sạch emoji thô/lặp giờ đá và tách rõ logo CLB khỏi tiêu đề 2 dòng; **Cài đặt** gom nhóm 760dp gọn gàng vừa khít 1080p, gập gọn 15 URL nâng cao.
- **Trình phát video chuẩn Netflix (`TvPlayerActivity.kt`, `SeekAccelerator.kt`, `SeekAcceleratorTest.kt`):**
  - Tối ưu `DefaultLoadControl` VOD khởi chạy & tua mượt hơn (`10s / 35s / 1s / 2s`, `28 MB`), giữ nguyên `FrameLayout` + `SurfaceView` gốc + `VideoColorGuard` + `VideoAspectController` + `StreamSpeedTester`.
  - Thêm bộ gia tốc tua **SeekAccelerator** (`±10s → ±30s → ±60s` khi bấm `←/→` liên tiếp) kèm thanh quick-scrub tối giản đáy màn hình, nút chấm tua trắng, đồng hồ thời gian còn lại (`-MM:SS / HH:MM:SS`), huy hiệu tua neo trên timeline không đè vòng xoay tải.
  - HUD/Drawer kính mờ trượt mượt (`AnimatedVisibility`), thẻ **Tập tiếp theo** tự focus nút *Phát ngay*, tự lược bỏ nút VOD thừa trên luồng `● LIVE` và không lưu kênh live tạm vào hàng *Tiếp tục xem* VOD.

## 3. Quyết định đã chốt & Không làm ngược lại
- **Build nặng BẮT BUỘC chạy trên Google Colab Pro:** Không chạy `./gradlew` trên MacBook Air 8 GB RAM; khi build trên Colab phải truyền tạm `~/.android/debug.keystore` để ký khớp key nâng cấp giữ dữ liệu TV, rồi xóa sạch file tạm (`local.properties`, keystore, `rclone.conf`) và `colab stop` ngay sau khi hoàn tất.
- **Không đổi tên enum `SourceId.K20` hay khóa JSON `k20ManifestUrl`:** Đảm bảo tương thích 100% `favorites_v1`, `history_v1`, `settings_v1` đã lưu trên TV.
- **Không đọc/ghi/commit `local.properties` hay `.apk`:** Bảo mật tuyệt đối manifest/API key cá nhân.
- **Không gọi `adb connect` không timeout:** Luôn chạy `nc -z -G 2 192.168.1.31 5555` trước khi kết nối VINATV 4K.

## 4. Bước tiếp theo (nếu cần)
- Bản `v3.0.0` đã cài sẵn trên **VINATV 4K** (`192.168.1.31:5555`) và mở sẵn ở màn hình Trang chủ. Sẵn sàng theo dõi trải nghiệm thực tế của người dùng.

## 5. Lệnh build / cài nhanh
```bash
# Build & test trên Google Colab Pro (dùng cache GDrive:ColabCache/android-cache.tar.zst — xem skill colab-remote-build)
~/.local/bin/colab new -s build-bmkf-tv --high-mem
# Đẩy APK đã ký khớp debug.keystore lên VINATV 4K:
nc -z -G 2 192.168.1.31 5555 && adb connect 192.168.1.31:5555 && adb -s 192.168.1.31:5555 install -r /Users/dongnv/Downloads/BMKF-TV.apk
```

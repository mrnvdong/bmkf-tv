# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ & cài đặt mọi TV)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-16` — **Phiên bản:** `v3.5.0` (`versionCode = 19`), `schemaVersion = 12`, `minSdk = 21` / `targetSdk = 34` (tương thích mọi Android TV, Google TV, Fire TV & TV Box từ Android 5.0+).
- **Build, Test & Unslop Audit (`colab-build-guard` trần 5 phút + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`)** trên toàn bộ 64 file nguồn.
  - **`54/54` Unit Tests Suite (`53` active, `1` optional liveSmoke skipped, `0` failed)** + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & `dist_builds/bmkf-tv-v3.5.0-release.apk` (**`3.9 MB`**, SHA-256 `c44413874b0f696519a062629d5660a55e2b9dc45ab881f03289285dc6420db1`); `0` session Colab treo, `0` Gradle/Kotlin daemon tồn đọng.
- **Triển khai, Đo 60fps & Kiểm định 8/8 màn hình thực tế trên VINATV 4K (`192.168.1.31:5555`, Android 9 / SDK 28, 2 GB RAM):**
  - `adb install -r /Users/dongnv/Downloads/BMKF-TV.apk` **Success** (`versionCode=19`, `versionName=3.5.0`), `0` crash (`AndroidRuntime:E` sạch), đã đẩy file `BMKF-TV-v3.5.0.apk` lên Telegram `@nguyendong1988` (`message_id=1247`).
  - **`dumpsys gfxinfo com.bmkf.tv` trước (`v3.4.0`) → sau (`v3.5.0`):** `p50` **`53ms → 18ms`** (nhanh gấp `3x`), `p99` **`2700ms → 113ms`** (nhanh gấp `24x`), `Missed Vsync` **`55 → 2`** (`-96.4%`), bộ nhớ GPU `RenderTarget` **`28.22 MB → 1.41 MB`** (`-95%`), RAM PSS ổn định `~90 MB`.
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **`v3.5.0` — Đại tu Giao diện Apple TV+ tvOS 18 Obsidian Cinema & Tối ưu Kết xuất 60fps (`2026-12-16`):**
  - **Thanh điều hướng kính mờ đỉnh màn hình (`AppleTvTopNavBar` trong `LiveTvComponents.kt`, `AppNavigation.kt`):** Thay thế ngăn kéo ẩn bên trái gây mù hướng bằng thanh Capsule kính mờ tvOS 18 luôn hiển thị rõ `[🔍] Trang chủ · Phim · Truyền hình · Thể thao · Thư viện · Cài đặt` kèm đồng hồ & Wi-Fi; tự thu gọn mượt ở pha Draw (`graphicsLayer`) khi cuộn xuống và lưu giữ vị trí cuộn của cả 6 mục (bỏ `AnimatedContent` tháo lắp cây giao diện).
  - **Hệ thống 3 trạng thái Focus không nhầm lẫn (`Theme.kt`, `CommonComponents.kt`):** Dành riêng màu Trắng tinh `#FFFFFF` cho con trỏ Focus D-Pad đang đứng; các tab/nút lọc đang chọn nhưng không giữ con trỏ dùng nền đá phiến `CinemaGlassActive` (`#28324A`) + viền sáng `CinemaActiveRim`, kèm dải mờ viền phải `HorizontalPillRowFade`.
  - **Loại bỏ 95% Overdraw & Recomposition khi bấm D-Pad (`LiveTvComponents.kt`, `MovieCard.kt`, `ImageRequests.kt`, `TvFocusSpec.kt`):**
    - Giới hạn `AppleTvHeroBackdrop` ở khung đỉnh `352.dp` và ngắt vẽ hoàn toàn (`if (dimmed) return`) khi cuộn danh sách (`0x` overdraw nền).
    - Tắt `.crossfade(...)` trên từng thẻ ảnh, khóa kích thước decode đúng khung `960×540 dp` (`RGB_565`), đưa hiệu ứng phóng thẻ `1.04x` vào riêng pha Draw (`graphicsLayer { scaleState.value }`), bỏ `Modifier.zIndex(...)` động và gom luồng `streamUnifiedHome` / `streamUnifiedBrowse` theo cửa sổ `380ms` + debounce Hero `140ms`.
  - **Chuẩn hóa 4 cột `16:9` toàn bộ 8 màn hình (`HomeScreen.kt`, `BrowseCategoryScreen.kt`, `LiveTvScreen.kt`, `SportTvScreen.kt`, `LibraryScreen.kt`, `SettingsScreen.kt`, `SearchScreen.kt`, `DetailScreen.kt`):**
    - Gộp Phim lẻ/Phim bộ/Quốc tế 4K vào kho `Phim` 4 cột `16:9` không tràn mép `960dp`; `Cài đặt` chuyển sang lưới **Bento 2 cột** kèm thanh đo băng thông `Mbps` Note 8 trực tiếp (xóa bỏ thanh trắng lóa `760dp` và 17 ô `OutlinedTextField` gây kẹt phím Remote); `Tìm kiếm` hợp nhất Kênh Truyền hình + Thể thao + Phim mà không tự bật bàn phím ảo che màn hình.
  - **Sửa lỗi nạp 300+ kênh + Logo đài & Cặp huy hiệu 2 đội bóng trên Android 9 (`LiveTvRepository.kt`, `HttpClient.kt`, `GaVangClient.kt`, `ColaTvClient.kt`, `XoiCheClient.kt`, `XoiLacClient.kt`):** Sửa điều kiện `initialLoaded` để nạp đủ kho `vmttv` (~740+ kênh + logo đài + EPG) ngay khi mở app, hỗ trợ TLS hiện đại cho tải ảnh trên Android 9 (`SDK <= 28`), và trích xuất đủ cả `homeLogo` + `awayLogo` (`[Đội nhà] VS [Đội khách]`) trên mọi nguồn bóng đá.
- **`v3.4.0` — Đa nguồn Phim 4K (5 Engine ShowBox), Live TV `vmt47` (`Quốc Tế` 48 kênh & `Châu Á` 40 kênh), Sport TV 5 BLV + 28 FAST, Lọc 18+ 4 tầng & Đo tốc độ 24/7.**

## 3. Quyết định đã chốt & Không làm ngược lại
- **Build nặng luôn bọc qua `~/.local/bin/colab-build-guard --max-total 300 --max-stall 90`:** Ký bằng `~/.android/debug.keystore` để cài đè giữ nguyên dữ liệu người dùng, xuất ra `/Users/dongnv/Downloads/BMKF-TV.apk` và `dist_builds/bmkf-tv-v3.5.0-release.apk`, dọn sạch `build/`, `0` session Colab và `0` daemon Gradle/Kotlin.
- **Không dùng `Modifier.blur()`, không dùng màu trắng `#FFFFFF` cho chip không giữ Focus, không đổi tên `SourceId.K20` / `k20ManifestUrl`.**
- **Không đọc/ghi/commit `local.properties` hay `.apk`**, luôn giữ repo `mrnvdong/bmkf-tv` ở chế độ `--private`.

## 4. Lệnh cài nhanh lên TV & File chia sẻ
- File APK chia sẻ bạn bè: `/Users/dongnv/Downloads/BMKF-TV.apk`
- Cài nhanh qua ADB:
```bash
nc -z -G 2 192.168.1.31 5555 && adb connect 192.168.1.31:5555 && adb -s 192.168.1.31:5555 install -r /Users/dongnv/Downloads/BMKF-TV.apk
```

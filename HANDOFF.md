# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ & tự động cập nhật OTA từ xa)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-16` — **Phiên bản:** `v3.6.0` (`versionCode = 20`), `schemaVersion = 12`, `minSdk = 21` / `targetSdk = 34` (tương thích mọi Android TV, Google TV, Fire TV & TV Box từ Android 5.0+).
- **Build, Test & Unslop Audit (`colab-build-guard` trần 5 phút + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`)** trên toàn bộ 66 file nguồn.
  - **`57/57` Unit Tests Suite (`56` active + `1` optional liveSmoke skipped, `0` failed)** + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & `dist_builds/bmkf-tv-v3.6.0-release.apk` (**`3.9 MB`**, SHA-256 `86574b909ec6d6a1ebf403ea11614c8a6d7fc9dc480619b44da7af88b97227cb`); `0` session Colab treo, `0` Gradle/Kotlin daemon tồn đọng.
- **Triển khai & Kiểm định thực tế trên VINATV 4K (`192.168.1.31:5555`, Android 9 / SDK 28, 2 GB RAM):**
  - Đã kiểm thử thực tế End-to-End luồng **Tự động Cập nhật Từ xa (OTA)**: mở app `v20` tự phát hiện bản mới trên `https://car.nguyendong.cv/api/bmkf-update`, tự tải `BMKF-TV-v21.apk` (`4.06 MB`), khớp chữ ký `SHA-256` và mở thẳng `com.google.android.packageinstaller/...PackageInstallerActivity` qua `FileProvider` (`0` crash).
  - Đã xuất bản chính thức `v3.6.0` (`versionCode = 20`) lên Cloudflare Edge KV (`https://car.nguyendong.cv/downloads/BMKF-TV.apk`) và gửi lên Telegram `@nguyendong1988`.
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **`v3.6.0` — Hệ thống Tự động Cập nhật Từ xa (Remote OTA Auto-Update) Toàn cầu 24/7 (`2026-12-16`):**
  - **Máy chủ OTA Cloudflare Edge KV (`https://car.nguyendong.cv/api/bmkf-update` + dự phòng `https://carhub-vf5.pages.dev/api/bmkf-update` & link tải cố định `https://car.nguyendong.cv/downloads/BMKF-TV.apk`):** Tốc độ tải 100+ Mbps trên toàn cầu (không cần bật Mac hay Note 8, không cần mở public repo GitHub).
  - **Bộ Tự quét, Tải & Cài đặt OTA trên Android TV (`AppUpdateManager.kt`, `OtaUpdateDialog.kt`, `AndroidManifest.xml`, `res/xml/file_paths.xml`, `SettingsScreen.kt`):**
    - Tự quét bản mới ngay khi khởi động app và định kỳ nền mỗi 30 phút; khi có `versionCode` mới hơn sẽ hiện hộp thoại kính mờ Apple TV+ và **tự động tải sẵn APK** về `cacheDir/ota_updates/`, kiểm tra magic ZIP + **chữ ký `SHA-256` 64 ký tự** rồi tự mở trình cài đặt hệ thống (hỗ trợ hướng dẫn cấp quyền `REQUEST_INSTALL_PACKAGES` 1 lần đầu trên Android 8+ và tự tiếp tục cài đặt ngay trong `MainActivity.onResume()`).
    - Tự động dọn sạch các file `.apk` cũ trong `cacheDir/ota_updates/` ngay sau khi nâng cấp xong; tích hợp nút **`Cập nhật bản mới`** + công tắc **`Tự động cập nhật từ xa (OTA)`** trong mục `Cài đặt`.
  - **Script phát hành 1 lệnh (`./scripts/publish_ota.sh`):** Mỗi lần ra bản mới chỉ cần chạy `./scripts/publish_ota.sh --notes "..." --telegram` để đẩy APK + JSON manifest thẳng lên Cloudflare Edge KV và gửi bản cài vào Telegram `@nguyendong1988` trong ~5 giây.
- **`v3.5.0` — Đại tu Giao diện Apple TV+ tvOS 18 Obsidian Cinema & Tối ưu Kết xuất 60fps (`p50: 53ms → 18ms`, `p99: 2700ms → 113ms`, `Missed Vsync: 55 → 2`, `RenderTarget: 28.22 MB → 1.41 MB`):** Thanh điều hướng kính mờ đỉnh `AppleTvTopNavBar`, hệ thống 3 trạng thái Focus không nhầm lẫn, chuẩn 4 cột `16:9` trên cả 8 màn hình, Cài đặt Bento 2 cột kèm băng thông `Mbps` Note 8, logo đài Live TV & cặp huy hiệu 2 đội bóng.
- **`v3.4.0` — Đa nguồn Phim 4K (5 Engine ShowBox), Live TV `vmt47` (`Quốc Tế` 48 kênh & `Châu Á` 40 kênh), Sport TV 5 BLV + 28 FAST, Lọc 18+ 4 tầng & Đo tốc độ 24/7.**

## 3. Quyết định đã chốt & Không làm ngược lại
- **Mọi bản phát hành mới của BMKF TV đều đẩy qua `./scripts/publish_ota.sh`** sau khi build xong bằng `~/.local/bin/colab-build-guard --max-total 300 --max-stall 90` (phải luôn ký bằng cùng `~/.android/debug.keystore` để mọi TV đã cài bản cũ cài đè mượt không xung đột chữ ký!).
- **Không dùng `Modifier.blur()`, không đổi tên `SourceId.K20` / `k20ManifestUrl`, không commit `local.properties` hay `.apk`, giữ repo `mrnvdong/bmkf-tv` ở chế độ `--private`.**

## 4. Lệnh phát hành OTA & Cài nhanh
```bash
# Phát hành bản mới lên hệ thống OTA toàn cầu + đẩy file vào Telegram @nguyendong1988:
./scripts/publish_ota.sh --notes "Nội dung nâng cấp mới" --telegram

# Link tải cố định luôn trỏ tới bản mới nhất để gửi bạn bè:
# https://car.nguyendong.cv/downloads/BMKF-TV.apk
```

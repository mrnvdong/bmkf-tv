# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA, Giọng nói & AI Dịch Phụ đề Việt)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-16` — **Phiên bản:** `v3.9.0` (`versionCode = 23`), `schemaVersion = 13`, `minSdk = 21` / `targetSdk = 34`.
- **Build, Test & Unslop Audit (`colab-build-guard` trần 5 phút + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`)**.
  - **`66/66` Unit Tests Suite (`65` active + `1` optional liveSmoke skipped, `0` failed)** + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & `dist_builds/bmkf-tv-v3.9.0-release.apk` (**`4.0 MB`**, SHA-256 `79cf5598f0e4570ea5a0b9086f8f8bc76a6af926eff6afe3c81a78d2e41f6a43`).
- **Triển khai & Kiểm định thực tế trên VINATV 4K (`192.168.1.31:5555`, Android 9 / SDK 28, 2 GB RAM):**
  - Đã cài đặt trực tiếp `v3.9.0` (`0` crash, Visual QA `PASS`), xuất bản lên **Cloudflare Edge OTA** (`https://car.nguyendong.cv/api/bmkf-update` & `https://car.nguyendong.cv/downloads/BMKF-TV.apk`) và gửi file APK lên Telegram `@nguyendong1988`.
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **`v3.9.0` — Nâng cấp Bộ lọc Phim 18+ Đa Tầng & Khóa Trẻ Em PIN 4 Số (`AdultContentFilter.kt`, `assets/adult_slugs_seed.txt`, `KkPhimProvider.kt`, `KhoPhimProvider.kt`, `MovieRepository.kt`, `ParentalPinManager.kt`, `ParentalPinDialog.kt`, `SettingsScreen.kt`, `LocalStorage.kt`):**
  - **Bộ lọc 18+ 5 lớp từ `0ms`:** Nhúng sẵn **986** mã slug & tựa gốc `phim-18` (quét toàn bộ 62 trang NguonC + KKPhim) nạp tức thì khi khởi động kèm bộ nhớ học bền vững trên đĩa + đồng bộ định kỳ 15 phút; chuyển API mới cập nhật KKPhim sang `/v1/api/danh-sach/phim-moi-cap-nhat` để giữ đủ nhãn `category: phim-18`; khớp chéo bỏ hậu tố năm/chất lượng (`-2008`, `-fhd`), đối chiếu chéo chi tiết nguồn đối tác và bổ sung regex tiếng Việt có dấu (`bạn tình`, `dục vọng`, `khiêu dâm`, `Vivamax`...) không chặn nhầm phim gia đình/tình cảm chính thống (*Bản Tình Ca Mùa Đông*, *Hoan Lạc Tụng*).
  - **Khóa Trẻ Em bằng mật khẩu PIN 4 số (`ParentalPinManager` + `ParentalPinDialog` chuẩn tvOS 18):** Bắt buộc tạo/nhập mã PIN 4 chữ số (băm SHA-256 kèm salt, hỗ trợ cả D-Pad 3×4 và phím số cứng trên Remote, tạm khóa 30s nếu nhập sai 5 lần) mới được tắt `Chế độ Gia đình (Ẩn 18+)`; **tự động khóa lại mỗi lần bật TV từ đầu** và **giữ nguyên mật khẩu PIN khi bấm `Khôi phục cấu hình gốc`** để trẻ em không thể tự xóa mật khẩu.
- **`v3.8.0` — Đồng bộ 100% Tính năng Thông minh từ BMK TV Home (Trợ lý Giọng nói Tiếng Việt + Remote QR HTTPS `box.nguyendong.cv/tv-remote`, Watchdog Wi-Fi Android 9, Kệ Thể thao FAST/VN 24/7 + `Mở SportzX`, Chẩn đoán Sức khỏe Nguồn).**
- **`v3.7.0` — AI Tự Động Dịch Phụ Đề Tiếng Việt Khi Thiếu Sub Việt & `AI Song ngữ Việt · Gốc`.**
- **`v3.6.0` — Hệ thống Tự động Cập nhật Từ xa (Remote OTA Auto-Update) Toàn cầu 24/7.**
- **`v3.5.0` — Đại tu Giao diện Apple TV+ tvOS 18 Obsidian Cinema & Tối ưu 60fps (`-95% RenderTarget`).**

## 3. Quyết định đã chốt & Không làm ngược lại
- **Mọi bản phát hành mới của BMKF TV đều build qua `~/.local/bin/colab-build-guard --max-total 300 --max-stall 90` (ký `~/.android/debug.keystore`) rồi đẩy lên OTA qua `./scripts/publish_ota.sh --notes "..." --telegram`.**
- **Không dùng `Modifier.blur()`, không xóa `parentalPinHash` trong `resetSettings()`, không commit `local.properties` hay `.apk`, giữ repo `mrnvdong/bmkf-tv` ở chế độ `--private`.**

## 4. Lệnh phát hành OTA & Link chia sẻ cố định
```bash
./scripts/publish_ota.sh --notes "Nội dung nâng cấp mới" --telegram
# Link tải luôn mới nhất cho bạn bè: https://car.nguyendong.cv/downloads/BMKF-TV.apk
```

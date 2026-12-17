# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ, Tự cập nhật OTA, Giọng nói & AI Dịch Phụ đề Việt)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-17` — **Phiên bản:** `v4.3.0` (`versionCode = 31`), `schemaVersion = 13`, `minSdk = 21` / `targetSdk = 34`.
- **Build, Test, Muse Review & Unslop Audit (`colab-build-guard` RAM-capped + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`, 81 files)**.
  - **`78` Unit Tests (`77` passed + `1` optional liveSmoke skipped, `0` failed)** (thêm `LiveTvRailGroupsTest` + test gộp `50fps`/`HD`) + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & `dist_builds/bmkf-tv-v4.3.0-release.apk` (`4.7 MB`).
  - Đã qua vòng phản biện kiến trúc + diff review + visual QA ảnh chụp thật từ **Muse AI (`muse_review` + `muse_vision`)**.
- **Triển khai & OTA:** Đã cài trực tiếp lên VINATV 4K (`192.168.1.31:5555`), xuất bản lên **Cloudflare Edge OTA** (`https://car.nguyendong.cv/api/bmkf-update` & `https://car.nguyendong.cv/downloads/BMKF-TV.apk`).
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **`v4.3.0` — Đại tu Giao diện & Thao tác D-Pad Phần Truyền Hình (Gemini × Muse Blueprint — `LiveTvRepository.kt`, `LiveTvScreen.kt`, `LiveTvActivity.kt`, `VmtTvParser.kt`, `LiveTvRailGroupsTest.kt`):**
  1. **Rail Trái Cố định `186dp` tối đa `9` Nhóm Logic (`LiveTvRepository.buildRailGroups`):** Gộp gọn 13 nhóm cũ thành `★ Yêu thích · VTV · VTVcab · HTV · SCTV · Kênh Thể thao · Quốc tế · Địa phương · Radio & Khác` (**`VTVcab` nằm ngay dưới `VTV`**), dùng `Column` tĩnh (`9×38dp`) không bao giờ cuộn hay tháo `FocusRequester`, auto-chuyển nhóm sau `180ms` focus dwell (hủy ngay khi rời focus), khử trùng lặp favorites & giữ nguyên `CURATED_GROUP_ORDER` cũ.
  2. **Lưới Kênh Ngang 3 Cột Giàu EPG (`LiveTvScreen.kt`):** Bỏ Hero focusable 154dp (tránh bấm nhầm `Làm mới`), thay bằng dải EPG cô lập `42dp` không focus + lưới 3 cột thẻ `72dp` hiện **15–18 kênh/màn** (logo bỏ hộp đen phụ, thanh tiến trình EPG thụt lề không bị bo góc cắt, `graphicsLayer` chỉ kích hoạt trên thẻ focus).
  3. **Chuyển Nhóm `3` Phím từ Mọi Vị Trí & Ngăn Kéo 2 Cột Đồng Nhất (`LiveTvActivity.kt`):** Bấm **`BACK`** từ bất kỳ vị trí nào trong lưới (hoặc `Left` ở cột 1) nhảy thẳng về đúng nhóm trên Rail → `Down` đổi `VTV → VTVcab` → `Right` vào kênh; Ngăn kéo khi đang xem mở rộng thành **2 cột nền đặc `596dp` (`0` blur)** tự ẩn thanh EPG đáy tránh đè chữ, dùng chung đúng Rail `9` nhóm bên trái + danh sách EPG gọn 7–8 kênh bên phải.
  4. **Khử trùng kênh `50fps`/`60fps` (`VmtTvParser.kt`, cache `v7`):** Tự động gộp `On Sports + 50fps` / `ON Sports+ HD` / `On Sports 50fps` / `ON Sports HD` thành 1 kênh đa mirror tự dự phòng.
- **`v4.2.1` – `v3.5.0`:** Gộp 5 đài BLV bóng đá + nhắc giờ bóng lăn, QR Co-Pilot cổng `8787`, Android TV PiP, DSP lời thoại ban đêm + hẹn ngủ, đồng bộ đám mây 6 chữ số `/api/watch-sync`, nâng nét lai 60fps Sideband/GLES, đổi phụ đề `0ms`, lọc 18+ 5 lớp + PIN 4 số, OTA tự động 24/7.

## 3. Quyết định đã chốt & Bẫy cần tránh
- **Mọi bản phát hành build qua `~/.local/bin/colab-build-guard`, đẩy OTA qua `./scripts/publish_ota.sh`, giữ repo `mrnvdong/bmkf-tv` `--private`.**
- **Android 9 TV (`Mali-470 MP`, OpenGL ES 2.0, 2 GB RAM) invariants:** Cấm `Modifier.blur()`; cấm Collapsible Rail đổi width; gắn `FocusRequester` của `LazyVerticalGrid`/`LazyColumn` vào container `.focusGroup()` (tránh crash khi item cuộn bị dispose); tự ẩn thanh EPG đáy khi mở Ngăn kéo 2 cột.

## 4. Lệnh phát hành OTA & Link chia sẻ cố định
```bash
./scripts/publish_ota.sh --notes "Nội dung nâng cấp" --telegram
# Link tải luôn mới nhất cho bạn bè: https://car.nguyendong.cv/downloads/BMKF-TV.apk
```

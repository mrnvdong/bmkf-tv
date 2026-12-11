# HANDOFF — BMKF TV (Android TV)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-11` — **Phiên bản:** `v3.1.0` (`versionCode = 15`), `schemaVersion = 9`.
- **Trạng thái build, test & cài đặt TV:** 100% JUnit unit tests PASS + `0` cảnh báo `unslop-anything` (`detect.js`), biên dịch trên **Google Colab Pro** (`GDrive:ColabCache/android-cache.tar.zst`, đã dọn sạch file tạm & tắt VM). R8 Minified Release APK (`3.71 MB`, ký khớp `~/.android/debug.keystore`) đã cài sẵn tại `/Users/dongnv/Downloads/BMKF-TV.apk` và chạy trực tiếp trên **VINATV 4K** (`192.168.1.31:5555`), kiểm định thực tế **SHIP / 100% PASS** mọi màn hình, `0` crash.
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành (Thiết kế lại luồng Netflix TV + Apple TV+ v3.1.0)
- **Điều hướng Left Icon Rail chuẩn Netflix TV (`AppNavigation.kt`, `TvFocusSpec.kt`):**
  - Bỏ thanh pill trên cùng (từng cắt ngang mặt ảnh Hero và gây cụt phím khi unmount); thay bằng **Left Icon Rail luôn mount (`56dp` thu gọn → `220dp` nền đen đặc `#08090C` + lớp dim 68% toàn màn hình khi bung)** — đứng ở bất kỳ hàng nào bấm `Trái` hoặc `Back` là mở menu tức thì, không xô lệch bố cục.
  - Thứ tự điều hướng theo nội dung: **Tìm kiếm → Trang chủ → Phim lẻ → Phim bộ → Thư viện** — gạch phân cách — **Sport TV** (đẩy xuống cuối) → **Cài đặt**.
  - Dùng `LocalBringIntoViewSpec` (`rememberNetflixBringIntoViewSpec` / `rememberGentleBringIntoViewSpec`) neo cuộn dọc/ngang mượt chuẩn Netflix TV; tối ưu focus `100ms` bỏ `shadowElevation` nặng giúp điều khiển remote mượt trên box RAM 2 GB.
- **Sân khấu Cinema `16:9` không cắt đầu/mặt (`HeroSpotlight.kt`, `HomeScreen.kt`, `DetailScreen.kt`):**
  - `CinemaStageBackdrop` dùng khung đúng tỉ lệ `16:9` neo góc phải trên (`Alignment.TopCenter`, tự chuyển `ContentScale.Fit` khi nguồn trả ảnh dọc/4:3 `< 1.50`), phai mượt sang nền đen rạp `#08090C` bên trái — **0% cắt đầu/mặt**, bỏ hộp poster đè nền và bỏ kiểu xếp 5–6 khung pill thừa.
  - Trang chủ giữ cố định Billboard `16:9` phía trên (cập nhật mượt theo thẻ đang chọn bên dưới, debounce `160ms`), focus rơi thẳng vào thẻ đầu tiên hàng đầu (bỏ nút `"Xem thêm ›"` & `< >` gây nhảy zic-zắc).
  - Màn hình Chi tiết đưa **Danh sách tập** lên ngay sau nút *Phát ngay*, khử sạch ký hiệu scraper `(NC)/(KK)/(VS)/ShowBox` khỏi hàng *Âm thanh & Chất lượng* (`Phụ đề #1`, `Thuyết minh 1080p`, `Quốc tế 4K`).
- **Hợp nhất kho phim & Đẩy Sport TV xuống đáy (`MovieRepository.kt`, `BrowseCategoryScreen.kt`, `SearchScreen.kt`, `MovieCard.kt`, `SportTvScreen.kt`, `LibraryScreen.kt`, `SettingsScreen.kt`):**
  - `buildCuratedHome()` gộp & khử trùng lặp thành 5 kệ phim sạch theo nội dung (*Thịnh hành hôm nay*, *Mới cập nhật*, *Phim bộ đáng xem*, *Phim lẻ chọn lọc*, *Chiếu rạp Quốc tế 4K*) và đẩy *Thể thao trực tiếp* xuống **hàng cuối cùng** (không bao giờ chiếm Hero).
  - Bỏ màn hình `SourcesScreen` 3 tầng chọn nguồn rườm rà; thay bằng `BrowseCategoryScreen` cho **Phim lẻ** và **Phim bộ** (`getUnifiedBrowse()` hợp nhất đa nguồn tự động với **1 hàng lọc thể loại duy nhất**, lưới 6 cột sạch).
  - `SearchScreen` dùng thanh trigger không mở bàn phím ảo trước (hết bẫy phím `Trái`), hiện sẵn phim thịnh hành khi chưa gõ và gộp kết quả bằng `searchUnified()`.
  - `PosterMovieCard` thêm viền đệm tối `2.5dp` trong khung focus trắng (nổi rõ trên poster trắng), chuẩn hóa nhãn tập (`6 → Tập 6`), ẩn nhãn `Full / Hoàn tất 1/1` thừa trên Phim lẻ và hiện thẻ chữ fallback khi ảnh lỗi.
- **Trình phát Netflix (`TvPlayerActivity.kt`, `SeekAccelerator.kt`):**
  - Giữ toàn bộ nâng cấp từ v3.0.0: tua nhanh thích ứng `±10s/±30s/±60s`, thanh quick-scrub tối giản + nút chấm trắng + đếm ngược `-MM:SS`, HUD/Drawer kính mờ, tự ẩn nút VOD thừa khi xem `● LIVE`, không lưu kênh live tạm vào *Tiếp tục xem*.

## 3. Quyết định đã chốt & Không làm ngược lại
- **Build nặng BẮT BUỘC chạy trên Google Colab Pro:** Không chạy `./gradlew` trên MacBook Air 8 GB RAM; truyền tạm `~/.android/debug.keystore` để ký khớp key nâng cấp giữ dữ liệu TV, sau đó xóa sạch file tạm (`local.properties`, keystore, `rclone.conf`) và `colab stop`.
- **Không đổi tên enum `SourceId.K20` hay khóa JSON `k20ManifestUrl`:** Giữ tương thích 100% `favorites_v1`, `history_v1`, `settings_v1`.
- **Không đặt `OutlinedTextField` làm điểm focus mặc định trên Android TV:** Luôn dùng nút trigger để tránh Gboard TV nuốt phím điều hướng `Trái/Phải`.
- **Không đọc/ghi/commit `local.properties` hay `.apk`**, luôn kiểm tra `nc -z -G 2 192.168.1.31 5555` trước khi `adb connect`.

## 4. Lệnh cài nhanh lên TV
```bash
nc -z -G 2 192.168.1.31 5555 && adb connect 192.168.1.31:5555 && adb -s 192.168.1.31:5555 install -r /Users/dongnv/Downloads/BMKF-TV.apk
```

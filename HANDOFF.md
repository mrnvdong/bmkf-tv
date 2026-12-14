# HANDOFF — BMKF TV (Android TV)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-14` — **Phiên bản:** `v3.3.0` (`versionCode = 17`), `schemaVersion = 10`.
- **Trạng thái build, test & cài đặt TV:**
  - `assembleRelease` biên dịch trên **Google Colab Pro** (`GDrive:ColabCache/android-cache.tar.zst`, `BUILD SUCCESSFUL in 3m 12s`, đã tắt sạch VM `0` session), `aapt2` xác nhận `versionCode='17' versionName='3.3.0'`, `apksigner verify` PASS (v1/v2). R8 Minified Release APK (`3.72 MB`, ký khớp `~/.android/debug.keystore`) đã lưu tại `/Users/dongnv/Downloads/BMKF-TV.apk` và cài trực tiếp lên **VINATV 4K** (`192.168.1.31:5555`, `lastUpdateTime=2026-12-14 11:26:05`).
  - JUnit `testDebugUnitTest` trong lần build trên đạt `31/32` PASS (`1` skipped là `LiveProvidersSmokeTest` khi `bmkf.liveSmoke=false`; `1` fail cũ ở `ProviderParsingTest.kt:861` do còn assert `schemaVersion == 9` — đã cập nhật lên `10` trong mã nguồn, cần chạy lại `testDebugUnitTest` ở lần build Colab kế tiếp).
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **Tự động đồng bộ tên miền nguồn Phim & Bóng đá (`v3.3.0`, 2026-12-14):**
  - Thêm `SourceDirectorySync.kt` + `SourceDirectorySyncTest.kt`: tự đồng bộ danh bạ 10 nguồn từ `https://car.nguyendong.cv/api/sources` (fallback `https://carhub-vf5.pages.dev/api/sources`) khi mở app (`BmkfTvApp.kt`), chỉ cập nhật URL đang khỏe và giữ nguyên manifest Stremio tùy chỉnh của người dùng.
  - Nâng `AppSettings` lên `schemaVersion = 10` (`Models.kt`, `LocalStorage.kt`): cập nhật mặc định `xoilaczlz.co`, `gavango.com`, `colatvwsi.cc`, tự nâng cấp dữ liệu cũ từ `xoilacz.ca`/`gavang69.com`/`colatv111.live`; `VsMovProvider.kt` dùng Referer động theo domain hiện tại.
  - `SettingsScreen.kt`: thêm công tắc *"Tự động cập nhật tên miền nguồn"* và nút *"Đồng bộ tên miền ngay"*.
- **Chuẩn kiến trúc Apple TV tvOS 18 (`v3.2.0`):**
- **Full-Bleed 100% 16:9 Cinema Hero & Detail (`HeroSpotlight.kt`, `HomeScreen.kt`, `DetailScreen.kt`):**
  - Ảnh nền phim tràn kín toàn bộ màn hình `1920×1080` (`16:9` thực, `Alignment.TopCenter`, tự chuyển `Fit` + nền ambient nếu nguồn chỉ có ảnh dọc `< 1.35`) — **0% cắt đầu/mặt**, không còn cột đen cố định ăn mép trái hay hộp poster đè nền.
  - Phủ chuyển sắc tối mượt nửa dưới kiểu tvOS 18; cụm tiêu đề + mô tả ngắn (rộng `45%` không đè cụm chấm tròn giữa) tự mờ đi (`alpha = 0`) khi bung sidebar hoặc cuộn xuống kệ dưới; nền tự hạ sáng `86%` obsidian khi cuộn xuống để toàn bộ phụ đề các kệ phim sắc nét tuyệt đối.
  - Màn hình Chi tiết tràn viền 100%, đưa **Danh sách tập** lên ngay sau nút *Phát ngay*, khử sạch ký hiệu scraper `(NC)/(KK)/(VS)/ShowBox` thành `Phụ đề #1`, `Thuyết minh 1080p`, `Quốc tế 4K`.
- **Floating Rounded Frosted-Glass Sidebar chuẩn tvOS 18 (`AppNavigation.kt`, `TvFocusSpec.kt`):**
  - Ẩn hoàn toàn (`0dp`) khi duyệt phim để TV tràn điện ảnh 4 cạnh; bấm `Trái` ở cột đầu tiên bất kỳ (`onLeftOpenMenu`) hoặc bấm `Back` sẽ trượt thẻ kính mờ bo tròn `24dp` lơ lửng (`97%` nền obsidian mịn, header `BMKF TV + đồng hồ`, pill focus trắng tinh, **Sport TV** đẩy xuống nhóm dưới ngay trên *Cài đặt*); bấm `Phải` (`onRightCloseMenu`) đóng mượt ngay về nội dung.
- **Thẻ Apple TV 16:9 & Lưới Phim lẻ/Phim bộ tức thì (`MovieCard.kt`, `MovieRepository.kt`, `BrowseCategoryScreen.kt`, `SearchScreen.kt`, `SportTvScreen.kt`, `LibraryScreen.kt`, `SettingsScreen.kt`):**
  - `AppleTvWideCard` (`208dp`, `16:9`, 4 thẻ + thẻ thứ 5 ló mép phải) giữ **100% ảnh thuần sạch** (chỉ thanh tiến độ trắng mảnh kiểu `CODA` cho *Tiếp tục xem*), 2 dòng Tiêu đề & Phụ đề gọn gàng nằm hẳn **bên dưới ảnh**; `PosterMovieCard` (lưới 6 cột) cũng sạch tuyệt đối bên trong ảnh kèm viền đệm tối `2.5dp` trong khung trắng focus và thẻ chữ fallback khi ảnh lỗi.
  - `streamUnifiedBrowse()` trả ngay cache Home tức thì (`0ms`) rồi đổ dần từng nguồn nhanh nhất (timeout `3.8s`/nguồn) giúp **Phim lẻ** & **Phim bộ** bung lưới đầy đủ dưới `2.5s` thay vì treo chờ nguồn chậm; **Sport TV** tô đỏ Apple Red cho huy hiệu `HOT`/LIVE và nằm ở cuối Trang chủ & cuối Sidebar; **Tìm kiếm** dùng nút trigger không bung bàn phím ảo trước (hết bẫy phím `Trái`).
- **Trình phát Netflix (`TvPlayerActivity.kt`, `SeekAccelerator.kt`):**
  - Tua nhanh thích ứng `±10s/±30s/±60s`, thanh quick-scrub tối giản đáy màn hình + chấm tua trắng + đếm ngược `-MM:SS`, HUD/Drawer kính mờ, tự ẩn nút VOD thừa trên luồng `● LIVE`.

## 3. Quyết định đã chốt & Không làm ngược lại
- **Build nặng BẮT BUỘC chạy trên Google Colab Pro:** Không chạy `./gradlew` trên MacBook Air 8 GB RAM; truyền tạm `~/.android/debug.keystore` để ký khớp key nâng cấp giữ dữ liệu TV, rồi xóa sạch file tạm và `colab stop`.
- **Không đổi tên enum `SourceId.K20` hay khóa JSON `k20ManifestUrl`:** Giữ tương thích 100% `favorites_v1`, `history_v1`, `settings_v1`.
- **Dùng `onLeftOpenMenu` / `onRightCloseMenu` (`onPreviewKeyEvent`)** cho Floating Sidebar và nút trigger cho `SearchScreen` để remote Android TV không bao giờ bị cụt focus hay bị Gboard TV nuốt phím.
- **Không đọc/ghi/commit `local.properties` hay `.apk`**, luôn kiểm tra `nc -z -G 2 192.168.1.31 5555` trước khi `adb connect`.

## 4. Lệnh cài nhanh lên TV
```bash
nc -z -G 2 192.168.1.31 5555 && adb connect 192.168.1.31:5555 && adb -s 192.168.1.31:5555 install -r /Users/dongnv/Downloads/BMKF-TV.apk
```

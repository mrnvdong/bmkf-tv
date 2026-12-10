# HANDOFF — BMKF TV (Android TV)

## 1. Trạng thái hiện tại
- **Phiên bản:** `v2.2.0` (`versionCode = 13`), `schemaVersion = 9`.
- **Trạng thái build, test & cài đặt TV:** `27/27` JUnit + Live E2E Smoke Tests PASS, R8 Minified Release APK (`app/build/outputs/apk/release/app-release.apk`, `3.7 MB`) đã cài đặt & chạy mượt trên **VINATV 4K** (`192.168.1.31:5555`, `0` lỗi `AndroidRuntime`).
- **Môi trường máy Mac:** JDK 17 tại `/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home`, Android SDK cục bộ tại `/Users/dongnv/.android-sdk` (API 34, Build-Tools 34.0.0/35.0.0, Platform-Tools).
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (nhánh `main`).

## 2. Đã hoàn thành (Đợt rà soát toàn diện v2.2.0)
- **Sửa đứt gãy nguồn CoBePhim, diệt lỗi `StackOverflowError` & tự nâng cấp cài đặt cũ (`Models.kt`, `LocalStorage.kt`, `CoBePhimProvider.kt`):**
  - Chuyển tên miền Web mặc định từ `cobephim.wiki` sang `https://cobephim.rest` và truyền đầy đủ `Origin`/`Referer` cho mọi request SSR.
  - Thay thế regex đệ quy `((?:[^"\\]|\\.)*)` trong `decodeNextRsc` (gây `java.lang.StackOverflowError` trên trang RSC > 60 KB của Java/Android) bằng bộ quét ký tự tuyến tính `O(N)` không đệ quy, đồng thời đưa toàn bộ `Regex` của `CoBePhimProvider` vào `companion object`.
  - Tự động migrate `schemaVersion` `8 -> 9` trong `LocalStorage` để các TV đã cài bản cũ tự động cập nhật `cobephim.wiki`/`cobephim.club` → `cobephim.rest` và `sc.k-20.xyz` → `phim.nguonc.com/api`.
- **Nâng cấp `SourceId.K20` thành Dual-Engine `NguonC` + Tự ghép Direct HLS (`K20StremioProvider.kt`, `MovieRepository.kt`, `StreamResolver.kt`, `ShowBoxProvider.kt`):**
  - Giữ nguyên mã enum `SourceId.K20` để tương thích 100% dữ liệu JSON Lịch sử & Yêu thích cũ trên TV, đổi hiển thị thành **NguonC (`NC`)** kết nối trực tiếp `https://phim.nguonc.com/api` (33.800+ phim, 5 danh mục, 18 thể loại, gộp song song 2 trang API = 20 phim/lượt).
  - Khi mở chi tiết phim NguonC, tự dò song song (timeout `2.5s`) trên **KKPhim** & **VSMOV** để gắn ưu tiên server **Direct HLS** (phát ExoPlayer gốc không quảng cáo, có phụ đề `.vtt`) và tự bù `imdbId` để mở khóa thêm server **ShowBox 4K / 1080P**.
  - Gỡ bỏ việc chèn 2 luồng proxy chết `sc.k-20.xyz/nguonc-hls.m3u8` vào trước embed `streamc.xyz` trong `StreamResolver` & `ShowBoxProvider` (tránh treo timeout 2 lần trước khi phát).
  - Mở rộng regex phụ đề `VSMOV_SUBTITLES_REGEX` hỗ trợ mảng `subtitles: [...]` nhiều dòng.
- **Sửa lỗi 0 luồng phát trên Gà Vàng TV (`GaVangClient.kt`):**
  - Cập nhật theo kiến trúc mới `window.baRuntimeStreams` của `gavango.com`: tách `cfg` JSON, gọi `${cfg.api}/v2/match-streams` và bung đa CDN (`Alibaba` / `Tencent` sắp theo `weight` giảm dần, ưu tiên HLS `.m3u8` trước HTTP-FLV `.flv`), vẫn giữ bộ đọc SSR cũ làm fallback.
- **Nâng cấp UX Android TV D-Pad & Nhớ tiến độ xuyên Server (`Models.kt`, `TvPlayerActivity.kt`, `WebViewPlayerActivity.kt`, `DetailScreen.kt`, `AppNavigation.kt`, `SourcesScreen.kt`, `SearchScreen.kt`):**
  - Khớp tập thông minh xuyên server (`findMatchingEpisodeIndex` / `findMatchingIndexIn`, loại bỏ nhầm hậu tố `1080P`/`4K` thành số tập): đổi server ngay trong Player hoặc màn hình Chi tiết vẫn giữ nguyên đúng tập và đúng giây đang xem, tự đóng ngăn kéo và focus đúng server hiện hành.
  - Cứng hóa `WebViewPlayerActivity` chặn popup `window.open` và tự bấm nút Play cho cả JWPlayer / ArtPlayer / Plyr / Video.js khi điều khiển bằng Remote TV.
  - Tách riêng `SPORT_TV` khỏi lưới poster dọc 2:3 của `SourcesScreen`, cho phép bấm phát trực tiếp trận đấu Sport TV ngay từ kết quả Tìm kiếm & Thư viện, đồng bộ lại nhãn nguồn và dọn sạch typography sidebar theo chuẩn TV.

## 3. Quyết định đã chốt & Không làm ngược lại
- **Không đổi tên enum `SourceId.K20` hay khóa JSON `k20ManifestUrl`:** Đổi tên enum sẽ làm hỏng toàn bộ dữ liệu `SharedPreferences` (`favorites_v1`, `history_v1`, `settings_v1`) đã lưu trên TV của người dùng.
- **Không đọc/ghi/commit `local.properties`:** File này chứa URL manifest/API key cá nhân bơm vào `BuildConfig` lúc build và đã được `.gitignore`.
- **Không gọi `adb connect` không timeout tới TV đang tắt:** Luôn kiểm tra nhanh cổng TCP (`nc -z -G 1 <IP_TV> 5555`) trước khi `adb connect` để không bị treo 60 giây khi TV phòng khách (`192.168.1.31`) đang ở chế độ chờ.

## 4. Bước tiếp theo (nếu cần)
- Đã cài đặt trực tiếp bản `v2.2.0` lên **VINATV 4K** (`192.168.1.31:5555`). Sẵn sàng theo dõi phản hồi sử dụng thực tế.

## 5. Lệnh build / test / cài nhanh
```bash
cd /Users/dongnv/Downloads/BMKF
export JAVA_HOME=/opt/homebrew/opt/openjdk@17/libexec/openjdk.jdk/Contents/Home
export ANDROID_HOME=/Users/dongnv/.android-sdk

# Chạy toàn bộ 26 JUnit unit tests offline
./gradlew testDebugUnitTest

# Chạy kiểm thử E2E trực tiếp với toàn bộ 11 server Phim & Sport TV thực tế
./gradlew testDebugUnitTest -Dbmkf.liveSmoke=true --rerun-tasks

# Build APK Release tối ưu R8
./gradlew assembleRelease

# Đẩy APK sang Android TV khi TV bật mạng LAN
nc -z -G 1 192.168.1.31 5555 && adb connect 192.168.1.31:5555 && adb -s 192.168.1.31:5555 install -r app/build/outputs/apk/release/app-release.apk
```

# HANDOFF — BMKF TV (`com.bmkf.tv` — Ứng dụng Android TV độc lập chia sẻ & cài đặt mọi TV)

## 1. Trạng thái hiện tại
- **Ngày cập nhật:** `2026-12-16` — **Phiên bản:** `v3.4.0` (`versionCode = 18`), `schemaVersion = 12`, `minSdk = 21` / `targetSdk = 34` (tương thích mọi Android TV, Google TV, Fire TV & TV Box từ Android 5.0+).
- **Build, Test & Unslop Audit (`colab-build-guard` trần 5 phút + dọn sạch daemon):**
  - `unslop-anything/scripts/detect.js` (`--platform mobile --json`): **`0` phát hiện (`exit 0`)** trên toàn bộ 65 file nguồn.
  - **`53/53` Unit Tests PASS** (`1` skipped là `LiveProvidersSmokeTest` khi `bmkf.liveSmoke=false`, **`0` failed**) + `lintVitalRelease` sạch `0` lỗi + R8 `assembleRelease` → **`/Users/dongnv/Downloads/BMKF-TV.apk`** & `dist_builds/bmkf-tv-v3.4.0-release.apk` (**`3.9 MB`**, SHA-256 `ed7c418e6041ea184844843fbbb9d48150076b8db87098f082591b2746613a24`); `0` session Colab treo, `0` Gradle/Kotlin daemon tồn đọng.
- **Triển khai & Kiểm định thực tế trên VINATV 4K (`192.168.1.31:5555`, Android 9 / SDK 28, 2 GB RAM):**
  - `adb install -r /Users/dongnv/Downloads/BMKF-TV.apk` **Success** (`versionCode=18`, `versionName=3.4.0`), khởi chạy mượt `0` crash.
- **Remote GitHub:** `https://github.com/mrnvdong/bmkf-tv.git` (private, nhánh `main`).

## 2. Đã hoàn thành
- **`v3.4.0` — Đồng bộ Toàn diện Nguồn Phim 4K, Truyền hình Live TV (~740+ kênh & Quốc Tế `vmt47`), Sport TV 5 BLV + 28 FAST, Lọc 18+ Gia đình & Đo tốc độ 24/7 (`2026-12-16`):**
  - **5 Engine Phim Quốc tế 4K/1080p + MPEG-DASH & Đa kênh âm thanh (`ShowBoxProvider.kt`, `TvPlayerActivity.kt`):** Thay thế ShowBox đơn lẻ cũ bằng bộ tổng hợp 5 nguồn (`NoTorrent` · `MovieBox` · `4KHDHub R2` · `CNCVerse` · `ShowBox Custom`), tự lọc phim chưa chiếu rạp/chưa có bản đẹp, ghép cầu nối `Vietsub` tự động, hỗ trợ luồng `MPEG-DASH` (`media3-exoplayer-dash`) và chọn kênh `Âm thanh`.
  - **Bổ sung mục `Truyền hình` (Live TV ~740+ kênh + EPG) ngay trên Floating Sidebar (`VmtTvParser.kt`, `LiveChannelAggregator.kt`, `LiveTvRepository.kt`, `LiveStreamResolver.kt`, `ClearKeyDrmHelper.kt`, `LiveTvScreen.kt`, `LiveTvActivity.kt`):**
    - Gộp 48 kênh chuẩn nhà đài Việt Nam không mã hóa (`VTV`, `HTV`, `SCTV`, `VTVcab`, `THVL`) + `tinyurl.com/vmt47` (EPG `lichphatsong.io.vn/epg.xml`, Radio VOV/VOH, địa phương) + 5 kho IPTV VN + 28 kênh Thể thao FAST 24/7.
    - Tách nổi bật 2 tab **`Quốc Tế` (`48` kênh: `HBO`, `Cinemax HD`, `Warner TV`, `AXN HD`, `Box Movie 1`, `Box Hits`, `Hollywood Classics`, `Discovery`, `BBC Earth`, `Cartoon Network HD`, `CNN`, `Bloomberg`, `NHK World`, `KBS World`...)** và **`Hàn · Trung · Châu Á` (`40` kênh: `CCTV1..17`, `MBC`, `SBS`, `TVN`, `MONOMAX SPORT`...)** ngay trước `Địa phương`; chặn triệt để link multicast `udpxy` ngụy trang chết (`khaitv.giize.com`, `toiyeuvietnam.dpdns.org`) và tự chuyển mirror khi kẹt sóng quá `8s`.
  - **Live Sport 5 Nhà đài BLV Việt + 28 Kênh Thể thao Quốc tế FAST 24/7 + Highlights (`SutBongClient.kt`, `FreeGlobalSportsCatalog.kt`, `SportTvProvider.kt`, `SportTvScreen.kt`):** Tích hợp trực tiếp API trận đấu hàng ngày của **Sút Bóng TV / SportzX (`biz.vnres.co`)** cùng ColaTV, Gà Vàng, Xôi Chè, Xôi Lạc, 28 kênh FAST 24/7 (`FIFA+`, `beIN SPORTS XTRA`, `CBS Golazo`, `Red Bull TV`, `DAZN`...) và Highlights `ScoreBat v3`.
  - **Đo tốc độ 4 mảng & Tự chữa lành tên miền 15 phút/lần cho mọi mạng bạn bè (`MovieSpeedRegistry.kt`, `SourceDirectorySync.kt`, `BmkfTvApp.kt`, `MovieRepository.kt`, `StreamSpeedTester.kt`, `DetailScreen.kt`, `SettingsScreen.kt`):**
    - Đồng bộ định kỳ 15 phút/lần từ endpoint HTTPS công khai `https://car.nguyendong.cv/api/sources` (do Note 8 Homeserver cập nhật 24/7) → tự chữa lành 10/10 tên miền Phim/Bóng đá + `resolvedVmttvUrl` và đồng bộ băng thông thực (`movieSpeed`, `sportSpeed`, `tvSpeed`) cho mọi TV cài app mà không cần chỉnh tay.
    - Tự dò chéo Server Direct HLS xuyên nguồn (`enrichWithFastPartnerDirectServers`), xác thực `#EXTM3U` thật trên VSMov, đo phân đoạn giữa phim (`middle segment`), hiển thị `Mbps` thực trên chip server & Cài đặt, và tự động nhảy sang `EpisodeServer` kế tiếp (giữ nguyên giây đang xem) nếu kẹt tải quá `8s`.
  - **Chế độ Gia đình · Ẩn phim & kênh 18+ đa tầng (`AdultContentFilter.kt`, bật mặc định):** Chặn tự động 4 tầng (`category` JSON gốc, đồng bộ slug `phim-18` chéo nguồn, mã JAV/từ khóa chặt, khóa Chi tiết/Thư viện/Live TV) kèm công tắc bật/tắt ngay đầu mục Cài đặt.
- **Chuẩn kiến trúc Apple TV tvOS 18 (`v3.2.0–v3.3.0`):** Full-bleed 16:9 Cinema Hero & Detail, Floating Rounded Frosted-Glass Sidebar (`onLeftOpenMenu` / `onRightCloseMenu`), thẻ Apple TV 16:9 sạch chữ bên dưới ảnh và trình phát tua nhanh thích ứng `±10s/±30s/±60s`.

## 3. Quyết định đã chốt & Không làm ngược lại
- **Build nặng chạy qua `~/.local/bin/colab-build-guard --max-total 300 --max-stall 90`:** Ký bằng `~/.android/debug.keystore` để nâng cấp đè giữ nguyên dữ liệu người dùng, xuất ra cả `/Users/dongnv/Downloads/BMKF-TV.apk` (file chia sẻ bạn bè) và `dist_builds/bmkf-tv-v3.4.0-release.apk`, đảm bảo `0` session Colab và `0` daemon Gradle/Kotlin tồn đọng.
- **Không đổi tên enum `SourceId.K20` hay khóa JSON `k20ManifestUrl`:** Giữ tương thích 100% `favorites_v1`, `history_v1`, `settings_v1`.
- **Không đọc/ghi/commit `local.properties` hay `.apk`**, luôn kiểm tra `nc -z -G 2 192.168.1.31 5555` trước khi `adb connect`.

## 4. Lệnh cài nhanh lên TV & File chia sẻ
- File APK chia sẻ cho bạn bè: `/Users/dongnv/Downloads/BMKF-TV.apk`
- Cài nhanh qua ADB:
```bash
nc -z -G 2 192.168.1.31 5555 && adb connect 192.168.1.31:5555 && adb -s 192.168.1.31:5555 install -r /Users/dongnv/Downloads/BMKF-TV.apk
```

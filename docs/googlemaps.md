# Google Maps (26.38.01 / 26.47.01 / 26.49.00, `app.morphe.android.apps.maps`)

Bản trên kho japp.cloud được vá từ APK gốc APKPure (`com.google.android.apps.maps`, ví dụ
`Google+Maps_26.47.01.1022347503_APKPure.apk`) bằng gói cộng đồng
[`fangkampanat/gmaps-patches` v1.5.0](https://github.com/fangkampanat/gmaps-patches/releases/tag/v1.5.0)
(`patches-1.5.0.mpp`, SHA-256 `2547c658…e97d0f`, bản vá "Google Maps for MicroG-RE": nối Maps với
MicroG RE, đổi tên gói thành `app.morphe.android.apps.maps`) và khóa `D:/Jaecoo/gmaps-morphe.keystore`
(BKS, `CN=Morphe`, SHA-256 `69c93cdd…ccb28`). Repo này thêm bản vá **Google Maps cluster chrome** chạy cùng
bản vá đó.

Vì sao không dùng v1.2.0 nữa: bản đó không gửi tên gói và chứng chỉ gốc của Maps tới máy chủ Google, nên khi MicroG
**chưa đăng nhập** thì tìm kiếm quay mãi / báo "Kiểm tra kết nối Internet" (có từ v1.4.1 trở đi mới sửa). Không dùng
MicroG 7.5.0: bản đó xin token sai tên app, trang địa điểm không tải (MicroG-RE sửa ở 7.6.0).

- **APK gốc phải còn chữ ký Google** khi đưa vào Morphe CLI (v1.4.1+ đọc chứng chỉ từ đó, mất chữ ký thì báo
  `Maps signature spoof: no input certificate`). Vì vậy `patch_apk.py` lược mật độ (`--target-densities`) **sau** khi vá
  rồi ký lại bằng cùng khóa.
- `Navigation speech and TTS startup` của v1.5.0 chưa nhận ra mã của Maps 26.49.00 (`Unrecognized navigation TTS layout`)
  nên phải `--disable`. v1.2.0 cũng không có bản vá này. Định tuyến âm thanh BYD nay tắt mặc định (Jaecoo không cần).

## Vá thủ công (local)

```powershell
python -I -X utf8 tools/patch_apk.py "D:/Jaecoo/apkpatches-work/gmaps-26.49/Google+Maps_26.49.00.1032234246_APKPure.apk" `
  --patches "D:/Jaecoo/patches-1.5.0.mpp" `
  --patches "patches/build/libs/patches-1.0.0.mpp" `
  --disable "Navigation speech and TTS startup" `
  --target-densities hdpi `
  --striplibs arm64-v8a `
  --keystore "D:/Jaecoo/gmaps-morphe.keystore" `
  --expect-cert 69c93cdd `
  --out "D:/Jaecoo/apkpatches-out/GoogleMaps_26.49.00.1032234246-jaecoo-patched.apk"
```

(Bỏ `--striplibs arm64-v8a` nếu cần cài test trên emulator `x86_64` như `otoAutomative`; bản trên xe chỉ cần `arm64-v8a` + `hdpi`, giảm dung lượng từ ~285 MB xuống ~153 MB.)

Kiểm tra tĩnh sau khi vá:

```powershell
python -I -X utf8 tools/upstream.py verify-gmaps "D:/Jaecoo/apkpatches-out/GoogleMaps_26.49.00.1032234246-jaecoo-patched.apk" --expect-cert 69c93cdd
```

Kiểm tra phiên bản mới nhất trên APKPure:

```powershell
python -I -X utf8 tools/upstream.py check --app gmaps
```

## Tự động hóa CI (`.github/workflows/auto-patch-gmaps.yml`)

Workflow `Auto Patch Google Maps` chạy trên `ubuntu-latest` theo cơ chế `workflow_dispatch` (nhận tag staging
release `upstream-gmaps-*` chứa APK gốc tải từ APKPure để tránh Cloudflare chặn IP GitHub Actions), tự tải &
xác thực SHA-256 của `morphe-desktop-2.3.0-all.jar` và `patches-1.5.0.mpp`, vá bằng secret
`GMAPS_KEYSTORE_BASE64`, kiểm tĩnh qua `tools/upstream.py verify-gmaps`, phát hành Pre-release trên GitHub,
upload lên Cloudflare R2 và cập nhật `google-maps` trong `JaecooServer/server/src/data/apps.json` (nhánh `beta`).

Tên file trên R2 có số lần chạy (`-r<run>`) để không ghi đè file mà `apps.json` của `main` hoặc `beta` đang ghim sha256.

**Số bản vá** (`patches/src/main/resources/app/jaecoo/patches/googlemaps/revision.txt`): bản vá `Google Maps head unit manifest` nối nó vào `versionName` (`26.49.00.1032234246` → `26.49.00.1032234246.1`), `apps.json` lấy `version` từ đó nên jstore hiện bản mới thành bản cập nhật. Khi build lại cùng một phiên bản Maps mà cần tới được máy đã cài (đổi gói vá hoặc bản vá) thì tăng số này lên 1 rồi chạy lại workflow (workflow không tự build lại khi chỉ đổi số).

Ra APK cùng chữ ký và cùng tên gói với bản trên kho, cài đè được. Lớp `GoogleMapsApplication` không có
`onCreate` riêng (lớp cha bị làm rối), nên bản vá chèn vào cuối constructor của nó.

## Danh sách ẩn (`GoogleMapsPatches.kt`)

`search_omnibox_container` (thanh tìm kiếm), `layers_fab_button` (nút lớp bản đồ), `footer_container` (thanh tab
dưới). Lấy bằng `uiautomator dump --display 2` trên Google Maps **25.11.01** của emulator Pixel_8 (id tài nguyên của
Maps không bị làm rối). Id không có ở 26.38.01 thì extension bỏ qua và ghi `id not in this app`.

**Chưa có id của màn dẫn đường** (emulator không có internet nên không vào được). Cần dò tiếp trên xe hoặc emulator
có mạng: chiếu Maps lên display phụ, bắt đầu dẫn đường, `uiautomator dump --display <id>` hoặc
`adb logcat -s ApkPatches` (dòng `dump`), rồi thêm id (đồng hồ tốc độ, nút báo cáo, nút micro, nút kết thúc…).

## Trạng thái (2026-12-14)

- 2026-12-14, emulator `otoAutomative` + MicroG RE 7.6.1, bản `26.49.00.1032234246.1`: mở map, tìm kiếm và dẫn đường được, không crash. Chưa thử lại card JLauncher và chưa thử trên xe với bản `.1`.

- **26.49.00.1032234246** + `gmaps-patches` v1.5.0 + **MicroG RE 7.6.1**:
  - **Kiểm tĩnh:** 7 bản vá áp được (`Navigation speech and TTS startup` tắt), `verify-gmaps` đạt, chữ ký `69c93cdd…ccb28`.
  - **Emulator `otoAutomative` (API 30):** bản đồ và tìm kiếm tải được cả khi đã đăng nhập lẫn chưa đăng nhập; dẫn đường có
    tuyến và hướng rẽ; card JLauncher hiện bản đồ; display phụ ẩn thanh tìm kiếm và thanh tab (riêng phép thử này chạy với MicroG 7.4.0). Maps không crash.
  - **Lỗi của MicroG cần để ý:** MicroG có lúc crash `StackOverflowError` (`LocationManager.updateGpsLocation` ↔
    `updateLocationRequests`) khi mở/đóng card: 4/7 lần với GPS gốc của emulator, vốn báo `elapsedRealtime` ở tương lai
    (~20.801 ngày). Với GPS giả có mốc thời gian đúng: 0/20 lần. Maps vá bằng v1.2.0: 0/8 lần với GPS gốc của emulator.
    Kiểm trên xe bằng `adb shell dumpsys location` (`et=` phải xấp xỉ thời gian từ lúc khởi động) và `adb logcat -b crash`.
  - **Chưa thử trên xe, chưa phát hành.**

- **26.47.01.1022347503** (`versionCode=1068892692`, APKPure):
  - **Kiểm tĩnh:** cả 5 bản vá (`Google Maps for MicroG-RE-BYD`, `Google Maps cluster chrome`, `Google Maps head unit manifest`, `Google Maps provider installer fix`, `Google Maps hdpi density`) đều `Applied` không cần `--force`; gói `app.morphe.android.apps.maps`, `minSdkVersion=29`, không còn `sharedUserId`, `gwpAsanMode=0 (never)`, chữ ký khớp `69c93cdd…ccb28`, `GoogleMapsApplication.<init>` gọi `ClusterChrome.install` & `setIds`, `attachBaseContext` gọi `DensityOverride.wrap` (ép 240 dpi), 3/3 resource ID còn nguyên.
  - **Emulator `otoAutomative` (Android 11 / API 30, có `app.revanced.android.gms`):**
    - `Google Maps head unit manifest` (`gwpAsanMode="never"`, gỡ `sharedUserId`) khắc phục crash `SIGSEGV` trong `libandroid_runtime.so` trên Android 11.
    - `Google Maps provider installer fix` bỏ qua bước kiểm tra chữ ký Google (`isGooglePlayServicesAvailable(ctx, 0)`) mà Maps 26.47+ mới thêm vào `ProviderInstaller.installIfNeeded(Context)`, giúp `ProviderInstaller` nạp `GmsCore_OpenSSL` từ MicroG thành công và tải đầy đủ bản đồ (map tiles) thay vì trắng màn.
    - `Google Maps hdpi density` ép `densityDpi = 240` (`hdpi`) trong `attachBaseContext`, giúp icon và thanh tìm kiếm hiển thị to rõ 1.5× trên màn 160 dpi (giống bản `-hdpi` trước đây).
    - Cài sạch và mở `MapsActivity` tải đầy đủ bản đồ + đăng nhập MicroG với **0 lỗi Java (`AndroidRuntime:E`) và 0 crash native (`-b crash`)**.
    - Test display phụ `1280x720/160` (`displayId=1`): `ClusterChrome` hoạt động (`cluster chrome installed`, `secondary display=true`), ẩn thành công thanh tìm kiếm (`search_omnibox_container`) và thanh tab dưới (`footer_container`).
  - **Chưa thử thực tế trên xe.**
- **26.38.01.980791571** (2026-11-26): Emulator Pixel_8 xác nhận bản vá chạy (log `cluster chrome installed`).
- Lần đầu cài bản này không cần gỡ nếu dùng đúng `gmaps-morphe.keystore`.

## Chiếu vào card JLauncher (2026-12-07, đã chạy tốt trên xe)

- `Google Maps projection caller`: chèn `ProjectionGate.allowed()` đầu hàm kiểm người gọi của service chiếu Android Auto
  (tìm bằng chuỗi `projection client manager does not have permission:...`), cho `com.example.jaecooapp` dùng.
- `Google Maps head unit manifest` bỏ `android:process="com.google.android.apps.maps"` của 7 thành phần: sau khi đổi tên
  gói, chúng chạy ở tiến trình thứ hai và service chiếu đổ.
- Maps còn cần app Android Auto (`com.google.android.projection.gearhead`, có split mật độ) được cài.
- Thử bản vá trên emulator với 26.47.01 và 26.49.00 (cả 6 bản vá áp được, card chạy); người dùng thử card trên xe ok.
- Chi tiết: `../JaecooApp/docs/gmaps-embed-research.md`.

**Góc nhìn mặc định** (`Google Maps car camera`, số bản vá 2): nút la bàn trên màn xe xoay vòng 3D → Hướng Bắc → xem toàn
tuyến, và Maps nhớ kiểu cuối cùng trong `shared_prefs/settings_preference.xml` (`north_up_preferred`,
`compass_overview_preferred`; cả hai tắt là 3D). Bản vá chèn `CarCamera.reset(this)` vào đầu `onCreate` của
`GmmCarProjectionService` (khai báo ở lớp cha bị làm rối), nên mỗi lần service chiếu được tạo thì màn xe mở ở 3D. La bàn vẫn
dùng được, nhưng lựa chọn chỉ giữ tới khi service bị huỷ. Từ JaecooApp 4.15.12, đóng khung bản đồ vẫn giữ service, nên mở lại
khung không đặt lại góc nhìn. Maps trên màn điện thoại đọc chung hai khoá này.

Làm cho app khác (cùng cách: tìm service chiếu Android Auto, bản vá cổng người gọi, host đóng vai Android Auto):
xem mục 7 của `../JaecooApp/docs/gmaps-embed-research.md`. `ProjectionGate` dùng chung được, chỉ cần chèn
`ProjectionGate.allowed()` vào hàm kiểm người gọi của app đó. Waze và Vietmap không có service chiếu Gearhead mà dùng
Car App Library: bản vá dùng chung `carAppHostPatch` (`shared/carapp/`) với `ProjectionGate.allowedHost`, xem
[waze.md](waze.md) và [vietmap.md](vietmap.md).

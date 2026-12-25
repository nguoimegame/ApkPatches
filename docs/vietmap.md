# Vá VIETMAP LIVE để JaecooApp đọc cảnh báo giao thông

Chuyển từ JaecooApp (`tools/vietmap-patch`, apktool) sang repo này 2026-11-26.

## Vì sao phải vá

JaecooApp ≤ 4.8.25 lấy tốc độ giới hạn và cảnh báo của Vietmap bằng cách host widget màn hình chính
`VMAlertWidgetProvider` (đường này đã bỏ). **Vietmap 3.4.4 (versionCode 179327630)
đã xoá toàn bộ widget màn hình chính**: không còn package `vn.vietmap.live.homewidget`, không còn
receiver `appwidget-provider` trong manifest, không còn layout `alerts_layout`/`alerts_large_layout`,
và `VMBluetoothService` không còn bộ đếm 1 giây gọi `AppWidgetManager.updateAppWidget`.

Widget nổi vẫn còn, nhưng đó là View riêng Vietmap gắn vào `WindowManager` (loại 2038, flags 24 =
`NOT_TOUCHABLE|NOT_FOCUSABLE`, `vn/vietmap/live/b.java`), dịch vụ trợ năng không đọc được.
Android Auto (`VIETMAPLiveAndroidAutoService`) chỉ nhận host trong danh sách cho phép ở bản release.

## Bản vá làm gì

Phần Flutter gửi mọi giá trị của widget nổi cho phía Java qua **một hàm**:
`MainActivity.onMethodCall(MethodCall, Result)`. Các lệnh liên quan (3.4.4):

| Lệnh | Tham số |
|---|---|
| `updateSpeedLimit` | Integer, km/h, 0 = không có |
| `updateCurrentSpeed` | Integer, km/h |
| `overSpeedLimit` | đang vượt tốc độ |
| `updateUpcommingAlerts` | List chuỗi JSON `{image (base64), distance (m), speedLimit}` |
| `updateStickyAlerts` | List chuỗi JSON `{image hoặc imageBase64, distance}` |
| `updateManeuver` | chuỗi JSON `{iconId, distance}` hoặc null (hết rẽ) |
| `updateNavigatingMode` | Boolean |
| `showFloatingView`, `hideFloatingView` | |

Bản vá chèn một lệnh ở đầu `onMethodCall`:

```smali
invoke-static/range {p0 .. p1}, Lcom/example/jaecooapp/vietmaptap/VietmapTap;->onCall(Landroid/content/Context;Ljava/lang/Object;)V
```

và thêm `classesN.dex` mới dịch từ [`extensions/vietmap/.../VietmapTap.java`](../extensions/vietmap/src/main/java/com/example/jaecooapp/vietmaptap/VietmapTap.java),
[`VietmapManeuvers.java`](../extensions/vietmap/src/main/java/com/example/jaecooapp/vietmaptap/VietmapManeuvers.java) và
`NavInfoClient.java` (bản sao của `JaecooApp/tools/navinfo/NavInfoClient.java`, giữ giống hệt).

- `VietmapTap` là adapter: đọc tên lệnh và tham số của `MethodCall` (lớp bị làm rối; tìm field theo kiểu: một `String`,
  một `Object`), đổi `updateSpeedLimit`, `updateCurrentSpeed`, `updateUpcommingAlerts` (giải mã icon base64 ngay ở
  đây), `updateNavigatingMode`, `updateManeuver` thành setter của `NavInfoClient`. **Mọi hiểu biết về một bản Vietmap nằm trong file
  này** (và `VietmapManeuvers`, bảng `iconId` → `Maneuver`; `iconId` lạ thành `UNKNOWN` và đi kèm `maneuver_raw`): Vietmap đổi tên lệnh thì chỉ sửa nó rồi build lại bản vá, không phải phát hành lại JaecooApp.
- `NavInfoClient` (dùng chung cho mọi app vá) gửi snapshot cho JaecooApp theo
  [hợp đồng navinfo](https://github.com/nguoimegame/JaecooApp/blob/beta/docs/navinfo-contract.md): ngay khi có giá trị đổi và mỗi 1 giây; không gọi được JaecooApp thì thử
  lại sau 10 giây. Mọi lỗi đều bị nuốt để không làm hỏng Vietmap, nhưng được ghi logcat một lần với tag
  `JaecooTap`: "started", "JaecooApp reached", "cannot reach JaecooApp…", "JaecooApp refused…" hoặc "tap failed".

Bản vá giờ cũng gửi chỉ dẫn rẽ (`updateManeuver` → `maneuver` + `maneuver_raw` trong snapshot navinfo). `iconId` chưa có trong
bảng sẽ thành `UNKNOWN`; đọc log từ xa (`JaecooServer/logserver/`) tìm dòng "unknown maneuver" để biết id cần bổ sung vào `VietmapManeuvers`.

Bản vá còn thêm `<package android:name="com.example.jaecooapp"/>` vào `<queries>` của manifest
(bản vá resource của Morphe sửa manifest). **Thiếu bước này thì không chạy:**
Vietmap target SDK 36 nên từ Android 11 nó không thấy provider của app khác chưa khai báo, lời gọi
báo "Unknown authority" (đã gặp trên emulator; `dumpsys package queries` không có JaecooApp trong
danh sách của `vn.vietmap.live`).

Phía JaecooApp: `NavInfoProvider` nhận, `navinfo/NavHub` chọn nguồn, các sink trong `display/NavSinks.kt` đưa ra
cụm đồng hồ (biển tốc độ, widget `AlertBadgeView` trên bản đồ đang chiếu) và HUD; tab Hiển thị vẽ cùng widget đó.

Bản vá cũ (≤ JaecooApp 4.8.27, gửi method `"vietmap"`) không còn được JaecooApp mới nhận: cập nhật JaecooApp và
Vietmap vá cùng lúc.

## Chiếu vào khung bản đồ JLauncher (Android Auto, 2026-12-07)

Bản vá **Vietmap car app host** (`shared/carapp/CarAppHostPatch.kt`, thêm `extensions/cluster.mpe` cho lớp
`ProjectionGate`) cho JaecooApp làm host Android Auto của
`vn.vietmap.vietmap_live_navigation_plugin.android_auto2.VIETMAPLiveAndroidAutoService` (exported, không khai `permission`).

Waze và VIETMAP LIVE không có service chiếu Gearhead như Google Maps; phần Android Auto của chúng là
Car App Library (`androidx.car.app.CarAppService`): host (Android Auto) vẽ template (thẻ rẽ, nút…), app chỉ vẽ bản đồ vào
`Surface` host đưa (`SurfaceContainer`, quyền `androidx.car.app.ACCESS_SURFACE`).

- R8 đổi tên lớp của thư viện trong Vietmap 3.4.4: `HostValidator.isValidHost` là `validation/a;->b(Landroidx/car/app/I;)Z`,
  `HostInfo` là `Landroidx/car/app/I;`. Bản vá tìm theo hình dạng trong `CarAppBinder` (lớp có `<init>(String, int)` +
  lời gọi trả `boolean` chỉ nhận lớp đó), không theo tên; chèn sau `move-result`: validator trả `false` thì
  `ProjectionGate.allowedHost(hostInfo)` cho qua `com.example.jaecooapp` khi gói đúng là của uid gọi.
- Kiểm tĩnh trên 3.4.4: bản vá `Applied`, hook ở `CarAppBinder.onHandshakeCompleted`.
- Phía JaecooApp: `mapsprojection/CarAppProjection` (mục 8 của `../JaecooApp/docs/gmaps-embed-research.md`). Đã thử trên
  emulator `J5_Emu`: bản đồ Vietmap hiện trong khung dưới đồng hồ, kéo được. Template (thẻ rẽ, nút) chưa vẽ.

## Tạo bản vá (repo ApkPatches)

Bản vá nằm ở `patches/.../vietmap/VietmapPatches.kt` (lời gọi chèn vào `MainActivity.onMethodCall` và
`<queries>` của manifest) và `extensions/vietmap/` (VietmapTap, VietmapManeuvers, NavInfoClient). Cách build và
chạy CLI: [how-to-patch.md](how-to-patch.md).

```
java -jar morphe-desktop-2.3.0-all.jar patch --patches=patches/build/libs/patches-1.0.0.mpp   --keystore=D:/Jaecoo/vietmap-patch/vietmap-patch.jks --keystore-password=<mật khẩu trong password.txt>   --keystore-entry-alias=vietmap-patch --keystore-entry-password=<cùng mật khẩu>   --enable="Vietmap navinfo" --exclusive --out=D:/Jaecoo/apkpatches-out/vietmap-arm64.apk   "D:/Jaecoo/VIETMAP+LIVE+-+MiMi+AI_3.4.4_APKPure (1).xapk"
```

File xapk arm64 là bản `(1)` (có `config.arm64_v8a.apk`); bản không có `(1)` là armeabi-v7a. CLI ghép các split thành
**một APK** trước khi vá, khác cách cũ (vá base và giữ split). Chữ ký (`7a11cf3d…4375`) và tên gói giống bản trên kho.

**Giữ `D:/Jaecoo/vietmap-patch/` (keystore + mật khẩu).** Ký bằng key khác thì không cài đè được.

Kiểm tra tĩnh sau khi vá và kiểm tra bản mới trên APKPure:

```powershell
python -I -X utf8 tools/upstream.py verify-vietmap "D:/Jaecoo/apkpatches-out/vietmap-arm64.apk" --expect-cert 7a11cf3d
python -I -X utf8 tools/upstream.py check --app vietmap
```

## Tự động hóa CI (`.github/workflows/auto-patch-vietmap.yml`)

Workflow `Auto Patch VIETMAP LIVE` chạy trên `ubuntu-latest` theo cơ chế `workflow_dispatch` (nhận tag staging
release `upstream-vietmap-*` chứa XAPK gốc tải từ APKPure `https://apkpure.com/vn/vietmap-live/vn.vietmap.live`
để tránh Cloudflare chặn IP GitHub Actions), tự tải & xác thực SHA-256 của `morphe-desktop-2.3.0-all.jar`, vá qua
`tools/patch_apk.py --force --striplibs arm64-v8a` bằng secret `VIETMAP_KEYSTORE_BASE64` + `VIETMAP_KEYSTORE_PASS`
(alias mặc định `vietmap-patch`, chứng chỉ `7a11cf3d`), kiểm tĩnh qua `tools/upstream.py verify-vietmap`, phát hành
Pre-release trên GitHub, upload lên Cloudflare R2 và cập nhật `vietmap-live` trong
`JaecooServer/server/src/data/apps.json` (nhánh `beta`).

## Cài lên xe

APK ra là một file (không phải xapk). Cài qua JaecooApp (Cài từ điện thoại) hoặc `adb install -r`. Lần đầu và mỗi lần cập
nhật nên gỡ Vietmap trước (mất đăng nhập): 2026-11-02 bản cũ cài đè lên bản vá trước làm Vietmap tự đóng trên xe.
**Chưa biết** cài một APK ghép đè lên bản cài split cũ trên xe có ổn không.

## Bộ lọc cảnh báo từ 3.5.0

Từ 3.5.0, phần Dart (`libapp.so`) lọc danh sách trước khi gọi `updateUpcommingAlerts`: loại cảnh báo bị tắt, để
"Chỉ âm cảnh báo" hoặc còn xa hơn ngưỡng (mặc định 400 m) không tới được `VietmapTap`. Bản 3.4.4 không lọc.

Bản vá `Vietmap unfiltered alerts` (`VietmapAlertFilterPatch.kt`) đổi một lệnh trong closure của `where` để luôn trả
`true`. Nó tìm theo mẫu 75 lệnh (chỉ bỏ ngỏ đích của `bl` ra ngoài), không theo địa chỉ. Từ 3.5.0 mà không thấy mẫu thì
**vá lỗi, không phát hành**: phải dò lại hàm lọc (blutter + `llvm-objdump`) rồi sửa `FILTER_PATTERN`.

- Cửa sổ nổi của Vietmap cũng hiện mọi cảnh báo; bản đồ và giọng đọc trong Vietmap vẫn theo cài đặt.
- Phần kiểm quyền của tài khoản (`enableSpeedLimit`, `enableWarning`, `enableRouting`, `enableSearchPoi`) đứng trước bộ
  lọc và được giữ nguyên: tài khoản thiếu quyền thì danh sách vẫn rỗng.
- Chỉ vá `arm64-v8a`. Chưa kiểm trên xe; emulator x86 không chạy được bản arm64.

## Kiểm tra trên xe

```bash
adb logcat -s JaecooTap
```

Phải thấy "started, sending to JaecooApp" rồi "JaecooApp reached". Tab Hiển thị ghi "Đọc từ Vietmap Live" và vẽ biển, cảnh báo.

Trên emulator API 30 (C5Automative) Vietmap chạy được nhờ dịch ARM, nhưng phải mở emulator với
`-gpu swiftshader_indirect -feature GLESDynamicVersion`, không thì Mapbox chết vì thiếu OpenGL ES 3.
Vietmap đòi đăng nhập mới chạy bản đồ và cảnh báo.

## Rủi ro và chỗ chưa kiểm chứng

- Đăng nhập Google/Facebook/Apple trong Vietmap có thể hỏng vì OAuth gắn với chữ ký gốc.
- Chưa biết phía Dart có tự kiểm tra chữ ký không (có đọc `buildSignature` của package_info).
- Lệnh Dart gửi khi nào (mỗi giây hay chỉ khi đổi) chưa đo trên xe; nhịp 1 giây của `VietmapTap`
  không phụ thuộc vào đó.
- APKPure có hai file xapk 3.4.4 cùng APK chính (giống từng byte): một file có split `armeabi_v7a`, file kia
  (`...3.4.4_APKPure (1).xapk`) có `arm64_v8a` + `xxhdpi` + `vi`. Bản arm64 đã vá:
  `D:\Jaecoo\VIETMAP_3.4.4_arm64_patch\VIETMAP_3.4.4_jaecoo_patch_arm64.xapk` (thêm `config.mdpi` ký cùng key).
  Bản arm64 không chạy được trên emulator x86: trình dịch ARM gặp lệnh không hỗ trợ trong Flutter (SIGILL);
  trên emulator dùng bản `armeabi_v7a`.
- Chỉ dùng cho xe của mình; không phát tán APK Vietmap đã sửa.

## Kiểm tra bảng hướng rẽ

Bảng `iconId` → `Maneuver` có test JVM (`./gradlew :extensions:vietmap:test`); `VietmapManeuversTest.java` không vào dex của bản vá.

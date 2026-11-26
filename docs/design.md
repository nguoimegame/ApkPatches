> **Cập nhật 2026-11-26 (khi làm xong bản đầu), những chỗ thực tế khác bản nháp bên dưới:**
> - Khóa ký Waze là `D:/Jaecoo/morphe-data/morphe.keystore` (mặc định của Morphe, `CN=Morphe`), không có `D:/Jaecoo/waze-patch/`. Chứng chỉ khớp bản trên kho.
> - Google Maps không dùng bộ vá cộng đồng: chủ xe đã tự vá bằng `D:/Jaecoo/patches-1.2.0.mpp` (bản vá "Google Maps for MicroG-RE-BYD") và khóa `D:/Jaecoo/gmaps-morphe.keystore`. Không tạo khóa mới. Vá từ APK APKPure gốc `com.google.android.apps.maps`; bản vá của repo này có tên gói gốc và chạy trước bản vá đổi tên.
> - Entry point extension là `install(Application)` rồi `setIds(String)` (không phải `install(app, String[])`). Google Maps gắn vào cuối constructor của `GoogleMapsApplication` vì lớp đó không có `onCreate`.
> - Không có script `tools/patch_apk.py`: dùng thẳng CLI, xem `docs/how-to-patch.md`.
> - Vietmap: CLI ghép xapk thành một APK (không giữ split như bản cũ). Mở được trên emulator; cài đè lên bản split trên xe chưa thử.
> - Danh sách ẩn của Google Maps mới có id màn bản đồ; id màn dẫn đường còn thiếu.
> - 2026-11-26: chủ xe muốn ẩn cả thanh rẽ hướng của Waze trên đồng hồ (ngược với mục "Không ẩn `NavBar`" bên dưới). Id `NavBar` không dùng được (nằm trên thẻ `<merge>`), nên ẩn `navBarHovBar`, `laneGuidanceView`, `navBarContentContainer`. Xem `docs/waze.md`.

# Project ApkPatches: vá APK bản đồ cho head unit Jaecoo

Ngày 2026-11-25. Trạng thái: bản nháp, chờ duyệt. Khi repo mới được tạo, file này chuyển sang
`ApkPatches/docs/design.md` và ở đây chỉ còn đường dẫn trỏ sang.

## Vì sao làm

Khi JaecooApp chiếu một app bản đồ lên màn hình đồng hồ (display 2, xem `docs/rom-cluster-hud.md`
mục 5.3), app hiện nguyên giao diện của màn giữa: thanh tìm kiếm, đồng hồ tốc độ, nút báo cáo,
cảnh báo bật lên, nút menu. Đồng hồ không có cảm ứng, nên các thành phần đó chỉ chiếm chỗ của bản đồ.
Bản Waze 5.23 của jconfig đã ẩn được những thứ này nhờ một bộ vá riêng. WazeMod (5.24) và Google
Maps thì chưa có.

Hiện mỗi app đã vá có script riêng nằm trong JaecooApp (`tools/waze-patch`, `tools/vietmap-patch`),
mỗi script một kiểu. Chủ xe muốn một project riêng chuyên vá APK để làm việc này cho cả ba app bản
đồ và cho các bản vá sau.

## Mục tiêu

1. Repo mới `ApkPatches` (cạnh các repo khác, `D:\WorkSpace\AndroidStudioProjects\ApkPatches`),
   dựng từ `MorpheApp/morphe-patches-template`. Mỗi bản vá là Kotlin chạy trên morphe-patcher. Code
   chạy bên trong app đã vá là một "extension" (Java, dịch thành dex rồi trộn vào app).
2. **Waze (WazeMod 5.24.5.0, `com.waze`)**
   - Sửa lỗi trắng màn: `CommonUtils.isAutomotiveOS` luôn trả false (chuyển từ
     `tools/waze-patch/patch_waze.py`, xem `docs/waze-patch.md`).
   - Ẩn giao diện thừa khi nằm trên đồng hồ.
3. **Vietmap (3.4.4, `vn.vietmap.live`, file xapk)**: chuyển nguyên bộ vá gửi cảnh báo sang JaecooApp
   (`tools/vietmap-patch`, xem `docs/vietmap-patch.md`). Gồm: chèn lời gọi `VietmapTap.onCall` ở
   đầu `MainActivity.onMethodCall`, extension gồm `VietmapTap`, `VietmapManeuvers`, `NavInfoClient`,
   và thêm `com.example.jaecooapp` vào `<queries>` của manifest. Hành vi phải giữ y nguyên.
4. **Google Maps (`app.morphe.android.apps.maps`, bản đang có trên kho japp.cloud:
   `Google-Maps-Morphe-26.38.01.980791571-patches-1.2.0-noshareduid-hdpi-nogwp-arm64-v8a.apk`)**:
   ẩn giao diện thừa khi nằm trên đồng hồ. Vẫn phải chạy với microG như bây giờ.
5. Mỗi app một lệnh build ra APK đã vá và ký. Có tài liệu cách vá một phiên bản app mới.

## Không làm

- Không bật/tắt từng thành phần từ JaecooApp. Danh sách ẩn **cố định** trong bản vá; muốn đổi thì
  sửa danh sách rồi vá lại (chủ xe đã chọn).
- Không gửi dữ liệu dẫn đường của Google Maps sang JaecooApp. JaecooApp vẫn đọc thông báo dẫn
  đường như hiện nay.
- Không đổi gì trong JaecooApp ngoài việc bỏ hai thư mục `tools/waze-patch`, `tools/vietmap-patch`
  và trỏ tài liệu sang repo mới.
- Không tự động phát hành lên japp.cloud. Đưa APK lên kho vẫn làm tay như bây giờ.

## Không được xảy ra (dù chạy được vẫn coi là hỏng)

- Bản vá làm đổi giao diện **trên màn giữa**. Chỉ cửa sổ nằm trên display khác display chính mới
  bị ẩn bớt. Khi app quay về màn giữa (tắt/bật xe kéo bản đồ về, `docs/rom-cluster-hud.md`), mọi
  thứ phải hiện lại.
- Ẩn mất phần dẫn đường cần nhìn: bản đồ, hướng rẽ, khoảng cách, ETA.
- Vietmap đã vá không còn gửi cảnh báo sang JaecooApp như bản hiện tại.
- Đổi khóa ký của Vietmap: xe phải gỡ Vietmap, mất dữ liệu và đăng nhập.
- Đưa code GPL vào JaecooApp.

## Ràng buộc

- **Giấy phép.** morphe-patcher, morphe-patches và template là GPL-3.0 kèm điều khoản mục 7: bản phái
  sinh phải có tên riêng, không dùng tên "Morphe" trong tên hay thương hiệu. Repo `ApkPatches` vì vậy
  là GPL-3.0 và không có chữ Morphe trong tên. `NavInfoClient.java` là code của chủ xe. Chép một bản
  sang repo GPL thì được; chiều ngược lại (code GPL vào JaecooApp) thì không.
- **Hợp đồng navinfo.** Bản gốc của `NavInfoClient.java` **vẫn ở JaecooApp** (`tools/navinfo/`,
  `NavContract.kt` và `docs/navinfo-contract.md` vẫn trỏ tới nó). ApkPatches giữ một bản sao, đầu file
  ghi rõ nguồn và phải giống hệt bản gốc. Đổi hợp đồng thì sửa cả hai repo, giống quy tắc của các
  hợp đồng khác (quyết định của mình).
- **Build.** morphe-patcher lấy từ GitHub Packages (`maven.pkg.github.com/MorpheApp/registry`), nên
  cần token có quyền `read:packages`, cả với gói công khai. Cấp qua `gh auth token`
  (`GITHUB_ACTOR`/`GITHUB_TOKEN`) hoặc `~/.gradle/gradle.properties` (`gpr.user`/`gpr.key`).
  Không ghi token vào repo. CLI (morphe-desktop, trước là morphe-cli) cần Java 21 trở lên.
- **Khóa ký.** App đã vá phải ký lại.
  - Vietmap: dùng đúng `D:/Jaecoo/vietmap-patch/vietmap-patch.jks` (alias `vietmap-patch`) để cập
    nhật đè lên bản trên xe.
  - Waze: bản trên kho (`Waze_Mod_10_release_20261012_233501-patched-morphe.apk`, ký `WAZE-PAT`) dùng
    khóa thử của ngày 2026-11-19 (`D:/Jaecoo/waze-patch/waze-patch.jks`). **Chủ xe chọn giữ khóa này
    làm khóa chính thức** (chưa lộ, không bắt gỡ Waze). Sửa câu "chưa chọn khoá chính thức" trong
    `docs/waze-patch.md` cho khớp.
  - Google Maps: bản trên kho do người khác vá, mình không có khóa. Lần đầu cài bản của mình, xe
    phải gỡ Google Maps cũ và đăng nhập lại qua microG. Những lần sau ký bằng một khóa mới
    `D:/Jaecoo/maps-patch/maps-patch.jks` (tạo mới, không commit).
  - Không khóa và mật khẩu nào được commit. Đường dẫn tới keystore và file mật khẩu truyền lúc chạy.
- **Google Maps phải đi cùng bản vá GmsCore.** Maps ký lại thì Google Play services không nhận nữa.
  Bản trên kho dùng bộ vá cộng đồng có bản vá GmsCore support (đổi tên gói thành
  `app.morphe.android.apps.maps`, chạy với microG RE). Bộ vá chính thức `morphe-patches` **không có**
  Google Maps. Vì vậy bản vá Maps của mình chạy cùng lúc với bộ vá cộng đồng đó trong một lệnh CLI
  (`-p bộ-cộng-đồng.mpp -p apkpatches.mpp`), và vá trên APK Google Maps gốc.
  Quyết định của mình: vá đúng bản đang có trên kho, **26.38.01.980791571, arm64-v8a, hdpi**, với
  cùng tuỳ chọn của bộ cộng đồng như tên file kho cho thấy (`noshareduid`, `nogwp`). Giữ cùng phiên bản để
  JaecooApp đọc thông báo dẫn đường như cũ, và để microG đăng nhập như cũ. Nếu bộ cộng đồng không hỗ
  trợ bản này nữa thì dừng và báo chủ xe, không tự đổi phiên bản.
- **Phát hành.** Repo mới theo `docs/release-process.md`: hai nhánh `beta` và `main`, tag chỉ trên `beta`.

## Cách làm đã chọn

| Cách | Được | Mất |
|---|---|---|
| A. Script Python hiện có + smali/apktool cho một dex | Ít thứ phải tải (apktool đã có ở `D:/Jaecoo/tools/apktool`) | Mỗi app một script viết tay, khó dùng lại |
| **B. Project Morphe patcher (đã chọn)** | Công cụ làm ra cho việc này; tìm chỗ vá bằng fingerprint nên ít gãy khi app đổi phiên bản; extension dùng chung giữa các app; chạy chung được với bộ vá GmsCore của Google Maps | Phải tải patcher, CLI và thư viện Gradle; cần token GitHub Packages; repo phải là GPL |
| C. apktool giải nén và đóng gói lại toàn bộ | Không cần học công cụ mới | Phải dựng lại resource của APK 165 MB, chậm và dễ hỏng ở chỗ không liên quan |

Chủ xe chọn B và muốn một project riêng.

## Thiết kế

### Bố cục repo

```
ApkPatches/
  patches/src/main/kotlin/<gói>/
    shared/cluster/       bản vá dùng chung "ẩn giao diện trên đồng hồ" (gắn extension, móc vào Application)
    waze/                 automotive (isAutomotiveOS = false), clusterchrome (danh sách ẩn của Waze)
    vietmap/              navinfo (chèn VietmapTap.onCall, sửa <queries>)
    googlemaps/           clusterchrome (danh sách ẩn của Maps)
  extensions/
    cluster/              ClusterChrome.java: phần chạy trong app, dùng chung
    vietmap/              VietmapTap.java, VietmapManeuvers.java, NavInfoClient.java (+ test JVM)
  tools/                  script tiện dụng: patch-waze, patch-vietmap, patch-maps (gọi CLI với đúng tham số)
  docs/                   design.md (file này), cách vá bản mới, ghi chú từng app
  LICENSE (GPL-3.0), NOTICE
```

Tên gói Kotlin/Java do builder chọn, không có chữ "morphe" hay "revanced".

### Extension "ClusterChrome" (chạy bên trong app đã vá)

- Một hàm vào duy nhất, ví dụ `ClusterChrome.install(Application app, String[] hiddenIds)`. Bản vá
  chèn lời gọi này vào đầu `Application.onCreate` của app, kèm danh sách id của app đó.
- Đăng ký `ActivityLifecycleCallbacks`. Với mỗi Activity, gắn một listener vào cây view (layout hoặc
  pre-draw) để xét lại sau mỗi lần Waze/Maps dựng lại giao diện.
- **Điều kiện ẩn:** display của cửa sổ khác `Display.DEFAULT_DISPLAY`. Không giả định đồng hồ luôn là
  display 2 (J5 và các head unit khác có thể khác).
- Ẩn view theo **tên id resource** (`getIdentifier(tên, "id", packageName)`), không theo số id, vì
  số id đổi theo từng bản build. Id không tồn tại thì bỏ qua, không lỗi.
- Ẩn bằng `GONE`, và chỉ đặt khi trạng thái đang khác, để không gây vòng layout vô hạn. Nhớ trạng
  thái gốc của từng view. Khi cửa sổ về display chính thì trả lại đúng trạng thái đó.
- Mọi lỗi trong extension bị bắt và ghi log. Lỗi ở đây không được làm app bản đồ crash.
- **Chế độ dò:** lần đầu một Activity xuất hiện trên display phụ, extension ghi một lần cây view ra
  logcat (tag `ApkPatches`): lớp, tên id, kích thước, trạng thái hiện. Dùng để tìm id của thanh tìm
  kiếm và các thành phần chưa biết. Danh sách id được bổ sung từ log này.

### Danh sách ẩn của Waze (bước đầu)

Đều có trong resource của cả WazeMod 5.24 lẫn Waze 5.23 (đã kiểm bằng `aapt2 dump resources`):

| Thành phần | Id |
|---|---|
| Đồng hồ tốc độ | `Speedometer` (và khung chứa của nó, xác nhận bằng chế độ dò) |
| Nút báo cáo | `mainReportButtonContainer`, `animReportButtonContainer` |
| Cảnh báo bật lên | `alerterFrame` / `alertsContainer` (xác nhận cái nào là khung ngoài bằng chế độ dò) |
| Nút trên thanh ETA | `leftMenuButtonContainer`, `rightMenuButtonContainer`, `imgEndNavButton`, `dragHandle` |
| Thanh tìm kiếm | chưa biết, phần này có thể vẽ bằng Compose; tìm bằng chế độ dò trên xe |

**Không ẩn** `NavBar` (thanh hướng dẫn rẽ phía trên) và thanh ETA. jconfig ẩn `NavBar` vì đồng hồ
của nó vẽ hướng rẽ riêng. Ở đây hướng rẽ trên bản đồ Waze vẫn cần, trừ khi chủ xe muốn khác sau
khi thử. Nếu thanh tìm kiếm là Compose và không có view riêng để ẩn, ghi lại điều đó và chấp nhận
còn thanh tìm kiếm ở bản đầu. Không móc sâu vào Compose như jconfig ở bản đầu.

### Danh sách ẩn của Google Maps

Chưa biết id. Google Maps chạy được trên emulator Pixel_8 (memory `google-maps-nav-notification`),
nên dò ở nhà được: chiếu Maps lên một display phụ của emulator (hoặc `am start --display`), bật chế
độ dò, đọc log, chọn id. Ứng viên cùng loại với Waze: thanh tìm kiếm, nút la bàn/lớp bản đồ, nút báo
cáo sự cố, đồng hồ tốc độ, nút micro. Google Maps làm rối tên resource thì phải chọn view theo cấu
trúc hoặc theo lớp; nếu vậy ghi lại và báo chủ xe trước khi làm tiếp.

### Waze: bản vá trắng màn

Thay thân `androidx.car.app.utils.CommonUtils.isAutomotiveOS(Context)` bằng `return false`. Tìm bằng
fingerprint theo lớp + tên method + chữ ký (lớp androidx này không bị làm rối). Phải cho kết quả
giống `patch_waze.py` trên WazeMod 5.24.5.0.

### Vietmap: chuyển bộ vá

- Bản vá bytecode: chèn `invoke-static/range {p0 .. p1}, VietmapTap.onCall(Context, Object)` ở đầu
  `MainActivity.onMethodCall(MethodCall, Result)` (fingerprint theo tên method, số tham số,
  `void`).
- Bản vá resource: thêm `<package android:name="com.example.jaecooapp"/>` vào `<queries>` của
  manifest (thay cho `axml_queries.py`).
- Đầu vào là file xapk. CLI ghép split thành một APK trước khi vá (theo tài liệu morphe-desktop).
  Bản hiện tại thì giữ split và ký từng split. **Builder phải kiểm** APK ghép có cài và chạy được
  trên xe không. Nếu không, giữ cách cũ: chỉ vá base APK, ký các split bằng cùng khóa.
- Gói Java trong extension đổi được, vì không ai bên ngoài gọi nó. Chuỗi đã gửi sang JaecooApp
  (authority provider, key) giữ đúng theo hợp đồng navinfo.
- Test JVM `VietmapManeuversTest` đi theo, chạy trong `./gradlew check`.
- ABI: bản đích là **arm64-v8a** như trên kho (`VIETMAP_3.4.4_jaecoo_patch_arm64.xapk`). Script nhận
  xapk của ABI nào cũng được; bản armeabi-v7a dùng để thử trên emulator (quyết định của mình).
- Vietmap **không** dùng ClusterChrome: app viết bằng Flutter, giao diện vẽ trên một mặt phẳng nên
  không có view id nào để ẩn. Nếu sau này muốn làm thì vẫn ký bằng khóa cũ, không phải gỡ.

### Lệnh dùng

```
./gradlew buildAndroid                       # ra patches/build/libs/patches-*.mpp
tools/patch-waze    --apk Waze_Mod_….apk   --keystore … --ks-pass-file …
tools/patch-vietmap --xapk VIETMAP_3.4.4.xapk --keystore … --ks-pass-file …
tools/patch-maps    --apk GoogleMaps_gốc.apk --gms-bundle <bộ-cộng-đồng>.mpp --keystore … --ks-pass-file …
```

Script chỉ gói lệnh `java -jar morphe-desktop-*-all.jar patch -p … --keystore … --keystore-entry-alias …`
cho khỏi gõ sai. Viết bằng Python (như các script hiện có) hay PowerShell là việc của builder.

## Kiểm thử

- **Emulator API 30:** Google Maps (bản vá của mình + GmsCore) chạy trên Pixel_8, chiếu lên display
  phụ, các thành phần trong danh sách biến mất. Đưa về display chính thì hiện lại đủ.
- **Vietmap:** so APK mới với bản trên kho: cùng lời gọi đã chèn, cùng `<queries>`, test JVM qua.
  Thử trên xe: cảnh báo vẫn lên đồng hồ.
- **Waze:** WazeMod chỉ có arm64, emulator x86 không chạy được, nên chỉ kiểm tĩnh trên emulator (thân
  `isAutomotiveOS`, lời gọi đã chèn, dex extension có mặt). Chế độ dò và danh sách ẩn thử trên xe.
- Trạng thái chưa thử trên xe phải ghi rõ trong tài liệu của từng app.

## Để builder quyết

- Tên gói, tên bản vá, cách đặt module extension cho khớp template.
- Phiên bản morphe-patcher và CLI (lấy bản mới nhất ổn định lúc làm; template ghim 2.5.0).
- Script tiện dụng viết bằng gì.
- Dùng listener layout hay pre-draw trong `ClusterChrome`, miễn đúng các điều kiện ở trên.
- Chọn bộ vá GmsCore cộng đồng nào cho Google Maps và ghim phiên bản (gợi ý:
  `fangkampanat/gmaps-patches`; kiểm nó có đổi gói thành `app.morphe.android.apps.maps` không,
  vì JaecooApp và JaecooAssistant đang nhận tên gói này).

## Việc ngoài repo

- Tạo repo GitHub cho `ApkPatches` (private hay public, hỏi chủ xe lúc tạo).
- JaecooApp: bỏ `tools/waze-patch`, `tools/vietmap-patch`; `docs/waze-patch.md`,
  `docs/vietmap-patch.md` trỏ sang ApkPatches; thêm ApkPatches vào `SYSTEM_MAP.md`.
- Đưa APK mới lên kho japp.cloud (làm tay, ngoài phạm vi). Mô tả Google Maps trên kho cần ghi chú
  phải gỡ bản cũ lần đầu.

# ApkPatches

Bộ bản vá APK viết theo `morphe-patcher` (Kotlin + extension Java/DEX + script Python) cho các app chạy trên head unit Jaecoo (J7, J5), dùng cùng `JaecooApp`.

## Cấu trúc repo

- `patches/src/main/kotlin/app/jaecoo/patches/`:
  - `shared/Constants.kt`: khai báo `Compatibility` (tên gói, `ApkFileType`, phiên bản đích) cho từng app.
  - `shared/cluster/ClusterChromePatch.kt`: bản vá dùng chung gắn `ClusterChrome` (`extensions/cluster.mpe`) vào `Application.onCreate` (hoặc cuối `<init>` khi không có `onCreate`).
  - `shared/carapp/CarAppHostPatch.kt`: bản vá dùng chung cho app Android Auto kiểu Car App Library (`androidx.car.app`): khi `HostValidator` từ chối host lúc bắt tay trong `CarAppBinder`, `ProjectionGate.allowedHost` (`extensions/cluster.mpe`) cho `com.example.jaecooapp` qua, để JaecooApp làm host và vẽ bản đồ vào card JLauncher.
  - `waze/WazePatches.kt`: `Waze automotive fix` (`CommonUtils.isAutomotiveOS` trả `false`), `Waze cluster chrome` và `Waze car app host`.
  - `waze/WazeVoiceClipPatch.kt`: `Waze voice clip language` (khi `I18n.voiceTag()` chưa biết lúc mới mở, `WazeVoiceLanguage` trong `extensions/waze.mpe` đọc giọng đã lưu trong `waze_config.db`; không rõ giọng thì không phát clip tiếng Việt; `vi` do cấu hình cũ thì đối chiếu với giọng đang chọn).
  - `waze/WazeVoiceDownloadPatch.kt`: `Waze voice download` (head unit không có `com.android.providers.downloads` thì `WazeVoiceDownload` trong `extensions/waze.mpe` tự tải gói giọng, để giọng vừa chọn được lưu).
  - `waze/WazeVersionPatch.kt`: `Waze version name` (nối phiên bản WazeMod và `waze/revision.txt` vào `versionName` để jstore báo cập nhật; sửa bản vá Waze thì tăng số này).
  - `waze/WazeLanguagesPatch.kt` (+ gói `patches/src/main/resources/app/jaecoo/patches/waze/i18n/*.json`): `Waze languages` (thêm gói ngôn ngữ `assets/i18n/<mã>.json` đầy đủ của WazeMod cho các ngôn ngữ JaecooApp hỗ trợ).
  - `googlemaps/GoogleMapsPatches.kt`: `Google Maps cluster chrome` (chạy trước bản vá microG cộng đồng đổi tên gói thành `app.morphe.android.apps.maps`); `Google Maps projection caller` (cho JaecooApp dùng service chiếu Android Auto của Maps qua `ProjectionGate` trong `extensions/cluster.mpe`, để vẽ Maps vào card JLauncher; xem `../JaecooApp/docs/gmaps-embed-research.md`); `Google Maps car camera` (màn xe luôn mở ở 3D theo hướng xe, `CarCamera` trong `extensions/cluster.mpe`); `Google Maps head unit manifest` cũng bỏ `android:process="com.google.android.apps.maps"` (sau khi đổi tên gói nó thành tiến trình thứ hai).
  - `vietmap/VietmapPatches.kt`: `Vietmap navinfo` (chèn `VietmapTap.onCall` vào `MainActivity.onMethodCall`, gắn `extensions/vietmap.mpe`, thêm `com.example.jaecooapp` vào `<queries>`) và `Vietmap car app host`.
  - `vietmap/VietmapAlertFilterPatch.kt`: `Vietmap unfiltered alerts` (từ 3.5.0 Dart lọc cảnh báo trước khi gửi; sửa một lệnh trong `libapp.so` để gửi đủ như 3.4.4, tìm theo mẫu lệnh, không thấy mẫu thì báo lỗi).
  - `chatgpt/ChatGptPatches.kt` & `SafeVibratorCalls.kt`: `ChatGPT no vibrator` (rewrite `invoke-virtual(/range)` tới `android.os.Vibrator` sang `SafeVibrator` trong `extensions/chatgpt.mpe`) và `ChatGPT min SDK 30`.
  - `chatgpt/ChatGptMicrogPatch.kt` & `MicrogNames.kt` (+ `patches/src/main/resources/app/jaecoo/patches/chatgpt/microg-names.txt`): `ChatGPT microG support` (đăng nhập Google qua MicroG RE `app.revanced.android.gms`: đổi chuỗi action/permission/authority GMS sang tên của MicroG RE, hàm kiểm Play services trả lời bằng `MicroG.availability`, manifest thêm `<queries>` và meta-data `SPOOFED_PACKAGE_SIGNATURE` = SHA-1 chứng chỉ Play gốc của ChatGPT).
- `extensions/`:
  - `cluster/` (`ClusterChrome.java`, `HideState.java`): ẩn view khi cửa sổ nằm trên display khác `Display.DEFAULT_DISPLAY`, khôi phục trạng thái gốc khi về màn chính; log chế độ dò dưới tag `ApkPatches`.
  - `vietmap/` (`VietmapTap.java`, `VietmapManeuvers.java`, `NavInfoClient.java`): đọc `MethodCall` Flutter và gửi snapshot theo hợp đồng navinfo về `JaecooApp` (tag `JaecooTap`).
  - `chatgpt/` (`SafeVibrator.java`, `MicroG.java`): hàm bọc null-safe cho `android.os.Vibrator`; `MicroG.availability` trả `SUCCESS` khi MicroG RE đã cài và bật.
  - `tiktok/` (`TikTokEmbedService.java`, `TikTokApi.java`, `Playback.java`, `StageUi.java`): dịch vụ để JLauncher nhúng TikTok Lite vào thẻ/panel (patch `TikTok embed player`, tắt mặc định, ghim bản 40.4.25), hợp đồng ở `../JaecooApp/docs/tiktok-embed-contract.md` (AIDL giữ giống hệt); `TikTokApi` gọi lớp bị làm rối bằng reflection, tên theo từng bản nằm ở `TikTokNames.java` do `tools/tiktok_names.py` sinh ra (không sửa tay); `StartProvider` + `AppAudioFocus` + `FocusGate` xin audio focus cho màn hình riêng của TikTok (nó không tự xin, J7 sẽ mute), theo dõi từ ngoài nên không dùng tên bị làm rối; `TikTokApi` đọc thêm trường hay lớp nào thì thêm vào phần kiểm của script đó; đổi patch thì tăng `patches/src/main/resources/app/jaecoo/patches/tiktok/revision.txt`; log tag `JaecooTtEmbed`.
  - `waze/` (`WazeVoiceLanguage.java`, `ClipVoice.java`, `WazeVoiceDownload.java`, `VoicePackHttp.java`): xác định ngôn ngữ giọng Waze lúc mới mở (đọc `waze_config.db`) để WazeMod không phát clip tiếng Việt cho giọng khác; log tag `ApkPatches`.
- `tools/`:
  - `patch_apk.py` (+ `test_patch_apk.py`): gói lệnh Morphe CLI cho APK đơn (Waze, Google Maps, Vietmap), bắt lỗi patch bị skip/SEVERE, hỗ trợ `--expect-cert` khóa SHA-256 chứng chỉ và ghi file nguyên tử.
  - `patch_bundle.py` (+ `test_patch_bundle.py`, `testdata/`): vá APK chính của XAPK bằng Morphe CLI mà vẫn giữ nguyên các split, hạ `minSdkVersion` các split khớp base, kiểm toàn vẹn resource ID và chứng chỉ (`--expect-cert`).
  - `app_updates.py` (+ `test_app_updates.py`): kiểm bản mới của app dựng sẵn (ReVanced YouTube & Music, Morphe YouTube Music từ vanced.to, Litube từ GitHub) và cập nhật `apps.json` của JaecooServer, giữ link tải gốc; chạy bởi `.github/workflows/sync-store-apps.yml`. Morphe YouTube (chỉ bản vá Morphe stable) thì `.github/workflows/auto-patch-youtube.yml` vá thêm thẻ JLauncher rồi đăng (`upstream.py check --app youtube`, `verify-youtube`).
  - `tiktok_names.py` (+ `test_tiktok_names.py`): mở TikTok Lite một lần trên emulator để lấy mã nó tự giải nén (`unpack`), rồi dò tên lớp bị làm rối theo cấu trúc và kiểm các trường extension đọc (`find`); bản mới đổi nhiều hơn tên thì báo lỗi. `.github/workflows/auto-patch-tiktok.yml` chạy nó mỗi ngày với bản mới trên trang tải của TikTok, vá, mở thử rồi đăng lên cửa hàng beta (entry mẫu `tools/store/tiktok-lite.json`).
  - `dex.py` (+ `test_dex.py`): đọc DEX / disassemble thuần Python không cần JDK hay apktool để dò string, caller và method khi app đổi phiên bản.
- `docs/`: [design.md](docs/design.md), [how-to-patch.md](docs/how-to-patch.md), [waze.md](docs/waze.md), [vietmap.md](docs/vietmap.md), [googlemaps.md](docs/googlemaps.md), [chatgpt.md](docs/chatgpt.md).

## Luật cứng (không được vi phạm)

1. **Giấy phép GPL-3.0 + điều khoản mục 7 của Morphe:**
   - **Không bao giờ đưa code của `ApkPatches` vào `JaecooApp` hoặc `JaecooAssistant`.**
   - Không dùng chữ `morphe` hay `revanced` trong tên gói Kotlin/Java, tên repo hay tên sản phẩm.
2. **Không commit bí mật hoặc APK:**
   - Tuyệt đối không commit keystore (`*.jks`, `*.keystore`, `*.p12`), `password.txt`, `morphe-signing.key`, token GitHub, file `.apk`/`.xapk`/`.apks`/`.apkm`/`.mpp`, hay thư mục `work/`/`morphe-data/`.
   - Truyền mật khẩu cho `tools/patch_bundle.py` qua biến môi trường `APKPATCHES_KS_PASS`, không hardcode vào script hay tài liệu.
3. **Giữ đồng bộ hợp đồng `navinfo`:**
   - Bản gốc của `NavInfoClient.java` nằm ở `../JaecooApp/tools/navinfo/NavInfoClient.java`. Bản sao tại `extensions/vietmap/src/main/java/com/example/jaecooapp/navinfo/client/NavInfoClient.java` phải giữ **giống hệt**. Khi sửa hợp đồng, đối chiếu `../JaecooApp/docs/navinfo-contract.md`.
4. **Không làm crash app đích & không đổi giao diện màn giữa:**
   - Mọi lỗi runtime trong extension (`ClusterChrome`, `DensityOverride`, `VietmapTap`, `NavInfoClient`, `SafeVibrator`, `MicroG`, `WazeVoiceLanguage`, `WazeVoiceDownload`) phải được bắt an toàn để không làm app crash.
   - `ClusterChrome` chỉ ẩn view trên display phụ (`displayId != Display.DEFAULT_DISPLAY`) và khôi phục đúng trạng thái app đặt lần cuối khi quay về màn chính.
   - **Vá `hdpi` cho head unit (160 dpi):** `aapt2 optimize --target-densities hdpi` **chỉ giảm dung lượng** (lược ảnh mật độ khác), **không** làm to icon/UI lúc chạy. Để app thực sự hiển thị chuẩn `hdpi` (240 dpi, to gấp 1.5×) trên head unit 160 dpi, bắt buộc phải gắn thêm hook runtime `app.jaecoo.extension.cluster.DensityOverride.wrap(Context)` (trong `extensions/cluster.mpe`) vào `attachBaseContext(Context)` trước `super.attachBaseContext(...)` của Activity chính.
5. **Tương thích Android API 26 cho patch:**
   - Module `patches` chạy `checkAndroidApi` (AnimalSniffer + D8 desugar ở API 26). Không dùng API JDK không có trên Android 8+.
6. **YouTube Embed (`MorpheStreams` / `StreamDataSource`) — tránh lỗi `31403` (HTTP 403):**
   - Không bao giờ chỉ probe `bytes=0-0`/`0-1023` trên mỗi luồng video: `VISIONOS_1_03`/`1_02` vẫn trả `206` cho probe nhỏ nhưng trả `HTTP 403` khi `StreamDataSource` đọc chunk `4 MB` đầu tiên của luồng **audio**, làm widget đen ~1 giây rồi tắt (`31403`).
   - Phải giữ probe đúng `StreamDataSource.CHUNK_BYTES` (`4 MB`) cho **cả video lẫn audio** và giữ fallback runtime trong `Playback.onPlayerError`; sửa `extensions/youtube` xong phải kiểm chứng phát video thật trên emulator.

## Kiểm tra bắt buộc trước khi báo xong

- Sửa Kotlin/Java (patches hoặc extensions):
  ```powershell
  ./gradlew check
  ```
  (Chạy unit test của `:patches` và `:extensions:*` cùng `checkAndroidApi`.)
- Build file `.mpp` phát hành:
  ```powershell
  ./gradlew buildAndroid
  ```
  (Cần JDK 21+, `ANDROID_HOME`, và `GITHUB_ACTOR`/`GITHUB_TOKEN` có quyền `read:packages` cho `maven.pkg.github.com/MorpheApp/registry`.)
- Sửa Python trong `tools/`:
  ```powershell
  python -I -m unittest discover -s tools -p "test_*.py"
  ```

## Hệ sinh thái & Repo liên quan

@../SYSTEM_MAP.md

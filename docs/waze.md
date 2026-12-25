# Waze (WazeMod 5.24.5.0)

Bảy bản vá trong `patches/.../waze/`:
- **Waze automotive fix:** `CommonUtils.isAutomotiveOS(Context)` trả `false` (head unit khai báo
  `android.hardware.type.automotive` nên Waze không dựng bản đồ, trắng màn).
- **Waze cluster chrome:** ẩn khi cửa sổ nằm trên display phụ:
  - **Theo resource ID:** `Speedometer`, `mainReportButtonContainer`, `animReportButtonContainer`,
    `alerterFrame`, `alertsContainer`, `alerter`, thanh rẽ hướng phía trên (`navBarHovBar`,
    `laneGuidanceView`, `navBarContentContainer`; chủ xe yêu cầu 2026-11-26), và toàn bộ thanh thông tin
    phía dưới (`mainContainer` — gốc của `eta_main_bar_layout` và `eta_control_panel_layout`,
    `main_bar_content_container`, `minimizedEtaBarLayout`, `compactEtaBar`, `pillViewContainer`,
    `leftMenuButtonContainer`, `rightMenuButtonContainer`, `imgEndNavButton`, `dragHandle`; chủ xe yêu
    cầu 2026-11-27).
    Thanh rẽ (`com.waze.navbar.f`, layout `navbar`) không có id riêng: `NavBar` nằm trên thẻ `<merge>` nên
    LayoutInflater bỏ qua, vì vậy ẩn ba khung con của nó.
  - **Theo View tag (`setTags`):** các lớp phủ WazeMod (`com.waze.gw.Gateway`) tạo bằng code không có
    resource ID, gồm `gw_map_overlay_layer` (chứa biển giới hạn tốc độ `float_speedo`, thanh cảnh báo
    dọc `upcoming_alert_rail`, `wazemod_custom_alert_banner`, `map_overspeed_vignette`,
    `overspeed_mute_button`, `google_maps_nav_button`, `parking_sign`) cùng các tag dự phòng
    `float_speedo`, `upcoming_alert_rail`, `wazemod_custom_alert_banner`.
    Ẩn khung cha `gw_map_overlay_layer` giúp không bị nhấp nháy do `FloatSpeedo.tick` /
    `UpcomingAlertRail.tick` tự đặt lại visibility trên view con.
  - **Compose hook (`StartStateSheet`):** thanh tìm kiếm khi chưa dẫn đường ("Bạn muốn đi đâu?",
    Nhà/Cơ quan, Gần đây, Thêm lựa chọn) nằm trong Composable `com.waze.main_screen.StartStateSheet`
    bên trong `mainContentCompose` (không có View id riêng); bản vá chèn kiểm tra
    `ClusterChrome.isOnSecondaryDisplay()` ở đầu hàm (trước `startRestartGroup`) để ẩn trên display
    phụ và tự hiện lại khi về màn chính (chủ xe yêu cầu 2026-11-28).
- **Waze languages** (`WazeLanguagesPatch.kt`, gói tại `patches/src/main/resources/app/jaecoo/patches/waze/i18n/`):
  thêm gói `assets/i18n/<mã>.json` đầy đủ cho các ngôn ngữ JaecooApp hỗ trợ mà WazeMod chưa có (`id`, `th`, `pt`,
  `kk`, `zh`, `fr`, `ar`, `ru`, `es`; chủ xe yêu cầu 2026-11-29).
  - WazeMod (`com.waze.gw.I18n`) đọc gói theo mã bất kỳ: `assets/i18n/<mã>.json` rồi `files/i18n/<mã>.json`
    (gói người dùng nạp). Giao diện mod theo ngôn ngữ của app Waze (`uiTag` ← `wazeLocaleTag`); phần đọc theo
    locale của giọng TTS đang chọn (`voiceTag`). `I18nText.tagFor`: `in`→`id`; `pt` không có quốc gia → `pt-BR`;
    `zh-CN`/`pt-PT` rơi về `zh`/`pt` qua `packTagFor`. Bản gốc chỉ có `en`, `vi`, `ja`, `pt-BR`; ngôn ngữ khác thì
    giao diện ra tiếng Anh còn phần đọc của mod im lặng (`I18n.ttsText` → "no <mã> translation").
  - Mỗi gói đủ 1000 chuỗi của gói tiếng Anh. Mod bỏ một chuỗi nếu tập `{n}` hoặc danh sách `%d`/`%.1f`… (đúng thứ
    tự, `I18nText.FORMAT_SPEC`) khác tiếng Anh, hoặc rỗng/dài quá 2000 ký tự; `WazeLanguagePacksTest` kiểm đúng các
    luật đó với bản tiếng Anh của mod lưu ở `patches/src/test/resources/wazemod/en.json`. Khi WazeMod lên bản
    có khóa mới, chép `en.json` mới vào đó để test chỉ ra khóa thiếu (khóa thiếu thì mod rơi về tiếng Anh).
  - Bản dịch máy (2026-11-29, Antigravity `gemini-4-neon-high`, 14 câu đọc do Claude dịch), chưa có người bản ngữ
    duyệt. Gói đã có sẵn trong APK thì bản vá không ghi đè.
  - Còn viết cứng tiếng Việt: câu đọc `RoadRulesRepository.voiceText` ("Sắp đến {0}", "Sắp đến lối ra {0}") và
    tên ngôn ngữ trong `ModSettingsActivity.languageName` (chỉ 4 ngôn ngữ gốc).
  - Clip ghi âm `voice_waze/`, `voice_short/` vẫn chỉ dùng khi giọng là tiếng Việt và đơn vị km/h. Giọng
    ghi âm (không phải TTS) của Waze không đọc được câu của mod ở bất kỳ ngôn ngữ nào.

- **Waze voice clip language** (`WazeVoiceClipPatch.kt`, extension `extensions/waze`, lớp `WazeVoiceLanguage`):
  WazeMod phát clip ghi âm tiếng Việt (`voice_waze/`, `voice_short/`: "tốc độ giới hạn hiện tại là …", "sắp tới tốc
  độ …") trừ khi `I18n.voiceTag()` ra một mã khác `vi`. Lúc Waze vừa mở, cấu hình chưa nạp nên `voiceTag()` là `null`
  và câu tốc độ đầu tiên luôn là tiếng Việt dù giọng đã chọn là tiếng Anh (chủ xe báo 2026-11-30).
  - Bản vá chèn vào worker hàng đợi giọng (`Gateway$38.run`, tìm bằng chuỗi `built-in clips are Vietnamese, voice is `)
    ngay sau `voiceTag()`: `WazeVoiceLanguage.clipVoiceTag(tag)`. Khi `tag` là `null`, extension đọc id giọng Waze đã lưu
    trong `waze_config.db` (`config_values`: `user` / `Voices` / `Selected voice id`), đổi ra mã ngôn ngữ bằng chính hàm
    của mod (`I18n.voiceCatalog()` từ `waze/tts/voices_was_tts.csv`, `I18nText.tagForVoiceLocale`, `tagForPromptName`).
    Không xác định được thì trả `unknown`: không phát clip tiếng Việt, nhánh TTS của mod cũng im ("unknown voice
    language"), giống cách mod xử lý câu TTS khi chưa biết giọng. Log `ApkPatches`: `voice not loaded yet, saved voice …`.
  - Bản đầu (commit `ffdac4f`) lấy ngôn ngữ giao diện Waze (`I18n.uiTag()`) khi chưa biết giọng: sai khi giao diện tiếng
    Việt mà giọng tiếng Anh (hai cài đặt riêng trong Waze), nên trên xe vẫn nghe tiếng Việt.

  - **`vi` sai từ cấu hình cũ (2026-12-24, chủ xe ở Malaysia báo vẫn nghe tiếng Việt):** khi giọng đang chọn chưa nạp,
    `voiceTag()` rơi về `CONFIG_VALUE_TTS_VOICE_ID` / `CONFIG_VALUE_PROMPTS_PROMPT_NAME` (cấu hình đời cũ của Waze), ở đó
    có thể còn giọng Việt nên trả `vi` chứ không phải `null`. Bản vá thay mọi `return` của `I18n.voiceTag()` bằng
    `WazeVoiceLanguage.voiceTag(tag)`: tag khác `vi` giữ nguyên; `vi` thì so với giọng Waze đã nạp
    (`I18n.selectedVoiceAsset`), rồi giọng đã lưu trong `waze_config.db`; không nhận ra giọng thì chỉ giữ `vi` khi Waze
    đang dùng tiếng Việt, ngược lại trả `null`. Sửa ở `voiceTag()` nên áp dụng cho cả clip lẫn câu TTS của mod. Log
    `ApkPatches`: `mod says vi, loaded voice …, saved voice …, Waze language … -> …`. Nguyên nhân suy từ bytecode, chưa
    có log từ xe.

- **Waze voice download** (`WazeVoiceDownloadPatch.kt`, extension `extensions/waze`, lớp `WazeVoiceDownload`): chọn giọng
  khác rồi bấm back thì về giọng cũ (chủ xe báo 2026-12-24). Waze tô chọn giọng ngay nhưng chỉ lưu
  `CONFIG_VALUE_VOICES_SELECTED_VOICE_ID` sau khi tải xong gói giọng bằng `DownloadManager`; ROM J5 (T13J 00.04.16) không
  có `com.android.providers.downloads` (bản dump ROM J7 T26 cũng không thấy), nên tải lỗi và Waze chỉ ghi log.
  - Bản vá chèn vào đầu hàm suspend `download(Uri, Uri)` gọi `DownloadManager.enqueue` (`com.waze.utils.ai.a`, tìm theo
    hình dạng). Máy không có provider `downloads` thì extension tự tải qua HTTPS (hàm chạy trên IO dispatcher) và trả
    khác `null` = thành công; có provider hoặc tải lỗi thì trả `null`, Waze chạy như cũ. Tải xe 3D cũng dùng hàm này.
  - Log `ApkPatches`: `no DownloadManager on this device, downloaded voice.zip (… bytes)`.

- **Waze version name** (`WazeVersionPatch.kt`): nối phiên bản WazeMod (`assets/wz_mod_version.txt`, `V18` → `18.0`) và
  `waze/revision.txt` vào `versionName` (`5.27.90.900` → `5.27.90.900.18.0.3`) để jstore báo cập nhật; WazeMod V17.2–V18
  đều là `5.27.90.900`. `versionCode` giữ nguyên. Waze gửi server phiên bản ghi cứng trong code, không đọc
  `versionName`; chỗ đọc là màn "Giới thiệu", log chẩn đoán, giao thức HUD của mod và Firebase.

- **Waze car app host** (`shared/carapp/CarAppHostPatch.kt`, extension `extensions/cluster`, `ProjectionGate.allowedHost`):
  cho JaecooApp làm host Android Auto của `com.waze.car_lib.WazeCarAppService` (exported, không khai `permission`) để
  vẽ bản đồ Waze vào card JLauncher. Xem mục *Chiếu vào card JLauncher* bên dưới.

## Chiếu vào khung bản đồ JLauncher (Android Auto, 2026-12-07)

Waze và VIETMAP LIVE không có service chiếu Gearhead như Google Maps; phần Android Auto của chúng là
Car App Library (`androidx.car.app.CarAppService`): host (Android Auto) vẽ template (thẻ rẽ, nút…), app chỉ vẽ bản đồ vào
`Surface` host đưa (`SurfaceContainer`, quyền `androidx.car.app.ACCESS_SURFACE`).

- Lúc bắt tay (`CarAppBinder.verifyHandshakeInfo`) Waze hỏi `HostValidator.isValidHost(HostInfo)` hai lần: trong
  `isValidCallingUid` (cho từng gói của uid gọi) và với gói host tự khai. Bản vá chèn sau cả hai: khi validator trả
  `false`, `ProjectionGate.allowedHost(hostInfo)` cho qua nếu gói là `com.example.jaecooapp` và đúng là gói của uid đó
  (đọc field `String`/`int` của `HostInfo` theo kiểu). Host khác vẫn do Waze tự xét.
- Kiểm tĩnh trên WazeMod 5.24.5.0 (bản 2026-10-12 ở `D:\Jaecoo`): bản vá `Applied`, log
  `Hooked ProjectionGate.allowedHost in …CarAppBinder;->isValidCallingUid` và `…->verifyHandshakeInfo`.
- Phía JaecooApp: `mapsprojection/CarAppProjection` làm host Car App Library khi app bản đồ đang chọn là Waze; thẻ Điều
  hướng mở bản đồ trong khung dưới đồng hồ. Trình tự và giới hạn: mục 8 của `../JaecooApp/docs/gmaps-embed-research.md`.
  Thử trên emulator: bắt tay và vẽ được, chưa thấy bản đồ vì Waze trên emulator chưa qua màn chào/đăng nhập lần đầu.

## Chữ ký

Bản trên kho (`Waze_Mod_..-patched-morphe.apk`) ký `CN=Morphe`, SHA-256 `ad0c2d82…1ecc`. Vá bằng keystore
`D:/Jaecoo/morphe-data/morphe.keystore` cho ra đúng chứng chỉ này (đã kiểm 2026-11-25), nên cập nhật đè
được, không phải gỡ. Không có `D:/Jaecoo/waze-patch/` như tài liệu cũ ghi.

## Tự động vá bản mới

Workflow `.github/workflows/auto-patch-waze.yml` kết hợp `tools/upstream.py` tự kiểm tra `https://wazemod.io.vn/#download` hàng ngày (nhánh `Stable` · `Cài đè` · `Android 10+` · `AA`), tải APK gốc kiểm SHA-256, vá bằng `tools/patch_apk.py --force`, kiểm tĩnh bytecode bằng `tools/upstream.py verify-waze`, và đăng bản **Pre-release** `waze-<version>-<buildId>` trên GitHub Releases (xem cách cài secret tại [how-to-patch.md](how-to-patch.md)).

## Trạng thái

- Kiểm tĩnh trên APK vá (2026-11-25): hai bản vá áp dụng được; `isAutomotiveOS` = `const/4 v0,0; return v0`;
  `onCreate` gọi `ClusterChrome.install` rồi `setIds`; package `com.waze` 5.24.5.0.
- `Waze languages` (2026-11-29, bản đầu chỉ có 14 câu đọc): vá WazeMod `Waze_Mod_10_release_20261126` (`com.waze` 1030751) bằng Morphe CLI
  2.3.0 thành công; APK ra có thêm 9 file `assets/i18n/{ar,es,fr,id,kk,pt,ru,th,zh}.json`, các gói gốc không đổi.
  Emulator `C5Automative`: cài được, log `cluster chrome installed`, rồi `SIGILL` trong `libndk_translation`
  ~4 giây sau khi mở (giới hạn đã biết của emulator), trước khi `WazeGW-I18n` chạy. **Chưa nghe thử giọng đọc**:
  cần thử trên xe với một giọng TTS không phải tiếng Việt (ví dụ tiếng Anh, Pháp), xem log `WazeGW-I18n` /
  `WazeGW-RoadTts` khi qua biển giới hạn tốc độ.
- `Waze voice clip language` (2026-11-30), tái hiện trên emulator `Pixel_8` (API 36, chạy được WazeMod arm64) bằng bản
  test cục bộ (thêm `android:debuggable` và ép `onSpeedo` báo giới hạn 50 km/h, không commit), giao diện Waze tiếng Việt
  (`cmd locale set-app-locales com.waze --locales vi-VN`), sửa `waze_config.db` qua `run-as`:
  - chưa lưu giọng: bản `ffdac4f` phát clip `current_50` tiếng Việt (tái hiện lỗi); bản mới: `voice is unknown`, im.
  - lưu giọng tiếng Anh (`local_nuance_8_mp3_Tom_Male`): đọc TTS "Current speed limit, 50 kilometers per hour";
    `clipVoiceTag(null)` đọc DB ra `en`.
  - lưu giọng `Vietnamese`: `voiceTag()` vẫn `null`, `clipVoiceTag` ra `vi`, vẫn phát clip tiếng Việt như cũ.
  Emulator chưa đăng nhập được Waze ("Something went wrong" khi tạo tài khoản khách) nên không thử giọng TTS tải từ server.
  **Cần thử trên xe**: mở Waze với giọng tiếng Anh, xem log `ApkPatches` và `WazeGW-I18n`.
- `Waze voice download` và phần `vi` của `Waze voice clip language` (2026-12-24), WazeMod V17.3 trên emulator
  `Api36_Assistant`, bản debuggable cục bộ, gọi thẳng use case chọn giọng của Waze qua JDWP (chưa đăng nhập nên không
  bấm được màn chọn giọng; giọng và gói zip là dữ liệu thử). So với bản không có hai bản vá:
  - Tắt `com.android.providers.downloads`, chọn giọng khác: bản đối chứng giữ giọng cũ; bản vá tải gói, đổi và lưu
    giọng mới, mở lại app vẫn còn. Bật lại provider: đổi giọng vẫn được.
  - `CONFIG_VALUE_PROMPTS_PROMPT_NAME=Vietnamese`, giọng chưa nạp: bản đối chứng trả `vi` và câu TTS tiếng Việt; bản vá
    trả `null`/`en` theo giọng đã lưu, và vẫn `vi` khi giọng đã lưu là giọng Việt.
  - Chưa thử với V18, gói giọng thật của Waze, âm thanh khi dẫn đường, và trên xe.
- **Chưa cài, chưa thử trên xe.** Cần thử: Waze lên bản đồ (hết trắng), chiếu lên đồng hồ thì các phần trong danh sách biến mất, về màn giữa thì hiện lại.

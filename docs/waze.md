# Waze (WazeMod 5.24.5.0)

Bốn bản vá trong `patches/.../waze/`:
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

- **Waze voice clip language** (`WazeVoiceClipPatch.kt`): WazeMod phát clip ghi âm tiếng Việt (`voice_waze/`,
  `voice_short/`: "tốc độ hiện tại là …", "sắp tới tốc độ …") trừ khi `I18n.voiceTag()` ra một mã khác `vi`. Lúc Waze
  vừa mở, cấu hình giọng (`CONFIG_VALUE_VOICES_SELECTED_VOICE_ID`) chưa nạp nên `voiceTag()` là `null`, và câu tốc độ
  đầu tiên luôn là tiếng Việt dù đã chọn giọng tiếng Anh (chủ xe báo 2026-11-30). Bản vá chèn vào worker hàng đợi giọng
  (`Gateway$38.run`, tìm bằng chuỗi `built-in clips are Vietnamese, voice is `) ngay sau `voiceTag()`: nếu `null` thì
  lấy `I18n.uiTag()` (ngôn ngữ app Waze, mod nhớ qua các lần mở). Giao diện Waze không phải tiếng Việt → bỏ clip, chuyển
  sang câu TTS của gói ngôn ngữ (`core.current_speed_limit_0_kilometers_per`…). Giao diện tiếng Việt thì giữ clip như cũ.
  Nhãn nhảy phải dùng `ExternalLabel` trỏ vào lệnh có sẵn: nhãn đặt cuối đoạn smali chèn giữa hàm bị Morphe 2.5.0 tính
  theo vị trí trong đoạn (nhảy lùi về `0006`), chỉ đúng khi chèn ở chỉ số 0.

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
- `Waze voice clip language` (2026-11-30): vá `Waze_Mod_10_release_20261126` thành công; đã xem bytecode
  (`if-nez v3` sau `voiceTag()` nhảy tới đúng `if-eqz v3` có sẵn); cài trên `C5Automative` không lỗi verifier, rồi
  `SIGILL` như cũ trước khi có tốc độ. **Chưa nghe thử**: trên xe với Waze tiếng Anh, mở app, câu tốc độ đầu tiên phải là
  tiếng Anh (hoặc im nếu giọng là giọng ghi âm), log `WazeGW-I18n` `voice language -> …`.
- **Chưa cài, chưa thử trên xe.** Cần thử: Waze lên bản đồ (hết trắng), chiếu lên đồng hồ thì các phần trong danh sách biến mất, về màn giữa thì hiện lại.

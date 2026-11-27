# Waze (WazeMod 5.24.5.0)

Hai bản vá trong `patches/.../waze/WazePatches.kt`:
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

## Chữ ký

Bản trên kho (`Waze_Mod_..-patched-morphe.apk`) ký `CN=Morphe`, SHA-256 `ad0c2d82…1ecc`. Vá bằng keystore
`D:/Jaecoo/morphe-data/morphe.keystore` cho ra đúng chứng chỉ này (đã kiểm 2026-11-25), nên cập nhật đè
được, không phải gỡ. Không có `D:/Jaecoo/waze-patch/` như tài liệu cũ ghi.

## Tự động vá bản mới

Workflow `.github/workflows/auto-patch-waze.yml` kết hợp `tools/upstream.py` tự kiểm tra `https://wazemod.io.vn/#download` hàng ngày (nhánh `Stable` · `Cài đè` · `Android 10+` · `AA`), tải APK gốc kiểm SHA-256, vá bằng `tools/patch_apk.py --force`, kiểm tĩnh bytecode bằng `tools/upstream.py verify-waze`, và đăng bản **Pre-release** `waze-<version>-<buildId>` trên GitHub Releases (xem cách cài secret tại [how-to-patch.md](how-to-patch.md)).

## Trạng thái

- Kiểm tĩnh trên APK vá (2026-11-25): hai bản vá áp dụng được; `isAutomotiveOS` = `const/4 v0,0; return v0`;
  `onCreate` gọi `ClusterChrome.install` rồi `setIds`; package `com.waze` 5.24.5.0.
- **Chưa cài, chưa thử trên xe.** Cần thử: Waze lên bản đồ (hết trắng), chiếu lên đồng hồ thì các phần trong danh sách biến mất, về màn giữa thì hiện lại.

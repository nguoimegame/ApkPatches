# Waze (WazeMod 5.24.5.0)

Hai bản vá trong `patches/.../waze/WazePatches.kt`:
- **Waze automotive fix:** `CommonUtils.isAutomotiveOS(Context)` trả `false` (head unit khai báo
  `android.hardware.type.automotive` nên Waze không dựng bản đồ, trắng màn).
- **Waze cluster chrome:** ẩn khi cửa sổ nằm trên display phụ: `Speedometer`, `mainReportButtonContainer`,
  `animReportButtonContainer`, `alerterFrame`, `alertsContainer`, `leftMenuButtonContainer`,
  `rightMenuButtonContainer`, `imgEndNavButton`, `dragHandle`, và thanh rẽ hướng phía trên
  (`navBarHovBar`, `laneGuidanceView`, `navBarContentContainer`; chủ xe yêu cầu 2026-11-26). Không ẩn thanh ETA.
  Thanh rẽ (`com.waze.navbar.f`, layout `navbar`) không có id riêng: `NavBar` nằm trên thẻ `<merge>` nên
  LayoutInflater bỏ qua, vì vậy ẩn ba khung con của nó. Thanh này do màn chính Compose tạo bằng code.
  Thanh tìm kiếm chưa có id: dò trên xe (xem how-to-patch.md).

## Chữ ký

Bản trên kho (`Waze_Mod_..-patched-morphe.apk`) ký `CN=Morphe`, SHA-256 `ad0c2d82…1ecc`. Vá bằng keystore
`D:/Jaecoo/morphe-data/morphe.keystore` cho ra đúng chứng chỉ này (đã kiểm 2026-11-25), nên cập nhật đè
được, không phải gỡ. Không có `D:/Jaecoo/waze-patch/` như tài liệu cũ ghi.

## Trạng thái

- Kiểm tĩnh trên APK vá (2026-11-25): hai bản vá áp dụng được; `isAutomotiveOS` = `const/4 v0,0; return v0`;
  `onCreate` gọi `ClusterChrome.install` rồi `setIds`; package `com.waze` 5.24.5.0.
- **Chưa cài, chưa thử trên xe.** Cần thử: Waze lên bản đồ (hết trắng), chiếu lên đồng hồ thì các phần trong danh sách biến mất, về màn giữa thì hiện lại.

# Google Maps (26.38.01.980791571, `app.morphe.android.apps.maps`)

Bản trên kho japp.cloud do chủ xe tự vá từ APK gốc APKPure (`Google+Maps_26.38.01.980791571_APKPure.apk`)
bằng `D:/Jaecoo/patches-1.2.0.mpp` (một bản vá, "Google Maps for MicroG-RE-BYD": nối Maps với microG-RE-BYD,
đổi tên gói thành `app.morphe.android.apps.maps`) và khóa `D:/Jaecoo/gmaps-morphe.keystore` (BKS, `CN=Morphe`,
SHA-256 `69c93cdd…ccb28`). Repo này thêm bản vá **Google Maps cluster chrome** chạy cùng bản vá đó.

## Vá

```
java -jar morphe-desktop-2.3.0-all.jar patch \
  --patches=D:/Jaecoo/patches-1.2.0.mpp --patches=patches/build/libs/patches-1.0.0.mpp \
  --keystore=D:/Jaecoo/gmaps-morphe.keystore --out=D:/Jaecoo/apkpatches-out/maps.apk \
  "D:/Jaecoo/Google+Maps_26.38.01.980791571_APKPure.apk"
```

Ra APK cùng chữ ký và cùng tên gói với bản trên kho, cài đè được. Lớp `GoogleMapsApplication` không có
`onCreate` riêng (lớp cha bị làm rối), nên bản vá chèn vào cuối constructor của nó.

## Danh sách ẩn (`GoogleMapsPatches.kt`)

`search_omnibox_container` (thanh tìm kiếm), `layers_fab_button` (nút lớp bản đồ), `footer_container` (thanh tab
dưới). Lấy bằng `uiautomator dump --display 2` trên Google Maps **25.11.01** của emulator Pixel_8 (id tài nguyên của
Maps không bị làm rối). Id không có ở 26.38.01 thì extension bỏ qua và ghi `id not in this app`.

**Chưa có id của màn dẫn đường** (emulator không có internet nên không vào được). Cần dò tiếp trên xe hoặc emulator
có mạng: chiếu Maps lên display phụ, bắt đầu dẫn đường, `uiautomator dump --display <id>` hoặc
`adb logcat -s ApkPatches` (dòng `dump`), rồi thêm id (đồng hồ tốc độ, nút báo cáo, nút micro, nút kết thúc…).

## Trạng thái (2026-11-26)

- Kiểm tĩnh: hai bản vá áp dụng được, chữ ký và tên gói khớp bản trên kho, constructor có lời gọi đúng.
- Emulator Pixel_8: bản vá chạy (log `cluster chrome installed`), và chế độ dò in cây view khi Maps lên display phụ.
  Bản vá bị dừng ở hộp thoại microG "chưa được cho phép" nên chưa thấy màn bản đồ để kiểm việc ẩn thật.
- **Việc ẩn chưa được kiểm trên app thật, chưa thử trên xe.**
- Lần đầu cài bản này không cần gỡ nếu dùng đúng `gmaps-morphe.keystore`.

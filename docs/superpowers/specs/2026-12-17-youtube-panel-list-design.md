# Danh sách video trên panel YouTube và UX thẻ

Ngày: 2026-12-17. Trạng thái: đã duyệt 2026-12-17.

## Mục đích

Chọn video ngay trên panel YouTube (khung lớn ở chỗ bản đồ), không phải chọn trong thẻ nhỏ. Hiện panel chỉ ghi "Chọn một video trong thẻ YouTube". Đồng thời thẻ YouTube dễ dùng hơn trên xe.

## Người dùng thấy gì

### Panel YouTube

- **Chưa phát video:** lưới ảnh lớn phủ kín panel.
  - Đầu lưới: tab Trang chủ, Kênh đăng ký, nút làm mới, chia đôi, thu nhỏ, đóng.
  - Mỗi ô: ảnh 16:9 kèm thời lượng ở góc ảnh, tên video 2 dòng, kênh và thời gian đăng.
  - Vuốt gần cuối thì tải thêm. Số cột theo bề rộng panel, ít nhất 2.
- **Bấm một video:** lưới đóng, video phát toàn panel. Danh sách của tab đó thành hàng đợi, như trên thẻ.
- **Đang phát:** hàng điều khiển có thêm nút "Danh sách". Bấm vào thì lưới phủ kín panel, tiếng vẫn chạy.
  - Video đang phát được đánh dấu trong lưới.
  - Đầu lưới có thêm nút "Về video".
  - Bấm video khác thì phát video đó và lưới đóng.
  - Lưới không tự đóng theo thời gian.

### Thẻ YouTube

- Nút quay lại danh sách **không làm dừng video nữa**. Tiếng vẫn chạy, đáy thẻ có thanh "đang phát" gồm tên video, nút dừng/phát và nút đóng (dừng hẳn). Chạm thanh đó thì trở lại video.
- Video đang phát được đánh dấu trong danh sách.
- Thời lượng nằm trên ảnh, không còn nằm trong dòng kênh.
- Nút trên video tự ẩn sau 4 giây, chạm vào video thì hiện lại. Chạm lúc nút đang hiện thì dừng hoặc phát (nút dừng/phát không đổi chỗ so với hiện nay).
- Đáy video có vạch tiến độ mảnh, chỉ để xem.

## Ngoài phạm vi

- Tìm kiếm, playlist, Shorts, video trực tiếp, chọn chất lượng.
- Đổi JaecooApp, AIDL hoặc `apiVersion`.
- Ô chia đôi khi chưa có video: vẫn dùng giao diện thẻ như hiện nay.
- Phát hành bản vá và đổi cửa hàng: quyết riêng sau khi thử.

## Ràng buộc

- Chỉ sửa `extensions/youtube` và `patches/.../youtube/revision.txt` (7 → 8).
- Không làm crash YouTube: mọi lỗi phải được bắt.
- Một trình phát, một hàng đợi. Chuyển giữa thẻ, panel và lưới không tải lại video.
- Không đổi quy tắc tạm dừng khi JLauncher bị che hoặc thẻ ra khỏi màn hình.
- Không đụng đường lấy stream (luật 6 trong `CLAUDE.md`).

## Các cách đã cân nhắc (danh sách khi video đang phát)

| Cách | Được | Mất | Kết quả |
|---|---|---|---|
| A. Cột danh sách bên phải | Vẫn xem được hình | Ô nhỏ, khó bấm trên xe | Không chọn |
| B. Lưới phủ kín | Ảnh to, dễ bấm, dùng lại lưới lúc chưa phát | Tạm không thấy hình | **Người dùng chọn** |
| C. Luôn chia video trên, danh sách dưới | Không cần nút | Video luôn bị nhỏ | Không chọn |

## Phần để người làm quyết

- Tách phần tab, tải, phân trang, đăng nhập và lỗi của `CardUi` thành một thành phần dùng chung cho thẻ và panel.
- `Feed` chạy trên một luồng nạp chung, vì thẻ và panel có thể tải cùng lúc.
- Tăng bộ nhớ đệm ảnh nếu lưới bị tải lại ảnh khi vuốt.

## Kiểm chứng

- `./gradlew check`.
- Unit test cho logic trạng thái mới (lưới mở/đóng, thẻ đang xem danh sách khi có video).
- Trên emulator (API 36, seed cache danh sách): xem lưới trên panel, bấm phát có hình và tiếng, mở lưới khi đang phát, thu nhỏ, quay lại danh sách trên thẻ mà tiếng vẫn chạy.

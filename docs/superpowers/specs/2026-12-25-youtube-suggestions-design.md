# Gợi ý video tiếp theo trên thẻ và panel YouTube

Ngày: 2026-12-25. Trạng thái: đã duyệt 2026-12-25 (cách B, "làm như app YouTube").

## Mục đích

Đang xem một video trong JLauncher thì thấy danh sách video YouTube gợi ý xem tiếp, chọn được ngay mà không phải quay về Trang chủ tìm.

## Người dùng thấy gì

- Danh sách video có thêm tab **Gợi ý**, đứng đầu, chỉ có khi đang có video. Có trên thẻ nhỏ, panel lớn và màn chia đôi.
- Bấm nút "Danh sách" lúc đang xem thì mở thẳng tab này; tiếng vẫn chạy. Trang chủ và Kênh đăng ký cách một chạm.
- Bấm một gợi ý thì phát ngay.
- Video đổi thì gợi ý đổi theo. Không còn video thì tab ẩn và danh sách về Trang chủ.
- Bỏ Shorts, video trực tiếp và video đang phát.
- Không tải được thì hiện "chạm để thử lại"; video đang phát không bị ảnh hưởng.
- **Tiếp theo** (nút, phím vô lăng, hoặc hết video): phát gợi ý đầu tiên chưa phát trong phiên này.
- **Video trước**: về video vừa phát trước đó. Bấm tiếp theo sau khi lùi thì đi lại đúng đường cũ.

## Phần tôi tự quyết

- Bỏ qua video đã phát trong phiên, để hai video không gợi ý lẫn nhau mãi.
- Chưa có gợi ý của video mới: dùng phần còn lại của gợi ý trước đó; không có nữa thì đi tiếp trong danh sách lúc bấm video (hành vi r14). Mất mạng hay YouTube đổi API thì nút tiếp theo vẫn chạy.
- Chỉ lấy trang đầu (11-12 video).

## Ngoài phạm vi

Đổi JaecooApp, AIDL hay `apiVersion`; gợi ý theo lịch sử xem của tài khoản; phát hành bản vá.

## Ràng buộc

- Không làm crash YouTube. Không đụng đường lấy stream (luật 6 trong `CLAUDE.md`). Không ghi log tên hay mã video.
- Yêu cầu lấy gợi ý không gửi token tài khoản.

## Các cách đã cân nhắc

| Phần | Cách | Được / mất | Kết quả |
|---|---|---|---|
| Tiếp theo | A. Giữ danh sách cũ, hết mới sang gợi ý | Giữ thứ tự đã chọn, ít liên quan | Không chọn |
| Tiếp theo | B. Luôn là gợi ý đầu tiên | Như app YouTube | **Người dùng chọn** |
| Nguồn | InnerTube `next`, client ANDROID | 6,8 MB mỗi video chưa nén, danh sách chính nằm trong `elementRenderer` | Không chọn |
| Nguồn | InnerTube `next`, client MWEB | 0,27 MB, `videoWithContextRenderer` mà `FeedParser` đã đọc được; không cá nhân hoá | Chọn |

## Kiểm chứng

`./gradlew check`; unit test cho hàng đợi và `Feed.related`; thử tab Gợi ý, tiếp theo và video trước trên emulator với video phát thật.

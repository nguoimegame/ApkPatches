# Thẻ TikTok: tự cuộn và tìm kiếm — thiết kế

Trạng thái: đã duyệt 2026-12-28 (duyệt trong trò chuyện). Cùng ngày bỏ phần tìm kiếm, sau khi thử thấy TikTok Lite không có mã tìm kiếm. Bổ sung cho [thiết kế thẻ TikTok của JaecooApp](../../../../JaecooApp/docs/superpowers/specs/2026-12-26-tiktok-card-design.md).

## Mục đích

Xem TikTok trên JLauncher mà không phải vuốt liên tục, và tự tìm được video muốn xem.

## Tự cuộn

- Nút bật/tắt trên thẻ và panel; mặc định tắt, TikTok nhớ lựa chọn. Khung split chỉ có nút đóng (giữ hợp đồng), vẫn theo lựa chọn đã nhớ.
- Bật: video hết thì trượt sang video kế như khi vuốt. Hết hàng video hoặc đang kéo tay thì video lặp lại, đồng thời xin thêm feed.
- Tắt: video lặp lại như cũ.
- Chỉ sửa extension; hợp đồng không đổi.

## Tìm kiếm (đã bỏ, không làm)

- Nút kính lúp trên thẻ và panel; từ thẻ thì mở panel. Ô tìm kiếm có mic ở phía JaecooApp, cùng kiểu thẻ YouTube.
- Kết quả là một hàng video vuốt được (và tự cuộn). Có nút quay về "Dành cho bạn".
- Hợp đồng lên bản 3; sửa cả ApkPatches và JaecooApp.
- Chưa biết yêu cầu tìm kiếm của TikTok Lite có gọi được từ bản vá khi chưa đăng nhập hay không: thử trên emulator trước. Không được thì dừng phần này và hỏi lại.

## Kết quả thử (2026-12-28)

- Tự cuộn: đã chạy trên emulator `TikTok_Test` (thẻ và panel).
- Tìm kiếm: **không làm được theo cách 1.** Mã đã giải nén của TikTok Lite 40.4.25 không có lớp tìm kiếm nào; `FeedSearchActivity` chỉ được khai trong manifest, thuộc split `df_edit_filter` không có trong APK. Còn lại là tự gọi địa chỉ tìm kiếm qua lớp mạng của TikTok, chưa thử.

## Các cách đã cân nhắc

1. Gọi tìm kiếm của TikTok bằng reflection, phát trong thẻ (đã chọn).
2. Mở màn tìm kiếm của TikTok: phải rời JLauncher.
3. TikTok web: J5 không có WebView.

## Không làm

Thích, bình luận, đăng nhập, lịch sử/gợi ý tìm kiếm, tự chuyển theo số giây.

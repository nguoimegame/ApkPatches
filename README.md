# ApkPatches

Bản vá APK cho các app chạy trên head unit Jaecoo (J7, J5), dùng cùng JaecooApp.
Viết theo kiểu bản vá Morphe (morphe-patcher), chạy bằng CLI morphe-desktop. Dự án này không phải
của Morphe và không được Morphe bảo trợ.

| App | Gói | Bản vá |
|---|---|---|
| Waze (WazeMod 5.24.5.0) | `com.waze` | sửa trắng màn trên head unit; ẩn giao diện thừa khi chiếu lên đồng hồ |
| VIETMAP LIVE 3.4.4 | `vn.vietmap.live` | gửi tốc độ giới hạn, cảnh báo, hướng rẽ sang JaecooApp (hợp đồng navinfo) |
| Google Maps 26.38.01 | `app.morphe.android.apps.maps` | ẩn giao diện thừa khi chiếu lên đồng hồ (chạy cùng bộ vá GmsCore cộng đồng) |
| ChatGPT 1.2026.307 | `com.openai.chatgpt` | không crash vì xe không có motor rung; cài được trên Android 11 (xapk giữ split, qua `tools/patch_bundle.py`) |

Thiết kế: [docs/design.md](docs/design.md). Cách build, vá, tìm chỗ vá khi app đổi phiên bản:
[docs/how-to-patch.md](docs/how-to-patch.md). Ghi chú từng app: [docs/waze.md](docs/waze.md),
[docs/vietmap.md](docs/vietmap.md), [docs/googlemaps.md](docs/googlemaps.md), [docs/chatgpt.md](docs/chatgpt.md).

## Build nhanh

Cần JDK 21+ và một token GitHub có quyền `read:packages` (morphe-patcher nằm trên GitHub Packages):

```
$env:GITHUB_ACTOR = 'nguoimegame'; $env:GITHUB_TOKEN = (gh auth token)
./gradlew buildAndroid        # ra patches/build/libs/patches-<ver>.mpp
```

Không commit keystore, mật khẩu, token hay file APK.

## Giấy phép

GPL-3.0 kèm điều khoản mục 7 của Morphe, xem [LICENSE](LICENSE) và [NOTICE](NOTICE). Không đưa code
nào của repo này vào JaecooApp.

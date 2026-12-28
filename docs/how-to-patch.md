# Cách build và vá

Môi trường (PowerShell hoặc bash), cần JDK 21+ (jbr của Android Studio dùng được), Android SDK,
và token `gh` có quyền `read:packages` (`gh auth refresh -h github.com -s read:packages`):

```
export JAVA_HOME="C:/Program Files/Android/Android Studio/jbr"
export ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"
export GITHUB_ACTOR=nguoimegame GITHUB_TOKEN=$(gh auth token)
./gradlew check                         # chạy toàn bộ unit test, Android Lint và checkAndroidApi (API 26)
./gradlew buildAndroid                  # ra patches/build/libs/patches-<ver>.mpp
```

Vá bằng `tools/patch_apk.py` (gói CLI `D:/Jaecoo/tools/morphe-desktop/morphe-desktop-2.3.0-all.jar`, tự kiểm tra không có bản vá bị bỏ qua và tùy chọn khóa chứng chỉ `--expect-cert` để tránh nhầm khóa ký):

```
python -I tools/patch_apk.py <app.apk> --patches patches/build/libs/patches-1.0.0.mpp \
    --keystore <keystore> --expect-cert <sha256-prefix> --out <out.apk>
```

Hoặc gọi thẳng CLI:

```
java -jar morphe-desktop-2.3.0-all.jar patch --patches=patches/build/libs/patches-1.0.0.mpp \
    --keystore=<keystore> --out=<out.apk> <app.apk>
```

CLI tự đọc keystore BKS của Morphe (alias và mật khẩu mặc định `Morphe`); JDK `keytool` không đọc được.
Cùng một keystore thì bản mới cập nhật đè được lên bản cũ trên xe.

### Xapk giữ split

Đưa thẳng xapk/apks/apkm cho CLI thì nó ghép thành một APK. Muốn ra xapk chuẩn (APK chính + split,
như bản đang cài trên xe) thì dùng `tools/patch_bundle.py`: chỉ vá APK chính (có hỗ trợ chuyển tiếp `--enable` / `--exclusive`), các split giữ nguyên,
hạ minSdk cho bằng APK chính nếu khác, ký lại cùng khóa. Mật khẩu keystore qua biến môi trường
`APKPATCHES_KS_PASS`. Ví dụ và giới hạn: [chatgpt.md](chatgpt.md). Test của các script Python:
`python -I -m unittest discover -s tools -p "test_*.py"`.

## Tự động kiểm tra và vá hàng ngày (GitHub Actions)

Workflow `.github/workflows/auto-patch-waze.yml` chạy định kỳ mỗi ngày (`07:15` giờ Việt Nam, hoặc bấm tay qua `workflow_dispatch`) bằng `tools/upstream.py`:
1. Kiểm tra bản `overwrite` (`com.waze`, Android 10+, AA, kênh `stable`) mới nhất trên `https://wazemod.io.vn/#download` và đối chiếu với các tag `waze-*` đã có trên GitHub Releases.
2. Khi có bản mới (hoặc bật `force_rebuild`): build `.mpp`, tải APK gốc kèm kiểm tra SHA-256, chạy `tools/patch_apk.py --force` với khóa ký cố định, dùng `tools/upstream.py verify-waze` kiểm tra bytecode (`isAutomotiveOS`, `ClusterChrome`, `StartStateSheet`) cùng chứng chỉ và resource ID, đăng lên **GitHub Releases (Pre-release)** + **Actions Artifact**, đồng thời upload APK lên Cloudflare R2 bucket `jaecoo-app` (`https://file.japp.cloud/<file>`) và cập nhật `server/src/data/apps.json` trên nhánh `beta` của `JaecooServer` (kích hoạt `repository_dispatch: publish-apk`). Nếu bước vá lỗi (ví dụ app gốc đổi cấu trúc làm trượt fingerprint), workflow tự tạo GitHub Issue cảnh báo. **Số bản vá** `patches/src/main/resources/app/jaecoo/patches/waze/revision.txt` nằm trong tag và tên file (`waze-v18-…-r2`, `Waze_Mod_V18-r2-jaecoo-patched.apk`) và trong `versionName`: sửa bản vá Waze thì tăng lên 1, lần chạy kế tiếp tự build lại và không ghi đè file R2 mà kho `main` đang trỏ tới. Bản vá `Waze version name` đổi `versionName` thành `<Waze>.<WazeMod>.<số bản vá>` (`5.27.90.900` → `5.27.90.900.18.0.3`), `apps.json` lấy `version` từ đó nên jstore báo cập nhật cả khi WazeMod ra bản mới trên cùng bản Waze gốc.

Cấu hình trong `Settings > Secrets and variables > Actions` của repo:
- **Secret `WAZE_KEYSTORE_BASE64` (bắt buộc):** nội dung Base64 của `D:/Jaecoo/morphe-data/morphe.keystore` (SHA-256 `ad0c2d82…1ecc`, dùng chung cho toàn bộ các app tự động vá):
  ```powershell
  [Convert]::ToBase64String([IO.File]::ReadAllBytes("D:\Jaecoo\morphe-data\morphe.keystore")) | Set-Clipboard
  ```
- **Secret `CLOUDFLARE_ACCOUNT_ID` & `CLOUDFLARE_API_TOKEN` (bắt buộc khi đẩy R2):** quyền ghi R2 bucket `jaecoo-app` (giống repo `JaecooApp`/`JaecooServer`).
- **Secret `JAECOOSERVER_TOKEN` (bắt buộc khi cập nhật kho app):** Fine-grained PAT cho `nguoimegame/JaecooServer` với quyền `Contents: Read and write` để commit `apps.json` lên `beta` và gửi `repository_dispatch`.
- **Secret `MORPHE_PACKAGES_TOKEN` (khuyến nghị):** GitHub PAT (classic) có quyền `read:packages` để tải `morphe-patcher` từ `maven.pkg.github.com/MorpheApp/registry`.
- **Tùy chọn nâng cao:** Secret `WAZE_KEYSTORE_PASS`, Variable `WAZE_KEYSTORE_ALIAS` (chỉ đặt nếu đổi sang JKS/PKCS12 riêng), và Variable `WAZE_EXPECT_CERT` (mặc định `ad0c2d82`).

### YouTube Morphe (thẻ YouTube của JLauncher)

Workflow `.github/workflows/auto-patch-youtube.yml` chạy mỗi ngày (`07:30` giờ Việt Nam, hoặc bấm tay):
1. `tools/upstream.py check --app youtube` lấy bản YouTube dùng bản vá Morphe **stable** mới nhất trong GitHub Releases của `vancedto/vanced.to` (tên file kết thúc bằng `_p2.6.0`; bốn số như `_p2.6.0.13` là bản dev, bị bỏ qua; trang vanced.to gần như luôn đưa bản dev nên không dùng) (APK `arm64-v8a` đã được Morphe vá sẵn, gói `app.morphe.android.youtube`) và đối chiếu với các tag `youtube-*` trên GitHub Releases.
2. Có bản mới (hoặc `force_rebuild`): build `.mpp`, tải APK kèm SHA-256, kiểm gói và `minSdkVersion` ≤ 30, vá `YouTube embed player` + `YouTube hdpi` (`--exclusive --force`) và ký bằng khóa Morphe của secret `WAZE_KEYSTORE_BASE64` (chứng chỉ `ad0c2d82…`).
3. `tools/upstream.py verify-youtube` kiểm `YouTubeEmbedService`, `AccountPickActivity`, `DensityProvider` trong dex và manifest, cùng các lớp/hàm Morphe mà `MorpheStreams.java` gọi qua reflection (`CastStreams`, `CastStreams$Stream`, `Utils`). Bản YouTube mới đổi tên chúng thì workflow dừng và mở Issue thay vì đẩy bản hỏng ra xe.
4. Đăng Pre-release `youtube-<version>-<sha8>-r<số bản vá>`, upload R2, thay entry `morphe-youtube` trong `apps.json` (nhánh `beta`) và kích hoạt deploy JaecooServer.

**Số bản vá** (`patches/src/main/resources/app/jaecoo/patches/youtube/revision.txt`): bản vá `YouTube embed player` nối nó vào `versionName` (`21.35.448` → `21.35.448.2`), `apps.json` lấy `version` từ đó, nên jstore hiện bản mới thành bản cập nhật. Mỗi lần sửa extension hay bản vá YouTube thì tăng số này lên 1: tag và tên file đổi theo, nên lần chạy kế tiếp tự build lại cùng APK vanced.to mà không cần `force_rebuild` và không ghi đè file cũ trên R2. Thẻ vẫn gửi `clientVersion` ba phần (`ClientVersion.java`) lên InnerTube.

**MicroG:** Morphe patches từ 2.8.0 chuyển YouTube sang MicroG 8 (gói `app.morphe.android.gms`), còn cửa hàng, Google Maps, YouTube Music và ChatGPT dùng MicroG RE 7.6.1 (`app.revanced.android.gms`). Vì vậy `YOUTUBE_PATCHES_BEFORE` trong `tools/app_updates.py` chỉ lấy bản vanced.to vá bằng patches cũ hơn 2.8.0, và bước `verify-store-microg` chặn đăng APK cần một MicroG không có trong `apps.json` nhánh beta. Khi cửa hàng có MicroG 8 thì nâng số đó.

**Mã lỗi phát video trên thẻ** (`PlaybackFailure.java`; thẻ hiện mã, JaecooApp ghi `YouTube error <mã>` lên logserver): `30001` không phân giải được tên miền YouTube, `30002` có mạng nhưng không client nào trả luồng, `30003` livestream, `30004` không có H.264/AAC, `30009` lỗi lấy luồng khác, `31xxx` YouTube từ chối luồng với HTTP `xxx` (vd. `31403`), `32000 + mã ExoPlayer` là lỗi player khác (vd. `36001` = 4001, không mở được decoder).

Chữ ký khác bản của vanced.to: xe đang cài bản vanced.to phải gỡ YouTube trước khi cài bản này.

### App dựng sẵn (không vá)

Workflow `.github/workflows/sync-store-apps.yml` chạy mỗi ngày (`07:45` giờ Việt Nam, hoặc bấm tay, có `dry_run` và lọc `apps`) bằng `tools/app_updates.py`. Nó không vá và không upload lên R2: `downloadUrl` trong `apps.json` là link tải gốc của nguồn.

| id trong `apps.json` | Nguồn |
|---|---|
| `revanced-youtube` | `https://vanced.to/youtube-revanced` |
| `revanced-youtube-music` | `https://vanced.to/revanced-youtube-music` |
| `morphe-youtube-music` | `https://vanced.to/morphe-youtube-music` |
| `litube` | `https://github.com/HydeYYHH/Litube/releases` (bản latest, `app-release.apk`) |

`morphe-youtube` không nằm ở đây: `auto-patch-youtube.yml` vá và đăng bản của mình (mục trên).

- vanced.to: lấy link `data-dl=primary` bản `arm64-v8a` (dự phòng là JSON-LD); link phải là asset GitHub Release của `vancedto/vanced.to`. Kích thước và SHA-256 lấy từ GitHub API.
- Khi link hoặc phiên bản đổi, APK được tải một lần để kiểm SHA-256, `packageName` phải trùng entry trong `apps.json` và `minSdkVersion` ≤ 30. Chỉ sửa `version`, `downloadUrl`, `fileSize`, `sha256`; các trường khác giữ nguyên.
- App lỗi thì bị bỏ qua (các app khác vẫn được cập nhật) và workflow mở/ghi thêm vào Issue `[Store Apps] …`. Id chưa có trong `apps.json` chỉ được báo `missing`, không tự thêm (cần viết mô tả, icon bằng tay).
- Chạy thử tại máy (không ghi file): `python -I -X utf8 tools/app_updates.py --apps-json ../JaecooServer/server/src/data/apps.json --verify-download --dry-run`
- Chỉ cần secret `JAECOOSERVER_TOKEN`.

## Test trên emulator

Chuẩn test: hai AVD trong `~/.android/avd`. Chưa có emulator x86 nào chạy được cả 4 app.

| AVD | Ảnh | Dùng cho |
|---|---|---|
| `C5Automative` | API 30 google_apis x86_64, có `libndk_translation` (chạy arm64) | ChatGPT; kiểm tra cài Waze, Vietmap |
| `Automative12` | API 31 android-automotive x86_64, không dịch ARM | Google Maps (có lib x86_64) |

```
emulator -avd C5Automative -no-snapshot-save -no-boot-anim   # chờ getprop sys.boot_completed = 1
adb install -r <out.apk>                                      # xapk: giải nén rồi adb install-multiple
adb logcat -b crash                                           # xem crash sau khi mở app
```

- Waze và Vietmap cài được trên `C5Automative` nhưng crash SIGILL trong `libndk_translation` 0.2.2 (lệnh SIMD
  ARM mà emulator không dịch được). Đây là giới hạn emulator, không phải lỗi bản vá: phần chạy của hai app này
  chỉ xác nhận được trên xe.
- Maps không cài được trên ảnh google_apis (trùng sharedUserId với Google Maps hệ thống). Trên `Automative12` cần
  cài microG (`app.revanced.android.gms`) trước; app chạy dưới user 10 (`am start --user 10 -n <gói>/<activity>`).
- Emulator có motor rung, nên bản vá rung của ChatGPT chỉ kiểm được là app mở không crash.

## Thêm extension / bản vá

- Extension: thư mục `extensions/<tên>/` (build.gradle.kts khai `extension { name = "extensions/<tên>.mpe" }`),
  trong bản vá gọi `extendWith("extensions/<tên>.mpe")`.
- Fingerprint: xem docs của morphe-patcher (`docs/2_2_1_fingerprinting.md`). Tìm chỗ vá khi app đổi bản:
  `dex.py` (`tools/dex.py`).
- Chèn lời gọi vào hàm: dùng `cloneParameters()`; sau đó `p0` (this) được sao sang thanh ghi cũ, nên p0 dùng
  được như thanh ghi trống. Gọi hàm cần `this` trước rồi mới ghi đè p0.
- Chế độ dò của `ClusterChrome`: `adb logcat -s ApkPatches` in cây view (dòng `dump`) lần đầu app lên display phụ.

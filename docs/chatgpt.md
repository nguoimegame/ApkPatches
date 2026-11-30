# ChatGPT (1.2026.307)

Thiết kế ngắn, 2026-11-26, chủ xe đã duyệt. Đã làm xong cùng ngày, xem mục "Trạng thái" cuối file.

## Vì sao

App ChatGPT bản APKPure không chạy được trên Jaecoo J7, vì hai lý do:
- Xe không có motor rung (`service check vibrator` → `not found`). Tùy firmware,
  `getSystemService(Vibrator)` trả null, hoặc (J7 Android 11, đo 2026-11-29) trả một
  `SystemVibrator` thật nhưng binder `IVibratorService` bên trong null: `hasVibrator()` trả `false`
  nhưng `areAllPrimitivesSupported` ném `NullPointerException`. Cả hai cách app đều crash.
- App đòi `minSdkVersion` 32, nhưng J7 chạy Android 11 (API 30).

Hôm 14/11 đã vá tay bằng apktool (`D:/Jaecoo/ChatGPT_1.2026.307_novibrator.xapk`, thư mục
`D:/Jaecoo/chatgpt_work`). Bản đó **chạy ok trên xe** (chủ xe báo 2026-11-26). Việc lần này là
chuyển bản vá vào repo, để khi ChatGPT ra bản mới thì chỉ cần vá lại, không phải sửa smali bằng tay.

## Mục tiêu / không làm

- Mục tiêu: cùng kết quả như bản tay (không crash vì rung, cài được trên API 30), nhưng không
  phụ thuộc tên lớp bị làm rối (`st81`, `y401`, `rmj0` đổi tên ở mỗi bản).
- Không làm: sửa thêm lỗi khác của ChatGPT, đổi giao diện, đổi tên gói.
- Không được: làm hỏng việc cài đè lên bản đang chạy trên xe.

## Cách làm (đã chọn: bọc lời gọi Vibrator)

Phương án đã cân nhắc:
1. **Chép lại đúng 3 chỗ vá tay** (fingerprint `st81.<init>`, `y401.e`). Nhanh, nhưng tên lớp
   đổi ở mỗi bản ChatGPT, nên phải dò lại mỗi lần. Bỏ.
2. **Bọc mọi lời gọi tới `android.os.Vibrator`** (chọn). Bản vá quét toàn bộ bytecode, đổi
   mỗi `invoke-virtual Landroid/os/Vibrator;->X(...)` thành `invoke-static` tới hàm cùng tên
   trong extension `SafeVibrator`, có thêm tham số đầu là `Vibrator`. Hàm bọc: nếu `vibrator`
   null, hoặc hàm thật ném `RuntimeException` (hay trả mảng null), thì không làm gì (`vibrate`)
   hoặc trả "không hỗ trợ" (`false`, `EFFECT_SUPPORT_NO`, mảng toàn `false`/0); lỗi đầu tiên được
   log một lần dưới tag `ApkPatches`. Không cần biết tên lớp nào gọi.
3. **Trả về một Vibrator giả khi hệ thống trả null.** `Vibrator` là lớp trừu tượng có hàm
   ẩn, khó giả cho đúng trên mọi API. Bỏ.

Lời gọi trong bản 1.2026.307 (đếm bằng `tools/dex.py`): `vibrate(VibrationEffect)` 10,
`areAllPrimitivesSupported([I)` 3, `vibrate([JI)` 1 (trong `st81`, `y401`, `rmj0`).
Bản 1.2026.328 (versionCode 2632815, thêm vào `targets` 2026-11-29): như trên, cộng
`hasAmplitudeControl()` 1; mọi lời gọi đều có hàm bọc.
`VibratorManager.getDefaultVibrator` (API 31, đã nằm sau kiểm tra phiên bản) không đụng.

- Gặp một hàm `Vibrator` chưa có hàm bọc: bản vá dừng và báo tên hàm, để không bỏ sót.
- **minSdk:** bản vá resource đặt `minSdkVersion` = 30 trong manifest của APK chính.
- **Khóa ký:** `D:/Jaecoo/chatgpt_work/ks.jks` (PKCS12, alias `chatgpt`), cùng khóa bản đang chạy
  trên xe để cài đè được. Mật khẩu không ghi vào repo.

## Giữ split: `tools/patch_bundle.py` (chủ xe chọn 2026-11-26)

CLI Morphe (2.3.0 và 2.4.0-dev) luôn ghép xapk/apks/apkm thành một APK (`ApkMerger` trong
`PatchEngine`), không có tuỳ chọn giữ split. Bản trên xe là bản cài split, nên ra một APK đơn thì
khác dạng. Phương án đã cân nhắc: fork CLI Morphe thêm tuỳ chọn giữ split (bỏ: Morphe ra bản dev
gần như mỗi ngày, phải gộp upstream mãi). Chọn một script Python trong repo, dùng chung cho mọi app
dạng xapk (ChatGPT, sau này Vietmap). Bản vá tay 14/11 làm đúng cách này và chạy ok trên xe.

Script nhận: file xapk, một hay nhiều `.mpp`, keystore + alias, mật khẩu qua biến môi trường (không
qua dòng lệnh), file xapk ra. Các bước:
1. Mở xapk, đọc `manifest.json`, tìm APK chính (`<package>.apk` hoặc `base.apk`) và các split.
2. Gọi CLI Morphe vá riêng APK chính (không còn gì để ghép), ký bằng keystore đã cho.
3. Đọc `minSdkVersion` của APK chính đã vá. Với mỗi split: nếu manifest của nó ghi minSdk khác thì
   sửa trong manifest nhị phân cho bằng (cách của `D:/Jaecoo/chatgpt_work/patchsplit.py`). Split
   không đổi gì khác; zipalign rồi ký lại bằng cùng khóa (apksigner).
4. Đóng xapk mới: APK chính đã vá, các split đã ký, `manifest.json` cập nhật `min_sdk_version`,
   giữ `icon.png` và các file khác như cũ.
5. Kiểm tra cuối: mọi APK trong xapk cùng chứng chỉ, cùng `package` và `versionCode`; in SHA-256 chứng chỉ.

Giới hạn: bản vá chỉ sửa được APK chính, không sửa resource nằm trong split. Các bản vá hiện có
không cần. Vá APK chính đứng riêng phải giữ nguyên số id resource (split tham chiếu theo id).
Script so `aapt2 dump resources` trước và sau vá **theo id**: mỗi id cũ phải còn và cùng loại.
Không so theo tên: Morphe đổi tên những resource aapt2 không nhận lại được (`string/1`, tên chỉ
khác hoa thường như `checkBox`/`checkbox`) thành `<loại>_0x<id>`. Ở ChatGPT 1.2026.307 có 7032
tên bị đổi như vậy, cả 16942 id giữ nguyên.

## Để cho người làm

- Cách đặt minSdk trong Morphe (manifest hay cấu hình build) và cách CLI đọc keystore PKCS12.
- Nhánh `Vibrator == null` và nhánh Vibrator ném lỗi (`android.os.BrokenVibrator` trong test) của `SafeVibrator` được kiểm bằng test JVM (`./gradlew :extensions:chatgpt:test`); nhánh `Vibrator != null` và việc đổi bytecode được kiểm trên dex của APK vá: không còn `invoke-virtual` nào tới `Landroid/os/Vibrator;` ngoài trong `SafeVibrator` (cùng các lớp outline của D8).

## Rủi ro

- Nếu Morphe đổi số id resource khi vá APK chính đứng riêng, split sẽ trỏ sai resource. Script phải
  phát hiện được (phép kiểm id ở mục "Giữ split"), không để ra xapk hỏng.
- Phải thử lại trên xe: mở app, chat, thử chế độ giọng nói (chỗ app rung nhiều nhất).

## Cách vá

Build `.mpp` như `docs/how-to-patch.md`, rồi:

```
export APKPATCHES_KS_PASS=<mật khẩu ks.jks>
python -I tools/patch_bundle.py D:/Jaecoo/ChatGPT_1.2026.307_APKPure.xapk \
    --patches patches/build/libs/patches-1.0.0.mpp \
    --keystore D:/Jaecoo/chatgpt_work/ks.jks --alias chatgpt \
    --out D:/Jaecoo/apkpatches-out/chatgpt.xapk
```

Bản vá: `ChatGPT no vibrator` (`patches/.../chatgpt/ChatGptPatches.kt`, hàm bọc ở
`extensions/chatgpt/.../SafeVibrator.java`) và `ChatGPT min SDK 30`. Bản vá bỏ qua mọi lớp dưới
`Lapp/jaecoo/extension/`: D8 chuyển các lời gọi API 26+ của `SafeVibrator` sang lớp phụ
`SafeVibrator$$ExternalSyntheticApiModelOutlineN`, đổi cả chúng thì `SafeVibrator` tự gọi mình mãi.

## Trạng thái (2026-11-26)

- Ra `D:/Jaecoo/apkpatches-out/chatgpt.xapk`: 4 APK (base + `config.arm64_v8a`, `config.en`,
  `config.mdpi`), giữ `icon.png`, `manifest.json` ghi `min_sdk_version` 30.
- Kiểm tĩnh: chứng chỉ mọi APK SHA-256 `ad891c27…fe20`, trùng bản vá tay đang chạy trên xe (cài đè
  được); mọi APK `minSdkVersion` 30; bọc 14 lời gọi trong 3 lớp (`st81` 11, `rmj0` 2, `y401` 1),
  ngoài `SafeVibrator` không còn lời gọi nào tới `Landroid/os/Vibrator;`.
- Emulator Pixel_8 (API 36, không có dịch vụ vibrator, có dịch ARM): `install-multiple` được, mở
  tới `MainActivity`, không crash (màn báo lỗi mạng vì emulator không có internet). Trên Pixel_8
  `getSystemService(Vibrator)` không trả null, nên emulator không tái hiện được lỗi gốc; nhánh null
  chỉ có test JVM. `otoAutomative` (API 30) không có dịch ARM nên không cài được split arm64.
- **Thử trên xe 2026-11-29: crash khi mở.** `FATAL EXCEPTION` NPE
  `IVibratorService.arePrimitivesSupported` từ `SafeVibrator.areAllPrimitivesSupported`: Vibrator
  không null nhưng dịch vụ vibrator không có. Đã sửa: mọi hàm bọc bắt `RuntimeException` (test
  `brokenVibratorNeverThrows`, Vibrator giả ném lỗi). Cần vá lại xapk và thử lại trên xe.

## Đăng nhập Google qua microG (`ChatGPT microG support`, 2026-11-30)

### Vì sao

Xe không có Google Play services. Nút "Continue with Google" của ChatGPT dùng Credential Manager
(`androidx.credentials` + `credentials-play-services-auth`, `GetSignInWithGoogleOption`, server
client id `799222349882-…apps.googleusercontent.com`), tức là gọi dịch vụ GMS
(`com.google.android.gms.identitycredentials.service.START`, `…auth.api.identity.service.signin.START`).
Không có GMS thì nút này hỏng. Kho JaecooServer đã phát MicroG RE (`app.revanced.android.gms`,
bản dùng cho Google Maps), nên cho ChatGPT dùng chung.

### Cách làm

Không đổi tên gói (`com.openai.chatgpt` giữ nguyên để cài đè bản trên xe). Bản vá
`ChatGPT microG support` (`patches/.../chatgpt/ChatGptMicrogPatch.kt`, `MicrogNames.kt`):

1. **Đổi chuỗi trong bytecode:** mọi `const-string` bằng `com.google.android.gms` thành
   `app.revanced.android.gms`; mọi action / permission / authority mà MicroG RE khai báo dưới
   `app.revanced.*` (danh sách `patches/src/main/resources/app/jaecoo/patches/chatgpt/microg-names.txt`,
   311 tên, sinh từ manifest MicroG RE 7.4.0 bằng `aapt2 dump xmltree`) đổi `com.google.` →
   `app.revanced.`; `content://` trên các authority đó cũng đổi. Không đổi khoá bundle, AIDL
   descriptor, tên module dynamite và meta-data `com.google.android.gms.version` (MicroG RE dùng
   đúng tên Google). Không thấy `…identity.service.signin.START` thì bản vá dừng (ChatGPT đã đổi
   cách đăng nhập). Bản 1.2026.307: đổi 22 chuỗi khác nhau.
2. **Hàm kiểm Play services** (`isGooglePlayServicesAvailable(Context, int)` của thư viện, tìm bằng
   chuỗi `MetadataValueReader` + `This should never happen.`, ở 1.2026.307 là `Lvw50;->b`): đầu hàm
   trả luôn `MicroG.availability(context)` (`extensions/chatgpt/.../MicroG.java`): 0 nếu MicroG RE
   đã cài và bật, 3 nếu bị tắt, 1 nếu không có hoặc lỗi (không bao giờ ném lỗi). Không vá thì
   thư viện thấy MicroG RE không mang chứng chỉ Google và trả `SERVICE_INVALID` (9), giống lỗi
   `ProviderInstaller` của Google Maps 26.47.
3. **Manifest:** `<queries><package android:name="app.revanced.android.gms"/>` (Android 11 ẩn gói),
   action/permission `com.google.android.c2dm.*` của FCM đổi sang `app.revanced.android.c2dm.*`,
   và ba meta-data MicroG RE đọc (`org.microg.gms.common.PackageSpoofUtils`):
   `app.revanced.android.gms.SPOOFED_PACKAGE_NAME` = `com.openai.chatgpt`,
   `app.revanced.android.gms.SPOOFED_PACKAGE_SIGNATURE` = `51a2f260766c9c1a83b7dd5b4572040ac23e4aea`,
   `app.revanced.MICROG_PACKAGE_NAME` = `app.revanced.android.gms`.

**Chữ ký:** Google chỉ cấp ID token cho OAuth client của OpenAI khi (gói, SHA-1 chứng chỉ) khớp
chứng chỉ ChatGPT trên Play. Bản vá ký lại bằng khóa khác, nên MicroG RE phải báo SHA-1 gốc.
SHA-1 trên lấy từ APK chính APKPure 1.2026.307 (`apksigner verify --print-certs`, `CN=Android,
O=Google Inc.`, SHA-256 `b24f4bfb…40473c`, khóa Play App Signing). Nếu OpenAI đổi khóa ký (hiếm),
phải cập nhật `CHATGPT_SIGNATURE_SHA1` trong `MicrogNames.kt`.

Phương án đã bỏ: dùng bản vá GmsCore support của Morphe/ReVanced (chỉ có cho app Google, đổi tên
gói và kèm phần riêng của YouTube); fork thư viện GMS (phải làm lại mỗi bản ChatGPT).

### Trên xe cần

1. Cài MicroG RE từ kho JaecooServer (cùng bản với Google Maps), mở MicroG RE → Tài khoản → thêm
   tài khoản Google (chủ xe tự đăng nhập).
2. Cài XAPK ChatGPT đã vá (cùng khóa, cài đè được), bấm "Continue with Google", chọn tài khoản
   trong cửa sổ của MicroG RE.

Không cài MicroG RE thì `MicroG.availability` trả 1 (`SERVICE_MISSING`), ChatGPT cư xử như khi không có Play services.

### Trạng thái (2026-11-30)

- Kiểm tĩnh trên 1.2026.307 (khóa thử dùng một lần): cả 3 bản vá `Applied`; trong dex không còn
  `com.google.android.gms` hay `…identity.service.signin.START` dạng Google; `Lvw50;->b` gọi
  `MicroG.availability`; manifest có `<queries>` MicroG RE, c2dm đã đổi và 3 meta-data.
- Emulator `C5Automative` (API 30, có dịch ARM) + MicroG RE 7.4.0: mở app không crash, log
  `ApkPatches: microG availability 0`, MicroG RE log `SpoofUtils: package signature of
  com.openai.chatgpt spoofed to 51a2f260…4aea`. Bấm "Continue with Google": ChatGPT gọi
  `app.revanced.android.gms.identitycredentials.service.START` → MicroG RE
  `IdentityCredentialApiService.getCredential` → mở `IdentityCredentialChooserActivity`. Emulator
  chưa có tài khoản Google trong MicroG RE (`dumpsys account`: 0) nên cửa sổ đóng ngay và ChatGPT báo
  "Something went wrong… (-9)".
- **Chưa thử:** chọn tài khoản thật và nhận ID token (cần chủ xe đăng nhập Google trong MicroG RE),
  và FCM (thông báo đẩy) qua MicroG RE. Cần thử trên emulator có tài khoản hoặc trên xe.

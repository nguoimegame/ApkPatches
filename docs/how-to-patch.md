# Cách build và vá

Môi trường (PowerShell hoặc bash), cần JDK 21+ (jbr của Android Studio dùng được), Android SDK,
và token `gh` có quyền `read:packages` (`gh auth refresh -h github.com -s read:packages`):

```
export JAVA_HOME="C:/Program Files/Android/Android Studio/jbr"
export ANDROID_HOME="$LOCALAPPDATA/Android/Sdk"
export GITHUB_ACTOR=nguoimegame GITHUB_TOKEN=$(gh auth token)
./gradlew :extensions:cluster:test      # test JVM của extension
./gradlew buildAndroid                  # ra patches/build/libs/patches-<ver>.mpp
```

Vá bằng CLI (`D:/Jaecoo/tools/morphe-desktop/morphe-desktop-2.3.0-all.jar`, tải từ
github.com/MorpheApp/morphe-desktop/releases):

```
java -jar morphe-desktop-2.3.0-all.jar patch --patches=patches/build/libs/patches-1.0.0.mpp \
    --keystore=<keystore> --out=<out.apk> <app.apk>
```

CLI tự đọc keystore BKS của Morphe (alias và mật khẩu mặc định `Morphe`); JDK `keytool` không đọc được.
Cùng một keystore thì bản mới cập nhật đè được lên bản cũ trên xe.

### Xapk giữ split

Đưa thẳng xapk/apks/apkm cho CLI thì nó ghép thành một APK. Muốn ra xapk chuẩn (APK chính + split,
như bản đang cài trên xe) thì dùng `tools/patch_bundle.py`: chỉ vá APK chính, các split giữ nguyên,
hạ minSdk cho bằng APK chính nếu khác, ký lại cùng khóa. Mật khẩu keystore qua biến môi trường
`APKPATCHES_KS_PASS`. Ví dụ và giới hạn: [chatgpt.md](chatgpt.md). Test của script:
`python -I -m unittest discover -s tools -p "test_*.py"`.

## Thêm extension / bản vá

- Extension: thư mục `extensions/<tên>/` (build.gradle.kts khai `extension { name = "extensions/<tên>.mpe" }`),
  trong bản vá gọi `extendWith("extensions/<tên>.mpe")`.
- Fingerprint: xem docs của morphe-patcher (`docs/2_2_1_fingerprinting.md`). Tìm chỗ vá khi app đổi bản:
  `dex.py` (`tools/dex.py`).
- Chèn lời gọi vào hàm: dùng `cloneParameters()`; sau đó `p0` (this) được sao sang thanh ghi cũ, nên p0 dùng
  được như thanh ghi trống. Gọi hàm cần `this` trước rồi mới ghi đè p0.
- Chế độ dò của `ClusterChrome`: `adb logcat -s ApkPatches` in cây view (dòng `dump`) lần đầu app lên display phụ.

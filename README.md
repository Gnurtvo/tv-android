# VN TV Box

App xem TV (VTV, HTV, SCTV và các kênh khác) cho Android TV box RK3128, Android 7.1.2.
Dùng ExoPlayer 2.11.8 (giải mã phần cứng qua MediaCodec), giao diện điều khiển hoàn toàn bằng remote.

## Build ra file APK

1. Cài Android Studio (kèm JDK 11 trở lên), mở thư mục `VnTvBox`.
2. Đợi Gradle sync xong (cần internet để tải ExoPlayer). Nếu Studio đề nghị nâng cấp
   Gradle/AGP thì cứ đồng ý.
3. Menu **Build > Build Bundle(s) / APK(s) > Build APK(s)**.
   File nằm ở `app/build/outputs/apk/debug/app-debug.apk`.
4. Cài lên box: copy APK vào USB rồi mở bằng trình quản lý file trên box,
   hoặc dùng `adb connect <IP-box>` rồi `adb install app-debug.apk`.

## Cách dùng (remote)

| Phím | Chức năng |
|------|-----------|
| OK / ◀ | Mở danh sách kênh |
| ▲ / CH- | Kênh trước |
| ▼ / CH+ | Kênh sau |
| Phím số | Nhảy tới kênh theo số thứ tự (gõ xong đợi 1,5 giây) |
| MENU | Đổi link danh sách kênh |
| Back | Đóng danh sách / thoát app |

Trong danh sách kênh, chọn kênh rồi bấm OK để xem. Mục cuối "Đổi nguồn / Tải lại danh sách"
dùng cho box không có phím MENU.

## Nguồn kênh

Mặc định app tải danh sách M3U công khai của cộng đồng iptv-org:
`https://iptv-org.github.io/iptv/countries/vn.m3u`

- Các kênh VTV/HTV/SCTV tự động được đưa lên đầu danh sách.
- Danh sách được lưu cache, mất mạng vẫn mở lại được.
- Link luồng phát có thể thay đổi hoặc ngừng hoạt động bất cứ lúc nào, và một số kênh
  chỉ phát được trong nước. Muốn ổn định hơn, hãy dùng link M3U riêng của bạn (nhập qua MENU)
  hoặc sửa `app/src/main/assets/channels.m3u`.
- Chỉ nên dùng các luồng bạn có quyền xem.

## Ghi chú cho RK3128

- Chip này giải mã phần cứng tốt H.264 tới 1080p; HEVC/4K có thể giật hoặc không chạy.
- App dùng buffer nhỏ (15–30 giây) để tiết kiệm RAM trên box 512MB–1GB.
- Android 7.1.2 tải được HTTPS bình thường; nếu box chạy 7.1.0/7.1.1 có thể lỗi
  chứng chỉ với một số máy chủ, khi đó dùng link `http://`.

## Cấu trúc

- `MainActivity.java`: phát video, danh sách kênh, điều khiển remote, tải/cache playlist
- `M3uParser.java`: đọc file M3U
- `Channel.java`: model kênh

# Label Scan

App Android quét tem cuộn PET film → lưu offline → tự xuất Excel vào thư mục OneDrive khi có mạng.

## Cách build
1. Cài Android Studio (bản mới), chọn **Open** → thư mục `LabelScan`.
2. Đợi Gradle sync (cần mạng lần đầu). Nếu Studio hỏi tạo Gradle wrapper thì đồng ý.
3. Cắm điện thoại (bật USB debugging) → bấm **Run**.

## Cách dùng
1. Lần đầu: bấm **Chọn thư mục OneDrive** → trong cửa sổ chọn thư mục, mở menu bên trái, chọn **OneDrive** → chọn/tạo thư mục (vd. `LabelScan`) → **Dùng thư mục này**.
   (Điện thoại cần cài app OneDrive và đã đăng nhập.)
2. Bấm **Quét tem** → chụp thẳng tem → kiểm tra 5 ô → **Lưu**.
3. Mỗi ngày có 1 file `LabelScan_YYYY-MM-DD.xlsx`. Không có mạng thì dữ liệu nằm trong máy, có mạng tự đẩy.

## Cột Excel
Tên sản phẩm | Lot No | Độ dày (µm) | Chiều rộng (mm) | Chiều dài (m)

## Nguồn dữ liệu
- **Lot No**: ưu tiên mã QR trên tem (chính xác tuyệt đối), nếu không đọc được QR thì lấy từ OCR.
- Các trường còn lại: OCR (ML Kit, chạy offline).
- Lot No bị chặn trùng; sai định dạng sẽ báo đỏ.

## Chỉnh khi tem khác
Sửa regex/logic trong `LabelParser.kt`.

## Cập nhật OTA qua GitHub

App tự kiểm tra GitHub Releases khi mở (và có nút **Kiểm tra cập nhật**). Có bản mới thì tải .apk và mở trình cài đặt.

### Thiết lập một lần
1. Tạo repo **public** trên GitHub, đẩy project lên. Sửa `updateRepo=tenban/tenrepo` trong `gradle.properties`.
2. Tạo keystore (giữ file này cẩn thận, mất là không cập nhật đè được nữa):
   ```
   keytool -genkeypair -v -keystore release.jks -alias labelscan -keyalg RSA -keysize 2048 -validity 10000
   base64 -w0 release.jks     # macOS: base64 -i release.jks
   ```
3. Repo → Settings → Secrets and variables → Actions, thêm 4 secret:
   `KEYSTORE_BASE64` (chuỗi base64 ở trên), `KEYSTORE_PASSWORD`, `KEY_ALIAS` (labelscan), `KEY_PASSWORD`.

### Mỗi lần phát hành
```
git tag v1.0.1
git push origin v1.0.1
```
GitHub Actions build APK đã ký và tạo Release. Điện thoại mở app sẽ báo có bản mới.

### Lưu ý
- Bản cài từ Android Studio (debug) ký khác bản release nên **không cập nhật đè được**: gỡ app một lần rồi cài file `.apk` từ Release (dữ liệu trong máy sẽ mất, hãy đồng bộ trước).
- Lần cập nhật đầu tiên Android sẽ yêu cầu cho phép "Cài ứng dụng không rõ nguồn" cho app.
- Số tag phải tăng dần (v1.0.1 → v1.0.2 …).
- Repo private thì app không đọc được release nếu không có token; nên dùng repo public (nhớ không để keystore trong repo).

## Đăng nhập OneDrive trong app (tự đồng bộ)

App đăng nhập tài khoản Microsoft bằng mã (device code) và tự tải file lên **OneDrive/LabelScan/LabelScan_YYYY-MM-DD_<tên máy>.xlsx** mỗi khi có mạng (ghi đè nếu trùng tên).

### Đăng ký app trên Azure (một lần, miễn phí)
1. Vào https://entra.microsoft.com (hoặc portal.azure.com) → **App registrations** → **New registration**.
2. Name: `LabelScan`. Supported account types: **Accounts in any organizational directory and personal Microsoft accounts**. Redirect URI: để trống. Bấm **Register**.
3. Copy **Application (client) ID** ở trang Overview.
4. Menu **Authentication** → kéo xuống **Advanced settings** → **Allow public client flows = Yes** → **Save**.
5. Menu **API permissions** → **Add a permission** → **Microsoft Graph** → **Delegated permissions** → tick **Files.ReadWrite** → Add. (`offline_access` và `User.Read` thường có sẵn.)

### Dùng trong app
1. Bấm **Đăng nhập OneDrive** → dán Client ID (chỉ hỏi lần đầu; hoặc điền sẵn `msClientId=` trong `gradle.properties`).
2. Bấm **Chép mã & mở trang**, dán mã, đăng nhập tài khoản Microsoft, bấm đồng ý.
3. Quay lại app: hiện "OneDrive: đã kết nối ✓". Toàn bộ dữ liệu đã quét sẽ được đẩy lên.

Token đăng nhập lưu trong bộ nhớ riêng của app. Hết hạn thì app báo cần đăng nhập lại.

### Nhiều máy dùng chung một tài khoản
Mỗi máy có một **tên máy** (nút "Máy: …" trên màn hình chính, nên đặt may1, may2…). Tên này nằm trong tên file nên các máy không ghi đè nhau. Trên máy tính, gộp các file lại bằng Excel: **Data → Get Data → From File → From Folder** (chọn thư mục OneDrive/LabelScan) → Combine. Lưu ý: chặn trùng Lot No chỉ hoạt động trong từng máy; nếu hai máy quét cùng một cuộn thì sẽ trùng dòng khi gộp.

## Cách quét (v2: chính xác hơn)
- Mở camera là app **đọc liên tục ~2 khung/giây**, mỗi trường (sản phẩm, lot, dày, rộng, dài) được "bỏ phiếu" qua nhiều khung. Khi đủ chắc chắn app tự chốt và mở hộp thoại kiểm tra. Chưa chốt được thì bấm **Lấy kết quả ngay**.
- **Đối chiếu diện tích**: Rộng(mm)/1000 × Dài(m) phải bằng diện tích in trên tem (vd. 1090 × 12100 / 1000 = 13189). Khớp thì hiện ✓, lệch thì cảnh báo đỏ.
- Lot No lấy từ QR; Tên sản phẩm được sửa theo các sản phẩm đã quét trước đó nếu lệch 1 ký tự (vd. MBYNVD0O → MBYNVD00).
- Chạm vào màn hình để lấy nét. Nếu vẫn sai: bấm **Xem chữ OCR đọc được** trong hộp thoại, chép lại gửi người phát triển để chỉnh `LabelParser.kt`.

## Google Sheet (thay cho OneDrive)

Dữ liệu quét tự đẩy lên một Google Sheet khi có mạng (offline thì để dành). Không cần Azure hay Client ID.

### Thiết lập một lần
1. Tạo Google Sheet mới (sheets.google.com).
2. Menu **Tiện ích mở rộng → Apps Script**, xoá code mẫu, dán toàn bộ file `sheet/Code.gs`.
3. Đổi dòng `const SECRET = '...'` thành một chuỗi bí mật của bạn, bấm lưu.
4. **Triển khai (Deploy) → Tùy chọn triển khai mới → loại Ứng dụng web**: *Thực thi với tư cách: Tôi*, *Người có quyền truy cập: Bất kỳ ai*. Bấm Triển khai, cấp quyền (nếu hiện "Google chưa xác minh ứng dụng": Nâng cao → Đi tới … → Cho phép).
5. Copy **URL ứng dụng web** (kết thúc bằng `/exec`).
6. Trong app: **Cài đặt** → dán URL và SECRET → **Kiểm tra kết nối** → **Lưu**.

Sau khi sửa script phải **Triển khai → Quản lý triển khai → sửa → Phiên bản mới**, nếu không link cũ vẫn chạy code cũ.

### Cách hoạt động
- Sheet `Rolls` có các cột: Tên sản phẩm | Lot No | Độ dày | Chiều rộng | Chiều dài | Thời gian quét | Máy.
- **Lịch sử:** màn hình chính liệt kê mọi cuộn đã quét, có ô tìm theo lot / tên sản phẩm.
- **Báo trùng:** khi quét/nhập lot đã có (kể cả cuộn quét ở máy khác, vì app kéo danh sách từ Sheet về), camera hiện "⚠ LOT NÀY ĐÃ QUÉT RỒI" và hộp thoại hiện thời điểm + máy đã quét. Chỉ có thể **Thay bản cũ**, không tạo dòng thứ hai.
- Xoá một cuộn trong app thì cũng xoá dòng đó trên Sheet.
- Link web app và SECRET chỉ cần nhập trên mỗi máy một lần; các máy dùng chung một Sheet.
- Đổi tên máy trong Cài đặt (may1, may2…) để biết cuộn nào quét ở máy nào.

(Phần đăng nhập OneDrive bằng Azure trong `OneDrive.kt` không còn được dùng.)

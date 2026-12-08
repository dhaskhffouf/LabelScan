// ===== Google Apps Script cho Label Scan =====
// Cách dùng: mở Google Sheet -> Tiện ích mở rộng (Extensions) -> Apps Script -> dán toàn bộ file này,
// đổi SECRET bên dưới, rồi Triển khai (Deploy) -> Web app -> Execute as: Me, Who has access: Anyone.

const SECRET = 'DOI_MAT_KHAU_NAY';   // đặt một chuỗi bí mật; dán đúng chuỗi này vào app (Cài đặt)
const SHEET_NAME = 'Rolls';
const HEADERS = ['Tên sản phẩm', 'Lot No', 'Độ dày (µm)', 'Chiều rộng (mm)', 'Chiều dài (m)', 'Thời gian quét', 'Máy'];

function sheet_() {
  const ss = SpreadsheetApp.getActiveSpreadsheet();
  let sh = ss.getSheetByName(SHEET_NAME);
  if (!sh) sh = ss.insertSheet(SHEET_NAME);
  if (sh.getLastRow() === 0) {
    sh.appendRow(HEADERS);
    sh.setFrozenRows(1);
    sh.getRange('B:B').setNumberFormat('@');                    // Lot No luôn là chữ
    sh.getRange('F:F').setNumberFormat('dd/MM/yyyy HH:mm:ss');
  }
  return sh;
}

function json_(o) {
  return ContentService.createTextOutput(JSON.stringify(o)).setMimeType(ContentService.MimeType.JSON);
}

// App lấy toàn bộ danh sách (để biết cuộn nào đã quét ở máy khác)
function doGet(e) {
  if (!e || !e.parameter || e.parameter.secret !== SECRET) return json_({ ok: false, error: 'Sai mật khẩu (SECRET)' });
  const sh = sheet_();
  const n = sh.getLastRow() - 1;
  const values = n > 0 ? sh.getRange(2, 1, n, 7).getValues() : [];
  const rows = values
    .filter(function (r) { return String(r[1]) !== ''; })
    .map(function (r) {
      return {
        item: String(r[0]), lot: String(r[1]),
        thickness: Number(r[2]) || 0, width: Number(r[3]) || 0, length: Number(r[4]) || 0,
        scannedAt: r[5] instanceof Date ? r[5].getTime() : (Number(r[5]) || 0),
        device: String(r[6])
      };
    });
  return json_({ ok: true, rows: rows });
}

// App gửi các thao tác: upsert (thêm/ghi đè theo Lot No) và delete
function doPost(e) {
  const lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    const body = JSON.parse(e.postData.contents);
    if (body.secret !== SECRET) return json_({ ok: false, error: 'Sai mật khẩu (SECRET)' });
    const sh = sheet_();
    const n = sh.getLastRow() - 1;
    const lots = n > 0 ? sh.getRange(2, 2, n, 1).getValues().map(function (r) { return String(r[0]); }) : [];
    let count = 0;
    body.ops.forEach(function (op) {
      const idx = lots.indexOf(op.lot);
      if (op.op === 'delete') {
        if (idx >= 0) { sh.deleteRow(idx + 2); lots.splice(idx, 1); count++; }
      } else {
        const row = [op.item, op.lot, op.thickness, op.width, op.length, new Date(op.scannedAt), op.device];
        if (idx >= 0) {
          sh.getRange(idx + 2, 1, 1, 7).setValues([row]);
        } else {
          sh.appendRow(row);
          lots.push(op.lot);
        }
        count++;
      }
    });
    return json_({ ok: true, count: count });
  } catch (err) {
    return json_({ ok: false, error: String(err) });
  } finally {
    lock.releaseLock();
  }
}

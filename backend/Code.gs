/**
 * Finances App backend.
 *
 * Paste this into the "Finances App" Google Sheet (Extensions > Apps Script),
 * then Deploy > New deployment > Web app, Execute as: Me, Who has access: Anyone.
 * The Android app talks to the web app URL with JSON POST requests.
 * Every request except status/setupPin/login needs the token returned by login.
 */

var TABLES = {
  Accounts: ['id', 'name', 'type', 'last4', 'credit_limit', 'sort', 'archived', 'updated_at'],
  Transactions: ['id', 'datetime', 'amount', 'from_account', 'to_account', 'kind', 'merchant', 'category', 'note', 'source', 'ref', 'updated_at'],
  Checkpoints: ['id', 'account', 'datetime', 'balance', 'source', 'note', 'updated_at'],
  Todos: ['id', 'due', 'title', 'amount', 'account', 'note', 'repeat', 'done', 'updated_at', 'pay_from'],
  Budgets: ['id', 'category', 'monthly_limit', 'updated_at'],
  Rules: ['id', 'match', 'category', 'kind', 'updated_at'],
  Settings: ['id', 'value', 'updated_at'],
  Loans: ['id', 'rate', 'emi', 'emi_day', 'schedule', 'balance_is', 'note', 'updated_at'],
  Goals: ['id', 'name', 'target', 'saved', 'target_date', 'note', 'done', 'updated_at'],
  Subscriptions: ['id', 'name', 'match', 'amount', 'cycle', 'next_due', 'account', 'active', 'updated_at'],
  Reserves: ['id', 'account', 'amount', 'purpose', 'target', 'todo_id', 'due', 'done', 'updated_at']
};

// Columns that must stay text, so "0465" or a 12-digit reference is not turned into a number.
var TEXT_COLS = ['id', 'name', 'type', 'last4', 'from_account', 'to_account', 'account', 'kind', 'merchant', 'category',
  'note', 'source', 'ref', 'title', 'repeat', 'match', 'value', 'schedule', 'balance_is', 'cycle', 'pay_from', 'purpose', 'target', 'todo_id'];
var DATETIME_COLS = { datetime: 'yyyy-MM-dd HH:mm:ss', due: 'yyyy-MM-dd', target_date: 'yyyy-MM-dd', next_due: 'yyyy-MM-dd' };
var MAX_TRIES = 5;

function doPost(e) {
  var out;
  try {
    var req = JSON.parse(e.postData.contents);
    out = handle_(req);
  } catch (err) {
    out = { ok: false, error: String(err && err.message ? err.message : err) };
  }
  return ContentService.createTextOutput(JSON.stringify(out)).setMimeType(ContentService.MimeType.JSON);
}

function doGet() {
  return ContentService.createTextOutput(JSON.stringify({ ok: true, app: 'finances', version: 1 }))
    .setMimeType(ContentService.MimeType.JSON);
}

function handle_(req) {
  var props = PropertiesService.getScriptProperties();
  switch (req.action) {
    case 'status':
      return { ok: true, pinSet: !!props.getProperty('PIN_HASH'), serverTime: Date.now() };
    case 'setupPin':
      if (props.getProperty('PIN_HASH')) return { ok: false, error: 'PIN is already set. Log in instead.' };
      checkPinFormat_(req.pin);
      props.setProperty('PIN_SALT', Utilities.getUuid());
      props.setProperty('TOKEN_SECRET', Utilities.getUuid() + Utilities.getUuid());
      props.setProperty('PIN_HASH', hash_(req.pin, props.getProperty('PIN_SALT')));
      return { ok: true, token: token_() };
    case 'login':
      return login_(req.pin);
    case 'changePin':
      auth_(req.token);
      var old = login_(req.oldPin);
      if (!old.ok) return old;
      checkPinFormat_(req.newPin);
      props.setProperty('PIN_HASH', hash_(req.newPin, props.getProperty('PIN_SALT')));
      return { ok: true, token: token_() };
    case 'pull':
      auth_(req.token);
      return { ok: true, tables: pullAll_(), serverTime: Date.now() };
    case 'push':
      auth_(req.token);
      var applied = pushAll_(req.changes || {});
      return { ok: true, applied: applied, serverTime: Date.now() };
    default:
      return { ok: false, error: 'Unknown action' };
  }
}

function checkPinFormat_(pin) {
  if (!/^\d{4,8}$/.test(String(pin || ''))) throw new Error('PIN must be 4 to 8 digits');
}

function hash_(pin, salt) {
  var bytes = Utilities.computeDigest(Utilities.DigestAlgorithm.SHA_256, salt + ':' + pin, Utilities.Charset.UTF_8);
  return Utilities.base64EncodeWebSafe(bytes);
}

function token_() {
  var props = PropertiesService.getScriptProperties();
  var sig = Utilities.computeHmacSha256Signature('v1:' + props.getProperty('PIN_HASH'), props.getProperty('TOKEN_SECRET'));
  return Utilities.base64EncodeWebSafe(sig);
}

function auth_(token) {
  if (!token || token !== token_()) throw new Error('AUTH');
}

function login_(pin) {
  var props = PropertiesService.getScriptProperties();
  var cache = CacheService.getScriptCache();
  var tries = Number(cache.get('tries') || 0);
  if (tries >= MAX_TRIES) return { ok: false, error: 'Too many wrong PINs. Try again in 10 minutes.' };
  if (!props.getProperty('PIN_HASH')) return { ok: false, error: 'No PIN set yet' };
  if (hash_(String(pin || ''), props.getProperty('PIN_SALT')) !== props.getProperty('PIN_HASH')) {
    cache.put('tries', String(tries + 1), 600);
    return { ok: false, error: 'Wrong PIN' };
  }
  cache.remove('tries');
  return { ok: true, token: token_() };
}

function sheet_(name) {
  var ss = SpreadsheetApp.getActive();
  var sh = ss.getSheetByName(name);
  if (!sh) {
    sh = ss.insertSheet(name);
    sh.getRange(1, 1, 1, TABLES[name].length).setValues([TABLES[name]]).setFontWeight('bold');
    sh.setFrozenRows(1);
  }
  return sh;
}

function headers_(sh) {
  var lastCol = sh.getLastColumn();
  return sh.getRange(1, 1, 1, lastCol).getValues()[0].map(String);
}

function norm_(h, v, tz) {
  if (v instanceof Date) return Utilities.formatDate(v, tz, DATETIME_COLS[h] || 'yyyy-MM-dd HH:mm');
  return v;
}

function pullAll_() {
  var tz = SpreadsheetApp.getActive().getSpreadsheetTimeZone();
  var res = {};
  Object.keys(TABLES).forEach(function (name) {
    var sh = sheet_(name);
    var hs = headers_(sh);
    var n = sh.getLastRow() - 1;
    var rows = [];
    if (n > 0) {
      sh.getRange(2, 1, n, hs.length).getValues().forEach(function (r) {
        if (r[0] === '' || r[0] === null) return;
        var o = {};
        hs.forEach(function (h, i) { if (h) o[h] = norm_(h, r[i], tz); });
        o.id = String(o.id);
        rows.push(o);
      });
    }
    res[name] = rows;
  });
  return res;
}

/**
 * changes: { TableName: [ {id, ..., updated_at, _deleted?: true} ] }
 * A row is written when it is new or its updated_at is not older than the sheet's copy.
 */
function pushAll_(changes) {
  var lock = LockService.getScriptLock();
  lock.waitLock(20000);
  try {
    var applied = {};
    Object.keys(changes).forEach(function (name) {
      if (!TABLES[name]) return;
      var sh = sheet_(name);
      var hs = headers_(sh);
      TABLES[name].forEach(function (h) {
        if (hs.indexOf(h) < 0) { sh.getRange(1, hs.length + 1).setValue(h).setFontWeight('bold'); hs.push(h); }
      });
      hs.forEach(function (h, i) {
        if (TEXT_COLS.indexOf(h) >= 0) sh.getRange(2, i + 1, Math.max(sh.getMaxRows() - 1, 1), 1).setNumberFormat('@');
      });
      var updCol = hs.indexOf('updated_at');
      var n = sh.getLastRow() - 1;
      var index = {};
      var stamps = {};
      if (n > 0) {
        var data = sh.getRange(2, 1, n, hs.length).getValues();
        data.forEach(function (r, i) { index[String(r[0])] = i + 2; stamps[String(r[0])] = Number(r[updCol]) || 0; });
      }
      var toDelete = [];
      var toAppend = [];
      var count = 0;
      changes[name].forEach(function (o) {
        var id = String(o.id);
        var row = index[id];
        if (row && (Number(o.updated_at) || 0) < stamps[id]) return; // sheet copy is newer
        if (o._deleted) { if (row) toDelete.push(row); count++; return; }
        var values = hs.map(function (h) {
          var v = o[h];
          return v === undefined || v === null ? '' : v;
        });
        if (row) sh.getRange(row, 1, 1, hs.length).setValues([values]);
        else toAppend.push(values);
        count++;
      });
      if (toAppend.length) sh.getRange(sh.getLastRow() + 1, 1, toAppend.length, hs.length).setValues(toAppend);
      toDelete.sort(function (a, b) { return b - a; }).forEach(function (r) { sh.deleteRow(r); });
      applied[name] = count;
    });
    return applied;
  } finally {
    lock.releaseLock();
  }
}

/** When you edit a row by hand in the sheet, mark it as changed so the app picks it up on the next sync. */
function onEdit(e) {
  var sh = e.range.getSheet();
  if (!TABLES[sh.getName()] || e.range.getRow() < 2) return;
  var hs = headers_(sh);
  var col = hs.indexOf('updated_at') + 1;
  if (col < 1 || (e.range.getColumn() <= col && e.range.getLastColumn() >= col)) return;
  var rows = e.range.getNumRows();
  var stamp = [];
  for (var i = 0; i < rows; i++) stamp.push([Date.now()]);
  sh.getRange(e.range.getRow(), col, rows, 1).setValues(stamp);
}

/** Run this once from the editor if you ever forget the PIN. The app will ask you to set a new one. */
function resetPin() {
  PropertiesService.getScriptProperties().deleteProperty('PIN_HASH');
}

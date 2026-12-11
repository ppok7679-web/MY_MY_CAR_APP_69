// «Мои машины» для Windows.
// Интерфейс тот же, что в приложении для Android (desktop/app/index.html), данные хранятся на этом компьютере.
const { app, BrowserWindow, ipcMain, dialog, shell, Menu } = require('electron');
const path = require('path');
const fs = require('fs');
const os = require('os');

let win = null;

// Одна копия программы: второе окно открывало бы те же данные параллельно
if (!app.requestSingleInstanceLock()) {
  app.quit();
} else {
  app.on('second-instance', () => {
    if (win) { if (win.isMinimized()) win.restore(); win.focus(); }
  });
}

function createWindow() {
  win = new BrowserWindow({
    width: 1100,
    height: 820,
    minWidth: 380,
    minHeight: 560,
    backgroundColor: '#121212',
    title: 'Мои машины',
    autoHideMenuBar: true,
    webPreferences: {
      preload: path.join(__dirname, 'preload.js'),
      contextIsolation: true,
      nodeIntegration: false,
      sandbox: true,
      spellcheck: false,
    },
  });
  Menu.setApplicationMenu(null);
  win.loadFile(path.join(__dirname, 'app', 'index.html'));

  // Ссылки открываются в обычном браузере, а не внутри программы
  win.webContents.setWindowOpenHandler(({ url }) => {
    if (/^https?:/.test(url)) shell.openExternal(url);
    return { action: 'deny' };
  });
  win.webContents.on('will-navigate', (e, url) => {
    if (!url.startsWith('file:')) { e.preventDefault(); if (/^https?:/.test(url)) shell.openExternal(url); }
  });
  win.on('closed', () => { win = null; });
}

// Сохранение копии: окно «Сохранить как», по умолчанию в «Документы»
ipcMain.handle('save-backup', async (_e, json, name) => {
  const r = await dialog.showSaveDialog(win, {
    title: 'Сохранить копию',
    defaultPath: path.join(app.getPath('documents'), String(name || 'MyCars-копия.json')),
    filters: [{ name: 'Копия «Мои машины»', extensions: ['json'] }],
  });
  if (r.canceled || !r.filePath) return null;
  try { fs.writeFileSync(r.filePath, String(json), 'utf8'); return true; } catch { return false; }
});

// Событие в календарь: файл .ics, который открывает календарь Windows или Outlook.
// В событие добавлено напоминание за 7 дней.
function icsText(s) {
  return String(s).replace(/\\/g, '\\\\').replace(/;/g, '\\;').replace(/,/g, '\\,').replace(/\r?\n/g, '\\n');
}
ipcMain.handle('add-calendar', async (_e, title, desc, date) => {
  const m = /^(\d{4})-(\d{2})-(\d{2})$/.exec(String(date));
  if (!m) return false;
  const d = new Date(Date.UTC(+m[1], +m[2] - 1, +m[3]));
  const next = new Date(d.getTime() + 86400000);
  const ymd = (x) => x.toISOString().slice(0, 10).replace(/-/g, '');
  const stamp = new Date().toISOString().replace(/[-:]/g, '').slice(0, 15) + 'Z';
  const ics = [
    'BEGIN:VCALENDAR', 'VERSION:2.0', 'PRODID:-//MyCars//RU', 'CALSCALE:GREGORIAN', 'METHOD:PUBLISH',
    'BEGIN:VEVENT',
    'UID:' + Date.now() + '-' + Math.random().toString(36).slice(2) + '@mycars',
    'DTSTAMP:' + stamp,
    'DTSTART;VALUE=DATE:' + ymd(d),
    'DTEND;VALUE=DATE:' + ymd(next),
    'SUMMARY:' + icsText(title),
    'DESCRIPTION:' + icsText(desc),
    'TRANSP:TRANSPARENT',
    'BEGIN:VALARM', 'ACTION:DISPLAY', 'DESCRIPTION:' + icsText(title), 'TRIGGER:-P7D', 'END:VALARM',
    'END:VEVENT', 'END:VCALENDAR', '',
  ].join('\r\n');
  try {
    const file = path.join(os.tmpdir(), 'MyCars-' + m[0] + '-' + Date.now() + '.ics');
    fs.writeFileSync(file, ics, 'utf8');
    const err = await shell.openPath(file);   // пустая строка — открылось
    return err === '';
  } catch { return false; }
});

app.whenReady().then(createWindow);
app.on('window-all-closed', () => app.quit());

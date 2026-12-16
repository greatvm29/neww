const { app, BrowserWindow, Tray, Menu, Notification, ipcMain, nativeImage, shell } = require('electron');
const path = require('path');
const fs = require('fs');

let win = null;
let tray = null;
let quitting = false;
const storePath = () => path.join(app.getPath('userData'), 'study-data.json');

function readStore() {
  try { return JSON.parse(fs.readFileSync(storePath(), 'utf8')); }
  catch { return null; }
}
function writeStore(data) {
  fs.mkdirSync(app.getPath('userData'), { recursive: true });
  fs.writeFileSync(storePath(), JSON.stringify(data, null, 2), 'utf8');
}
function createWindow() {
  win = new BrowserWindow({
    width: 1480, height: 940, minWidth: 1080, minHeight: 700,
    backgroundColor: '#f5f5f5',
    title: 'Study Environment',
    show: false,
    webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, nodeIntegration: false }
  });
  win.loadFile('index.html');
  win.once('ready-to-show', () => win.show());
  win.on('close', (event) => {
    if (!quitting && process.platform === 'win32') {
      event.preventDefault();
      win.hide();
    }
  });
}
function createTray() {
  const icon = nativeImage.createFromDataURL('data:image/png;base64,iVBORw0KGgoAAAANSUhEUgAAABAAAAAQCAYAAAAf8/9hAAAAI0lEQVQ4T2NkYGD4z0AEYBxVSFUBCjA0NDSQZQACGgAAAP//AwB5nQKp4cVhAAAAAElFTkSuQmCC');
  tray = new Tray(icon);
  tray.setToolTip('Study Environment is running');
  tray.setContextMenu(Menu.buildFromTemplate([
    { label: 'Open Study Environment', click: () => { if (win) { win.show(); win.focus(); } } },
    { type: 'separator' },
    { label: 'Quit completely', click: () => { quitting = true; app.quit(); } }
  ]));
  tray.on('double-click', () => { if (win) { win.show(); win.focus(); } });
}
app.whenReady().then(() => {
  createWindow();
  createTray();
  app.on('activate', () => { if (BrowserWindow.getAllWindows().length === 0) createWindow(); else win.show(); });
});
app.on('before-quit', () => { quitting = true; });
app.on('window-all-closed', () => { /* tray process intentionally remains active */ });

ipcMain.handle('store:load', () => readStore());
ipcMain.handle('store:save', (_e, data) => { writeStore(data); return true; });
ipcMain.handle('notify', (_e, payload) => {
  if (!Notification.isSupported()) return false;
  const n = new Notification({ title: payload.title || 'Study Environment', body: payload.body || '', silent: false });
  n.on('click', () => { if (win) { win.show(); win.focus(); } });
  n.show();
  return true;
});
ipcMain.handle('app:startup', (_e, enabled) => {
  app.setLoginItemSettings({ openAtLogin: !!enabled, path: app.getPath('exe'), args: ['--background'] });
  return true;
});
ipcMain.handle('app:open-data', () => shell.openPath(app.getPath('userData')));
ipcMain.handle('app:quit', () => { quitting = true; app.quit(); });

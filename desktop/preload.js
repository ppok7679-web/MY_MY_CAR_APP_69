// Мост между страницей и программой: window.DesktopApp.saveBackup(...) и addToCalendar(...).
// Оба метода возвращают Promise с результатом.
const { contextBridge, ipcRenderer } = require('electron');

contextBridge.exposeInMainWorld('DesktopApp', {
  platform: 'windows',
  saveBackup: (json, name) => ipcRenderer.invoke('save-backup', String(json), String(name)),
  addToCalendar: (title, desc, date) => ipcRenderer.invoke('add-calendar', String(title), String(desc), String(date)),
});

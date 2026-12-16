const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('desktop', {
  load: () => ipcRenderer.invoke('store:load'),
  save: (data) => ipcRenderer.invoke('store:save', data),
  notify: (payload) => ipcRenderer.invoke('notify', payload),
  setStartup: (enabled) => ipcRenderer.invoke('app:startup', enabled),
  openData: () => ipcRenderer.invoke('app:open-data'),
  quit: () => ipcRenderer.invoke('app:quit')
});

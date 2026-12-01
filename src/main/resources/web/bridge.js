(() => {
  let queue = Promise.resolve();
  const shortcuts = new Map();
  window.addEventListener('keydown', event => {
    if (!(event.metaKey || event.ctrlKey) || event.altKey || event.shiftKey || event.isComposing) return;
    const action = {KeyH:'toggleCanvas', KeyK:'toggleDisguise'}[event.code];
    if (!action || !shortcuts.get(action)) return;
    event.preventDefault(); if (!event.repeat) window.postMessage({action}, location.origin);
  });
  const send = async message => {
    const response = await fetch('command', {method:'POST',headers:{'Content-Type':'application/json','X-Fenbi-UI':'1'},body:JSON.stringify(message),credentials:'omit'});
    if (!response.ok) throw Error('工具窗口连接中断，请刷新');
    for (const event of await response.json()) window.postMessage(event, location.origin);
  };
  window.acquireVsCodeApi = () => ({postMessage(message) {
    if (message.command === 'sidebarShortcutContext') { shortcuts.set(message.postData.action, message.postData.available); return; }
    queue = queue.then(() => send(message)).catch(error => window.postMessage({command:'message',data:{message:error.message}},location.origin));
  }});
})();

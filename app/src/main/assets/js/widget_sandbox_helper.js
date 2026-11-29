/*
 * Tavernite widget sandbox helper — injected into every message HTML widget.
 * Responsibilities: normalize layout, report body height, forward slash
 * commands back to the native layer, and keep internal scrolling disabled.
 */
(function () {
  'use strict';
  if (window.__taverniteWidgetInstalled) return;
  window.__taverniteWidgetInstalled = true;

  var lastHeight = -1;

  function send(type, payload) {
    var message = JSON.stringify({ type: type, payload: payload || {} });
    try {
      if (window.STWidgetBridge && typeof window.STWidgetBridge.postMessage === 'function') {
        window.STWidgetBridge.postMessage(message);
      } else if (window.STWidgetNative && typeof window.STWidgetNative.postMessage === 'function') {
        window.STWidgetNative.postMessage(message);
      }
    } catch (e) {}
  }

  function measure() {
    try {
      var body = document.body;
      var root = document.documentElement;
      var height = Math.max(
        body ? body.scrollHeight : 0,
        body ? body.offsetHeight : 0,
        root ? root.scrollHeight : 0,
        root ? root.offsetHeight : 0
      );
      height = Math.ceil(height);
      if (height > 0 && height !== lastHeight) {
        lastHeight = height;
        send('WIDGET_HEIGHT', { height: height });
      }
    } catch (e) {}
  }

  function scheduleMeasure() {
    if (window.requestAnimationFrame) requestAnimationFrame(measure);
    else setTimeout(measure, 16);
  }

  var style = document.createElement('style');
  style.textContent = [
    'html,body{margin:0!important;padding:0!important;background:transparent!important;overflow:hidden!important;}',
    'body{width:100%!important;max-width:100%!important;}',
    'img,video,canvas,svg,table,iframe{max-width:100%!important;}',
    '*{box-sizing:border-box;}'
  ].join('\n');
  if (document.head) document.head.appendChild(style);

  if ('ResizeObserver' in window && document.body) {
    new ResizeObserver(scheduleMeasure).observe(document.body);
  }
  if ('MutationObserver' in window && document.body) {
    new MutationObserver(scheduleMeasure).observe(document.body, {
      childList: true, subtree: true, attributes: true, characterData: true
    });
  }
  window.addEventListener('load', scheduleMeasure);
  window.addEventListener('resize', scheduleMeasure);
  window.addEventListener('error', function () { setTimeout(measure, 80); });
  setTimeout(measure, 40);
  setTimeout(measure, 250);
  setTimeout(measure, 900);

  function forwardSlash(command) {
    send('WIDGET_SLASH', { command: String(command == null ? '' : command) });
    return Promise.resolve('');
  }

  try { window.taverniteSlash = forwardSlash; } catch (e) {}
  try { window.triggerSlash = forwardSlash; } catch (e) {}
  try { if (!window.STscript) window.STscript = forwardSlash; } catch (e) {}

  document.addEventListener('click', function (event) {
    var element = event.target;
    while (element && element !== document.body) {
      if (element.dataset) {
        var command = element.dataset.slash || element.dataset.stscript ||
          element.getAttribute('data-command');
        if (command) {
          event.preventDefault();
          event.stopPropagation();
          forwardSlash(command);
          return;
        }
      }
      element = element.parentElement;
    }
  }, true);

  window.addEventListener('message', function (event) {
    var data = event.data;
    if (data && data.type === 'SLASH') forwardSlash(data.command);
  });
})();

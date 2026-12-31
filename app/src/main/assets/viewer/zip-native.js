"use strict";

/*
 * Folio: JSZip unpacks a part in small slices of script on the page's own thread, which for a long
 * document took longer than reading it. Where the engine can inflate by itself, bigger parts are
 * handed to it, and it does so beside the page. Anything it cannot take goes JSZip's way as before.
 */
(function () {
  if (typeof JSZip === "undefined" || typeof DecompressionStream === "undefined") return;
  try { new DecompressionStream("deflate-raw"); } catch (e) { return; }

  var LEAST = 8 * 1024;
  var DEFLATE = "\x08\x00";
  var TAKE = {
    string: "text", text: "text", arraybuffer: "arrayBuffer", blob: "blob",
    uint8array: function (answer) { return answer.arrayBuffer().then(function (b) { return new Uint8Array(b); }); }
  };

  var part = Object.getPrototypeOf(new JSZip().file("a", "a").file("a"));
  var slow = part.async;
  part.async = function (type, onUpdate) {
    var self = this, data = this._data, take = TAKE[type];
    if (this.vwText !== undefined && (type === "string" || type === "text")) return Promise.resolve(this.vwText);
    if (!take || onUpdate || !data || !data.compressedContent || !data.compression ||
      data.compression.magic !== DEFLATE || !(data.uncompressedSize > LEAST)) return slow.call(this, type, onUpdate);
    return new Promise(function (go) {
      var answer = new Response(new Blob([data.compressedContent]).stream().pipeThrough(new DecompressionStream("deflate-raw")));
      go(typeof take === "function" ? take(answer) : answer[take]());
    }).catch(function () { return slow.call(self, type); });
  };

  /* A package already open is taken as it is, so that what was read of it is not read again */
  var load = JSZip.loadAsync;
  JSZip.loadAsync = function (data) {
    return data instanceof JSZip ? Promise.resolve(data) : load.apply(this, arguments);
  };
  JSZip.vwTakesPackage = true;
})();
